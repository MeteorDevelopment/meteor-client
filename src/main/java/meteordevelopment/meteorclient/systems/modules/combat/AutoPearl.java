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
import meteordevelopment.meteorclient.utils.entity.simulator.ProjectileEntitySimulator;
import meteordevelopment.meteorclient.utils.entity.simulator.SimulationStep;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ThreadLocalRandom;

public class AutoPearl extends Module {
    private static final int MAX_SIMULATED_TICKS = 240;
    private static final int MAX_QUEUED_PEARLS = 16;
    private static final int MAX_INCOMING_PER_TICK = 2;
    private static final float PEARL_SPEED = 1.5f;
    private static final float FINE_PITCH_STEP = 0.5f;

    // Meteor processes rotations from highest to lowest priority, sending later
    // rotations after earlier ones. This priority makes the pearl rotation the
    // final rotation packet, even when KillAura requests its own rotation.
    private static final int ROTATION_PRIORITY = Integer.MIN_VALUE;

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

    private final Setting<Integer> combatPauseTime = sgGeneral.add(new IntSetting.Builder()
        .name("combat-pause-time")
        .description("Ticks to delay the pearl throw. KillAura remains enabled while waiting.")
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
        .defaultValue(1.5)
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

    private record IncomingPearl(int ownerId, Vec3 position, Vec3 velocity, int retries) {}
    private record PendingTarget(Vec3 position, int ownerId, Mode mode) {}
    private record Rotation(float yaw, float pitch) {}
    private record PitchResult(float pitch, double error) {}

    private final Deque<IncomingPearl> incomingPearls = new ArrayDeque<>();
    private final Deque<PendingTarget> queue = new ArrayDeque<>();
    private final ProjectileEntitySimulator simulator = new ProjectileEntitySimulator();

    private PendingTarget pendingTarget;
    private int throwDelayTimer;

    private int pendingSlotReset = -1;
    private int pendingSelectedSlot = -1;
    private int resetTimer;

    public AutoPearl() {
        super(Categories.Combat, "auto-pearl", "Predicts incoming enemy pearl trajectories and throws a pearl toward their landing point.");
    }

    @Override
    public void onDeactivate() {
        incomingPearls.clear();
        queue.clear();
        pendingTarget = null;
        throwDelayTimer = 0;
        resetPendingSlot();
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!(event.packet instanceof ClientboundAddEntityPacket packet)) return;
        if (packet.getType() != EntityTypes.ENDER_PEARL) return;
        if (packet.getData() <= 0) return;

        IncomingPearl incoming = new IncomingPearl(
            packet.getData(),
            new Vec3(packet.getX(), packet.getY(), packet.getZ()),
            packet.getMovement(),
            0
        );

        // PacketEvent.Receive can run on Netty's thread. Only transfer immutable
        // packet data here; resolve entities and access the world on the client thread.
        mc.execute(() -> {
            if (isActive() && incomingPearls.size() < MAX_QUEUED_PEARLS) {
                incomingPearls.addLast(incoming);
            }
        });
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        processIncomingPearls();

        if (pendingSlotReset != -1) {
            if (resetTimer > 0) resetTimer--;
            if (resetTimer <= 0) resetPendingSlot();
        }

        if (pendingTarget != null) {
            if (!isTargetValid(pendingTarget)) {
                pendingTarget = null;
                throwDelayTimer = 0;
                return;
            }

            if (throwDelayTimer > 0) {
                throwDelayTimer--;
                if (throwDelayTimer > 0) return;
            }

            PendingTarget target = pendingTarget;
            pendingTarget = null;
            throwDelayTimer = 0;
            scheduleThrow(target);
            return;
        }

        PendingTarget nextTarget = queue.pollFirst();
        if (nextTarget == null) return;

        pendingTarget = nextTarget;
        throwDelayTimer = combatPauseTime.get();

        if (throwDelayTimer > 0) return;

        pendingTarget = null;
        throwDelayTimer = 0;
        scheduleThrow(nextTarget);
    }

    private void processIncomingPearls() {
        // Only keep one actionable target. Additional incoming pearls are ignored
        // while a target is queued or a delayed throw is pending.
        if (pendingTarget != null || !queue.isEmpty()) {
            incomingPearls.clear();
            return;
        }

        if (!InvUtils.findInHotbar(Items.ENDER_PEARL).found()) {
            incomingPearls.clear();
            return;
        }

        int entriesToProcess = Math.min(incomingPearls.size(), MAX_INCOMING_PER_TICK);
        Deque<IncomingPearl> retries = new ArrayDeque<>();

        while (entriesToProcess-- > 0) {
            IncomingPearl incoming = incomingPearls.pollFirst();
            if (incoming == null) break;

            Entity entity = mc.level.getEntity(incoming.ownerId());
            if (entity == null) {
                // Spawn and owner packets can be processed in adjacent client ticks.
                if (incoming.retries() < 2) {
                    retries.addLast(new IncomingPearl(
                        incoming.ownerId(),
                        incoming.position(),
                        incoming.velocity(),
                        incoming.retries() + 1
                    ));
                }
                continue;
            }

            if (!(entity instanceof Player owner) || owner == mc.player) continue;
            if (processIncomingPearl(owner, incoming.position(), incoming.velocity())) {
                incomingPearls.clear();
                return;
            }
        }

        // Re-add retries after processing the original batch so one pearl cannot
        // consume both retries during the same client tick.
        incomingPearls.addAll(retries);
    }

    private boolean processIncomingPearl(Player owner, Vec3 pearlPosition, Vec3 velocity) {
        if (!canTrigger(owner, pearlPosition)) return false;

        ThrownEnderpearl pearl = new ThrownEnderpearl(mc.level, owner, Items.ENDER_PEARL.getDefaultInstance());
        pearl.setOwner(owner);
        pearl.setPos(pearlPosition.x, pearlPosition.y, pearlPosition.z);
        pearl.setDeltaMovement(velocity);

        Vec3 destination = simulatePearlLanding(pearl);
        if (destination == null) return false;

        if (limitsEnabled.get() && destination.closerThan(mc.player.position(), minDistance.get())) return false;

        // Keep the owner so Target mode can be revalidated after the optional delay.
        queue.addLast(new PendingTarget(destination, owner.getId(), mode.get()));
        return true;
    }

    private boolean isTargetValid(PendingTarget target) {
        if (mc.level == null) return false;

        Entity entity = mc.level.getEntity(target.ownerId());
        if (!(entity instanceof Player owner) || !owner.isAlive()) return false;

        if (target.mode() == Mode.Target) {
            KillAura killAura = Modules.get().get(KillAura.class);
            return killAura != null && killAura.isActive() && killAura.getTarget() == owner;
        }

        return Friends.get().shouldAttack(owner);
    }

    private boolean canTrigger(Player owner, Vec3 pearlPosition) {
        if (limitsEnabled.get()) {
            Vec3 lookDirection = mc.player.getViewVector(1.0f);
            Vec3 directionToPearl = pearlPosition.subtract(mc.player.getEyePosition()).normalize();
            double minimumDot = Math.cos(Math.toRadians(angleLimit.get()));

            if (minimumDot > lookDirection.dot(directionToPearl)) return false;
        }

        if (mode.get() == Mode.Target) {
            KillAura killAura = Modules.get().get(KillAura.class);
            return killAura != null && killAura.isActive() && killAura.getTarget() == owner;
        }

        return Friends.get().shouldAttack(owner);
    }

    private Rotation calculatePearlAngles(Vec3 target) {
        Vec3 eyePosition = mc.player.getEyePosition();
        double dx = target.x - eyePosition.x;
        double dz = target.z - eyePosition.z;

        if (dx * dx + dz * dz < 1.0E-6) return null;

        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f);
        PitchResult best = findBestPitch(yaw, target, -89.0f, 89.0f, 4.0f);
        if (!Float.isFinite(best.pitch())) return null;

        // Correct yaw for lateral player motion and always refine pitch, even when
        // no yaw correction is needed. The fine search also supplies the final error,
        // so an additional full projectile simulation is unnecessary.
        for (int i = 0; i < 2; i++) {
            float correctedYaw = correctYawForPlayerVelocity(target, best.pitch());
            boolean yawChanged = Math.abs(Mth.wrapDegrees(correctedYaw - yaw)) >= 0.01f;
            yaw = correctedYaw;

            best = findBestPitch(
                yaw,
                target,
                Math.max(-89.0f, best.pitch() - 4.0f),
                Math.min(89.0f, best.pitch() + 4.0f),
                FINE_PITCH_STEP
            );
            if (!Float.isFinite(best.pitch())) return null;

            if (!yawChanged) break;
        }

        if (limitsEnabled.get() && best.error() > destDistance.get()) return null;
        return new Rotation(yaw, best.pitch());
    }

    private PitchResult findBestPitch(float yaw, Vec3 target, float minPitch, float maxPitch, float step) {
        float bestPitch = Float.NaN;
        double smallestError = Double.MAX_VALUE;

        for (float pitch = minPitch; pitch <= maxPitch + 0.0001f; pitch += step) {
            Vec3 landing = simulatePearlLanding(createOutgoingPearl(new Rotation(yaw, pitch)));
            if (landing == null) continue;

            double error = landing.distanceTo(target);
            if (error < smallestError) {
                smallestError = error;
                bestPitch = pitch;
            }
        }

        return new PitchResult(bestPitch, smallestError);
    }

    private float correctYawForPlayerVelocity(Vec3 target, float pitch) {
        Vec3 eyePosition = mc.player.getEyePosition();
        Vec3 horizontalTarget = new Vec3(target.x - eyePosition.x, 0.0, target.z - eyePosition.z);
        if (horizontalTarget.lengthSqr() < 1.0E-6) return mc.player.getYRot();

        horizontalTarget = horizontalTarget.normalize();
        Vec3 perpendicular = new Vec3(-horizontalTarget.z, 0.0, horizontalTarget.x);

        Vec3 playerVelocity = mc.player.getKnownMovement();
        double lateralVelocity = playerVelocity.x * perpendicular.x + playerVelocity.z * perpendicular.z;
        double projectileHorizontalSpeed = PEARL_SPEED * Math.cos(Math.toRadians(pitch));

        if (projectileHorizontalSpeed < 1.0E-4 || Math.abs(lateralVelocity) >= projectileHorizontalSpeed) {
            return Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-horizontalTarget.x, horizontalTarget.z)));
        }

        double side = -lateralVelocity / projectileHorizontalSpeed;
        double forward = Math.sqrt(Math.max(0.0, 1.0 - side * side));

        Vec3 launchDirection = horizontalTarget.scale(forward).add(perpendicular.scale(side));
        return Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-launchDirection.x, launchDirection.z)));
    }

    private ThrownEnderpearl createOutgoingPearl(Rotation rotation) {
        ThrownEnderpearl projectile = new ThrownEnderpearl(
            mc.level,
            mc.player,
            Items.ENDER_PEARL.getDefaultInstance()
        );
        projectile.setOwner(mc.player);

        Vec3 movement = mc.player.getKnownMovement();
        Vec3 velocity = Vec3.directionFromRotation(rotation.pitch(), rotation.yaw())
            .scale(PEARL_SPEED)
            .add(movement.x, mc.player.onGround() ? 0.0 : movement.y, movement.z);

        projectile.setDeltaMovement(velocity);
        return projectile;
    }

    private Vec3 simulatePearlLanding(ThrownEnderpearl projectile) {
        if (!simulator.set(projectile)) return null;

        for (int tick = 0; tick < MAX_SIMULATED_TICKS; tick++) {
            SimulationStep step = simulator.tick();
            if (!step.shouldStop) continue;

            for (HitResult hit : step.hitResults) {
                if (hit != null && hit.getType() != HitResult.Type.MISS) return hit.getLocation();
            }

            // MISS also means that the simulation reached an unloaded chunk or
            // the world boundary, so no reliable landing point is available.
            return null;
        }

        return null;
    }

    private void scheduleThrow(PendingTarget target) {
        if (mc.player == null || mc.level == null || mc.gameMode == null || !isTargetValid(target)) return;

        Rotation rotation = calculatePearlAngles(target.position());
        if (rotation == null) return;

        Rotations.rotate(rotation.yaw(), rotation.pitch(), ROTATION_PRIORITY, () -> {
            // The callback runs after this rotation packet has been sent.
            // Keep KillAura enabled; its higher-priority requests are already sent.
            if (isActive() && mc.player != null && mc.level != null && mc.gameMode != null
                && isTargetValid(target)) {
                throwPearl();
            }
        });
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

        if (delay == 0) {
            InvUtils.swap(previousSlot, false);
        } else {
            pendingSlotReset = previousSlot;
            pendingSelectedSlot = pearl.slot();
            resetTimer = delay;
        }
    }

    private void resetPendingSlot() {
        if (pendingSlotReset == -1) return;

        // Do not overwrite a slot change made manually after AutoPearl switched.
        if (mc.player != null && mc.player.getInventory().getSelectedSlot() == pendingSelectedSlot) {
            InvUtils.swap(pendingSlotReset, false);
        }

        pendingSlotReset = -1;
        pendingSelectedSlot = -1;
        resetTimer = 0;
    }
}
