/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.combat;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.entity.DamageUtils;
import meteordevelopment.meteorclient.utils.entity.EntityUtils;
import meteordevelopment.meteorclient.utils.entity.fakeplayer.FakePlayerEntity;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.entity.TargetUtils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockIterator;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.function.Predicate;
import java.util.List;
import java.util.Set;

public class AnchorAura extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgPlace = settings.createGroup("Place");
    private final SettingGroup sgBreak = settings.createGroup("Break");
    private final SettingGroup sgPause = settings.createGroup("Pause");
    private final SettingGroup sgRender = settings.createGroup("Render");

    // General

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Entities to attack.")
        .onlyAttackable()
        .defaultValue(EntityTypes.PLAYER, EntityTypes.WARDEN, EntityTypes.WITHER)
        .build()
    );

    private final Setting<Double> targetRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("target-range")
        .description("The maximum range the entity can be to attack it.")
        .defaultValue(10)
        .min(0)
        .sliderMax(16)
        .build()
    );

    private final Setting<SortPriority> targetPriority = sgGeneral.add(new EnumSetting.Builder<SortPriority>()
        .name("target-priority")
        .description("How to select the player to target.")
        .defaultValue(SortPriority.LowestHealth)
        .build()
    );

    private final Setting<Double> minDamage = sgGeneral.add(new DoubleSetting.Builder()
        .name("min-damage")
        .description("The minimum damage to inflict on your target.")
        .defaultValue(7)
        .min(0)
        .sliderMax(36)
        .build()
    );

    private final Setting<Double> maxSelfDamage = sgGeneral.add(new DoubleSetting.Builder()
        .name("max-self-damage")
        .description("The maximum damage to inflict on yourself.")
        .defaultValue(7)
        .min(0)
        .sliderMax(36)
        .build()
    );

    private final Setting<Boolean> antiSuicide = sgGeneral.add(new BoolSetting.Builder()
        .name("anti-suicide")
        .description("Will not place and break anchors if they will kill you.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> swapBack = sgGeneral.add(new BoolSetting.Builder()
        .name("swap-back")
        .description("Switches to your previous slot after using anchors.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Rotates server-side towards the anchors being placed/broken.")
        .defaultValue(true)
        .build()
    );

    // Place

    private final Setting<Boolean> place = sgPlace.add(new BoolSetting.Builder()
        .name("place")
        .description("Allows Anchor Aura to place anchors.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> placeDelay = sgPlace.add(new IntSetting.Builder()
        .name("place-delay")
        .description("The tick delay between placing anchors.")
        .defaultValue(5)
        .range(0, 10)
        .visible(place::get)
        .build()
    );

    private final Setting<Double> placeRange = sgPlace.add(new DoubleSetting.Builder()
        .name("place-range")
        .description("The range at which anchors can be placed.")
        .defaultValue(4)
        .range(0, 6)
        .visible(place::get)
        .build()
    );

    private final Setting<Double> placeWallsRange = sgPlace.add(new DoubleSetting.Builder()
        .name("walls-range")
        .description("Range in which to place anchors when behind blocks.")
        .defaultValue(4)
        .range(0, 6)
        .visible(place::get)
        .build()
    );

    private final Setting<Boolean> airPlace = sgPlace.add(new BoolSetting.Builder()
        .name("air-place")
        .description("Allows Anchor Aura to place anchors in the air.")
        .defaultValue(true)
        .visible(place::get)
        .build()
    );

    // Break

    private final Setting<Integer> chargeDelay = sgBreak.add(new IntSetting.Builder()
        .name("charge-delay")
        .description("The tick delay it takes to charge anchors.")
        .defaultValue(1)
        .range(0, 10)
        .build()
    );

    private final Setting<Integer> breakDelay = sgBreak.add(new IntSetting.Builder()
        .name("break-delay")
        .description("The tick delay it takes to break anchors.")
        .defaultValue(1)
        .range(0, 10)
        .build()
    );

    private final Setting<Double> breakRange = sgBreak.add(new DoubleSetting.Builder()
        .name("break-range")
        .description("Range in which to break anchors.")
        .defaultValue(4.5)
        .min(0)
        .sliderMax(6)
        .build()
    );

    private final Setting<Double> breakWallsRange = sgBreak.add(new DoubleSetting.Builder()
        .name("walls-range")
        .description("Range in which to break anchors when behind blocks.")
        .defaultValue(4.5)
        .min(0)
        .sliderMax(6)
        .build()
    );

    private final Setting<Boolean> instantBreak = sgBreak.add(new BoolSetting.Builder()
        .name("instant-break")
        .description("Instantly breaks the anchor on your client so the next anchor can be placed faster.")
        .defaultValue(true)
        .build()
    );

    // Pause

    private final Setting<Boolean> pauseOnUse = sgPause.add(new BoolSetting.Builder()
        .name("pause-on-use")
        .description("Pauses while using an item.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> pauseOnMine = sgPause.add(new BoolSetting.Builder()
        .name("pause-on-mine")
        .description("Pauses while mining blocks.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> pauseOnCA = sgPause.add(new BoolSetting.Builder()
        .name("pause-on-CA")
        .description("Pauses while Crystal Aura is placing.")
        .defaultValue(true)
        .build()
    );

    // Render

    private final Setting<Boolean> swing = sgRender.add(new BoolSetting.Builder()
        .name("swing")
        .description("Whether to swing your hand client-side.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("render")
        .description("Renders the block where it is placing an anchor.")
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
        .description("The side color for positions to be placed.")
        .defaultValue(new SettingColor(15, 255, 211, 41))
        .visible(() -> render.get() && shapeMode.get().sides())
        .build()
    );

    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("line-color")
        .description("The line color for positions to be placed.")
        .defaultValue(new SettingColor(15, 255, 211))
        .visible(() -> render.get() && shapeMode.get().lines())
        .build()
    );

    private float bestPlaceDamage;
    private final BlockPos.MutableBlockPos bestPlacePos = new BlockPos.MutableBlockPos();

    private float bestBreakDamage;
    private final BlockPos.MutableBlockPos bestBreakPos = new BlockPos.MutableBlockPos();

    private BlockPos renderBlockPos;
    private int placeDelayLeft, chargeDelayLeft, breakDelayLeft;

    private final List<Entity> targets = new ArrayList<>();

    public AnchorAura() {
        super(Categories.Combat, "anchor-aura", "Automatically places and explodes Respawn Anchors to harm entities.");
    }

    @Override
    public void onActivate() {
        renderBlockPos = null;
        placeDelayLeft = placeDelay.get();
        chargeDelayLeft = 0;
        breakDelayLeft = 0;
        targets.clear();
    }

    @Override
    public void onDeactivate() {
        bestPlaceDamage = 0;
        bestBreakDamage = 0;
        renderBlockPos = null;
        targets.clear();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.level.dimension() == Level.NETHER) {
            error("You can't blow up respawn anchors in this dimension, disabling.");
            toggle();
            return;
        }

        renderBlockPos = null;

        // Pause
        if (shouldPause()) return;

        // Get available targets
        targets.clear();
        TargetUtils.getList(targets, this::isValidTarget, targetPriority.get(), 10);
        if (targets.isEmpty()) return;

        doAnchorAura();
    }

    private void doAnchorAura() {
        bestPlaceDamage = 0;
        bestBreakDamage = 0;

        // Find best positions to place new anchors or break existing anchors
        int iteratorRange = (int) Math.ceil(Math.max(placeRange.get(), breakRange.get()));
        if (place.get()) BlockIterator.iCareAboutAirBlocks();
        BlockIterator.register(iteratorRange, iteratorRange, (blockPos, blockState) -> {
            if (blockState.getBlock() == Blocks.RESPAWN_ANCHOR) {
                setBreakInfo(blockPos);
            } else {
                setPlaceInfo(blockPos);
            }
        });

        BlockIterator.after(() -> {
            if (targets.isEmpty()) return;

            FindItemResult anchor = findInHotbar(stack -> stack.getItem() == Items.RESPAWN_ANCHOR);
            FindItemResult glowstone = findInHotbar(stack -> stack.getItem() == Items.GLOWSTONE);

            if (bestBreakDamage > 0) {
                doBreak(glowstone);
            } else if (bestPlaceDamage > 0 && anchor.found() && glowstone.found()) {
                doPlace(anchor);
            }
        });
    }

    private void setPlaceInfo(BlockPos blockPos) {
        if (!place.get()) return;
        if (isOutOfRange(blockPos, placeRange.get(), placeWallsRange.get())) return;
        if (!BlockUtils.canPlace(blockPos)) return;
        if (!airPlace.get() && isAirPlace(blockPos)) return;

        // The anchor must be safe for our player
        Vec3 center = Vec3.atCenterOf(blockPos);
        if (!isSelfDamageSafe(center)) return;

        // Is the anchor damage optimal?
        LivingEntity target = (LivingEntity) targets.getFirst();
        float targetDamage = DamageUtils.anchorDamage(target, center);
        if (targetDamage >= minDamage.get() && targetDamage > bestPlaceDamage) {
            bestPlaceDamage = targetDamage;
            bestPlacePos.set(blockPos);
        }
    }

    private void setBreakInfo(BlockPos blockPos) {
        if (isOutOfRange(blockPos, breakRange.get(), breakWallsRange.get())) return;

        // The anchor must be safe for our player
        Vec3 center = Vec3.atCenterOf(blockPos);
        if (!isSelfDamageSafe(center)) return;

        // Is the anchor damage optimal?
        LivingEntity target = (LivingEntity) targets.getFirst();
        float targetDamage = DamageUtils.anchorDamage(target, center);
        if (targetDamage >= minDamage.get() && targetDamage > bestBreakDamage) {
            bestBreakDamage = targetDamage;
            bestBreakPos.set(blockPos);
        }
    }

    private void doPlace(FindItemResult anchor) {
        BlockPos placePos = bestPlacePos.immutable();

        // Set render info
        renderBlockPos = placePos;

        if (placeDelayLeft++ < placeDelay.get()) return;

        // Place anchor!
        BlockUtils.place(placePos, anchor, rotate.get(), 50, swing.get(), false, swapBack.get());

        placeDelayLeft = 0;
    }

    private void doBreak(FindItemResult glowstone) {
        BlockPos breakPos = bestBreakPos.immutable();

        // Set render info
        renderBlockPos = breakPos;
        
        BlockState blockState = mc.level.getBlockState(breakPos);
        if (blockState.getBlock() != Blocks.RESPAWN_ANCHOR) return;
        
        boolean charge = false;
        boolean interact = false;

        int charges = blockState.getValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES);
        if (charges == 0 && glowstone.found() && chargeDelayLeft++ >= chargeDelay.get()) {
            chargeDelayLeft = 0;
            charges++;
            charge = true;
        }

        if (charges > 0 && breakDelayLeft++ >= breakDelay.get()) {
            breakDelayLeft = 0;
            interact = true;
        }

        if (charge || interact) {
            final boolean doCharge = charge;
            final boolean doInteract = interact;
            if (rotate.get()) {
                Rotations.rotate(Rotations.getYaw(breakPos), Rotations.getPitch(breakPos), 40, () -> doAction(breakPos, doCharge, doInteract));
            } else {
                doAction(breakPos, doCharge, doInteract);
            }
        }
    }

    private void doAction(BlockPos breakPos, boolean charge, boolean interact) {
        BlockState blockState = mc.level.getBlockState(breakPos);
        if (blockState.getBlock() != Blocks.RESPAWN_ANCHOR) return;

        Vec3 center = Vec3.atCenterOf(breakPos);
        int charges = blockState.getValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES);

        // Charge the anchor
        if (charges == 0 && charge) {
            FindItemResult glowstone = findInHotbar(stack -> stack.getItem() == Items.GLOWSTONE);
            if (glowstone.found()) {
                InvUtils.swap(glowstone.slot(), swapBack.get());
                BlockUtils.interact(new BlockHitResult(center, BlockUtils.getDirection(breakPos), breakPos, true), InteractionHand.MAIN_HAND, swing.get());
                charges++;
            }
        }

        // Explode the anchor when charged
        if (charges > 0 && interact) {
            FindItemResult interactItem = getInteractItem();
            if (interactItem.found()) {
                InvUtils.swap(interactItem.slot(), swapBack.get());
                BlockUtils.interact(new BlockHitResult(center, BlockUtils.getDirection(breakPos), breakPos, true), InteractionHand.MAIN_HAND, swing.get());

                if (instantBreak.get()) {
                    // Instantly break the anchor on client so the client can place another anchor even faster
                    mc.level.removeBlock(breakPos, false);
                }
            }
        }

        if (swapBack.get()) InvUtils.swapBack();
    }

    private FindItemResult findInHotbar(Predicate<ItemStack> isGood) {
        // Don't test for for offhand as it causes issues
        if (InvUtils.testInMainHand(isGood)) {
            return new FindItemResult(mc.player.getInventory().getSelectedSlot(), mc.player.getMainHandItem().getCount());
        }

        return InvUtils.find(isGood, 0, 8);
    }

    private FindItemResult getInteractItem() {
        FindItemResult empty = findInHotbar(stack -> stack.isEmpty());
        if (empty.found()) return empty;
        
        FindItemResult notPlaceable = findInHotbar(stack -> !(stack.getItem() instanceof BlockItem));
        if (notPlaceable.found()) return notPlaceable;

        return findInHotbar(stack -> !stack.getItem().equals(Items.GLOWSTONE));
    }

    private boolean isSelfDamageSafe(Vec3 center) {
        float selfDamage = DamageUtils.anchorDamage(mc.player, center);
        if (antiSuicide.get() && PlayerUtils.getTotalHealth() - selfDamage <= 0) return false;
        // Ignore self damage if maxSelfDamage is set to max value
        return selfDamage < maxSelfDamage.get() || maxSelfDamage.get() >= 36;
    }

    private boolean isOutOfRange(BlockPos blockPos, double baseRange, double wallsRange) {
        Vec3 pos = Vec3.atCenterOf(blockPos);
        if (!PlayerUtils.isWithin(pos, baseRange)) return true;

        ClipContext clipContext = new ClipContext(mc.player.getEyePosition(), pos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
        BlockHitResult result = mc.level.clip(clipContext);
        if (result == null || !result.getBlockPos().equals(blockPos))
            return !PlayerUtils.isWithin(pos, wallsRange);

        return false;
    }

    private boolean isAirPlace(BlockPos blockPos) {
        for (Direction direction : Direction.values()) {
            if (!mc.level.getBlockState(blockPos.relative(direction)).canBeReplaced()) return false;
        }

        return true;
    }

    private boolean shouldPause() {
        if (pauseOnUse.get() && mc.player.isUsingItem()) return true;

        if (pauseOnMine.get() && mc.gameMode.isDestroying()) return true;

        CrystalAura CA = Modules.get().get(CrystalAura.class);
        return pauseOnCA.get() && CA.isActive() && CA.kaTimer > 0;
    }

    private boolean isValidTarget(Entity entity) {
        if (!PlayerUtils.isWithin(entity, targetRange.get())) return false;
        if (entity.equals(mc.player) || entity.equals(mc.getCameraEntity())) return false;
        if (!(entity instanceof LivingEntity livingEntity)) return false;
        if (livingEntity.isDeadOrDying() || !entity.isAlive()) return false;
        if (!entities.get().contains(entity.getType())) return false;

        if (entity instanceof Player player) {
            if (!Friends.get().shouldAttack(player)) return false;
            if (player instanceof FakePlayerEntity fakePlayer) return !fakePlayer.noHit;
            if (player.isCreative()) return false;
        }
        return true;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!render.get() || renderBlockPos == null) return;

        event.renderer.box(renderBlockPos, sideColor.get(), lineColor.get(), shapeMode.get(), 0);
    }

    @Override
    public String getInfoString() {
        if (!targets.isEmpty()) return EntityUtils.getName(targets.getFirst());
        return null;
    }
}
