/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.movement;

import com.google.common.collect.Streams;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.ListMode;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Iterator;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

public class Scaffold extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<List<Block>> blocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("blocks")
        .description("Selected blocks.")
        .build()
    );

    private final Setting<ListMode> blocksFilter = sgGeneral.add(new EnumSetting.Builder<ListMode>()
        .name("blocks-filter")
        .description("How to use the block list setting")
        .defaultValue(ListMode.Blacklist)
        .build()
    );

    private final Setting<Boolean> fastTower = sgGeneral.add(new BoolSetting.Builder()
        .name("fast-tower")
        .description("Whether or not to scaffold upwards faster.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> towerSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("tower-speed")
        .description("The speed at which to tower.")
        .defaultValue(0.5)
        .min(0)
        .sliderMax(1)
        .visible(fastTower::get)
        .build()
    );

    private final Setting<Boolean> whileMoving = sgGeneral.add(new BoolSetting.Builder()
        .name("while-moving")
        .description("Allows you to tower while moving.")
        .defaultValue(false)
        .visible(fastTower::get)
        .build()
    );

    private final Setting<Boolean> onlyOnClick = sgGeneral.add(new BoolSetting.Builder()
        .name("only-on-click")
        .description("Only places blocks when holding right click.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> renderSwing = sgGeneral.add(new BoolSetting.Builder()
        .name("swing")
        .description("Renders your client-side swing.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> autoSwitch = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-switch")
        .description("Automatically swaps to a block before placing.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> powderSnow = sgGeneral.add(new BoolSetting.Builder()
        .name("powder-snow")
        .description("Uses Powder Snow Buckets to scaffold. Overrides Air Place and requires leather boots.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Uses silent server-side rotations for block placement and Powder Snow bucket interactions.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> airPlace = sgGeneral.add(new BoolSetting.Builder()
        .name("air-place")
        .description("Allow air place. This also allows you to modify scaffold radius. Disabled while Powder Snow is enabled.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> aheadDistance = sgGeneral.add(new DoubleSetting.Builder()
        .name("ahead-distance")
        .description("How far ahead to place blocks.")
        .defaultValue(0)
        .min(0)
        .sliderMax(1)
        .visible(() -> !airPlace.get() || powderSnow.get())
        .build()
    );

    private final Setting<Double> placeRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("closest-block-range")
        .description("How far can scaffold place blocks when you are in air.")
        .defaultValue(4)
        .min(0)
        .sliderMax(8)
        .visible(() -> !airPlace.get() || powderSnow.get())
        .build()
    );

    private final Setting<Double> radius = sgGeneral.add(new DoubleSetting.Builder()
        .name("radius")
        .description("Scaffold radius.")
        .defaultValue(0)
        .min(0)
        .max(6)
        .visible(() -> airPlace.get() && !powderSnow.get())
        .build()
    );

    private final Setting<Integer> blocksPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("blocks-per-tick")
        .description("How many blocks to place in one tick.")
        .defaultValue(3)
        .min(1)
        .visible(() -> airPlace.get() && !powderSnow.get())
        .build()
    );

    // Render

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("render")
        .description("Whether to render blocks that have been placed.")
        .defaultValue(true)
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How the shapes are rendered.")
        .defaultValue(ShapeMode.Both)
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder()
        .name("side-color")
        .description("The side color of the target block rendering.")
        .defaultValue(new SettingColor(197, 137, 232, 10))
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("line-color")
        .description("The line color of the target block rendering.")
        .defaultValue(new SettingColor(197, 137, 232))
        .visible(render::get)
        .build()
    );

    private final BlockPos.MutableBlockPos bp = new BlockPos.MutableBlockPos();

    private enum PowderSnowAction {
        PLACE,
        PICKUP
    }

    private final LinkedHashSet<BlockPos> powderSnowBlocks = new LinkedHashSet<>();
    private final Map<BlockPos, Long> powderSnowPickupCooldowns = new HashMap<>();
    private static final long POWDER_SNOW_PICKUP_COOLDOWN_TICKS = 6;
    private ClientLevel powderSnowWorld;
    private PowderSnowAction pendingPowderSnowAction;
    private BlockPos pendingPowderSnowPos;
    private int pendingPowderSnowExpectedItemCountBefore;
    private Item pendingPowderSnowExpectedItem;
    private int pendingPowderSnowSequence = -1;
    private int pendingPowderSnowTicks;
    private boolean usingPowderSnowBucket;
    private int acknowledgedSequence = -1;

    public Scaffold() {
        super(Categories.Movement, "scaffold", "Automatically places blocks under you.");
    }

    @Override
    public void onActivate() {
        resetPowderSnowState();
        powderSnowWorld = mc.level;
    }

    @Override
    public void onDeactivate() {
        resetPowderSnowState();
        powderSnowWorld = null;
    }

    private void resetPowderSnowState() {
        powderSnowBlocks.clear();
        powderSnowPickupCooldowns.clear();
        clearPendingPowderSnowAction();
        acknowledgedSequence = -1;
        usingPowderSnowBucket = false;
    }

    private void clearPendingPowderSnowAction() {
        pendingPowderSnowAction = null;
        pendingPowderSnowPos = null;
        pendingPowderSnowExpectedItemCountBefore = 0;
        pendingPowderSnowExpectedItem = null;
        pendingPowderSnowSequence = -1;
        pendingPowderSnowTicks = 0;
        usingPowderSnowBucket = false;
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        resetPowderSnowState();
        powderSnowWorld = null;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!Utils.canUpdate()) return;

        boolean usePowderSnow = powderSnow.get();
        boolean useAirPlace = airPlace.get() && !usePowderSnow;

        if (powderSnowWorld != mc.level) {
            resetPowderSnowState();
            powderSnowWorld = mc.level;
        }

        // Do not start a second bucket action until the previous one is acknowledged.
        if (pendingPowderSnowAction != null) {
            updatePendingPowderSnowAction();
            // Continue in this tick as soon as the server confirms the previous bucket action.
            if (pendingPowderSnowAction != null) return;
        }

        if (usePowderSnow && !hasLeatherBoots()) return;

        if (onlyOnClick.get() && !mc.options.keyUse.isDown()) return;

        Vec3 vec = mc.player.position().add(mc.player.getDeltaMovement()).add(0, -0.75, 0);
        if (useAirPlace) {
            bp.set(vec.x(), vec.y(), vec.z());
        } else {
            Vec3 pos = mc.player.position();
            if (usePowderSnow) {
                Vec3 velocity = mc.player.getDeltaMovement();
                // Predict horizontal movement for the estimated action round-trip, stopping at collisions.
                double leadTicks = 1.5 + Math.min(1.5, Math.max(0, PlayerUtils.getPing()) / 100.0);
                AABB projectedBox = mc.player.getBoundingBox();
                double projectedTicks = 0;
                while (projectedTicks < leadTicks) {
                    double stepTicks = Math.min(0.1, leadTicks - projectedTicks);
                    double dx = velocity.x * stepTicks;
                    double dz = velocity.z * stepTicks;
                    AABB nextBox = projectedBox.move(dx, 0, dz);
                    if (Streams.stream(mc.level.getBlockCollisions(mc.player, nextBox)).findAny().isPresent()) break;

                    projectedBox = nextBox;
                    pos = pos.add(dx, 0, dz);
                    projectedTicks += stepTicks;
                }
            }
            if (aheadDistance.get() != 0 && !towering() && !mc.level.getBlockState(mc.player.blockPosition().below()).getCollisionShape(mc.level, mc.player.blockPosition()).isEmpty()) {
                Vec3 dir = Vec3.directionFromRotation(0, mc.player.getYRot()).multiply(aheadDistance.get(), 0, aheadDistance.get());
                if (mc.options.keyUp.isDown()) pos = pos.add(dir.x, 0, dir.z);
                if (mc.options.keyDown.isDown()) pos = pos.add(-dir.x, 0, -dir.z);
                if (mc.options.keyLeft.isDown()) pos = pos.add(dir.z, 0, -dir.x);
                if (mc.options.keyRight.isDown()) pos = pos.add(-dir.z, 0, dir.x);
            }
            bp.set(pos.x, vec.y, pos.z);
        }
        if (!usePowderSnow && mc.options.keyShift.isDown() && !mc.options.keyJump.isDown() && mc.player.getY() + vec.y > -1) {
            bp.setY(bp.getY() - 1);
        }
        if (bp.getY() >= mc.player.blockPosition().getY()) {
            bp.setY(mc.player.blockPosition().getY() - 1);
        }
        BlockPos targetBlock = bp.immutable();

        if (usePowderSnow || (!useAirPlace && BlockUtils.getPlaceSide(bp) == null)) {
            double searchRange = placeRange.get();
            Vec3 searchCenter = Vec3.atCenterOf(targetBlock);

            double interactionRange = mc.player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
            searchRange = Math.min(searchRange, interactionRange);

            int minX = (int) Math.floor(searchCenter.x - searchRange);
            int maxX = (int) Math.floor(searchCenter.x + searchRange);
            int minY = Math.max(mc.level.getMinY(), (int) Math.floor(searchCenter.y - searchRange));
            int maxY = Math.min(mc.level.getMaxY(), (int) Math.floor(searchCenter.y + searchRange));
            int minZ = (int) Math.floor(searchCenter.z - searchRange);
            int maxZ = (int) Math.floor(searchCenter.z + searchRange);
            double interactionRangeSquared = interactionRange * interactionRange;
            Vec3 eyePos = mc.player.getEyePosition();

            BlockPos closestBlock = null;
            double closestDistance = Double.MAX_VALUE;

            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int y = minY; y <= maxY; y++) {
                        bp.set(x, y, z);
                        if (!Level.isInSpawnableBounds(bp)) continue;
                        if (Vec3.atCenterOf(bp).distanceToSqr(searchCenter) > searchRange * searchRange) continue;

                        Direction placeSide = usePowderSnow
                            ? getPowderSnowPlaceSide(bp)
                            : BlockUtils.getPlaceSide(bp);
                        if (placeSide == null) continue;

                        if (usePowderSnow) {
                            if (!mc.level.getBlockState(bp).canBeReplaced()
                                || mc.level.getBlockState(bp).is(Blocks.POWDER_SNOW)
                                || mc.level.getFluidState(bp).is(FluidTags.WATER)
                                || mc.player.isInWater()) continue;
                        } else if (!BlockUtils.canPlace(bp)) continue;

                        Vec3 hitPos = getPlaceHitPos(bp, placeSide);
                        if (eyePos.distanceToSqr(hitPos) > interactionRangeSquared) continue;

                        double distance = bp.distSqr(targetBlock);
                        if (distance < closestDistance) {
                            closestDistance = distance;
                            closestBlock = bp.immutable();
                        }
                    }
                }
            }

            if (closestBlock == null) {
                if (usePowderSnow) collectPreviousPowderSnow();
                return;
            }
            bp.set(closestBlock);
        }

        if (usePowderSnow) {
            placePowderSnow(bp.immutable());
        } else if (useAirPlace) {
            List<BlockPos> blocks = new ArrayList<>();
            for (int x = (int) (bp.getX() - radius.get()); x <= bp.getX() + radius.get(); x++) {
                for (int z = (int) (bp.getZ() - radius.get()); z <= bp.getZ() + radius.get(); z++) {
                    BlockPos blockPos = BlockPos.containing(x, bp.getY(), z);
                    if (mc.player.position().distanceTo(Vec3.atCenterOf(blockPos)) <= radius.get() || (x == bp.getX() && z == bp.getZ())) {
                        blocks.add(blockPos);
                    }
                }
            }

            if (!blocks.isEmpty()) {
                blocks.sort(Comparator.comparingDouble(PlayerUtils::squaredDistanceTo));
                int counter = 0;
                for (BlockPos block : blocks) {
                    if (place(block)) {
                        counter++;
                    }

                    if (counter >= blocksPerTick.get()) {
                        break;
                    }
                }
            }
        } else {
            place(bp);
        }

        if (!usePowderSnow && fastTower.get() && mc.options.keyJump.isDown() && !mc.options.keyShift.isDown()) {
            FindItemResult result = InvUtils.findInHotbar(itemStack -> validItem(itemStack, bp));
            if (result.found() && (autoSwitch.get() || result.getHand() != null)) {
                Vec3 velocity = mc.player.getDeltaMovement();
                AABB playerBox = mc.player.getBoundingBox();
                if (Streams.stream(mc.level.getBlockCollisions(mc.player, playerBox.move(0, 1, 0))).toList().isEmpty()) {
                    // If there is no block above the player: move the player up, so he can place another block
                    if (whileMoving.get() || !PlayerUtils.isMoving()) {
                        velocity = new Vec3(velocity.x, towerSpeed.get(), velocity.z);
                    }
                    mc.player.setDeltaMovement(velocity);
                } else {
                    // If there is a block above the player: move the player down, so he's on top of the placed block
                    mc.player.setDeltaMovement(velocity.x, Math.ceil(mc.player.getY()) - mc.player.getY(), velocity.z);
                    mc.player.setOnGround(true);
                }
            }
        }
    }

    private void placePowderSnow(BlockPos target) {
        pruneTrackedPowderSnowBlocks();

        boolean targetReplaceable = !mc.player.isInWater()
            && !mc.level.getFluidState(target).is(FluidTags.WATER)
            && !mc.level.getBlockState(target).is(Blocks.POWDER_SNOW)
            && !isPowderSnowPickupCoolingDown(target)
            && mc.level.getBlockState(target).canBeReplaced()
            && Level.isInSpawnableBounds(target);
        Direction placeSide = targetReplaceable ? getPowderSnowPlaceSide(target) : null;
        BlockPos placementSupport = placeSide == null ? null : target.relative(placeSide);

        // Keep the block used to click the next placement; only recycle other earlier blocks.
        collectPreviousPowderSnow(placementSupport);
        if (pendingPowderSnowAction != null) return;

        if (targetReplaceable && placeSide != null) {
            FindItemResult snowBucket = InvUtils.findInHotbar(Items.POWDER_SNOW_BUCKET);
            if (snowBucket.found() && (autoSwitch.get() || snowBucket.getHand() != null)) {
                Vec3 hitPos = getPlaceHitPos(target, placeSide);
                BlockHitResult hit = new BlockHitResult(hitPos, placeSide.getOpposite(), target.relative(placeSide), false);
                double interactionRange = mc.player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);

                if (mc.player.getEyePosition().distanceToSqr(hitPos) <= interactionRange * interactionRange) {
                    usePowderSnowBucket(snowBucket, PowderSnowAction.PLACE, target, hit);
                }
            }
        }
    }

    private void collectPreviousPowderSnow() {
        collectPreviousPowderSnow(null);
    }

    private void collectPreviousPowderSnow(BlockPos protectedSupport) {
        pruneTrackedPowderSnowBlocks();

        // Do not recycle support blocks while the player is inside Powder Snow (for example after sneaking).
        if (mc.player.isInPowderSnow) return;

        // While jumping or sprinting, the block directly below the player's feet may be air.
        // Use the nearest tracked Powder Snow block as the progression anchor instead.
        Vec3 playerPos = mc.player.position();
        double interactionRange = mc.player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
        double interactionRangeSquared = interactionRange * interactionRange;

        BlockPos playerBlock = null;
        double playerBlockDistance = Double.MAX_VALUE;
        for (BlockPos trackedBlock : powderSnowBlocks) {
            if (!mc.level.getBlockState(trackedBlock).is(Blocks.POWDER_SNOW)) continue;

            double distance = playerPos.distanceToSqr(Vec3.atCenterOf(trackedBlock));
            if (distance < playerBlockDistance) {
                playerBlockDistance = distance;
                playerBlock = trackedBlock;
            }
        }

        // Do not infer progress from a distant block if the player has left the scaffold.
        if (playerBlock == null || playerBlockDistance > interactionRangeSquared) return;

        // Only recycle blocks from earlier scaffold steps. Keep the nearest progression
        // anchor, the protected support block, and all newer placements intact.
        boolean foundPlayerBlock = false;
        boolean hasEarlierBlocks = false;

        FindItemResult emptyBucket = InvUtils.findInHotbar(Items.BUCKET);
        if (!emptyBucket.found() || (!autoSwitch.get() && emptyBucket.getHand() == null)) return;

        Vec3 eyes = mc.player.getEyePosition();
        double rangeSquared = interactionRangeSquared;

        BlockPos pickupTarget = null;
        BlockHitResult pickupHit = null;
        double closestDistance = Double.MAX_VALUE;

        Direction[] directions = Direction.values();
        for (BlockPos oldBlock : powderSnowBlocks) {
            if (oldBlock.equals(playerBlock)) {
                foundPlayerBlock = true;
                break;
            }
            hasEarlierBlocks = true;
            if (oldBlock.equals(protectedSupport) || isPowderSnowPickupCoolingDown(oldBlock)
                || !mc.level.getBlockState(oldBlock).is(Blocks.POWDER_SNOW)) continue;

            Vec3 center = Vec3.atCenterOf(oldBlock);
            for (int face = -1; face < directions.length; face++) {
                Vec3 aim = center;
                if (face >= 0) {
                    Direction direction = directions[face];
                    aim = center.add(
                        direction.getStepX() * 0.499,
                        direction.getStepY() * 0.499,
                        direction.getStepZ() * 0.499
                    );
                }

                double distance = eyes.distanceToSqr(aim);
                if (distance >= closestDistance) continue;

                BlockHitResult hit = findVisiblePowderSnowHit(oldBlock, eyes, aim, rangeSquared);
                if (hit == null) continue;

                closestDistance = distance;
                pickupTarget = oldBlock;
                pickupHit = hit;
            }
        }

        if (foundPlayerBlock && hasEarlierBlocks && pickupTarget != null) {
            // Aim at the visible hit point, not the block center, so vertical targets can be picked up.
            usePowderSnowBucket(emptyBucket, PowderSnowAction.PICKUP, pickupTarget, pickupHit);
        }
    }

    private boolean isPowderSnowPickupCoolingDown(BlockPos pos) {
        Long cooldownUntil = powderSnowPickupCooldowns.get(pos);
        if (cooldownUntil == null) return false;
        if (mc.level.getGameTime() >= cooldownUntil) {
            powderSnowPickupCooldowns.remove(pos);
            return false;
        }
        return true;
    }

    private void pruneTrackedPowderSnowBlocks() {
        long gameTime = mc.level.getGameTime();
        powderSnowPickupCooldowns.values().removeIf(until -> gameTime >= until);

        // Keep entries for unloaded chunks: their blocks may still exist and become collectible
        // again when the player returns. Only discard stale positions in chunks we can inspect.
        Iterator<BlockPos> iterator = powderSnowBlocks.iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            if (mc.level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                && !mc.level.getBlockState(pos).is(Blocks.POWDER_SNOW)) {
                iterator.remove();
            }
        }
    }

    private Direction getPowderSnowPlaceSide(BlockPos pos) {
        Vec3 lookVec = Vec3.atCenterOf(pos).subtract(mc.player.getEyePosition());
        double bestRelevancy = -Double.MAX_VALUE;
        Direction bestSide = null;

        for (Direction side : Direction.values()) {
            BlockPos supportPos = pos.relative(side);
            var supportState = mc.level.getBlockState(supportPos);

            if (supportState.isAir()
                || supportState.canBeReplaced()
                || !supportState.getFluidState().isEmpty()
                || BlockUtils.isClickable(supportState.getBlock())
                || supportState.getShape(mc.level, supportPos).isEmpty()) {
                continue;
            }

            double relevancy = side.getAxis().choose(lookVec.x(), lookVec.y(), lookVec.z())
                * side.getAxisDirection().getStep();
            if (relevancy > bestRelevancy) {
                bestRelevancy = relevancy;
                bestSide = side;
            }
        }

        return bestSide;
    }

    private Vec3 getPlaceHitPos(BlockPos pos, Direction side) {
        return Vec3.atCenterOf(pos).add(
            side.getStepX() * 0.5,
            side.getStepY() * 0.5,
            side.getStepZ() * 0.5
        );
    }

    private BlockHitResult findVisiblePowderSnowHit(BlockPos pos, Vec3 eyes, Vec3 target, double rangeSquared) {
        if (eyes.distanceToSqr(target) > rangeSquared) return null;

        HitResult result = mc.level.clip(new ClipContext(
            eyes,
            target,
            ClipContext.Block.OUTLINE,
            ClipContext.Fluid.NONE,
            mc.player
        ));
        return result instanceof BlockHitResult hit && hit.getBlockPos().equals(pos) ? hit : null;
    }

    private boolean usePowderSnowBucket(FindItemResult item, PowderSnowAction action, BlockPos pos, BlockHitResult hit) {
        if (!item.found() || pendingPowderSnowAction != null) return false;

        boolean pickup = action == PowderSnowAction.PICKUP;
        Item usedItem = pickup ? Items.BUCKET : Items.POWDER_SNOW_BUCKET;
        Item resultItem = pickup ? Items.POWDER_SNOW_BUCKET : Items.BUCKET;
        InteractionHand hand = item.isOffhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;

        ClientLevel world = mc.level;
        Vec3 aim = pickup ? (hit == null ? Vec3.atCenterOf(pos) : hit.getLocation()) : hit.getLocation();

        pendingPowderSnowAction = action;
        pendingPowderSnowPos = pos.immutable();
        pendingPowderSnowExpectedItem = mc.player.getAbilities().instabuild ? usedItem : resultItem;
        pendingPowderSnowExpectedItemCountBefore = countInventoryItem(pendingPowderSnowExpectedItem);
        pendingPowderSnowSequence = -1;
        pendingPowderSnowTicks = 0;

        Runnable useBucket = () -> {
            if (!isActive() || !Utils.canUpdate() || mc.level != world
                || pendingPowderSnowAction != action || !pos.equals(pendingPowderSnowPos)) {
                if (pendingPowderSnowAction == action && pos.equals(pendingPowderSnowPos)) {
                    clearPendingPowderSnowAction();
                }
                return;
            }

            if (!powderSnow.get() || !hasLeatherBoots()
                || (onlyOnClick.get() && !mc.options.keyUse.isDown())
                || (action == PowderSnowAction.PLACE && mc.player.isInWater())) {
                clearPendingPowderSnowAction();
                return;
            }

            int previousSlot = mc.player.getInventory().getSelectedSlot();
            boolean switchedSlot = hand == InteractionHand.MAIN_HAND && item.slot() != previousSlot;

            if (switchedSlot && (!autoSwitch.get() || !InvUtils.swap(item.slot(), false))) {
                clearPendingPowderSnowAction();
                return;
            }

            InteractionResult result = null;
            boolean correctItemInHand = mc.player.getItemInHand(hand).is(usedItem);

            try {
                if (correctItemInHand) {
                    usingPowderSnowBucket = true;
                    // Pass the selected hit result for both placement and pickup. useItem()
                    // would use the client's current crosshair target, which may be stale
                    // because the silent rotation does not update the local camera.
                    result = BlockUtils.interact(hit, hand, renderSwing.get());
                }
            } finally {
                usingPowderSnowBucket = false;
                if (switchedSlot) InvUtils.swap(previousSlot, false);
            }

            if (!correctItemInHand || result == null || !result.consumesAction() || pendingPowderSnowSequence < 0) {
                clearPendingPowderSnowAction();
            }
        };

        // This is the same silent server-side rotation path used by KillAura:
        // clientSide=false is the default overload, so the camera does not animate.
        if (rotate.get() || pickup) {
            Rotations.rotate(Rotations.getYaw(aim), Rotations.getPitch(aim), 50, useBucket);
        } else {
            useBucket.run();
        }

        return pendingPowderSnowAction != null;
    }

    private void updatePendingPowderSnowAction() {
        pendingPowderSnowTicks++;

        int timeout = powderSnowRecoveryTimeout(PlayerUtils.getPing());
        if (pendingPowderSnowSequence < 0) {
            if (pendingPowderSnowTicks > timeout) clearPendingPowderSnowAction();
            return;
        }

        boolean acknowledged = acknowledgedSequence >= pendingPowderSnowSequence;
        boolean isPowderSnow = mc.level.getBlockState(pendingPowderSnowPos).is(Blocks.POWDER_SNOW);
        boolean worldConfirmed = pendingPowderSnowAction == PowderSnowAction.PLACE ? isPowderSnow : !isPowderSnow;

        // Count the expected result across the whole inventory so moving items between slots
        // while the server acknowledges the interaction cannot leave the action pending.
        boolean inventoryConfirmed = mc.player.getAbilities().instabuild
            || countInventoryItem(pendingPowderSnowExpectedItem) > pendingPowderSnowExpectedItemCountBefore;

        if (acknowledged && worldConfirmed && inventoryConfirmed) {
            completePendingPowderSnowAction();
            return;
        }

        // The block-change acknowledgement is authoritative. If the inventory update is
        // slightly late, finish from the acknowledged world state rather than repeat a click.
        if (pendingPowderSnowTicks > timeout) {
            if (acknowledged && worldConfirmed) completePendingPowderSnowAction();
            else clearPendingPowderSnowAction();
        }
    }

    private int countInventoryItem(Item item) {
        return InvUtils.find(item).count();
    }

    private boolean hasLeatherBoots() {
        return mc.player.getItemBySlot(EquipmentSlot.FEET).is(Items.LEATHER_BOOTS);
    }

    public boolean shouldPreventSneaking() {
        if (mc.player == null || mc.level == null || !scaffolding()) return false;

        // Preserve the original Scaffold behavior outside Powder Snow mode.
        if (!powderSnow.get()) return true;
        if (!hasLeatherBoots()) return false;

        // Only prevent sneaking while standing on the surface. Once the player enters Powder Snow,
        // allow sneaking again so they can intentionally sink or recover from desynchronization.
        return !mc.player.isInPowderSnow
            && mc.level.getBlockState(mc.player.blockPosition().below()).is(Blocks.POWDER_SNOW);
    }

    private void completePendingPowderSnowAction() {
        BlockPos pos = pendingPowderSnowPos;
        PowderSnowAction action = pendingPowderSnowAction;

        if (action == PowderSnowAction.PLACE && mc.level.getBlockState(pos).is(Blocks.POWDER_SNOW)) {
            powderSnowBlocks.add(pos);

            if (render.get()) {
                RenderUtils.renderTickingBlock(pos, sideColor.get(), lineColor.get(), shapeMode.get(), 0, 8, true, false);
            }
        } else if (action == PowderSnowAction.PICKUP && !mc.level.getBlockState(pos).is(Blocks.POWDER_SNOW)) {
            powderSnowBlocks.remove(pos);
            // Give the server a few ticks to settle before this position can be reused.
            powderSnowPickupCooldowns.put(pos, mc.level.getGameTime() + POWDER_SNOW_PICKUP_COOLDOWN_TICKS);
        }

        clearPendingPowderSnowAction();
    }

    private static int powderSnowRecoveryTimeout(int ping) {
        return 20 + (int) Math.ceil(Math.max(0, ping) / 50.0);
    }

    @EventHandler
    private void onSendPacket(PacketEvent.Send event) {
        if (!usingPowderSnowBucket) return;

        if (event.packet instanceof ServerboundUseItemPacket packet) {
            pendingPowderSnowSequence = packet.sequence();
        } else if (event.packet instanceof ServerboundUseItemOnPacket packet) {
            pendingPowderSnowSequence = packet.sequence();
        }
    }

    @EventHandler
    private void onReceivePacket(PacketEvent.Receive event) {
        if (!(event.packet instanceof ClientboundBlockChangedAckPacket packet)) return;

        mc.execute(() -> {
            if (mc.getConnection() != null && event.connection == mc.getConnection().getConnection()) {
                acknowledgedSequence = Math.max(acknowledgedSequence, packet.sequence());
            }
        });
    }

    public boolean scaffolding() {
        return isActive() && (!onlyOnClick.get() || (onlyOnClick.get() && mc.options.keyUse.isDown()));
    }

    public boolean towering() {
        if (!scaffolding() || powderSnow.get() || !fastTower.get() || !mc.options.keyJump.isDown()
            || mc.options.keyShift.isDown() || (!whileMoving.get() && PlayerUtils.isMoving())) return false;

        FindItemResult result = InvUtils.findInHotbar(itemStack -> validItem(itemStack, bp));
        return result.found() && (autoSwitch.get() || result.getHand() != null);
    }

    private boolean validItem(ItemStack itemStack, BlockPos pos) {
        if (!(itemStack.getItem() instanceof BlockItem)) return false;

        Block block = ((BlockItem) itemStack.getItem()).getBlock();

        if (!blocksFilter.get().allows(blocks.get().contains(block))) return false;

        if (!Block.isShapeFullBlock(block.defaultBlockState().getCollisionShape(mc.level, pos))) return false;
        return !(block instanceof FallingBlock) || !FallingBlock.isFree(mc.level.getBlockState(pos));
    }

    private boolean place(BlockPos bp) {
        FindItemResult item = InvUtils.findInHotbar(itemStack -> validItem(itemStack, bp));
        if (!item.found()) return false;

        if (item.getHand() == null && !autoSwitch.get()) return false;

        if (BlockUtils.place(bp, item, rotate.get(), 50, renderSwing.get(), true)) {
            // Render block if was placed
            if (render.get())
                RenderUtils.renderTickingBlock(bp.immutable(), sideColor.get(), lineColor.get(), shapeMode.get(), 0, 8, true, false);
            return true;
        }
        return false;
    }

}
