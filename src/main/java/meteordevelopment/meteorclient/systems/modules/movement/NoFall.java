/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.movement;

import it.unimi.dsi.fastutil.floats.FloatPredicate;
import meteordevelopment.meteorclient.events.entity.player.SendMovementPacketsEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixin.ServerboundMovePlayerPacketAccessor;
import meteordevelopment.meteorclient.mixininterface.IMultiPlayerGameMode;
import meteordevelopment.meteorclient.mixininterface.IServerboundMovePlayerPacket;
import meteordevelopment.meteorclient.mixininterface.IVec3;
import meteordevelopment.meteorclient.pathing.PathManagers;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class NoFall extends Module {
    private static final double BOAT_SEARCH_RADIUS = 6.0;
    private static final double BOAT_WIDTH = 1.375;
    private static final double BOAT_HEIGHT = 0.5625;
    private static final double BOAT_COLLISION_MARGIN = 0.1;
    private static final double BOAT_SEARCH_VERTICAL_RADIUS = 4.0;
    private static final double BOAT_SEARCH_RADIUS_SQUARED = BOAT_SEARCH_RADIUS * BOAT_SEARCH_RADIUS;
    private static final double MINIMUM_BOAT_CLUTCH_FALL_DISTANCE = 3.0;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("The way you are saved from fall damage.")
        .defaultValue(Mode.Packet)
        .onChanged(value -> {
            clearPlacement();
            if (isActive()) updatePathManager(value);
        })
        .build()
    );

    private final Setting<Boolean> resetOnDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("reset-on-disable")
        .description("Sends reset packets when disabling No Ground.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.NoGround)
        .build()
    );

    private final Setting<PlacedItem> placedItem = sgGeneral.add(new EnumSetting.Builder<PlacedItem>()
        .name("placed-item")
        .description("Which item to use or block to place.")
        .defaultValue(PlacedItem.Bucket)
        .visible(() -> mode.get() == Mode.Place)
        .onChanged(value -> clearPlacement())
        .build()
    );

    private final Setting<PlaceMode> airPlaceMode = sgGeneral.add(new EnumSetting.Builder<PlaceMode>()
        .name("air-place-mode")
        .description("Whether place mode places before you die or before you take damage.")
        .defaultValue(PlaceMode.BeforeDeath)
        .visible(() -> mode.get() == Mode.AirPlace)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Rotates your view toward placement and recovery targets.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Place || mode.get() == Mode.AirPlace)
        .build()
    );

    private final Setting<Boolean> anchor = sgGeneral.add(new BoolSetting.Builder()
        .name("anchor")
        .description("Centers the player and reduces movement when using bucket or air place mode.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.AirPlace || mode.get() == Mode.Place
            && placedItem.get() != PlacedItem.Boat)
        .build()
    );

    private final Setting<Boolean> antiBounce = sgGeneral.add(new BoolSetting.Builder()
        .name("anti-bounce")
        .description("Disables bouncing on slime-block and bed upon landing.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> pauseOnMace = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-on-mace")
        .description("Pauses NoFall when using a mace.")
        .defaultValue(true)
        .visible(() -> mode.get() != Mode.NoGround)
        .build()
    );

    private ClientLevel placementWorld;
    private BlockPos targetPos;
    private PlacedItem recoveryItem;
    private int timer, settledTicks;
    private boolean usingBucket, collecting;
    private boolean usingBoat;
    private boolean boatSpawned;
    private int boatUseSequence = -1;
    private Runnable pendingPlacementUse;
    private int placementSequence = -1;
    private int pickupSequence = -1;
    private int acknowledgedSequence = -1;
    private boolean prePathManagerNoFall;
    private Vec3 boatTarget;
    private int boatTimer;
    private int boatCooldown;
    private int boatClutchEntityId = -1;
    private boolean boatDismountSent;
    private int boatDismountTimer;

    public NoFall() {
        super(Categories.Movement, "no-fall", "Attempts to prevent you from taking fall damage.");
    }

    @Override
    public void onActivate() {
        prePathManagerNoFall = PathManagers.get().getSettings().getNoFall().get();
        updatePathManager(mode.get());
        clearPlacement();
        placementWorld = mc.level;
        acknowledgedSequence = -1;
    }

    @Override
    public void onDeactivate() {
        PathManagers.get().getSettings().getNoFall().set(prePathManagerNoFall);
        clearPlacement();
        if (mode.get() == Mode.NoGround && resetOnDisable.get() && Utils.canUpdate()) {
            sendResetPacket(0.0000008);
            sendResetPacket(0);
        }
    }

    private void updatePathManager(Mode mode) {
        PathManagers.get().getSettings().getNoFall().set(mode == Mode.Packet || mode == Mode.NoGround || prePathManagerNoFall);
    }

    private void sendResetPacket(double height) {
        ServerboundMovePlayerPacket packet = new ServerboundMovePlayerPacket.Pos(
            mc.player.getX(), mc.player.getY() + height, mc.player.getZ(), false, false);
        ((IServerboundMovePlayerPacket) packet).meteor$setTag(1337);
        mc.player.connection.send(packet);
    }

    private void clearPlacement() {
        targetPos = null;
        recoveryItem = null;
        timer = settledTicks = 0;
        placementSequence = -1;
        pickupSequence = -1;
        pendingPlacementUse = null;
        boatTarget = null;
        boatTimer = 0;
        boatCooldown = 0;
        boatSpawned = false;
        boatUseSequence = -1;
        boatClutchEntityId = -1;
        boatDismountSent = false;
        boatDismountTimer = 0;
        usingBoat = false;
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        clearPlacement();
        placementWorld = null;
        acknowledgedSequence = -1;
    }

    @EventHandler
    private void onReceivePacket(PacketEvent.Receive event) {
        if (event.packet instanceof ClientboundBlockChangedAckPacket packet) {
            mc.execute(() -> {
                if (mc.getConnection() != null && event.connection == mc.getConnection().getConnection()) {
                    acknowledgedSequence = packet.sequence();
                }
            });
        }
    }

    @EventHandler
    private void onSendPacket(PacketEvent.Send event) {
        if (usingBucket) {
            int sequence = event.packet instanceof ServerboundUseItemPacket packet ? packet.sequence()
                : event.packet instanceof ServerboundUseItemOnPacket packet ? packet.sequence() : -1;
            if (sequence >= 0) {
                if (collecting) pickupSequence = sequence;
                else placementSequence = sequence;
            }
        }

        if (usingBoat && event.packet instanceof ServerboundUseItemPacket packet) {
            boatUseSequence = packet.sequence();
        }

        if (mc.player == null || mc.player.getAbilities().instabuild
            || !(event.packet instanceof ServerboundMovePlayerPacket packet)
            || ((IServerboundMovePlayerPacket) packet).meteor$getTag() == 1337) return;

        if (mode.get() == Mode.NoGround) {
            ((ServerboundMovePlayerPacketAccessor) packet).meteor$setOnGround(false);
            return;
        }

        if (mode.get() != Mode.Packet || pauseOnMace.get() && mc.player.getMainHandItem().getItem() instanceof MaceItem) return;

        if (!Modules.get().isActive(Flight.class)) {
            if (mc.player.isFallFlying()) return;
            if (mc.player.getDeltaMovement().y > -0.5) return;
            ((ServerboundMovePlayerPacketAccessor) event.packet).meteor$setOnGround(true);
        } else {
            ((ServerboundMovePlayerPacketAccessor) event.packet).meteor$setOnGround(true);
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!Utils.canUpdate()) return;

        if (mc.player.getAbilities().instabuild) return;
        if (pauseOnMace.get() && mc.player.getMainHandItem().getItem() instanceof MaceItem) return;

        // Airplace mode
        if (mode.get() == Mode.AirPlace) {
            // Test if fall damage setting is valid
            if (!airPlaceMode.get().test((float) mc.player.fallDistance)) return;

            // Center and place block
            if (anchor.get()) PlayerUtils.centerPlayer();

            Runnable place = () -> {
                double preY = mc.player.getDeltaMovement().y;
                ((IVec3) mc.player.getDeltaMovement()).meteor$setY(0);

                BlockUtils.place(mc.player.blockPosition().below(), InvUtils.findInHotbar(itemStack -> itemStack.getItem() instanceof BlockItem), false, 0, true);

                ((IVec3) mc.player.getDeltaMovement()).meteor$setY(preY);
            };
            if (rotate.get()) Rotations.rotate(mc.player.getYRot(), 90, Integer.MAX_VALUE, place);
            else place.run();
        }
    }

    @EventHandler
    private void onPlaceTick(TickEvent.Pre event) {
        if (!Utils.canUpdate() || mode.get() != Mode.Place) return;
        if (placementWorld != mc.level) {
            clearPlacement();
            acknowledgedSequence = -1;
            placementWorld = mc.level;
        }
        if (mc.player.getAbilities().instabuild || mc.player.isSpectator()) return;
        if (pauseOnMace.get() && mc.player.getMainHandItem().getItem() instanceof MaceItem) return;

        if (placedItem.get() == PlacedItem.Boat) {
            tickBoatClutch();
            return;
        }
        if (targetPos != null) {
            timer++;
            boolean settled = mc.player.fallDistance == 0 && (mc.player.onGround()
                || recoveryItem == PlacedItem.PowderSnow && mc.player.isInPowderSnow && mc.player.getDeltaMovement().y >= -0.1);
            // A completed landing remains safe while waiting for the server acknowledgment.
            if (settledTicks < 2) settledTicks = settled ? settledTicks + 1 : 0;

            // Keep the target through pickup prediction so rejected pickups can retry.
            if (pickupSequence >= 0 && acknowledgedSequence < pickupSequence) {
                if (timer > recoveryTimeout(PlayerUtils.getPing())) clearPlacement();
                return;
            }
            pickupSequence = -1;

            if (canCollect(placementSequence, acknowledgedSequence, settledTicks)) {
                boolean exists = recoveryItem == PlacedItem.Bucket
                    ? mc.level.getFluidState(targetPos).isSourceOfType(Fluids.WATER)
                    : mc.level.getBlockState(targetPos).is(Blocks.POWDER_SNOW);
                if (!exists) clearPlacement();
                else {
                    BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(targetPos), Direction.UP, targetPos, false);
                    queueBucketUse(InvUtils.findInHotbar(Items.BUCKET), hit, recoveryItem, true);
                }
            }

            // A rejected prediction must not prevent the next clutch.
            if (targetPos != null && pickupSequence < 0 && placementSequence >= 0 && acknowledgedSequence >= placementSequence
                && !(recoveryItem == PlacedItem.Bucket ? mc.level.getFluidState(targetPos).isSourceOfType(Fluids.WATER)
                    : mc.level.getBlockState(targetPos).is(Blocks.POWDER_SNOW))) clearPlacement();
            if (timer > recoveryTimeout(PlayerUtils.getPing())) clearPlacement();
            if (targetPos != null) return;
        }

        // A rejected water prediction may have reset the client's fall distance.
        double speedY = mc.player.getDeltaMovement().y;
        if (speedY >= 0 || (mc.player.fallDistance <= 3 && speedY > -0.6) || mc.player.isInWater()) return;
        PlacedItem item = mc.level.environmentAttributes().getDimensionValue(EnvironmentAttributes.WATER_EVAPORATES)
            && placedItem.get() == PlacedItem.Bucket ? PlacedItem.PowderSnow : placedItem.get();
        FindItemResult found = InvUtils.findInHotbar(item.item);
        if (!found.found()) return;

        if (anchor.get()) PlayerUtils.centerPlayer();

        BlockHitResult hit = findLandingSurface(mc.player.getYRot());
        if (hit == null) return;

        if (item == PlacedItem.Bucket || item == PlacedItem.PowderSnow) {
            queueBucketUse(found, hit, item, false);
        } else if (isWithinPlaceReach(hit.getLocation())) {
            BlockUtils.place(hit.getBlockPos().above(), found, rotate.get(), 10, true);
        }
    }

    private void tickBoatClutch() {
        if (mc.player.isPassenger()) {
            boatTarget = null;
            boatTimer = 0;
            boatCooldown = 0;
            boatSpawned = false;

            // Only dismount from the boat spawned for this clutch, and wait until it has landed.
            if (mc.player.getVehicle() instanceof AbstractBoat boat && boat.getId() == boatClutchEntityId) {
                if (boat.onGround() && boat.getDeltaMovement().y() >= -0.01) {
                    if (!boatDismountSent || ++boatDismountTimer >= 10) {
                        Input previousInput = mc.player.input.keyPresses;
                        Input dismountInput = new Input(
                            previousInput.forward(), previousInput.backward(), previousInput.left(),
                            previousInput.right(), previousInput.jump(), true, previousInput.sprint()
                        );
                        mc.player.connection.send(new ServerboundPlayerInputPacket(dismountInput));
                        boatDismountSent = true;
                        boatDismountTimer = 0;
                    }
                } else {
                    boatDismountTimer = 0;
                }
            }

            return;
        }

        // The server has processed the dismount (or the player left the boat manually).
        boatClutchEntityId = -1;
        boatDismountSent = false;
        boatDismountTimer = 0;

        if (boatTarget != null) {
            boatTimer++;

            // Check for a server-spawned boat before consuming the matching sequence ack.
            // The client-side SUCCESS result only means the use packet was queued.
            AABB searchBox = new AABB(
                boatTarget.x - BOAT_SEARCH_RADIUS, boatTarget.y - BOAT_SEARCH_VERTICAL_RADIUS, boatTarget.z - BOAT_SEARCH_RADIUS,
                boatTarget.x + BOAT_SEARCH_RADIUS, boatTarget.y + BOAT_SEARCH_VERTICAL_RADIUS, boatTarget.z + BOAT_SEARCH_RADIUS
            );

            AbstractBoat closestBoat = null;
            double closestDistance = Double.MAX_VALUE;

            for (Entity entity : mc.level.getEntities(mc.player, searchBox,
                candidate -> candidate instanceof AbstractBoat boat && boat.isAlive() && boat.getPassengers().isEmpty())) {
                AbstractBoat boat = (AbstractBoat) entity;
                double targetDistance = boat.position().distanceToSqr(boatTarget);
                if (targetDistance > BOAT_SEARCH_RADIUS_SQUARED || targetDistance >= closestDistance) continue;

                closestBoat = boat;
                closestDistance = targetDistance;
            }

            if (closestBoat != null) {
                if (!boatSpawned) {
                    boatSpawned = true;
                    boatUseSequence = -1;
                    boatTimer = 0;
                }

                EntityHitResult hit = new EntityHitResult(closestBoat, closestBoat.getBoundingBox().getCenter());
                if (!isWithinBoatInteractionRange(hit)) return;

                // Keep client prediction and server state in sync while mounting chest boats.
                boolean wasSneaking = mc.player.isShiftKeyDown();
                Input previousInput = mc.player.input.keyPresses;
                if (wasSneaking) {
                    mc.player.setShiftKeyDown(false);
                    Input releasedInput = new Input(
                        previousInput.forward(), previousInput.backward(), previousInput.left(),
                        previousInput.right(), previousInput.jump(), false, previousInput.sprint()
                    );
                    mc.player.connection.send(new ServerboundPlayerInputPacket(releasedInput));
                }

                boatClutchEntityId = closestBoat.getId();
                boatDismountSent = false;
                boatDismountTimer = 0;

                try {
                    mc.gameMode.interact(mc.player, closestBoat, hit, InteractionHand.MAIN_HAND);
                } finally {
                    if (wasSneaking) {
                        mc.player.setShiftKeyDown(true);
                        Input restoredInput = new Input(
                            previousInput.forward(), previousInput.backward(), previousInput.left(),
                            previousInput.right(), previousInput.jump(), true, previousInput.sprint()
                        );
                        mc.player.connection.send(new ServerboundPlayerInputPacket(restoredInput));
                    }
                }

                return;
            }

            if (boatSpawned) {
                if (boatTimer > Math.max(40, recoveryTimeout(PlayerUtils.getPing()))) {
                    boatTarget = null;
                    boatTimer = 0;
                    boatSpawned = false;
                    boatUseSequence = -1;
                    boatCooldown = 1;
                } else {
                    return;
                }
            } else if (boatUseSequence >= 0 && acknowledgedSequence >= boatUseSequence
                || boatTimer > boatSpawnTimeout(PlayerUtils.getPing())) {
                // The server acknowledged the use but did not spawn a boat (or no ack arrived
                // within the short fallback window). Permit another attempt without a 1s lockout.
                boatTarget = null;
                boatTimer = 0;
                boatUseSequence = -1;
                boatCooldown = 1;
            } else {
                return;
            }
        }

        if (boatCooldown > 0) {
            boatCooldown--;
            return;
        }

        if (mc.player.getDeltaMovement().y >= 0 || mc.player.isInWater()) return;

        // Like water clutch, preserve the movement direction before requesting a spoofed aim.
        // findLandingSurface must simulate movement using this yaw, not the clutch rotation.
        float movementYaw = mc.player.getYRot();
        FindItemResult boatItem = InvUtils.findInHotbar(stack -> stack.is(ItemTags.BOATS));
        if (!boatItem.found()) return;

        BlockHitResult landing = findLandingSurface(movementYaw);
        if (landing == null) return;

        Vec3 aim = getBoatAim(landing);
        if (aim == null) return;

        double projectedFallDistance = mc.player.fallDistance
            + Math.max(0, mc.player.getY() - landing.getLocation().y());
        if (projectedFallDistance <= MINIMUM_BOAT_CLUTCH_FALL_DISTANCE) return;

        ClientLevel world = mc.level;
        double yaw = Rotations.getYaw(aim);
        double pitch = Rotations.getPitch(aim);

        Runnable useBoat = () -> {
            if (!isActive() || !Utils.canUpdate() || mc.player == null || mc.level != world
                || mode.get() != Mode.Place || placedItem.get() != PlacedItem.Boat
                || mc.player.isPassenger() || mc.player.getAbilities().instabuild || mc.player.isSpectator()
                || pauseOnMace.get() && mc.player.getMainHandItem().getItem() instanceof MaceItem) return;

            if (mc.player.getDeltaMovement().y >= 0 || mc.player.isInWater()) return;

            // Match the water-clutch flow: recalculate with the original movement yaw after
            // rotation was applied, then use the item only when the predicted block is reachable.
            BlockHitResult currentLanding = findLandingSurface(movementYaw);
            if (currentLanding == null) return;

            Vec3 currentAim = getBoatAim(currentLanding);
            if (currentAim == null) return;

            double currentFallDistance = mc.player.fallDistance
                + Math.max(0, mc.player.getY() - currentLanding.getLocation().y());
            if (currentFallDistance <= MINIMUM_BOAT_CLUTCH_FALL_DISTANCE || !isWithinBoatReach(currentAim)) return;

            // When rotation is enabled, Rotations has already aimed the player and camera before
            // this callback. Otherwise, useItem snapshots the temporary yaw/pitch into its
            // ServerboundUseItemPacket, so the server receives this aim without rotating the camera.
            float previousYaw = mc.player.getYRot();
            float previousPitch = mc.player.getXRot();
            if (!rotate.get()) {
                mc.player.setYRot((float) Rotations.getYaw(currentAim));
                mc.player.setXRot((float) Rotations.getPitch(currentAim));
            }

            try {
                HitResult viewHit = mc.player.pick(getBoatInteractionReach(), 1.0F, true);
                if (!(viewHit instanceof BlockHitResult blockHit)
                    || blockHit.getDirection() != Direction.UP
                    || !blockHit.getBlockPos().equals(currentLanding.getBlockPos())
                    || !isBoatSpaceAvailable(blockHit.getLocation())) return;

                Vec3 spawnPosition = blockHit.getLocation();
                FindItemResult currentBoatItem = InvUtils.findInHotbar(stack -> stack.is(ItemTags.BOATS));
                if (!currentBoatItem.found()) return;

                InteractionResult result = useBoatItem(currentBoatItem);
                if (result.consumesAction()) {
                    boatTarget = spawnPosition;
                    boatTimer = 0;
                    boatCooldown = 0;
                    boatSpawned = false;
                } else {
                    boatUseSequence = -1;
                    boatCooldown = 1;
                }
            } finally {
                if (!rotate.get()) {
                    mc.player.setYRot(previousYaw);
                    mc.player.setXRot(previousPitch);
                }
            }
        };

        // Queue rotation even while the target is out of reach. This makes the camera and
        // server view start tracking the landing point early, just like queueBucketUse().
        if (rotate.get()) Rotations.rotate(yaw, pitch, Integer.MAX_VALUE, true, useBoat);
        else pendingPlacementUse = useBoat;
    }

    private Vec3 getBoatAim(BlockHitResult landing) {
        if (landing.getDirection() != Direction.UP) return null;

        BlockPos blockPos = landing.getBlockPos();
        double y = landing.getLocation().y();
        double[] offsets = {0.5, 0.25, 0.75};

        // BoatItem places the entity at the ray hit position. Try several points on the
        // supporting face so walls beside the block do not cause blind placement attempts.
        for (double offsetX : offsets) {
            for (double offsetZ : offsets) {
                Vec3 candidate = new Vec3(blockPos.getX() + offsetX, y, blockPos.getZ() + offsetZ);
                if (isBoatSpaceAvailable(candidate)) return candidate;
            }
        }

        return null;
    }

    private boolean isBoatSpaceAvailable(Vec3 position) {
        double halfWidth = BOAT_WIDTH / 2.0 - BOAT_COLLISION_MARGIN;
        AABB boatBox = new AABB(
            position.x() - halfWidth,
            position.y() + BOAT_COLLISION_MARGIN,
            position.z() - halfWidth,
            position.x() + halfWidth,
            position.y() + BOAT_HEIGHT - BOAT_COLLISION_MARGIN,
            position.z() + halfWidth
        );

        // Match BoatItem's shrunken collision check and include both blocks and entities.
        return mc.level.noCollision(null, boatBox);
    }

    private static int boatSpawnTimeout(int ping) {
        return Math.min(8, Math.max(3, 2 + (Math.max(0, ping) + 49) / 50));
    }

    private double getBoatInteractionReach() {
        return mc.player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
    }

    private boolean isWithinBoatInteractionRange(EntityHitResult hit) {
        double reach = mc.player.entityInteractionRange();
        return hit.getLocation().distanceToSqr(mc.player.getEyePosition(1.0f)) <= reach * reach;
    }

    private boolean isWithinBoatReach(Vec3 pos) {
        double reach = getBoatInteractionReach();
        return mc.player.getEyePosition().distanceToSqr(pos) <= reach * reach;
    }

    private InteractionResult useBoatItem(FindItemResult found) {
        if (!found.found()) return InteractionResult.FAIL;

        InteractionHand hand = found.isOffhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        int slot = mc.player.getInventory().getSelectedSlot();

        try {
            if (hand == InteractionHand.MAIN_HAND && !InvUtils.swap(found.slot(), false)) return InteractionResult.FAIL;
            if (!mc.player.getItemInHand(hand).is(ItemTags.BOATS)) return InteractionResult.FAIL;

            usingBoat = true;
            boatUseSequence = -1;
            try {
                return mc.gameMode.useItem(mc.player, hand);
            } finally {
                usingBoat = false;
            }
        } finally {
            if (hand == InteractionHand.MAIN_HAND) {
                mc.player.getInventory().setSelectedSlot(slot);
                ((IMultiPlayerGameMode) mc.gameMode).meteor$syncSelected();
            }
        }
    }

    @EventHandler
    private void onSendMovementPackets(SendMovementPacketsEvent.Post event) {
        Runnable use = pendingPlacementUse;
        pendingPlacementUse = null;
        if (use != null) use.run();
    }

    private static boolean canCollect(int placementSequence, int acknowledgedSequence, int settledTicks) {
        return placementSequence >= 0 && acknowledgedSequence >= placementSequence && settledTicks >= 2;
    }

    private static int recoveryTimeout(int ping) {
        return 20 + (int) Math.ceil(Math.max(0, ping) / 50.0);
    }

    public boolean cancelBounce() {
        return isActive() && antiBounce.get();
    }

    private boolean isWithinPlaceReach(Vec3 pos) {
        // Reach does not extend the server's interaction range.
        double range = mc.player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
        return mc.player.getEyePosition().distanceToSqr(pos) <= range * range;
    }

    private BlockHitResult findLandingSurface(float movementYaw) {
        Vec3 pos = mc.player.position();
        Vec3 velocity = mc.player.getDeltaMovement();
        AABB box = mc.player.getBoundingBox();
        double gravity = mc.player.getGravity();
        if (mc.player.hasEffect(MobEffects.SLOW_FALLING)) gravity = Math.min(gravity, 0.01);
        double drag = mc.player.getAttributeValue(Attributes.AIR_DRAG_MODIFIER);
        double horizontalDrag = mc.player.shouldDiscardFriction() ? 1 : Math.clamp(1 - 0.09 * drag, 0, 1);
        double verticalDrag = mc.player.shouldDiscardFriction() ? 1 : Math.clamp(1 - 0.02 * drag, 0, 1);
        Vec3 input = new Vec3(mc.player.xxa, 0, mc.player.zza);
        if (input.lengthSqr() > 1) input = input.normalize();
        input = input.scale(mc.player.isSprinting() ? 0.026 : 0.02);
        double yaw = Math.toRadians(movementYaw);
        Vec3 acceleration = new Vec3(input.x * Math.cos(yaw) - input.z * Math.sin(yaw), 0,
            input.z * Math.cos(yaw) + input.x * Math.sin(yaw));

        // Use the same short MLG look-ahead for every placement item. This gives
        // rotation time to settle before the landing block enters interaction range.
        int predictionTicks = mode.get() == Mode.Place ? 20 : 8;
        for (int tick = 0; tick < predictionTicks; tick++) {
            velocity = velocity.add(acceleration);
            Vec3 movement = Entity.collideBoundingBox(mc.player, velocity, box, mc.level,
                mc.level.getEntityCollisions(mc.player, box.expandTowards(velocity)));
            Vec3 next = pos.add(movement);
            BlockHitResult path = mc.level.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.WATER, mc.player));
            if (path.getType() == HitResult.Type.BLOCK && mc.level.getFluidState(path.getBlockPos()).is(FluidTags.WATER)) return null;

            if (movement.y > velocity.y + 1e-7) {
                // The bounding box can land on a ledge before its center reaches it.
                double radius = mc.player.getBbWidth() / 2.0 - 0.001;
                for (int corner = 0; corner < 5; corner++) {
                    double x = corner == 0 ? 0 : ((corner & 1) == 0 ? radius : -radius);
                    double z = corner == 0 ? 0 : (corner <= 2 ? radius : -radius);
                    Vec3 feet = next.add(x, 0, z);
                    BlockHitResult hit = mc.level.clip(new ClipContext(feet.add(0, 0.01, 0), feet.subtract(0, 0.01, 0),
                        ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
                    if (hit.getType() == HitResult.Type.BLOCK && hit.getDirection() == Direction.UP) return hit;
                }
                return null;
            }

            box = box.move(movement);
            pos = next;
            velocity = new Vec3(movement.x == velocity.x ? velocity.x * horizontalDrag : 0,
                (velocity.y - gravity) * verticalDrag, movement.z == velocity.z ? velocity.z * horizontalDrag : 0);
        }
        return null;
    }

    private void queueBucketUse(FindItemResult item, BlockHitResult hit, PlacedItem placedItem, boolean pickup) {
        if (!item.found()) return;
        ClientLevel world = mc.level;
        float movementYaw = mc.player.getYRot();
        Runnable use = () -> {
            if (!isActive() || !Utils.canUpdate() || mc.level != world || mode.get() != Mode.Place) return;
            if (pauseOnMace.get() && mc.player.getMainHandItem().getItem() instanceof MaceItem) return;
            if (pickup && (targetPos == null || !targetPos.equals(hit.getBlockPos()) || pickupSequence >= 0)) return;

            BlockHitResult landing = pickup ? hit : findLandingSurface(movementYaw);
            if (landing == null) return;

            Vec3 aim = pickup ? Vec3.atCenterOf(hit.getBlockPos()) : landing.getLocation();
            BlockHitResult currentHit = landing;
            if (!pickup) {
                // Recheck placement after movement; pickup uses the normal bucket interaction.
                Vec3 eyes = mc.player.getEyePosition();
                Vec3 end = aim.add(aim.subtract(eyes).normalize().scale(0.01));
                currentHit = mc.level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
                if (currentHit.getType() != HitResult.Type.BLOCK || !currentHit.getBlockPos().equals(landing.getBlockPos())
                    || !isWithinPlaceReach(currentHit.getLocation()) || currentHit.getDirection() != Direction.UP || mc.player.onGround()) return;
            }

            if (!useBucket(item, currentHit, placedItem, pickup, pickup ? aim : currentHit.getLocation())) return;
            if (!pickup) {
                targetPos = placedItem == PlacedItem.Bucket && mc.level.getFluidState(currentHit.getBlockPos()).isSourceOfType(Fluids.WATER)
                    ? currentHit.getBlockPos() : currentHit.getBlockPos().above();
                recoveryItem = placedItem;
                timer = settledTicks = 0;
            }
        };

        // Use reachable water before falling again, rather than waiting until after movement.
        boolean useNow = pickup || isWithinPlaceReach(hit.getLocation());
        Vec3 aim = pickup ? Vec3.atCenterOf(hit.getBlockPos()) : hit.getLocation();
        if (rotate.get()) Rotations.rotate(Rotations.getYaw(aim), Rotations.getPitch(aim),
            Integer.MAX_VALUE, true, useNow ? null : use);
        else if (!useNow) pendingPlacementUse = use;
        if (useNow) use.run();
    }

    private boolean useBucket(FindItemResult item, BlockHitResult hit, PlacedItem placedItem, boolean pickup, Vec3 aim) {
        float yaw = mc.player.getYRot();
        float pitch = mc.player.getXRot();
        int slot = mc.player.getInventory().getSelectedSlot();
        InteractionHand hand = item.isOffhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        try {
            // Bucket use packets carry their own aim without a movement rotation.
            mc.player.setYRot((float) Rotations.getYaw(aim));
            mc.player.setXRot((float) Rotations.getPitch(aim));
            if (hand == InteractionHand.MAIN_HAND) mc.player.getInventory().setSelectedSlot(item.slot());
            if (!mc.player.getItemInHand(hand).is(pickup ? Items.BUCKET : placedItem.item)) return false;
            usingBucket = true;
            collecting = pickup;
            if (pickup) pickupSequence = -1;
            else placementSequence = -1;
            InteractionResult result = !pickup && placedItem == PlacedItem.PowderSnow
                ? mc.gameMode.useItemOn(mc.player, hand, hit) : mc.gameMode.useItem(mc.player, hand);
            return result.consumesAction();
        } finally {
            usingBucket = false;
            collecting = false;
            if (hand == InteractionHand.MAIN_HAND) {
                mc.player.getInventory().setSelectedSlot(slot);
                ((IMultiPlayerGameMode) mc.gameMode).meteor$syncSelected();
            }
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        }
    }

    @Override
    public String getInfoString() {
        return mode.get().toString();
    }

    public enum Mode {
        Packet,
        NoGround,
        AirPlace,
        Place
    }

    public enum PlacedItem {
        Bucket(Items.WATER_BUCKET),
        PowderSnow(Items.POWDER_SNOW_BUCKET),
        HayBale(Items.HAY_BLOCK),
        Cobweb(Items.COBWEB),
        SlimeBlock(Items.SLIME_BLOCK),
        Boat(Items.OAK_BOAT);

        private final Item item;

        PlacedItem(Item item) {
            this.item = item;
        }
    }

    public enum PlaceMode {
        BeforeDamage(height -> height > 2),
        BeforeDeath(height -> height > Math.max(PlayerUtils.getTotalHealth(), 2));

        private final FloatPredicate fallHeight;

        PlaceMode(FloatPredicate fallHeight) {
            this.fallHeight = fallHeight;
        }

        public boolean test(float fallHeight) {
            return this.fallHeight.test(fallHeight);
        }
    }
}
