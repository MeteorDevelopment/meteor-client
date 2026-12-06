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
    private static final float PEARL_SPEED = 1.5f;
    private static final double PEARL_GRAVITY = 0.03;
    private static final double PEARL_DRAG = 0.99;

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
    private record Rotation(float yaw, float pitch) {}
    private record PitchResult(float pitch, double error) {}

    private final Deque<IncomingPearl> incomingPearls = new ArrayDeque<>();
    private final Deque<Vec3> queue = new ArrayDeque<>();

    private Vec3 pendingTarget;
    private int combatPauseTimer;
    private boolean killAuraWasPaused;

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
        combatPauseTimer = 0;
        resetPendingSlot();
        resumeKillAura();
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

        // PacketEvent.Receive is fired from Connection.channelRead0, which can run
        // on Netty's thread. Only transfer immutable packet data here; world access
        // and entity lookup happen on the client thread in onTick.
        mc.execute(() -> {
            if (isActive()) incomingPearls.addLast(incoming);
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
            if (combatPauseTimer > 0) {
                combatPauseTimer--;
                if (combatPauseTimer > 0) return;
            }

            Vec3 target = pendingTarget;
            pendingTarget = null;
            scheduleThrow(target);
            return;
        }

        Vec3 nextTarget = queue.pollFirst();
        if (nextTarget == null) return;

        pendingTarget = nextTarget;
        combatPauseTimer = combatPauseTime.get();

        if (combatPauseTimer > 0) {
            pauseKillAura();
            return;
        }

        pendingTarget = null;
        scheduleThrow(nextTarget);
    }

    private void processIncomingPearls() {
        int entriesToProcess = incomingPearls.size();

        while (entriesToProcess-- > 0) {
            IncomingPearl incoming = incomingPearls.pollFirst();
            if (incoming == null) break;

            Entity entity = mc.level.getEntity(incoming.ownerId());
            if (entity == null) {
                if (incoming.retries() < 2) {
                    incomingPearls.addLast(new IncomingPearl(
                        incoming.ownerId(),
                        incoming.position(),
                        incoming.velocity(),
                        incoming.retries() + 1
                    ));
                }
                continue;
            }

            // Do not guess the owner when it is unavailable. That used to make
            // unknown pearls pass the friend filter and could trigger on our own.
            if (!(entity instanceof Player owner) || owner == mc.player) continue;
            if (!InvUtils.findInHotbar(Items.ENDER_PEARL).found()) continue;

            processIncomingPearl(owner, incoming.position(), incoming.velocity());
        }
    }

    private void processIncomingPearl(Player owner, Vec3 pearlPosition, Vec3 velocity) {
        if (!canTrigger(owner, pearlPosition)) return;

        ThrownEnderpearl pearl = new ThrownEnderpearl(mc.level, owner, Items.ENDER_PEARL.getDefaultInstance());
        pearl.setPos(pearlPosition.x, pearlPosition.y, pearlPosition.z);
        pearl.setDeltaMovement(velocity);

        Vec3 destination = simulatePearlLanding(pearl);
        if (destination == null) return;

        if (limitsEnabled.get() && destination.closerThan(mc.player.position(), minDistance.get())) return;

        // Store the destination rather than stale yaw/pitch. The player may move
        // while the optional KillAura pause is active, so angles are recalculated
        // immediately before the throw.
        if (queue.isEmpty() && pendingTarget == null) queue.addLast(destination);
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
        PitchResult best = findBestPitch(yaw, target, -89.0f, 89.0f, 2.0f);

        // Compensate for the player's horizontal velocity, which is added to a
        // thrown pearl's initial motion. Re-solving pitch after yaw correction
        // accounts for the changed horizontal travel distance.
        for (int i = 0; i < 2; i++) {
            float correctedYaw = correctYawForPlayerVelocity(target, best.pitch());
            if (Math.abs(Mth.wrapDegrees(correctedYaw - yaw)) < 0.01f) break;

            yaw = correctedYaw;
            best = findBestPitch(
                yaw,
                target,
                Math.max(-89.0f, best.pitch() - 2.0f),
                Math.min(89.0f, best.pitch() + 2.0f),
                0.1f
            );
        }

        Rotation rotation = new Rotation(yaw, best.pitch());
        Vec3 predicted = simulatePearlLanding(createOutgoingPearl(rotation));
        if (predicted == null) return null;

        if (limitsEnabled.get() && predicted.distanceTo(target) > destDistance.get()) return null;
        return rotation;
    }

    private PitchResult findBestPitch(float yaw, Vec3 target, float minPitch, float maxPitch, float step) {
        float bestPitch = Float.NaN;
        double smallestError = Double.MAX_VALUE;

        for (float pitch = minPitch; pitch <= maxPitch + 0.0001f; pitch += step) {
            double error = trajectoryError(yaw, pitch, target);
            if (error < smallestError) {
                smallestError = error;
                bestPitch = pitch;
            }
        }

        return new PitchResult(bestPitch, smallestError);
    }

    private double trajectoryError(float yaw, float pitch, Vec3 target) {
        ThrownEnderpearl projectile = createOutgoingPearl(new Rotation(yaw, pitch));
        Vec3 position = projectile.position();
        Vec3 velocity = projectile.getDeltaMovement();

        double startX = position.x;
        double startZ = position.z;
        double horizontalTargetDistance = Math.sqrt(
            square(target.x - startX) + square(target.z - startZ)
        );
        double smallestError = position.distanceTo(target);

        for (int tick = 0; tick < MAX_SIMULATED_TICKS; tick++) {
            Vec3 nextVelocity = velocity.add(0.0, -PEARL_GRAVITY, 0.0).scale(PEARL_DRAG);
            Vec3 nextPosition = position.add(nextVelocity);

            smallestError = Math.min(smallestError, distanceToSegment(target, position, nextPosition));

            double horizontalTravel = Math.sqrt(
                square(nextPosition.x - startX) + square(nextPosition.z - startZ)
            );

            if (horizontalTravel > horizontalTargetDistance + 8.0 && nextVelocity.y < 0.0) break;
            if (nextPosition.y < target.y - 24.0 && nextVelocity.y < 0.0) break;

            position = nextPosition;
            velocity = nextVelocity;
        }

        return smallestError;
    }

    private float correctYawForPlayerVelocity(Vec3 target, float pitch) {
        Vec3 eyePosition = mc.player.getEyePosition();
        Vec3 horizontalTarget = new Vec3(target.x - eyePosition.x, 0.0, target.z - eyePosition.z);
        if (horizontalTarget.lengthSqr() < 1.0E-6) return mc.player.getYRot();

        horizontalTarget = horizontalTarget.normalize();
        Vec3 perpendicular = new Vec3(-horizontalTarget.z, 0.0, horizontalTarget.x);

        Vec3 playerVelocity = mc.player.getDeltaMovement();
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
        projectile.shootFromRotation(mc.player, rotation.pitch(), rotation.yaw(), 0.0f, PEARL_SPEED, 0.0f);
        return projectile;
    }

    private Vec3 simulatePearlLanding(ThrownEnderpearl projectile) {
        Vec3 position = projectile.position();
        Vec3 velocity = projectile.getDeltaMovement();
        Entity owner = projectile.getOwner();
        boolean leftOwner = owner == null;

        for (int tick = 0; tick < MAX_SIMULATED_TICKS; tick++) {
            Vec3 nextVelocity = velocity.add(0.0, -PEARL_GRAVITY, 0.0).scale(PEARL_DRAG);
            Vec3 nextPosition = position.add(nextVelocity);
            Vec3 movement = nextPosition.subtract(position);

            AABB currentBox = projectile.getBoundingBox().move(position.subtract(projectile.position()));
            if (!leftOwner && !currentBox.inflate(0.1).intersects(owner.getBoundingBox())) leftOwner = true;

            HitResult blockHit = mc.level.clip(new ClipContext(
                position,
                nextPosition,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                projectile
            ));

            boolean canHitOwner = leftOwner;
            AABB projectileBox = currentBox.expandTowards(movement).inflate(1.0);
            HitResult entityHit = ProjectileUtil.getEntityHitResult(
                projectile,
                position,
                nextPosition,
                projectileBox,
                entity -> entity != projectile
                    && (entity != owner || canHitOwner)
                    && !entity.isSpectator()
                    && entity.isAlive()
                    && entity.isPickable(),
                nextVelocity.lengthSqr()
            );

            boolean hitBlock = blockHit.getType() != HitResult.Type.MISS;
            if (hitBlock && entityHit != null) {
                // Pick the first collision along the segment, not always the block.
                return position.distanceToSqr(blockHit.getLocation()) <= position.distanceToSqr(entityHit.getLocation())
                    ? blockHit.getLocation()
                    : entityHit.getLocation();
            }
            if (hitBlock) return blockHit.getLocation();
            if (entityHit != null) return entityHit.getLocation();

            position = nextPosition;
            velocity = nextVelocity;
        }

        return null;
    }

    private double distanceToSegment(Vec3 target, Vec3 start, Vec3 end) {
        Vec3 segment = end.subtract(start);
        double lengthSquared = segment.lengthSqr();
        if (lengthSquared < 1.0E-7) return start.distanceTo(target);

        double progress = target.subtract(start).dot(segment) / lengthSquared;
        progress = Math.max(0.0, Math.min(1.0, progress));

        return start.add(segment.scale(progress)).distanceTo(target);
    }

    private double square(double value) {
        return value * value;
    }

    private void scheduleThrow(Vec3 target) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            resumeKillAura();
            return;
        }

        Rotation rotation = calculatePearlAngles(target);
        if (rotation == null) {
            resumeKillAura();
            return;
        }

        // Pause KillAura for the actual rotation/send step as well, even when
        // combat-pause-time is zero, so its aim cannot supersede the pearl aim.
        pauseKillAura();

        if (rotate.get()) {
            Rotations.rotate(rotation.yaw(), rotation.pitch(), 50, () -> {
                if (isActive() && mc.player != null && mc.gameMode != null) throwPearl();
                resumeKillAura();
            });
            return;
        }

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

        if (delay == 0) {
            InvUtils.swap(previousSlot, false);
        } else {
            pendingSlotReset = previousSlot;
            pendingSelectedSlot = pearl.slot();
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

        // Do not overwrite a slot change made manually after AutoPearl switched.
        if (mc.player != null && mc.player.getInventory().getSelectedSlot() == pendingSelectedSlot) {
            InvUtils.swap(pendingSlotReset, false);
        }

        pendingSlotReset = -1;
        pendingSelectedSlot = -1;
        resetTimer = 0;
    }
}
