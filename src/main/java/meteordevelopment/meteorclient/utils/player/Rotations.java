/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.player;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.entity.player.SendMovementPacketsEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.utils.PreInit;
import meteordevelopment.meteorclient.utils.entity.Target;
import meteordevelopment.meteorclient.utils.misc.Pool;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class Rotations {
    private static final Pool<Rotation> rotationPool = new Pool<>(Rotation::new);
    private static final List<Rotation> rotations = new ArrayList<>();
    public static float serverYaw;
    public static float serverPitch;
    private static boolean serverRotationInitialized;
    public static int rotationTimer;
    private static float preYaw, prePitch;
    private static int i = 0;

    private static Rotation lastRotation;
    private static int lastRotationTimer;
    private static boolean sentLastRotation;
    public static boolean rotating = false;

    private Rotations() {
    }

    @PreInit
    public static void init() {
        MeteorClient.EVENT_BUS.subscribe(Rotations.class);
    }

    /**
     * Quantizes a yaw delta against the previous server rotation.
     * Yaw is cyclic, so its delta must be wrapped to the shortest angular distance.
     */
    public static float applyGcd(float rotation, float previousRotation, float sensitivity) {
        return quantizeRotation(rotation, previousRotation, sensitivity, true);
    }

    private static float applyGcdPitch(float rotation, float previousRotation, float sensitivity) {
        return quantizeRotation(rotation, previousRotation, sensitivity, false);
    }

    private static float quantizeRotation(float rotation, float previousRotation, float sensitivity, boolean wrapDelta) {
        if (!Float.isFinite(rotation)) return previousRotation;
        if (!Float.isFinite(previousRotation) || !Float.isFinite(sensitivity)) return rotation;

        double clampedSensitivity = Mth.clamp(sensitivity, 0.0f, 1.0f);
        double f = clampedSensitivity * 0.6 + 0.2;
        double gcd = f * f * f * 1.2;

        double delta = rotation - previousRotation;
        if (wrapDelta) delta = Mth.wrapDegrees((float) delta);
        if (!Double.isFinite(delta)) return previousRotation;

        double quantizedDelta = Math.round(delta / gcd) * gcd;
        float result = (float) (previousRotation + quantizedDelta);
        return wrapDelta ? Mth.wrapDegrees(result) : result;
    }

    /**
     * Queues a rotation that will be quantized immediately before it is sent.
     * Deferring quantization is important because higher-priority requests may be sent first.
     */
    public static void rotateGcd(double yaw, double pitch, int priority, boolean clientSide, Runnable callback) {
        queueRotation(yaw, pitch, priority, clientSide, callback, true);
    }

    public static void rotateGcd(double yaw, double pitch, int priority, Runnable callback) {
        rotateGcd(yaw, pitch, priority, false, callback);
    }

    public static void rotateGcd(double yaw, double pitch, Runnable callback) {
        rotateGcd(yaw, pitch, 0, false, callback);
    }

    public static void rotateGcd(double yaw, double pitch, int priority) {
        rotateGcd(yaw, pitch, priority, false, null);
    }

    public static void rotateGcd(double yaw, double pitch) {
        rotateGcd(yaw, pitch, 0, false, null);
    }

    public static void rotate(double yaw, double pitch, int priority, boolean clientSide, Runnable callback) {
        queueRotation(yaw, pitch, priority, clientSide, callback, false);
    }

    private static void queueRotation(double yaw, double pitch, int priority, boolean clientSide, Runnable callback, boolean gcd) {
        if (mc.player == null) return;

        Rotation rotation = rotationPool.get();
        rotation.set(yaw, pitch, priority, clientSide, callback, gcd);

        int i = 0;
        for (; i < rotations.size(); i++) {
            if (priority > rotations.get(i).priority) break;
        }

        rotations.add(i, rotation);
    }

    public static void rotate(double yaw, double pitch, int priority, Runnable callback) {
        rotate(yaw, pitch, priority, false, callback);
    }

    public static void rotate(double yaw, double pitch, Runnable callback) {
        rotate(yaw, pitch, 0, callback);
    }

    public static void rotate(double yaw, double pitch, int priority) {
        rotate(yaw, pitch, priority, null);
    }

    public static void rotate(double yaw, double pitch) {
        rotate(yaw, pitch, 0, null);
    }

    private static void resetLastRotation() {
        if (lastRotation != null) {
            rotationPool.free(lastRotation);

            lastRotation = null;
            lastRotationTimer = 0;
        }
    }

    @EventHandler
    private static void onSendMovementPacketsPre(SendMovementPacketsEvent.Pre event) {
        if (mc.getCameraEntity() != mc.player) return;
        sentLastRotation = false;

        if (!rotations.isEmpty()) {
            rotating = true;
            resetLastRotation();

            Rotation rotation = rotations.get(i);
            quantizeRotationIfNeeded(rotation);
            setupMovementPacketRotation(rotation);

            if (rotations.size() > 1) rotationPool.free(rotation);

            i++;
        } else if (lastRotation != null) {
            if (lastRotationTimer >= Config.get().rotationHoldTicks.get()) {
                resetLastRotation();
                rotating = false;
            } else {
                setupMovementPacketRotation(lastRotation);
                sentLastRotation = true;

                lastRotationTimer++;
            }
        }
    }

    private static void setupMovementPacketRotation(Rotation rotation) {
        setClientRotation(rotation);
        setCamRotation(rotation.yaw, rotation.pitch);
    }

    private static void setClientRotation(Rotation rotation) {
        preYaw = mc.player.getYRot();
        prePitch = mc.player.getXRot();

        mc.player.setYRot((float) rotation.yaw);
        mc.player.setXRot((float) rotation.pitch);
    }

    @EventHandler
    private static void onSendMovementPacketsPost(SendMovementPacketsEvent.Post event) {
        if (!rotations.isEmpty()) {
            if (mc.getCameraEntity() == mc.player) {
                rotations.get(i - 1).runCallback();

                if (rotations.size() == 1) lastRotation = rotations.get(i - 1);

                resetPreRotation();
            }

            for (; i < rotations.size(); i++) {
                Rotation rotation = rotations.get(i);

                quantizeRotationIfNeeded(rotation);
                setCamRotation(rotation.yaw, rotation.pitch);
                if (rotation.clientSide) setClientRotation(rotation);
                rotation.sendPacket();
                if (rotation.clientSide) resetPreRotation();

                if (i == rotations.size() - 1) lastRotation = rotation;
                else rotationPool.free(rotation);
            }

            rotations.clear();
            i = 0;
        } else if (sentLastRotation) {
            resetPreRotation();
        } else if (mc.player != null && mc.getCameraEntity() == mc.player) {
            // No module rotation was sent this tick, so the vanilla movement packet
            // used the player's current view. Keep the baseline in sync with it.
            serverYaw = mc.player.getYRot();
            serverPitch = mc.player.getXRot();
            serverRotationInitialized = true;
        }
    }

    private static void quantizeRotationIfNeeded(Rotation rotation) {
        if (!rotation.gcd) return;

        if (!serverRotationInitialized) {
            serverYaw = mc.player.getYRot();
            serverPitch = mc.player.getXRot();
            serverRotationInitialized = true;
        }

        float sensitivity = mc.options.sensitivity().get().floatValue();
        rotation.yaw = applyGcd((float) rotation.yaw, serverYaw, sensitivity);
        rotation.pitch = Mth.clamp(
            applyGcdPitch(Mth.clamp((float) rotation.pitch, -90.0f, 90.0f), serverPitch, sensitivity),
            -90.0f,
            90.0f
        );
        rotation.gcd = false;
    }

    private static void resetPreRotation() {
        mc.player.setYRot(preYaw);
        mc.player.setXRot(prePitch);
    }

    @EventHandler
    private static void onTick(TickEvent.Pre event) {
        rotationTimer++;
    }

    public static double getYaw(Entity entity) {
        return mc.player.getYRot() + Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(entity.getZ() - mc.player.getZ(), entity.getX() - mc.player.getX())) - 90f - mc.player.getYRot());
    }

    public static double getYaw(Vec3 pos) {
        return mc.player.getYRot() + Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(pos.z() - mc.player.getZ(), pos.x() - mc.player.getX())) - 90f - mc.player.getYRot());
    }

    public static double getPitch(Vec3 pos) {
        double diffX = pos.x() - mc.player.getX();
        double diffY = pos.y() - (mc.player.getY() + mc.player.getEyeHeight(mc.player.getPose()));
        double diffZ = pos.z() - mc.player.getZ();

        double diffXZ = Math.sqrt(diffX * diffX + diffZ * diffZ);

        return mc.player.getXRot() + Mth.wrapDegrees((float) -Math.toDegrees(Math.atan2(diffY, diffXZ)) - mc.player.getXRot());
    }

    public static double getPitch(Entity entity, Target target) {
        double y = switch (target) {
            case Head -> entity.getEyeY();
            case Body -> entity.getY() + entity.getBbHeight() / 2;
            case Feet -> entity.getY();
        };

        double diffX = entity.getX() - mc.player.getX();
        double diffY = y - (mc.player.getY() + mc.player.getEyeHeight(mc.player.getPose()));
        double diffZ = entity.getZ() - mc.player.getZ();

        double diffXZ = Math.sqrt(diffX * diffX + diffZ * diffZ);

        return mc.player.getXRot() + Mth.wrapDegrees((float) -Math.toDegrees(Math.atan2(diffY, diffXZ)) - mc.player.getXRot());
    }

    public static double getPitch(Entity entity) {
        return getPitch(entity, Target.Body);
    }

    public static double getYaw(BlockPos pos) {
        return mc.player.getYRot() + Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(pos.getZ() + 0.5 - mc.player.getZ(), pos.getX() + 0.5 - mc.player.getX())) - 90f - mc.player.getYRot());
    }

    public static double getPitch(BlockPos pos) {
        double diffX = pos.getX() + 0.5 - mc.player.getX();
        double diffY = pos.getY() + 0.5 - (mc.player.getY() + mc.player.getEyeHeight(mc.player.getPose()));
        double diffZ = pos.getZ() + 0.5 - mc.player.getZ();

        double diffXZ = Math.sqrt(diffX * diffX + diffZ * diffZ);

        return mc.player.getXRot() + Mth.wrapDegrees((float) -Math.toDegrees(Math.atan2(diffY, diffXZ)) - mc.player.getXRot());
    }

    @EventHandler
    private static void onGameLeft(GameLeftEvent event) {
        if (rotations.size() == 1 && i > 0) {
            rotationPool.free(rotations.get(0));
        } else {
            for (int j = i; j < rotations.size(); j++) rotationPool.free(rotations.get(j));
        }
        rotations.clear();
        i = 0;
        resetLastRotation();

        serverRotationInitialized = false;
        serverYaw = 0;
        serverPitch = 0;
        rotationTimer = 0;
        sentLastRotation = false;
        rotating = false;
    }

    public static void setCamRotation(double yaw, double pitch) {
        serverYaw = (float) yaw;
        serverPitch = (float) pitch;
        serverRotationInitialized = true;
        rotationTimer = 0;
    }

    private static class Rotation {
        public double yaw, pitch;
        public int priority;
        public boolean clientSide;
        public boolean gcd;
        public Runnable callback;

        public void set(double yaw, double pitch, int priority, boolean clientSide, Runnable callback, boolean gcd) {
            this.yaw = yaw;
            this.pitch = pitch;
            this.priority = priority;
            this.clientSide = clientSide;
            this.callback = callback;
            this.gcd = gcd;
        }

        public void sendPacket() {
            mc.getConnection().send(new ServerboundMovePlayerPacket.Rot((float) yaw, (float) pitch, mc.player.onGround(), mc.player.horizontalCollision));
            runCallback();
        }

        public void runCallback() {
            if (callback != null) callback.run();
        }
    }
}
