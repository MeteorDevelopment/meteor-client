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
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.player.ClientInput;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class Rotations {
    private static final List<Rotation> queue = new ArrayList<>();
    private static final List<Rotation> rotations = new ArrayList<>();
    private static float preYaw, prePitch;
    public static float serverYaw, serverPitch;
    private static boolean serverRotationInitialized;

    private static Rotation lastRotation;
    private static int lastRotationTimer;

    public static boolean rotating = false;

    @Deprecated
    public static int rotationTimer;

    private Rotations() {
    }

    @PreInit
    public static void init() {
        MeteorClient.EVENT_BUS.subscribe(Rotations.class);
    }

    @EventHandler(priority = EventPriority.LOW - 50)
    private static void onGameLeft(GameLeftEvent event) {
        queue.clear();
        rotations.clear();
        lastRotation = null;
        lastRotationTimer = 0;
        serverRotationInitialized = false;
        serverYaw = serverPitch = 0;
        rotating = false;
    }

    /** Quantizes a yaw delta against the previous server rotation. */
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

    public static void rotateGcd(double yaw, double pitch, int priority, boolean clientSide, Runnable callback) {
        rotate(new Rotation(yaw, pitch, priority, callback, true));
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

    // Rotation Setup

    private static void rotate(Rotation rotation) {
        int i = 0;
        for (; i < queue.size(); i++) {
            if (rotation.priority > queue.get(i).priority) break;
        }

        queue.add(i, rotation);
    }

    @Deprecated // clientSide boolean is no longer used.
    public static void rotate(double yaw, double pitch, int priority, boolean clientSide, Runnable callback) {
        rotate(new Rotation(yaw, pitch, priority, callback));
    }

    public static void rotate(double yaw, double pitch, int priority, Runnable callback) {
        rotate(new Rotation(yaw, pitch, priority, callback));
    }

    public static void rotate(double yaw, double pitch, Runnable callback) {
        rotate(new Rotation(yaw, pitch, 0, callback));
    }

    public static void rotate(double yaw, double pitch, int priority) {
        rotate(new Rotation(yaw, pitch, priority, null));
    }

    public static void rotate(double yaw, double pitch) {
        rotate(new Rotation(yaw, pitch, 0, null));
    }

    // Rotation Execution

    private static void setPreRotation() {
        preYaw = mc.player.getYRot();
        prePitch = mc.player.getXRot();
    }

    private static void setClientRotation(float yaw, float pitch) {
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
    }

    private static void setServerRotation(float yaw, float pitch) {
        serverYaw = yaw;
        serverPitch = pitch;
        serverRotationInitialized = true;
    }

    @EventHandler(priority = EventPriority.LOWEST - 700)
    private static void onTickPre(TickEvent.Pre event) {
        rotating = false;

        // Don't do rotations if the player is using a camera entity, i.e freecam mods.
        if (mc.getCameraEntity() != mc.player) {
            queue.clear();
            return;
        }

        if (lastRotation != null) {
            if (lastRotationTimer++ >= Config.get().rotationHoldTicks.get()) {
                lastRotation = null;
                lastRotationTimer = 0;
            } else if (queue.isEmpty()) {
                queue.add(lastRotation);
            }
        }

        if (!queue.isEmpty()) {
            rotating = true;

            // Set the first rotation early so movefix inputs get applied correctly.
            Rotation first = queue.get(0);
            quantizeRotationIfNeeded(first);
            setServerRotation(first.yaw, first.pitch);

            rotations.addAll(queue);
            queue.clear();
        }
    }

    @EventHandler
    private static void onSendMovementPacketsPre(SendMovementPacketsEvent.Pre event) {
        if (rotations.isEmpty()) return;

        // The first rotation is sent within our normal movement packets.
        Rotation first = rotations.get(0);
        setPreRotation();
        setServerRotation(first.yaw, first.pitch);
        setClientRotation(first.yaw, first.pitch);
    }

    @EventHandler
    private static void onSendMovementPacketsPost(SendMovementPacketsEvent.Post event) {
        if (rotations.isEmpty()) {
            if (mc.player != null && mc.getCameraEntity() == mc.player && lastRotation == null) {
                serverYaw = mc.player.getYRot();
                serverPitch = mc.player.getXRot();
                serverRotationInitialized = true;
            }
            return;
        }

        if (movementCorrection() != Correction.Client) {
            setClientRotation(preYaw, prePitch);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST + 50)
    private static void onTickNext(TickEvent.Pre event) {
        if (rotations.isEmpty()) return;

        // The rotation from last tick carries over into the next tick.
        // Callbacks are done in the beginning of a tick to follow vanilla's packet ordering.

        setPreRotation();

        // First rotation packet was already sent to server naturally.
        Rotation first = rotations.get(0);
        setClientRotation(first.yaw, first.pitch);
        first.runCallback();

        // All subsequent rotations require a packet sent
        for (int i = 1; i < rotations.size(); i++) {
            Rotation rotation = rotations.get(i);
            quantizeRotationIfNeeded(rotation);
            setServerRotation(rotation.yaw, rotation.pitch);
            setClientRotation(rotation.yaw, rotation.pitch);
            rotation.sendPacket();
            rotation.runCallback();
        }

        // Return client to old rotation
        if (movementCorrection() != Correction.Client) {
            setClientRotation(preYaw, prePitch);
        }

        Rotation lastIndexRotation = rotations.get(rotations.size() - 1);
        if (lastIndexRotation != lastRotation) {
            lastRotation = lastIndexRotation;
            lastRotation.callback = null;
            lastRotationTimer = 0;
        }

        rotations.clear();
    }

    private static void quantizeRotationIfNeeded(Rotation rotation) {
        if (!rotation.gcd) return;

        if (!serverRotationInitialized) {
            serverYaw = mc.player.getYRot();
            serverPitch = mc.player.getXRot();
            serverRotationInitialized = true;
        }

        float sensitivity = mc.options.sensitivity().get().floatValue();
        rotation.yaw = applyGcd(rotation.yaw, serverYaw, sensitivity);
        rotation.pitch = Mth.clamp(
            applyGcdPitch(Mth.clamp(rotation.pitch, -90.0f, 90.0f), serverPitch, sensitivity),
            -90.0f,
            90.0f
        );
        rotation.gcd = false;
    }

    // Utilities

    public static double getYaw(double x, double z) {
        float targetYaw = (float) Math.toDegrees(Math.atan2(z - mc.player.getZ(), x - mc.player.getX())) - 90f;
        return mc.player.getYRot() + Mth.wrapDegrees(targetYaw - mc.player.getYRot());
    }

    public static double getPitch(double x, double y, double z) {
        double diffX = x - mc.player.getX();
        double diffY = y - mc.player.getEyeY();
        double diffZ = z - mc.player.getZ();
        double diffXZ = Math.hypot(diffX, diffZ);
        float targetPitch = (float) -Math.toDegrees(Math.atan2(diffY, diffXZ));
        return mc.player.getXRot() + Mth.wrapDegrees(targetPitch - mc.player.getXRot());
    }

    public static double getYaw(Vec3 pos) {
        return getYaw(pos.x(), pos.z());
    }

    public static double getPitch(Vec3 pos) {
        return getPitch(pos.x(), pos.y(), pos.z());
    }

    public static double getYaw(Entity entity) {
        return getYaw(entity.getX(), entity.getZ());
    }

    public static double getPitch(Entity entity, Target target) {
        double y = switch (target) {
            case Head -> entity.getEyeY();
            case Body -> entity.getY() + entity.getBbHeight() / 2;
            case Feet -> entity.getY();
        };

        return getPitch(entity.getX(), y, entity.getZ());
    }

    public static double getPitch(Entity entity) {
        return getPitch(entity, Target.Body);
    }

    public static double getYaw(BlockPos pos) {
        return getYaw(pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    public static double getPitch(BlockPos pos) {
        return getPitch(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /*
     * setCorrectedPlayerInput and getInputFromRelativeYaw are derived from Lambda Client.
     * @see https://github.com/lambda-client/lambda/blob/1.21.11/src/main/kotlin/com/lambda/util/player/RotationUtils.kt
     *
     * This is implementation of Grim movefix logic.
     * MoveFix is applied through the following mixins:
     * 
     * EntityMixin#fixMovementYaw
     * FireworkRocketEntityMixin#fixRocketBoostDirection
     * ItemMixin#fixRotation
     * LivingEntityMixin#modifyGetYaw
     * LivingEntityMixin#fixFallFlyingLookAngle
     * LivingEntityMixin#fixFallFlyingYawPitch
     * LocalPlayerMixin#fixPlayerInput
     * MultiPlayerGameModeMixin#fixItemRotation
     * PlayerMixin#fixAttackYaw
     * PlayerMixin#fixSwimmingYaw
     */

    public static boolean shouldCorrectPlayerInput() {
        return rotating && movementCorrection() == Correction.Silent;
    }

    public static boolean shouldCorrectMovement() {
        return rotating && movementCorrection() != Correction.None;
    }

    public static Vec3 getServerDirection() {
        return Vec3.directionFromRotation(serverPitch, serverYaw);
    }

    public static void setCorrectedPlayerInput(ClientInput input) {
        input.keyPresses = getInputFromRelativeYaw(input.keyPresses);

        // The movement vector must be adjusted according to the new input.
        int x = (input.keyPresses.left() ? 1 : 0) - (input.keyPresses.right() ? 1 : 0);
        int y = (input.keyPresses.forward() ? 1 : 0) - (input.keyPresses.backward() ? 1 : 0);
        input.moveVector = new Vec2(x, y).normalized();
    }

    private static Input getInputFromRelativeYaw(Input input) {
        int strafe = (input.left() ? 1 : 0) - (input.right() ? 1 : 0);
        int forward = (input.forward() ? 1 : 0) - (input.backward() ? 1 : 0);
        if (strafe == 0 && forward == 0) return input;

        double deltaYawRad = Math.toRadians(mc.player.getYRot() - serverYaw);
        double cos = Math.cos(deltaYawRad);
        double sin = Math.sin(deltaYawRad);
        double newStrafe = strafe * cos - forward * sin;
        double newForward = strafe * sin + forward * cos;
        double angle = Math.atan2(newStrafe, newForward);
        double sector = Math.PI / 4.0;
        double boundary = Math.PI / 8.0;

        boolean pressForward = false;
        boolean pressBackward = false;
        boolean pressLeft = false;
        boolean pressRight = false;

        if (angle > -boundary && angle <= boundary) {
            pressForward = true;
        } else if (angle > boundary && angle <= boundary + sector) {
            pressForward = true;
            pressLeft = true;
        } else if (angle > boundary + sector && angle <= boundary + 2 * sector) {
            pressLeft = true;
        } else if (angle > boundary + 2 * sector && angle <= boundary + 3 * sector) {
            pressBackward = true;
            pressLeft = true;
        } else if (angle > boundary + 3 * sector || angle <= -(boundary + 3 * sector)) {
            pressBackward = true;
        } else if (angle > -(boundary + 3 * sector) && angle <= -(boundary + 2 * sector)) {
            pressBackward = true;
            pressRight = true;
        } else if (angle > -(boundary + 2 * sector) && angle <= -(boundary + sector)) {
            pressRight = true;
        } else if (angle > -(boundary + sector) && angle <= -boundary) {
            pressForward = true;
            pressRight = true;
        }

        return new Input(pressForward, pressBackward, pressLeft, pressRight, input.jump(), input.shift(), input.sprint());
    }

    public static Correction movementCorrection() {
        return Config.get().movementCorrection.get();
    }

    public static enum Correction {
        None,
        Silent,
        Strict,
        Client
    }

    private static class Rotation {
        public float yaw, pitch;
        public int priority;
        public Runnable callback;
        public boolean gcd;

        public Rotation(double yaw, double pitch, int priority, Runnable callback) {
            this(yaw, pitch, priority, callback, false);
        }

        public Rotation(double yaw, double pitch, int priority, Runnable callback, boolean gcd) {
            this.yaw = (float) yaw;
            this.pitch = (float) pitch;
            this.priority = priority;
            this.callback = callback;
            this.gcd = gcd;
        }

        public void sendPacket() {
            mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, mc.player.onGround(), mc.player.horizontalCollision));
        }

        public void runCallback() {
            if (callback != null) callback.run();
        }
    }
}
