/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.combat;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ThreadLocalRandom;

public class AutoPearl extends Module {
    private static final int MAX_SIMULATED_TICKS = 240;
    private static final double PEARL_SPEED = 1.5;
    private static final double PEARL_GRAVITY = 0.03;
    private static final double PEARL_AIR_DRAG = 0.99;

    public enum Mode {
        Trigger,
        Target
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgLimits = settings.createGroup("Limits");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Trigger for eligible incoming pearls or only for the current KillAura target.")
        .defaultValue(Mode.Trigger)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Uses packet rotations before throwing the pearl.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> combatPauseTime = sgGeneral.add(new IntSetting.Builder()
        .name("combat-pause-time")
        .description("Ticks to pause KillAura before the pearl throw.")
        .defaultValue(0)
        .range(0, 40)
        .sliderMax(20)
        .build()
    );

    private final Setting<Integer> slotResetDelayMin = sgGeneral.add(new IntSetting.Builder()
        .name("slot-reset-delay-min")
        .description("Minimum delay before restoring the selected hotbar slot.")
        .defaultValue(0)
        .range(0, 40)
        .sliderMax(20)
        .build()
    );

    private final Setting<Integer> slotResetDelayMax = sgGeneral.add(new IntSetting.Builder()
        .name("slot-reset-delay-max")
        .description("Maximum delay before restoring the selected hotbar slot.")
        .defaultValue(0)
        .range(0, 40)
        .sliderMax(20)
        .build()
    );

    private final Setting<Boolean> limitsEnabled = sgLimits.add(new BoolSetting.Builder()
        .name("enabled")
        .description("Enables incoming pearl angle and distance checks.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> angleLimit = sgLimits.add(new IntSetting.Builder()
        .name("angle")
        .description("Maximum angle from the crosshair at which an incoming pearl can trigger.")
        .defaultValue(180)
        .range(0, 180)
        .sliderRange(0, 180)
        .visible(limitsEnabled::get)
        .build()
    );

    private final Setting<Double> minDistance = sgLimits.add(new DoubleSetting.Builder()
        .name("min-distance")
        .description("Minimum distance from the predicted landing point to the player.")
        .defaultValue(0.0)
        .min(0.0)
        .max(10.0)
        .sliderMax(10.0)
        .visible(limitsEnabled::get)
        .build()
    );

    private final Setting<Double> destDistance = sgLimits.add(new DoubleSetting.Builder()
        .name("destination-distance")
        .description("Maximum allowed error between the incoming and simulated pearl landing points.")
        .defaultValue(4.0)
        .min(0.0)
        .max(30.0)
        .sliderMax(20.0)
        .visible(limitsEnabled::get)
        .build()
    );

    private record ThrowTask(float yaw, float pitch) {}

    private final Deque<ThrowTask> queue = new ArrayDeque<>();

    private ThrowTask pendingTask;
    private int combatPauseTimer;
    private boolean killAuraWasPaused;

    private int pendingSlotReset = -1;
    private int resetTimer;

    public AutoPearl() {
        super(Categories.Combat, "auto-pearl", "Predicts incoming enemy pearl trajectories and throws a pearl toward their landing point.");
    }

    @Override
    public void onDeactivate() {
        queue.clear();
        pendingTask = null;
        combatPauseTimer = 0;
        resetPendingSlot();
        resumeKillAura();
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (mc.player == null || mc.level == null) return;
        if (!(event.packet instanceof ClientboundAddEntityPacket packet)) return;
        if (packet.getType() != EntityTypes.ENDER_PEARL) return;
        if (!InvUtils.findInHotbar(Items.ENDER_PEARL).found()) return;

        Entity created = packet.getType().create(mc.level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (!(created instanceof ThrownEnderpearl pearl)) return;

        pearl.recreateFromPacket(packet);
        processIncomingPearl(
            pearl,
            packet.getMovement(),
            new Vec3(packet.getX(), packet.getY(), packet.getZ())
        );
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        if (pendingSlotReset != -1) {
            if (resetTimer <= 0) resetPendingSlot();
            else resetTimer--;
        }

        if (pendingTask != null) {
            if (combatPauseTimer > 0) {
                combatPauseTimer--;
                return;
            }

            ThrowTask ready = pendingTask;
            pendingTask = null;
            scheduleThrow(ready);
            return;
        }

        ThrowTask next = queue.pollFirst();
        if (next == null) return;

        pendingTask = next;
        combatPauseTimer = combatPauseTime.get();

        if (combatPauseTimer > 0) pauseKillAura();
        else {
            pendingTask = null;
            scheduleThrow(next);
        }
    }

    private void processIncomingPearl(ThrownEnderpearl pearl, Vec3 velocity, Vec3 pearlPosition) {
        if (!canTrigger(pearl, pearlPosition)) return;

        // Keep a null owner when the spawn packet arrives before the owner entity is tracked.
        // In that case the local player must remain collidable during trajectory simulation.
        Entity owner = pearl.getOwner();
        Vec3 destination = simulatePearlLanding(pearl, owner, pearlPosition, velocity);
        if (destination == null) return;

        if (limitsEnabled.get() && destination.closerThan(mc.player.position(), minDistance.get())) return;

        ThrowTask rotation = rotate.get()
            ? calculatePearlAngles(destination)
            : new ThrowTask(mc.player.getYRot(), mc.player.getXRot());

        if (rotation == null || !canReachDestination(rotation, destination)) return;

        if (queue.isEmpty() && pendingTask == null) queue.addLast(rotation);
    }

    private boolean canTrigger(ThrownEnderpearl pearl, Vec3 pearlPosition) {
        if (limitsEnabled.get()) {
            Vec3 lookDirection = mc.player.getViewVector(1.0f);
            Vec3 directionToPearl = pearlPosition.subtract(mc.player.getEyePosition()).normalize();
            double minimumDot = Math.cos(Math.toRadians(angleLimit.get()));

            if (minimumDot > lookDirection.dot(directionToPearl)) return false;
        }

        Entity owner = pearl.getOwner();

        if (owner == null) return mode.get() == Mode.Trigger;
        if (owner == mc.player) return false;

        if (mode.get() == Mode.Target) {
            KillAura killAura = Modules.get().get(KillAura.class);
            return killAura != null && killAura.isActive() && killAura.getTarget() == owner;
        }

        return owner instanceof Player player && Friends.get().shouldAttack(player);
    }

    private boolean canReachDestination(ThrowTask rotation, Vec3 targetDestination) {
        if (!limitsEnabled.get()) return true;

        Vec3 initialVelocity = Vec3.directionFromRotation(rotation.pitch, rotation.yaw)
            .scale(PEARL_SPEED)
            .add(mc.player.getDeltaMovement());

        Entity created = EntityTypes.ENDER_PEARL.create(mc.level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (!(created instanceof ThrownEnderpearl simulatedPearl)) return false;

        simulatedPearl.setOwner(mc.player);
        Vec3 start = mc.player.getEyePosition();
        simulatedPearl.setPos(start.x, start.y, start.z);

        Vec3 predicted = simulatePearlLanding(simulatedPearl, mc.player, start, initialVelocity);
        return predicted != null && predicted.distanceTo(targetDestination) <= destDistance.get();
    }

    private Vec3 simulatePearlLanding(ThrownEnderpearl projectile, Entity owner, Vec3 startPosition, Vec3 startVelocity) {
        Vec3 position = startPosition;
        Vec3 velocity = startVelocity;

        for (int tick = 0; tick < MAX_SIMULATED_TICKS; tick++) {
            Vec3 nextVelocity = velocity.add(0.0, -PEARL_GRAVITY, 0.0).scale(PEARL_AIR_DRAG);
            Vec3 nextPosition = position.add(nextVelocity);

            HitResult blockHit = mc.level.clip(new ClipContext(
                position,
                nextPosition,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                projectile
            ));

            if (blockHit.getType() != HitResult.Type.MISS) return blockHit.getLocation();

            AABB projectileBox = projectile.getBoundingBox()
                .move(position.subtract(projectile.position()))
                .expandTowards(nextPosition.subtract(position))
                .inflate(1.0);

            HitResult entityHit = ProjectileUtil.getEntityHitResult(
                projectile,
                position,
                nextPosition,
                projectileBox,
                entity -> entity != owner && entity != projectile && !entity.isSpectator() && entity.isAlive() && entity.isPickable(),
                nextVelocity.lengthSqr()
            );

            if (entityHit != null) return entityHit.getLocation();

            position = nextPosition;
            velocity = nextVelocity;
        }

        return null;
    }

    private ThrowTask calculatePearlAngles(Vec3 target) {
        Vec3 eyePosition = mc.player.getEyePosition();
        double dx = target.x - eyePosition.x;
        double dz = target.z - eyePosition.z;
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;

        // Include the player's current velocity when solving the launch angle.
        float pitch = findPitch(-89.0f, 89.0f, 0.5f, target, yaw);
        if (Float.isNaN(pitch)) return null;

        pitch = findPitch(pitch - 0.5f, pitch + 0.5f, 0.05f, target, yaw);
        if (Float.isNaN(pitch)) return null;

        return new ThrowTask(Mth.wrapDegrees(yaw), pitch);
    }

    private float findPitch(float minPitch, float maxPitch, float step, Vec3 target, float yaw) {
        float bestPitch = Float.NaN;
        double smallestError = 3.0;
        Vec3 start = mc.player.getEyePosition();
        Vec3 playerVelocity = mc.player.getDeltaMovement();

        for (float pitch = minPitch; pitch <= maxPitch; pitch += step) {
            Vec3 velocity = Vec3.directionFromRotation(pitch, yaw)
                .scale(PEARL_SPEED)
                .add(playerVelocity);

            Vec3 position = start;
            double closestError = Double.POSITIVE_INFINITY;

            for (int tick = 0; tick < MAX_SIMULATED_TICKS; tick++) {
                velocity = velocity.add(0.0, -PEARL_GRAVITY, 0.0).scale(PEARL_AIR_DRAG);
                position = position.add(velocity);

                double error = position.distanceTo(target);
                if (error < closestError) closestError = error;
                if (closestError <= 0.05) break;
            }

            if (closestError < smallestError) {
                smallestError = closestError;
                bestPitch = pitch;
            }
        }

        return bestPitch;
    }

    private void scheduleThrow(ThrowTask task) {
        // Temporarily pause KillAura so it cannot overwrite the pearl rotation.
        pauseKillAura();

        if (rotate.get()) {
            Rotations.rotate(task.yaw, task.pitch, 50, () -> {
                if (isActive()) throwPearl();
                resumeKillAura();
            });
            return;
        }

        // Without rotation, only throw along the player's real current view direction.
        throwPearl();
        resumeKillAura();
    }

    private void throwPearl() {
        if (mc.player == null || mc.gameMode == null) return;

        FindItemResult pearl = InvUtils.findInHotbar(Items.ENDER_PEARL);
        if (!pearl.found()) return;

        if (pearl.isOffhand()) {
            mc.gameMode.useItem(mc.player, InteractionHand.OFF_HAND);
            mc.player.swing(
                InteractionHand.OFF_HAND,
                mc.player.getItemInHand(InteractionHand.OFF_HAND).getInteractAnimation(),
                false
            );
            return;
        }

        int previousSlot = mc.player.getInventory().getSelectedSlot();
        if (!InvUtils.swap(pearl.slot(), false)) return;

        mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        mc.player.swing(
            InteractionHand.MAIN_HAND,
            mc.player.getItemInHand(InteractionHand.MAIN_HAND).getInteractAnimation(),
            false
        );

        if (pearl.slot() == previousSlot) return;

        int minimumDelay = Math.min(slotResetDelayMin.get(), slotResetDelayMax.get());
        int maximumDelay = Math.max(slotResetDelayMin.get(), slotResetDelayMax.get());
        int delay = ThreadLocalRandom.current().nextInt(minimumDelay, maximumDelay + 1);

        if (delay == 0) InvUtils.swap(previousSlot, false);
        else {
            pendingSlotReset = previousSlot;
            resetTimer = delay;
        }
    }

    private void pauseKillAura() {
        KillAura killAura = Modules.get().get(KillAura.class);
        if (killAura != null && killAura.isActive()) {
            killAura.disable();
            killAuraWasPaused = true;
        }
    }

    private void resumeKillAura() {
        if (!killAuraWasPaused) return;

        KillAura killAura = Modules.get().get(KillAura.class);
        if (killAura != null && !killAura.isActive()) killAura.enable();

        killAuraWasPaused = false;
    }

    private void resetPendingSlot() {
        if (pendingSlotReset == -1) return;

        if (mc.player != null) InvUtils.swap(pendingSlotReset, false);

        pendingSlotReset = -1;
        resetTimer = 0;
    }
}
