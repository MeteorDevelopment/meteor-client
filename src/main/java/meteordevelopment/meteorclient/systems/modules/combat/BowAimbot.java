/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.combat;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.pathing.PathManagers;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.entity.EntityUtils;
import meteordevelopment.meteorclient.utils.entity.simulator.ProjectileEntitySimulator;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.entity.TargetUtils;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.PredictionUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

public class BowAimbot extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("range")
        .description("The maximum range the entity can be to aim at it.")
        .defaultValue(20)
        .range(0, 100)
        .sliderMax(100)
        .build()
    );

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Entities to attack.")
        .onlyAttackable()
        .build()
    );

    private final Setting<SortPriority> priority = sgGeneral.add(new EnumSetting.Builder<SortPriority>()
        .name("priority")
        .description("What type of entities to target.")
        .defaultValue(SortPriority.LowestHealth)
        .build()
    );

    private final Setting<Boolean> babies = sgGeneral.add(new BoolSetting.Builder()
        .name("babies")
        .description("Whether or not to attack baby variants of the entity.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> nametagged = sgGeneral.add(new BoolSetting.Builder()
        .name("nametagged")
        .description("Whether or not to attack mobs with a name tag.")
        .defaultValue(false)
        .build()
    );


    private final Setting<Boolean> pauseOnCombat = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-on-combat")
        .description("Freezes Baritone temporarily until you released the bow.")
        .defaultValue(false)
        .build()
    );

    private boolean wasPathing;
    private Entity target;
    private final ProjectileEntitySimulator projectileSimulator = new ProjectileEntitySimulator();

    public BowAimbot() {
        super(Categories.Combat, "bow-aimbot", "Automatically aims your bow for you.");
    }

    @Override
    public void onDeactivate() {
        target = null;
        wasPathing = false;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!PlayerUtils.isAlive() || !itemInHand()) return;
        if (!mc.player.getAbilities().instabuild && !InvUtils.find(itemStack -> itemStack.getItem() instanceof ArrowItem).found())
            return;

        target = TargetUtils.get(entity -> {
            if (entity == mc.player || entity == mc.getCameraEntity()) return false;
            if ((entity instanceof LivingEntity livingEntity && livingEntity.isDeadOrDying()) || !entity.isAlive())
                return false;
            if (!PlayerUtils.isWithin(entity, range.get())) return false;
            if (!entities.get().contains(entity.getType())) return false;
            if (!nametagged.get() && entity.hasCustomName()) return false;
            if (!PlayerUtils.canSeeEntity(entity)) return false;
            if (entity instanceof Player player) {
                if (player.isCreative()) return false;
                if (!Friends.get().shouldAttack(player)) return false;
            }
            return !(entity instanceof Animal animal) || babies.get() || !animal.isBaby();
        }, priority.get());

        if (target == null) {
            if (wasPathing) {
                PathManagers.get().resume();
                wasPathing = false;
            }
            return;
        }

        if (mc.options.keyUse.isDown() && itemInHand()) {
            if (pauseOnCombat.get() && PathManagers.get().isPathing() && !wasPathing) {
                PathManagers.get().pause();
                wasPathing = true;
            }

            aim();
        }
    }

    private boolean itemInHand() {
        return InvUtils.testInMainHand(Items.BOW, Items.CROSSBOW);
    }

    private void aim() {
        // Velocity based on bow charge.
        float velocity = BowItem.getPowerForTime(mc.player.getTicksUsingItem());

        // Simulate the arrow to estimate its flight time, including gravity and air drag.
        double distance = Math.hypot(target.getX() - mc.player.getX(), target.getZ() - mc.player.getZ());
        int flightTicks = getFlightTicks(distance);

        // Predict target movement separately from the projectile trajectory.
        Vec3 pos = PredictionUtils.predictPosition(target, flightTicks);

        double relativeX = pos.x - mc.player.getX();
        double relativeY = pos.y + (target.getBbHeight() / 2) - mc.player.getEyeY();
        double relativeZ = pos.z - mc.player.getZ();

        // Calculate the pitch
        double hDistance = Math.sqrt(relativeX * relativeX + relativeZ * relativeZ);
        double hDistanceSq = hDistance * hDistance;
        float g = 0.006f;
        float velocitySq = velocity * velocity;
        float pitch = (float) -Math.toDegrees(Math.atan((velocitySq - Math.sqrt(velocitySq * velocitySq - g * (g * hDistanceSq + 2 * relativeY * velocitySq))) / (g * hDistance)));

        // Set player rotation
        if (Float.isNaN(pitch)) {
            Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target));
        } else {
            Rotations.rotate(Rotations.getYaw(new Vec3(pos.x, pos.y, pos.z)), pitch);
        }
    }

    private int getFlightTicks(double horizontalDistance) {
        if (horizontalDistance <= 0.0) return 1;

        if (!projectileSimulator.set(mc.player, mc.player.getMainHandItem(), 0, false, 1.0f)) {
            return estimateFlightTicks(horizontalDistance);
        }

        double startX = projectileSimulator.pos.x;
        double startZ = projectileSimulator.pos.z;

        // The simulator advances one game tick at a time using the arrow's actual drag and gravity.
        for (int ticks = 1; ticks <= 200; ticks++) {
            boolean shouldStop = projectileSimulator.tick().shouldStop;

            double dx = projectileSimulator.pos.x - startX;
            double dz = projectileSimulator.pos.z - startZ;
            if (Math.sqrt(dx * dx + dz * dz) >= horizontalDistance) return ticks;

            // A collision or unloaded chunk prevented the simulated arrow from reaching the target distance.
            if (shouldStop) return estimateFlightTicks(horizontalDistance);
        }

        return 200;
    }

    private int estimateFlightTicks(double horizontalDistance) {
        double velocity = BowItem.getPowerForTime(mc.player.getTicksUsingItem()) * 3.0;
        return Math.max(1, (int) Math.ceil(horizontalDistance / Math.max(velocity, 0.1)));
    }

    @Override
    public String getInfoString() {
        return EntityUtils.getName(target);
    }
}
