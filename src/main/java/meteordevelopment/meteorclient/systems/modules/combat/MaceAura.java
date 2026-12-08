/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.combat;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.entity.EntityUtils;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.entity.Target;
import meteordevelopment.meteorclient.utils.entity.TargetUtils;
import meteordevelopment.meteorclient.utils.entity.fakeplayer.FakePlayerEntity;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.level.GameType;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

public class MaceAura extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSmash = settings.createGroup("Smash");

    // General

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Entities to attack.")
        .onlyAttackable()
        .defaultValue(EntityTypes.PLAYER)
        .build()
    );

    private final Setting<SortPriority> priority = sgGeneral.add(new EnumSetting.Builder<SortPriority>()
        .name("priority")
        .description("How to filter targets within range.")
        .defaultValue(SortPriority.ClosestAngle)
        .build()
    );

    private final Setting<Integer> maxTargets = sgGeneral.add(new IntSetting.Builder()
        .name("max-targets")
        .description("How many entities to target at once.")
        .defaultValue(1)
        .min(1)
        .sliderRange(1, 5)
        .build()
    );

    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("range")
        .description("The maximum range the entity can be to attack it.")
        .defaultValue(3.5)
        .min(0)
        .sliderMax(6)
        .build()
    );

    private final Setting<RotationMode> rotation = sgGeneral.add(new EnumSetting.Builder<RotationMode>()
        .name("rotate")
        .description("Determines when you should rotate towards the target.")
        .defaultValue(RotationMode.Always)
        .build()
    );

    private final Setting<Boolean> autoSwitch = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-switch")
        .description("Switches to a mace when attacking the target.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> swapBack = sgGeneral.add(new BoolSetting.Builder()
        .name("swap-back")
        .description("Switches to your previous slot when done attacking the target.")
        .defaultValue(true)
        .visible(autoSwitch::get)
        .build()
    );

    private final Setting<ShieldMode> shieldMode = sgGeneral.add(new EnumSetting.Builder<ShieldMode>()
        .name("shield-mode")
        .description("What to do when the target is blocking with a shield: Break disables it with an axe first, then slams with the mace.")
        .defaultValue(ShieldMode.None)
        .build()
    );

    private final Setting<Boolean> onlyOnClick = sgGeneral.add(new BoolSetting.Builder()
        .name("only-on-click")
        .description("Only attacks when holding left click.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> pauseOnUse = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-on-use")
        .description("Pauses attacking while using an item or breaking a block.")
        .defaultValue(true)
        .build()
    );

    // Smash

    private final Setting<Boolean> onlyWhileFalling = sgSmash.add(new BoolSetting.Builder()
        .name("only-while-falling")
        .description("Only attacks while falling far enough for the mace to deal bonus damage.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> minFallDistance = sgSmash.add(new DoubleSetting.Builder()
        .name("min-fall-distance")
        .description("Minimum fall distance required to attack.")
        .defaultValue(1.5)
        .min(0)
        .sliderRange(0, 10)
        .visible(onlyWhileFalling::get)
        .build()
    );

    private static final Predicate<ItemStack> MACE = itemStack -> itemStack.getItem() instanceof MaceItem;
    private static final Predicate<ItemStack> AXE = itemStack -> itemStack.is(ItemTags.AXES);

    private final List<Entity> targets = new ArrayList<>();
    private int previousSlot = -1;
    private boolean swapped;

    public MaceAura() {
        super(Categories.Combat, "mace-aura", "Attacks nearby entities with a mace. Enable Criticals' smash attack for simulated fall damage.");
    }

    @Override
    public void onActivate() {
        targets.clear();
        previousSlot = -1;
        swapped = false;
    }

    @Override
    public void onDeactivate() {
        targets.clear();
        stopAttacking();
        swapped = false;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!mc.player.isAlive() || PlayerUtils.getGameMode() == GameType.SPECTATOR) {
            stopAttacking();
            return;
        }

        if (pauseOnUse.get() && (mc.gameMode.isDestroying() || mc.player.isUsingItem())) {
            stopAttacking();
            return;
        }

        if (onlyOnClick.get() && !mc.options.keyAttack.isDown()) {
            stopAttacking();
            return;
        }

        targets.clear();
        TargetUtils.getList(targets, this::entityCheck, priority.get(), maxTargets.get());

        if (targets.isEmpty()) {
            stopAttacking();
            return;
        }

        boolean shieldBreak = shieldMode.get() == ShieldMode.Break && isShieldBlocking();

        if (autoSwitch.get()) {
            FindItemResult weapon = InvUtils.find(shieldBreak ? AXE : MACE, 0, 8);
            if (shieldBreak && !weapon.found()) weapon = InvUtils.find(MACE, 0, 8);

            if (weapon.found()) {
                if (!swapped) {
                    previousSlot = mc.player.getInventory().getSelectedSlot();
                    swapped = true;
                }

                InvUtils.swap(weapon.slot(), false);
            }
        }

        boolean holdingMace = mc.player.getMainHandItem().getItem() instanceof MaceItem;
        if (!holdingMace && !(shieldBreak && mc.player.getMainHandItem().is(ItemTags.AXES))) {
            stopAttacking();
            return;
        }

        // Simulated fall height comes from Criticals' smash-attack spoof; this only gates real falls.
        if (!shieldBreak && onlyWhileFalling.get() && (mc.player.onGround() || mc.player.fallDistance < minFallDistance.get())) return;

        Entity primary = targets.getFirst();
        if (rotation.get() == RotationMode.Always)
            Rotations.rotate(Rotations.getYaw(primary), Rotations.getPitch(primary, Target.Body));

        if (!delayCheck()) return;
        for (Entity target : targets) attack(target);
    }

    private boolean entityCheck(Entity entity) {
        if (entity.equals(mc.player) || entity.equals(mc.getCameraEntity())) return false;
        if (!entity.isAlive() || (entity instanceof LivingEntity living && living.isDeadOrDying())) return false;
        if (!entities.get().contains(entity.getType())) return false;
        if (!PlayerUtils.isWithin(entity, range.get())) return false;

        if (entity instanceof Player player) {
            if (player.isCreative()) return false;
            if (!Friends.get().shouldAttack(player)) return false;
            if (player instanceof FakePlayerEntity fakePlayer && fakePlayer.noHit) return false;
        }

        return true;
    }

    private boolean isShieldBlocking() {
        for (Entity target : targets) {
            if (target instanceof Player player && player.isBlocking()) return true;
        }

        return false;
    }

    private boolean delayCheck() {
        return mc.player.getAttackStrengthScale(0.5f) >= 1;
    }

    private void attack(Entity target) {
        if (rotation.get() == RotationMode.OnHit)
            Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target, Target.Body));

        mc.gameMode.attack(mc.player, target);
        SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
    }

    private void stopAttacking() {
        if (!swapBack.get() || !swapped) return;

        InvUtils.swap(previousSlot, false);
        swapped = false;
    }

    @Override
    public String getInfoString() {
        return targets.isEmpty() ? null : EntityUtils.getName(targets.getFirst());
    }

    public enum RotationMode {
        Always,
        OnHit,
        None
    }

    public enum ShieldMode {
        None,
        Break
    }
}
