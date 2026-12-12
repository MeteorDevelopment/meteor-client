/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.player;

import meteordevelopment.meteorclient.events.entity.player.FinishUsingItemEvent;
import meteordevelopment.meteorclient.events.entity.player.StoppedUsingItemEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friend;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.EntityHitResult;

import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE;

public class MiddleClickExtra extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Which item to use when you middle click.")
        .defaultValue(Mode.Pearl)
        .build()
    );

    private final Setting<Boolean> message = sgGeneral.add(new BoolSetting.Builder()
        .name("send-message")
        .description("Sends a message when you add a player as a friend.")
        .defaultValue(false)
        .visible(() -> mode.get() == Mode.AddFriend)
        .build()
    );

    private final Setting<String> friendMessage = sgGeneral.add(new StringSetting.Builder()
        .name("message-to-send")
        .description("Message to send when you add a player as a friend (use %player for the player's name)")
        .defaultValue("/msg %player I just friended you on Meteor.")
        .visible(() -> mode.get() == Mode.AddFriend)
        .build()
    );

    private final Setting<Boolean> quickSwap = sgGeneral.add(new BoolSetting.Builder()
        .name("quick-swap")
        .description("Allows you to use items in your inventory by simulating hotbar key presses. May get flagged by anticheats.")
        .defaultValue(false)
        .visible(this::isItemMode)
        .build()
    );

    private final Setting<Boolean> swapBack = sgGeneral.add(new BoolSetting.Builder()
        .name("swap-back")
        .description("Swap back to your original slot when you finish using an item.")
        .defaultValue(false)
        .visible(() -> isItemMode() && !quickSwap.get())
        .build()
    );

    private final Setting<Boolean> disableInCreative = sgGeneral.add(new BoolSetting.Builder()
        .name("disable-in-creative")
        .description("Middle click action is disabled in Creative mode.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> notify = sgGeneral.add(new BoolSetting.Builder()
        .name("notify")
        .description("Notifies you when you do not have the specified item in your hotbar.")
        .defaultValue(true)
        .visible(this::isItemMode)
        .build()
    );

    // Lunge mode settings

    private final Setting<Boolean> lungeHoldToRepeat = sgGeneral.add(new BoolSetting.Builder()
        .name("lunge-hold-to-repeat")
        .description("Keeps lunging while the middle mouse button is held down.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Boolean> lungeRequireEnchant = sgGeneral.add(new BoolSetting.Builder()
        .name("lunge-require-enchantment")
        .description("Only use spears that have the Lunge enchantment.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Boolean> lungeWaitForCooldown = sgGeneral.add(new BoolSetting.Builder()
        .name("lunge-wait-for-attack-cooldown")
        .description("Waits until the spear's attack cooldown has finished.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Integer> lungeMinHunger = sgGeneral.add(new IntSetting.Builder()
        .name("lunge-min-hunger")
        .description("Minimum food level required to lunge (ignored in creative).")
        .defaultValue(7)
        .range(0, 20)
        .sliderRange(0, 20)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<CarrierMode> lungeCarrierMode = sgGeneral.add(new EnumSetting.Builder<CarrierMode>()
        .name("lunge-carrier-mode")
        .description("Which slot the lunge is performed from.")
        .defaultValue(CarrierMode.Fastest)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Integer> lungeCarrierSlot = sgGeneral.add(new IntSetting.Builder()
        .name("lunge-carrier-slot")
        .description("Fixed carrier hotbar slot (1-9). 0 = automatic.")
        .defaultValue(0)
        .range(0, 9)
        .sliderRange(0, 9)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Integer> lungeFixedSpearSlot = sgGeneral.add(new IntSetting.Builder()
        .name("lunge-fixed-spear-slot")
        .description("Fixed hotbar slot of the spear (1-9). 0 = automatic (highest Lunge level).")
        .defaultValue(0)
        .range(0, 9)
        .sliderRange(0, 9)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Boolean> lungeReturnToOriginal = sgGeneral.add(new BoolSetting.Builder()
        .name("lunge-return-to-original-item")
        .description("Returns to the slot you had selected before the lunge session started.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Integer> lungeMinInterval = sgGeneral.add(new IntSetting.Builder()
        .name("lunge-min-repeat-interval")
        .description("Minimum ticks between two lunges.")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 40)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Integer> lungeInputBuffer = sgGeneral.add(new IntSetting.Builder()
        .name("lunge-input-buffer")
        .description("How many ticks a click is remembered while waiting for a lunge.")
        .defaultValue(3)
        .range(0, 20)
        .sliderRange(0, 20)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Integer> lungeSwapBackDelay = sgGeneral.add(new IntSetting.Builder()
        .name("lunge-swap-back-delay")
        .description("Ticks to wait before swapping back from the spear to the carrier slot.")
        .defaultValue(0)
        .range(0, 20)
        .sliderRange(0, 20)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    private final Setting<Integer> lungeSwitchTimeout = sgGeneral.add(new IntSetting.Builder()
        .name("lunge-switch-timeout")
        .description("How long a click stays buffered after switching to the carrier slot.")
        .defaultValue(15)
        .range(1, 60)
        .sliderRange(1, 60)
        .visible(() -> mode.get() == Mode.Lunge)
        .build()
    );

    public MiddleClickExtra() {
        super(Categories.Player, "middle-click-extra", "Perform various actions when you middle click.");
    }

    private boolean isUsing;
    private boolean wasHeld;
    private int itemSlot;
    private int selectedSlot;

    // Lunge state
    private LungeStatus lungeStatus = LungeStatus.Ready;
    private boolean lungeKeyHeld;
    private boolean lungeTapped;
    private int lungeSpearSlot = -1;
    private boolean lungeSession;
    private int lungeOriginalSlot = -1;
    private int lungeCarrier = -1;
    private boolean lungeMovedToCarrier;
    private int lungeBuffered;
    private int lungeTicksSince = 1000;
    private int lungeFlashTicks;
    private int lungeRevertSlot = -1;
    private int lungeRevertTicks;

    private boolean isItemMode() {
        return mode.get() != Mode.AddFriend && mode.get() != Mode.Lunge;
    }

    @Override
    public void onActivate() {
        resetLunge();
        lungeKeyHeld = false;
        lungeTapped = false;
        lungeStatus = LungeStatus.Off;
        lungeTicksSince = 1000;
    }

    @Override
    public void onDeactivate() {
        stopIfUsing(false);
        if (mc.player != null && mc.level != null) {
            Inventory inv = mc.player.getInventory();
            completePendingLungeRevert(inv);
            endLungeSession(inv);
        }

        resetLunge();
        lungeKeyHeld = false;
        lungeTapped = false;
        lungeStatus = LungeStatus.Off;
    }

    @Override
    public String getInfoString() {
        return mode.get() == Mode.Lunge ? lungeStatus.name() : null;
    }

    @EventHandler
    private void onMouseClick(MouseClickEvent event) {
        if (event.button() == MOUSE_BUTTON_MIDDLE && event.action == KeyAction.Release) {
            lungeKeyHeld = false;
            return;
        }

        if (event.action != KeyAction.Press || event.button() != MOUSE_BUTTON_MIDDLE || mc.gui.screen() != null)
            return;

        if (disabledByCreative()) return;

        if (mode.get() == Mode.Lunge) {
            lungeKeyHeld = true;
            lungeTapped = true;
            return;
        }

        if (mode.get() == Mode.AddFriend) {
            if (mc.crosshairPickEntity == null) return;
            if (!(mc.crosshairPickEntity instanceof Player player)) return;

            if (!Friends.get().isFriend(player)) {
                Friends.get().add(new Friend(player));
                info("Added %s to friends", player.getName().getString());
                if (message.get()) {
                    String messageNotify = friendMessage.get().replace("%player", player.getName().getString());
                    ChatUtils.sendPlayerMsg(messageNotify);
                }

            } else {
                Friends.get().remove(Friends.get().get(player));
                info("Removed %s from friends", player.getName().getString());
            }

            return;
        }

        FindItemResult result = InvUtils.find(mode.get().item);
        if (!result.found() || !result.isHotbar() && !quickSwap.get()) {
            if (notify.get()) warning("Unable to find specified item.");
            return;
        }

        selectedSlot = mc.player.getInventory().getSelectedSlot();
        itemSlot = result.slot();
        wasHeld = result.isMainHand();

        if (!wasHeld) {
            if (!quickSwap.get()) InvUtils.swap(result.slot(), swapBack.get());
            else InvUtils.quickSwap().fromId(selectedSlot).to(itemSlot);
        }

        if (mode.get().immediate) {
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            swapBack(false);
        } else {
            mc.options.keyUse.setDown(true);
            isUsing = true;
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        tickLunge();

        if (!isUsing) return;
        boolean pressed = true;

        if (mc.player.getMainHandItem().getItem() instanceof BowItem) {
            pressed = BowItem.getPowerForTime(mc.player.getTicksUsingItem()) < 1;
        }

        mc.options.keyUse.setDown(pressed);
    }

    @EventHandler
    private void onPacketSendEvent(PacketEvent.Send event) {
        if (event.packet instanceof ServerboundSetCarriedItemPacket) {
            stopIfUsing(true);
        }
    }

    @EventHandler
    private void onStoppedUsingItem(StoppedUsingItemEvent event) {
        stopIfUsing(false);
    }

    @EventHandler
    private void onFinishUsingItem(FinishUsingItemEvent event) {
        stopIfUsing(false);
    }

    private void stopIfUsing(boolean wasCancelled) {
        if (isUsing) {
            swapBack(wasCancelled);
            mc.options.keyUse.setDown(false);
            isUsing = false;
        }
    }

    void swapBack(boolean wasCancelled) {
        if (wasHeld) return;

        if (quickSwap.get()) {
            InvUtils.quickSwap().fromId(selectedSlot).to(itemSlot);
        } else {
            if (!swapBack.get() || wasCancelled) return;
            InvUtils.swapBack();
        }
    }

    private boolean disabledByCreative() {
        if (mc.player == null) return false;

        return disableInCreative.get() && mc.player.gameMode() == GameType.CREATIVE;
    }


    private void tickLunge() {
        lungeTicksSince++;
        if (lungeFlashTicks > 0) lungeFlashTicks--;

        boolean tapped = lungeTapped;
        lungeTapped = false;

        if (mc.player == null || mc.level == null) {
            resetLunge();
            lungeKeyHeld = false;
            lungeTapped = false;
            lungeStatus = LungeStatus.Off;
            return;
        }

        Inventory inv = mc.player.getInventory();

        // Mode was switched away from Lunge: finish any pending swap before cleaning up.
        if (mode.get() != Mode.Lunge) {
            completePendingLungeRevert(inv);
            endLungeSession(inv);
            lungeKeyHeld = false;
            lungeTapped = false;
            lungeStatus = LungeStatus.Off;
            return;
        }

        boolean held = lungeKeyHeld && mc.gui.screen() == null;

        tickLungeRevert(inv);
        refreshSpear(inv);

        if (mc.player.isSpectator()) {
            completePendingLungeRevert(inv);
            endLungeSession(inv);
            lungeStatus = LungeStatus.Off;
            return;
        }

        if (!lungeSession) {
            if (tapped || held) startLungeSession(inv);
        } else if (tapped) {
            lungeBuffered = Math.max(lungeBuffered, lungeInputBuffer.get() + 1);
        }

        if (!lungeSession) {
            lungeStatus = lungeFlashTicks > 0 ? LungeStatus.Lunged : evaluateLunge();
            return;
        }

        // Stay on the carrier slot for the whole session
        if (lungeRevertSlot < 0 && inv.getSelectedSlot() != lungeCarrier) {
            lungeOriginalSlot = inv.getSelectedSlot();
            lungeMovedToCarrier = false;
            pickCarrier(inv);
        }

        boolean wantsLunge = lungeBuffered > 0 || (held && lungeHoldToRepeat.get());
        LungeStatus now = evaluateLunge();

        if (wantsLunge && now == LungeStatus.Ready && mc.gui.screen() == null && lungeTicksSince > 0 && performLungeSwap()) {
            lungeTicksSince = 0;
            lungeBuffered = 0;
            lungeFlashTicks = 6;
            lungeStatus = LungeStatus.Lunged;
        } else {
            if (lungeBuffered > 0) lungeBuffered--;
            if (!held && lungeBuffered <= 0 && lungeRevertSlot < 0) endLungeSession(inv);
            lungeStatus = lungeFlashTicks > 0 ? LungeStatus.Lunged : now;
        }
    }

    private void startLungeSession(Inventory inv) {
        lungeSession = true;
        lungeOriginalSlot = inv.getSelectedSlot();
        lungeMovedToCarrier = false;
        pickCarrier(inv);
        lungeBuffered = (lungeMovedToCarrier ? lungeSwitchTimeout.get() : lungeInputBuffer.get()) + 1;
    }

    private void pickCarrier(Inventory inv) {
        int current = inv.getSelectedSlot();
        lungeCarrier = chooseCarrier(inv, current);

        if (lungeCarrier != current) {
            lungeSelectSlot(lungeCarrier);
            lungeMovedToCarrier = true;
        }
    }

    private int chooseCarrier(Inventory inv, int current) {
        int fixed = lungeCarrierSlot.get() - 1;
        if (fixed >= 0 && !isSpear(inv.getItem(fixed))) return fixed;

        boolean currentIsSpear = isSpear(inv.getItem(current));
        if (lungeCarrierMode.get() == CarrierMode.Current && !currentIsSpear) return current;
        if (!currentIsSpear && inv.getItem(current).isEmpty()) return current;

        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (inv.getItem(slot).isEmpty()) return slot;
        }

        if (!currentIsSpear) return current;

        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (!isSpear(inv.getItem(slot))) return slot;
        }

        return current;
    }

    private void tickLungeRevert(Inventory inv) {
        if (lungeRevertSlot < 0) return;

        // Do not overwrite a slot change made by the player during the delay.
        if (inv.getSelectedSlot() != lungeSpearSlot) {
            lungeRevertSlot = -1;
            lungeRevertTicks = 0;
            return;
        }

        if (--lungeRevertTicks <= 0) completePendingLungeRevert(inv);
    }

    private void completePendingLungeRevert(Inventory inv) {
        if (lungeRevertSlot < 0) return;

        int slot = lungeRevertSlot;
        boolean stillOnLungeSpear = inv.getSelectedSlot() == lungeSpearSlot;

        lungeRevertSlot = -1;
        lungeRevertTicks = 0;

        // Only perform the delayed swap if the player has not selected another slot.
        if (stillOnLungeSpear) lungeSelectSlot(slot);
    }

    private void endLungeSession(Inventory inv) {
        if (!lungeSession || lungeRevertSlot >= 0) return;

        if (lungeMovedToCarrier && lungeReturnToOriginal.get()
            && lungeOriginalSlot >= 0 && inv.getSelectedSlot() == lungeCarrier) {
            lungeSelectSlot(lungeOriginalSlot);
        }

        resetLunge();
    }

    private void resetLunge() {
        lungeSession = false;
        lungeOriginalSlot = -1;
        lungeCarrier = -1;
        lungeMovedToCarrier = false;
        lungeBuffered = 0;
        lungeRevertSlot = -1;
        lungeRevertTicks = 0;
    }

    private void refreshSpear(Inventory inv) {
        lungeSpearSlot = -1;

        int fixed = lungeFixedSpearSlot.get() - 1;
        if (fixed >= 0) {
            ItemStack stack = inv.getItem(fixed);
            if (isSpear(stack) && (!lungeRequireEnchant.get() || lungeLevel(stack) > 0)) lungeSpearSlot = fixed;
            return;
        }

        int bestLevel = -1;
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!isSpear(stack)) continue;

            int lvl = lungeLevel(stack);
            if ((!lungeRequireEnchant.get() || lvl > 0) && lvl > bestLevel) {
                bestLevel = lvl;
                lungeSpearSlot = slot;
            }
        }
    }

    private static boolean isSpear(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ItemTags.SPEARS);
    }

    private static int lungeLevel(ItemStack stack) {
        if (stack.isEmpty()) return 0;

        ItemEnchantments enchants = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        for (Holder<Enchantment> entry : enchants.keySet()) {
            if (entry.is(Enchantments.LUNGE)) return enchants.getLevel(entry);
        }

        return 0;
    }

    private LungeStatus evaluateLunge() {
        if (lungeSpearSlot < 0) return LungeStatus.NoSpear;
        if (mc.player.isInWater() || mc.player.getVehicle() != null || mc.player.isFallFlying()) return LungeStatus.Unavailable;

        // The vanilla Lunge enchantment itself requires at least 7 food points.
        int requiredFood = Math.max(7, lungeMinHunger.get());
        if (mc.player.getFoodData().getFoodLevel() < requiredFood && !mc.player.getAbilities().instabuild) return LungeStatus.Hungry;
        if (lungeTicksSince < lungeMinInterval.get()) return LungeStatus.Cooldown;
        if (lungeWaitForCooldown.get() && mc.player.cannotAttackWithItem(mc.player.getInventory().getItem(lungeSpearSlot), 0)) return LungeStatus.Cooldown;
        return LungeStatus.Ready;
    }

    private boolean performLungeSwap() {
        if (mc.gameMode == null || mc.getConnection() == null) return false;
        if (!(mc.hitResult instanceof EntityHitResult)) return false;
        if (mc.player.isUsingItem() && mc.player.getUsedItemHand() == InteractionHand.MAIN_HAND) return false;
        if (lungeRevertSlot >= 0) return false;

        Inventory inv = mc.player.getInventory();
        int parkSlot = inv.getSelectedSlot();
        int target = lungeSpearSlot;
        boolean swapped = target != parkSlot;

        try {
            if (swapped) lungeSelectSlot(target);

            Utils.leftClick();

            if (swapped) {
                if (lungeSwapBackDelay.get() <= 0) {
                    lungeSelectSlot(parkSlot);
                } else {
                    lungeRevertSlot = parkSlot;
                    lungeRevertTicks = lungeSwapBackDelay.get();
                }
            }

            return true;
        } catch (Throwable t) {
            error("Lunge swap failed: %s", t.getMessage());
            if (swapped && lungeRevertSlot < 0) lungeSelectSlot(parkSlot);
            return false;
        }
    }

    private void lungeSelectSlot(int slot) {
        InvUtils.swap(slot, false);
    }

    public enum Mode {
        Pearl(Items.ENDER_PEARL, true),
        XP(Items.EXPERIENCE_BOTTLE, true),
        Rocket(Items.FIREWORK_ROCKET, true),
        WindCharge(Items.WIND_CHARGE, true),

        Bow(Items.BOW, false),
        Gap(Items.GOLDEN_APPLE, false),
        EGap(Items.ENCHANTED_GOLDEN_APPLE, false),
        Chorus(Items.CHORUS_FRUIT, false),

        Lunge(null, true),
        AddFriend(null, true);

        private final Item item;
        private final boolean immediate;

        Mode(Item item, boolean immediate) {
            this.item = item;
            this.immediate = immediate;
        }
    }

    public enum CarrierMode {
        Fastest,
        Current
    }

    public enum LungeStatus {
        Off,
        NoSpear,
        Unavailable,
        Hungry,
        Cooldown,
        Ready,
        Lunged
    }
}
