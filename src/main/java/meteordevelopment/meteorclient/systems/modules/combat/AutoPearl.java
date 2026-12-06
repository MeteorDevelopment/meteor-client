/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.combat;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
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
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;

public class AutoPearl extends Module {
    private static final int MAX_SIMULATED_TICKS = 240;

    public enum Mode { Trigger, Target }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgLimits = settings.createGroup("Limits");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .defaultValue(Mode.Trigger)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> slotResetDelay = sgGeneral.add(new IntSetting.Builder()
        .name("slot-reset-delay")
        .defaultValue(0)
        .range(0, 40)
        .sliderMax(20)
        .build()
    );

    private final Setting<Boolean> limitsEnabled = sgLimits.add(new BoolSetting.Builder()
        .name("enabled")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> angleLimit = sgLimits.add(new IntSetting.Builder()
        .name("angle")
        .defaultValue(180)
        .range(0, 180)
        .sliderRange(0, 180)
        .visible(limitsEnabled::get)
        .build()
    );

    private final Setting<Double> minDistance = sgLimits.add(new DoubleSetting.Builder()
        .name("min-distance")
        .defaultValue(8.0)
        .min(0.0)
        .max(30.0)
        .sliderMax(20.0)
        .visible(limitsEnabled::get)
        .build()
    );

    private final Setting<Double> destDistance = sgLimits.add(new DoubleSetting.Builder()
        .name("destination-distance")
        .defaultValue(8.0)
        .min(0.0)
        .max(30.0)
        .sliderMax(20.0)
        .visible(limitsEnabled::get)
        .build()
    );

    private record ThrowTask(float yaw, float pitch) {}

    private final Deque<ThrowTask> queue = new ArrayDeque<>();
    private int pendingSlotReset = -1;
    private int resetTimer = 0;

    public AutoPearl() {
        super(Categories.Combat, "auto-pearl", "Aims and throws an ender pearl at an enemy's pearl trajectory.");
    }

    @Override
    public void onDeactivate() {
        queue.clear();
        resetPendingSlot();
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (mc.player == null || mc.level == null) return;
        if (!(event.packet instanceof ClientboundAddEntityPacket packet) || packet.getType() != EntityType.ENDER_PEARL) return;
        if (!InvUtils.findInHotbar(Items.ENDER_PEARL).found()) return;

        Entity created = packet.getType().create(mc.level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (!(created instanceof ThrownEnderpearl pearlEntity)) return;

        pearlEntity.recreateFromPacket(packet);
        proceedPearl(pearlEntity, packet.getMovement(), new Vec3(packet.getX(), packet.getY(), packet.getZ()));
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        if (pendingSlotReset != -1) {
            if (resetTimer <= 0) resetPendingSlot();
            else resetTimer--;
        }

        ThrowTask task = queue.pollFirst();
        if (task == null) return;

        FindItemResult pearl = InvUtils.findInHotbar(Items.ENDER_PEARL);
        if (!pearl.found()) return;

        if (rotate.get()) {
            Rotations.rotate(task.yaw, task.pitch, 50, () -> throwPearl(pearl));
        } else {
            float prevYaw = mc.player.getYRot();
            float prevPitch = mc.player.getXRot();
            mc.player.setYRot(task.yaw);
            mc.player.setXRot(task.pitch);
            throwPearl(pearl);
            mc.player.setYRot(prevYaw);
            mc.player.setXRot(prevPitch);
        }
    }

    private void throwPearl(FindItemResult pearl) {
        if (mc.player == null || mc.gameMode == null) return;

        if (pearl.isOffhand()) {
            mc.gameMode.useItem(mc.player, InteractionHand.OFF_HAND);
            mc.player.swing(InteractionHand.OFF_HAND);
        } else {
            int prevSlot = mc.player.getInventory().getSelectedSlot();
            if (!InvUtils.swap(pearl.slot(), false)) return;

            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            mc.player.swing(InteractionHand.MAIN_HAND);

            if (slotResetDelay.get() == 0) InvUtils.swap(prevSlot, false);
            else {
                pendingSlotReset = prevSlot;
                resetTimer = slotResetDelay.get();
            }
        }
    }

    private void resetPendingSlot() {
        if (pendingSlotReset != -1 && mc.player != null) {
            InvUtils.swap(pendingSlotReset, false);
            pendingSlotReset = -1;
            resetTimer = 0;
        }
    }

    private void proceedPearl(ThrownEnderpearl pearl, Vec3 velocity, Vec3 pearlPos) {
        if (!canTrigger(pearl, pearlPos)) return;

        Entity owner = pearl.getOwner() != null ? pearl.getOwner() : mc.player;
        Vec3 destination = simulatePearlLanding(owner, pearlPos, velocity);
        if (destination == null) return;
        if (limitsEnabled.get() && destination.closerThan(mc.player.position(), minDistance.get())) return;

        ThrowTask angles = calculatePearlAngles(destination);
        if (angles == null || !canThrow(angles, destination)) return;
        if (queue.isEmpty()) queue.add(angles);
    }

    private boolean canTrigger(ThrownEnderpearl pearl, Vec3 pearlPos) {
        if (limitsEnabled.get()) {
            Vec3 lookVec = mc.player.getViewVector(1.0f);
            Vec3 toPearl = pearlPos.subtract(mc.player.getEyePosition()).normalize();
            if (Math.cos(Math.toRadians(angleLimit.get())) > lookVec.dot(toPearl)) return false;
        }

        Entity owner = pearl.getOwner();
        if (owner == null) {
            Player closest = null;
            double closestDist = 9.0;
            for (Player player : mc.level.players()) {
                double distance = player.getEyePosition().distanceToSqr(pearlPos);
                if (distance < closestDist) {
                    closestDist = distance;
                    closest = player;
                }
            }
            owner = closest;
        }

        if (owner == null) return mode.get() == Mode.Trigger;
        if (owner == mc.player) return false;
        if (!(owner instanceof Player player) || !Friends.get().shouldAttack(player)) return false;

        return switch (mode.get()) {
            case Trigger -> true;
            case Target -> {
                KillAura killAura = Modules.get().get(KillAura.class);
                yield killAura != null && killAura.isActive() && killAura.getTarget() == owner;
            }
        };
    }

    private boolean canThrow(ThrowTask angles, Vec3 targetDestination) {
        if (!limitsEnabled.get()) return true;

        Vec3 initialVel = Vec3.directionFromRotation(angles.pitch, angles.yaw).scale(1.5).add(mc.player.getDeltaMovement());
        Vec3 simulatedLanding = simulatePearlLanding(mc.player, mc.player.getEyePosition(), initialVel);
        return simulatedLanding != null && simulatedLanding.distanceTo(targetDestination) <= destDistance.get();
    }

    private Vec3 simulatePearlLanding(Entity owner, Vec3 pearlPos, Vec3 velocity) {
        Vec3 pos = pearlPos;
        Vec3 vel = velocity;

        for (int tick = 0; tick < MAX_SIMULATED_TICKS; tick++) {
            Vec3 nextPos = pos.add(vel);

            HitResult blockHit = mc.level.clip(new ClipContext(
                pos,
                nextPos,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                owner
            ));
            if (blockHit.getType() != HitResult.Type.MISS) return blockHit.getLocation();

            AABB searchBox = owner.getBoundingBox()
                .move(pos.subtract(owner.position()))
                .expandTowards(nextPos.subtract(pos))
                .inflate(0.3);

            var entityHit = ProjectileUtil.getEntityHitResult(
                owner,
                pos,
                nextPos,
                searchBox,
                entity -> !entity.isSpectator() && entity.isPickable() && entity != owner,
                vel.lengthSqr()
            );
            if (entityHit != null) return entityHit.getLocation();

            pos = nextPos;
            vel = vel.scale(0.99).subtract(0, 0.03, 0);
        }

        return null;
    }

    private ThrowTask calculatePearlAngles(Vec3 target) {
        Vec3 eyePos = mc.player.getEyePosition();
        double dx = target.x - eyePos.x;
        double dy = target.y - eyePos.y;
        double dz = target.z - eyePos.z;
        double horizontalDist = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;

        float bestPitch = findBestPitch(-89.0f, 89.0f, 0.5f, horizontalDist, dy);
        if (Float.isNaN(bestPitch)) return null;

        bestPitch = findBestPitch(bestPitch - 0.5f, bestPitch + 0.5f, 0.05f, horizontalDist, dy);
        return Float.isNaN(bestPitch) ? null : new ThrowTask(Mth.wrapDegrees(yaw), bestPitch);
    }

    private float findBestPitch(float minPitch, float maxPitch, float step, double horizontalDist, double dy) {
        float bestPitch = Float.NaN;
        double bestError = 3.0;

        for (float pitch = minPitch; pitch <= maxPitch; pitch += step) {
            double rad = Math.toRadians(-pitch);
            double vy = Math.sin(rad) * 1.5;
            double vh = Math.cos(rad) * 1.5;
            double simY = 0;
            double simH = 0;

            for (int tick = 0; tick < MAX_SIMULATED_TICKS; tick++) {
                simH += vh;
                simY += vy;
                vh *= 0.99;
                vy = vy * 0.99 - 0.03;

                if (simH >= horizontalDist) {
                    double error = Math.abs(simY - dy);
                    if (error < bestError) {
                        bestError = error;
                        bestPitch = pitch;
                    }
                    break;
                }
            }
        }

        return bestPitch;
    }
}
