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
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class AutoPearl extends Module {
    private static final int MAX_SIMULATED_TICKS = 240;
    private static final int MAX_QUEUED_PEARLS = 16;
    private static final int MAX_INCOMING_PER_TICK = 2;
    private static final float PEARL_SPEED = 1.5f;
    private static final float FINE_PITCH_STEP = 0.5f;
    private static final float COARSE_PITCH_STEP = 4.0f;
    private static final float MAX_PITCH = 89.0f;
    private static final int MAX_PITCH_CANDIDATES = 4;
    private static final int MAX_COOLDOWN_WAIT = 20;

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

    private final Setting<Integer> throwDelay = sgGeneral.add(new IntSetting.Builder()
        .name("throw-delay")
        .description("Ticks to delay the pearl throw.")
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

    private final Setting<Double> destDistance = sgGeneral.add(new DoubleSetting.Builder()
        .name("destination-distance")
        .description("Maximum allowed error between the incoming and simulated pearl landing points.")
        .defaultValue(4.0)
        .min(0.0)
        .max(30.0)
        .sliderMax(20.0)
        .build()
    );

    private final Setting<Boolean> limitsEnabled = sgLimits.add(new BoolSetting.Builder()
        .name("enabled")
        .description("Enables incoming pearl angle and minimum distance checks.")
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

    private record IncomingPearl(int ownerId, Vec3 position, Vec3 velocity, int retries) {}
    private record PendingTarget(Vec3 position, Player owner) {}
    private record Landing(Vec3 position, int ticks) {}
    private record Shot(float yaw, float pitch, double error, int ticks) {}

    private final Deque<IncomingPearl> incomingPearls = new ArrayDeque<>();
    private final ProjectileEntitySimulator simulator = new ProjectileEntitySimulator();

    private PendingTarget pendingTarget;
    private int throwDelayTimer;
    private int cooldownWaitTimer;

    private int pendingSlotReset = -1;
    private int pendingSelectedSlot = -1;
    private int resetTimer;

    // A respawn or dimension change replaces these objects
    private LocalPlayer lastPlayer;
    private ClientLevel lastLevel;

    public AutoPearl() {
        super(Categories.Combat, "auto-pearl", "Predicts incoming enemy pearl trajectories and throws a pearl toward their landing point.");
    }

    @Override
    public void onActivate() {
        lastPlayer = mc.player;
        lastLevel = mc.level;
    }

    @Override
    public void onDeactivate() {
        resetPendingSlot();
        clearState();
    }

    private void clearState() {
        incomingPearls.clear();
        pendingTarget = null;
        throwDelayTimer = 0;
        cooldownWaitTimer = 0;
        pendingSlotReset = -1;
        pendingSelectedSlot = -1;
        resetTimer = 0;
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

        // Targets and slots from a previous life or world are meaningless now
        if (mc.player != lastPlayer || mc.level != lastLevel) {
            lastPlayer = mc.player;
            lastLevel = mc.level;
            clearState();
        }

        if (mc.player.isDeadOrDying()) {
            clearState();
            return;
        }

        processIncomingPearls();

        if (pendingSlotReset != -1) {
            if (resetTimer > 0) resetTimer--;
            if (resetTimer <= 0) resetPendingSlot();
        }

        if (pendingTarget == null) return;

        if (!isTargetValid(pendingTarget)) {
            pendingTarget = null;
            return;
        }

        if (throwDelayTimer > 0) {
            throwDelayTimer--;
            if (throwDelayTimer > 0) return;
        }

        FindItemResult pearl = InvUtils.findInHotbar(Items.ENDER_PEARL);
        if (!pearl.found()) {
            pendingTarget = null;
            return;
        }

        // Keep the target for a short while instead of wasting it on a cooldown
        if (isOnCooldown(pearl)) {
            if (++cooldownWaitTimer > MAX_COOLDOWN_WAIT) pendingTarget = null;
            return;
        }

        PendingTarget target = pendingTarget;
        pendingTarget = null;
        scheduleThrow(target);
    }

    private void processIncomingPearls() {
        // Only keep one actionable target. Additional incoming pearls are ignored
        // while a throw is pending.
        if (pendingTarget != null) {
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

        Landing landing = simulatePearlLanding(pearl);
        if (landing == null) return false;
        Vec3 destination = landing.position();

        if (limitsEnabled.get() && destination.closerThan(mc.player.position(), minDistance.get())) return false;

        pendingTarget = new PendingTarget(destination, owner);
        throwDelayTimer = throwDelay.get();
        cooldownWaitTimer = 0;
        return true;
    }

    private boolean isTargetValid(PendingTarget target) {
        // Target mode is only checked on detection: KillAura loses its target as soon
        // as the enemy teleports away, which is exactly when we want to follow.
        // The owner may also be unloaded by then, so don't require it to be in the level.
        return !target.owner().isDeadOrDying() && Friends.get().shouldAttack(target.owner());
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

    private Shot calculateShot(Vec3 target) {
        Vec3 eyePosition = mc.player.getEyePosition();
        double dx = target.x - eyePosition.x;
        double dz = target.z - eyePosition.z;

        if (dx * dx + dz * dz < 1.0E-6) return null;

        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f);
        ThrownEnderpearl projectile = createOutgoingPearl();

        // Coarse scan of the whole pitch range
        List<Shot> coarse = new ArrayList<>();
        for (float pitch = -MAX_PITCH; pitch <= MAX_PITCH; pitch += COARSE_PITCH_STEP) {
            coarse.add(simulateShot(projectile, yaw, pitch, target));
        }

        // Every local minimum is a separate solution (flat throw, high lob, ...)
        List<Shot> candidates = new ArrayList<>();
        for (int i = 0; i < coarse.size(); i++) {
            double error = coarse.get(i).error();
            if (error == Double.MAX_VALUE) continue;
            if (i > 0 && coarse.get(i - 1).error() < error) continue;
            if (i < coarse.size() - 1 && coarse.get(i + 1).error() <= error) continue;
            candidates.add(coarse.get(i));
        }
        candidates.sort(Comparator.comparingDouble(Shot::error));

        // Among solutions that are accurate enough, take the fastest one
        Shot best = null;
        for (int i = 0; i < Math.min(candidates.size(), MAX_PITCH_CANDIDATES); i++) {
            Shot shot = refineShot(projectile, candidates.get(i), target);
            if (shot.error() > destDistance.get()) continue;
            if (best == null || shot.ticks() < best.ticks()) best = shot;
        }

        return best;
    }

    private Shot refineShot(ThrownEnderpearl projectile, Shot shot, Vec3 target) {
        // Correct yaw for lateral player motion and always refine pitch, even when
        // no yaw correction is needed.
        for (int i = 0; i < 2; i++) {
            float yaw = correctYawForPlayerVelocity(target, shot.pitch());
            boolean yawChanged = Math.abs(Mth.wrapDegrees(yaw - shot.yaw())) >= 0.01f;

            float minPitch = Math.max(-MAX_PITCH, shot.pitch() - COARSE_PITCH_STEP);
            float maxPitch = Math.min(MAX_PITCH, shot.pitch() + COARSE_PITCH_STEP);
            Shot best = simulateShot(projectile, yaw, shot.pitch(), target);

            for (float pitch = minPitch; pitch <= maxPitch + 0.0001f; pitch += FINE_PITCH_STEP) {
                Shot next = simulateShot(projectile, yaw, pitch, target);
                if (next.error() < best.error()) best = next;
            }

            shot = best;
            if (!yawChanged) break;
        }

        return shot;
    }

    private Shot simulateShot(ThrownEnderpearl projectile, float yaw, float pitch, Vec3 target) {
        Vec3 movement = mc.player.getKnownMovement();
        projectile.setDeltaMovement(Vec3.directionFromRotation(pitch, yaw)
            .scale(PEARL_SPEED)
            .add(movement.x, mc.player.onGround() ? 0.0 : movement.y, movement.z));

        Landing landing = simulatePearlLanding(projectile);
        if (landing == null) return new Shot(yaw, pitch, Double.MAX_VALUE, Integer.MAX_VALUE);

        return new Shot(yaw, pitch, landing.position().distanceTo(target), landing.ticks());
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

    private ThrownEnderpearl createOutgoingPearl() {
        ThrownEnderpearl projectile = new ThrownEnderpearl(
            mc.level,
            mc.player,
            Items.ENDER_PEARL.getDefaultInstance()
        );
        projectile.setOwner(mc.player);
        return projectile;
    }

    private Landing simulatePearlLanding(ThrownEnderpearl projectile) {
        if (!simulator.set(projectile)) return null;

        for (int tick = 1; tick <= MAX_SIMULATED_TICKS; tick++) {
            SimulationStep step = simulator.tick();
            if (!step.shouldStop) continue;

            for (HitResult hit : step.hitResults) {
                if (hit != null && hit.getType() != HitResult.Type.MISS) return new Landing(hit.getLocation(), tick);
            }

            // MISS also means that the simulation reached an unloaded chunk or
            // the world boundary, so no reliable landing point is available.
            return null;
        }

        return null;
    }

    private void scheduleThrow(PendingTarget target) {
        Shot shot = calculateShot(target.position());
        if (shot == null) return;

        Rotations.rotate(shot.yaw(), shot.pitch(), ROTATION_PRIORITY, () -> {
            // The callback runs after this rotation packet has been sent.
            // Keep KillAura enabled; its higher-priority requests are already sent.
            if (isActive() && mc.gameMode != null && mc.player != null && mc.player == lastPlayer
                && mc.level == lastLevel && !mc.player.isDeadOrDying() && isTargetValid(target)) {
                throwPearl();
            }
        });
    }

    private boolean isOnCooldown(FindItemResult pearl) {
        ItemStack stack = pearl.slot() == SlotUtils.OFFHAND
            ? mc.player.getOffhandItem()
            : mc.player.getInventory().getItem(pearl.slot());

        return mc.player.getCooldowns().isOnCooldown(stack);
    }

    private void throwPearl() {
        if (mc.player == null || mc.gameMode == null) return;

        FindItemResult pearl = InvUtils.findInHotbar(Items.ENDER_PEARL);
        if (!pearl.found() || isOnCooldown(pearl)) return;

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
        // If the previous slot reset is still pending, keep returning to the original slot
        int returnSlot = pendingSlotReset != -1 && previousSlot == pendingSelectedSlot ? pendingSlotReset : previousSlot;
        if (!InvUtils.swap(pearl.slot(), false)) return;

        mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        mc.player.swing(
            InteractionHand.MAIN_HAND,
            mc.player.getItemInHand(InteractionHand.MAIN_HAND).getInteractAnimation(),
            false
        );

        if (pearl.slot() == returnSlot) return;

        int minimumDelay = Math.min(slotResetDelayMin.get(), slotResetDelayMax.get());
        int maximumDelay = Math.max(slotResetDelayMin.get(), slotResetDelayMax.get());
        int delay = ThreadLocalRandom.current().nextInt(minimumDelay, maximumDelay + 1);

        if (delay == 0) {
            InvUtils.swap(returnSlot, false);
            pendingSlotReset = -1;
            pendingSelectedSlot = -1;
        } else {
            pendingSlotReset = returnSlot;
            pendingSelectedSlot = pearl.slot();
            // Rotation callbacks run before onTick, which counts down once in this same tick
            resetTimer = delay + 1;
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
