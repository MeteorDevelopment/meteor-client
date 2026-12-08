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
        .description("Minimum fall distance required to attack. Can't go below the 1.5 blocks the mace needs for a smash.")
        .defaultValue(1.5)
        .min(SMASH_MIN_FALL)
        .sliderRange(SMASH_MIN_FALL, 10)
        .visible(onlyWhileFalling::get)
        .build()
    );

    private static final double SMASH_MIN_FALL = 1.5; // vanilla: fallDistance > 1.5 && !isFallFlying()
    private static final int SHIELD_GRACE_TICKS = 5;  // time to let the server/client sync the shield state after an axe hit

    private static final Predicate<ItemStack> MACE = itemStack -> itemStack.getItem() instanceof MaceItem;
    private static final Predicate<ItemStack> AXE = itemStack -> itemStack.is(ItemTags.AXES);

    private final List<Entity> targets = new ArrayList<>();
    private int previousSlot = -1;
    private boolean swapped;
    private int shieldBreakTimer; // grace ticks after an axe hit before we re-check the shield

    public MaceAura() {
        super(Categories.Combat, "mace-aura", "Attacks the nearest entity with a mace. Enable Criticals' smash attack for simulated fall damage.");
    }

    @Override
    public void onActivate() {
        targets.clear();
        previousSlot = -1;
        swapped = false;
        shieldBreakTimer = 0;
    }

    @Override
    public void onDeactivate() {
        targets.clear();
        stopAttacking();
        swapped = false;
        previousSlot = -1;
        shieldBreakTimer = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        if (shieldBreakTimer > 0) shieldBreakTimer--;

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

        // Whether a hit right now would actually be a smash attack. This only depends on vanilla's
        // condition, never on the (possibly hidden) min-fall-distance setting.
        boolean smashPossible = canSmash();

        // Fall gate FIRST: no swapping, no axe hits, nothing unless we're falling
        if (onlyWhileFalling.get() && !(smashPossible && mc.player.fallDistance >= minFallDistance.get())) {
            stopAttacking();
            return;
        }

        // One target per tick: back-to-back hits would reset the cooldown and the fall distance,
        // so every hit after the first would land at a fraction of the damage.
        targets.clear();
        TargetUtils.getList(targets, this::entityCheck, priority.get(), 1);

        if (targets.isEmpty()) {
            stopAttacking();
            return;
        }

        Entity target = targets.getFirst();

        boolean shieldBreak = shieldMode.get() == ShieldMode.Break
            && shieldBreakTimer <= 0
            && isShieldCovering(target);

        if (autoSwitch.get()) {
            FindItemResult weapon = InvUtils.find(shieldBreak ? AXE : MACE, 0, 8);
            if (shieldBreak && !weapon.found()) {
                weapon = InvUtils.find(MACE, 0, 8);
                shieldBreak = false; // no axe available, just use the mace
            }

            if (weapon.found()) {
                if (!swapped) {
                    previousSlot = mc.player.getInventory().getSelectedSlot();
                    swapped = true;
                }

                InvUtils.swap(weapon.slot(), false);
            }
        }

        boolean holdingMace = mc.player.getMainHandItem().getItem() instanceof MaceItem;
        boolean holdingAxe = mc.player.getMainHandItem().is(ItemTags.AXES);
        boolean axeHit = shieldBreak && holdingAxe;

        if (!holdingMace && !axeHit) {
            stopAttacking();
            return;
        }

        // Axe needs its normal cooldown. The mace's smash bonus isn't scaled by the cooldown,
        // so only skip the wait when a smash is genuinely possible.
        boolean ready = axeHit ? delayCheck() : (smashPossible || delayCheck());

        if (!ready) {
            // Keep aiming while we wait for the cooldown
            if (rotation.get() == RotationMode.Always) {
                Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target, Target.Body));
            }
            return;
        }

        hit(target, axeHit);
    }

    private boolean canSmash() {
        return !mc.player.onGround() && !mc.player.isFallFlying() && mc.player.fallDistance > SMASH_MIN_FALL;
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

    /**
     * True only if the target is blocking AND the shield actually covers us.
     * Vanilla only blocks hits coming from the front: the defender's horizontal view vector
     * has to point toward the attacker (dot product of defender-minus-attacker and view < 0).
     */
    private boolean isShieldCovering(Entity entity) {
        if (!(entity instanceof Player player) || !player.isBlocking()) return false;

        double yawRad = Math.toRadians(player.getYHeadRot());
        double lookX = -Math.sin(yawRad);
        double lookZ = Math.cos(yawRad);

        double dx = player.getX() - mc.player.getX();
        double dz = player.getZ() - mc.player.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4) return true; // standing on top of each other, assume covered

        return (dx / length) * lookX + (dz / length) * lookZ < 0;
    }

    private boolean delayCheck() {
        return mc.player.getAttackStrengthScale(0.5f) >= 1;
    }

    private void hit(Entity target, boolean axeHit) {
        // The attack runs inside the rotation callback so the server always gets the rotation first.
        Runnable action = () -> {
            if (mc.player == null || mc.gameMode == null || !target.isAlive()) return;

            mc.gameMode.attack(mc.player, target);
            SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);

            // Only a short grace period: after it, if the shield is still up and covering us, we retry the axe.
            if (axeHit) shieldBreakTimer = SHIELD_GRACE_TICKS;
        };

        if (rotation.get() == RotationMode.None) {
            action.run();
        } else {
            Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target, Target.Body), action);
        }
    }

    private void stopAttacking() {
        if (!swapped) return;

        if (mc.player != null && swapBack.get() && previousSlot != -1) {
            InvUtils.swap(previousSlot, false);
        }

        // Always clear, even with swap-back off, so a stale slot can't be restored later
        swapped = false;
        previousSlot = -1;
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
