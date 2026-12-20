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
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;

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

    // Lunge mode

    private final SettingGroup sgLunge = settings.createGroup("Lunge");

    private final Setting<Boolean> lungeHoldToRepeat = sgLunge.add(new BoolSetting.Builder()
        .name("hold-to-repeat")
        .description("Keeps lunging while the middle mouse button is held down.")
        .defaultValue(true)
        .visible(this::isLungeMode)
        .build()
    );

    private final Setting<Boolean> lungeRequireEnchant = sgLunge.add(new BoolSetting.Builder()
        .name("require-enchantment")
        .description("Only use spears that have the Lunge enchantment.")
        .defaultValue(true)
        .visible(this::isLungeMode)
        .build()
    );

    private final Setting<Boolean> lungeWaitForCooldown = sgLunge.add(new BoolSetting.Builder()
        .name("wait-for-attack-cooldown")
        .description("Waits until the spear's attack cooldown has finished.")
        .defaultValue(true)
        .visible(this::isLungeMode)
        .build()
    );

    private final Setting<Integer> lungeMinHunger = sgLunge.add(new IntSetting.Builder()
        .name("min-hunger")
        .description("Minimum food level required to lunge, so a lunge can't starve you. Ignored in creative.")
        .defaultValue(7)
        .range(0, 20)
        .sliderRange(0, 20)
        .visible(this::isLungeMode)
        .build()
    );

    private final Setting<CarrierMode> lungeCarrierMode = sgLunge.add(new EnumSetting.Builder<CarrierMode>()
        .name("carrier-mode")
        .description("Which hotbar slot you rest on between lunges. Auto prefers an empty slot, Current stays on your selected slot unless it holds a spear.")
        .defaultValue(CarrierMode.Auto)
        .visible(this::isLungeMode)
        .build()
    );

    private final Setting<Boolean> lungeReturnToOriginal = sgLunge.add(new BoolSetting.Builder()
        .name("return-to-original-slot")
        .description("Goes back to the slot you had selected before lunging once you stop.")
        .defaultValue(true)
        .visible(this::isLungeMode)
        .build()
    );

    public MiddleClickExtra() {
        super(Categories.Player, "middle-click-extra", "Perform various actions when you middle click.");
    }

    private static final int NO_SLOT = -1;

    /** How many ticks a click is remembered while the lunge isn't ready yet (e.g. attack cooldown). */
    private static final int LUNGE_INPUT_BUFFER_TICKS = 3;
    /** Longer buffer used when the session first had to move to the carrier slot, so the click isn't lost meanwhile. */
    private static final int LUNGE_CARRIER_SWITCH_BUFFER_TICKS = 15;
    /** How long the "Lunged" status stays in the info string after a lunge. */
    private static final int LUNGE_STATUS_FLASH_TICKS = 6;

    private boolean isUsing;
    private boolean wasHeld;
    private int itemSlot;
    private int selectedSlot;

    private LungeSession lungeSession; // null when no lunge session is active
    private LungeStatus lungeStatus = LungeStatus.Off;
    private boolean lungeKeyHeld;
    private boolean lungeTapped;
    private int lungeFlashTicks;

    private boolean isLungeMode() {
        return mode.get() == Mode.Lunge;
    }

    /** Modes that use a fixed item via {@link Mode#item}; AddFriend and Lunge don't. */
    private boolean isItemMode() {
        return mode.get() != Mode.AddFriend && mode.get() != Mode.Lunge;
    }

    @Override
    public void onActivate() {
        resetLunge();
    }

    @Override
    public void onDeactivate() {
        stopIfUsing(false);

        // Put the player back on their slot first, then wipe the remaining lunge state.
        if (mc.player != null && mc.level != null) endLungeSession(mc.player.getInventory());
        resetLunge();
    }

    @Override
    public String getInfoString() {
        return isLungeMode() ? lungeStatus.name() : null;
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

    // Lunge logic
    //
    // A middle click starts a "session". While it is active we rest on a "carrier" slot (an empty slot or any slot
    // that isn't a spear, see chooseCarrier) and select the spear only for the single click that performs the lunge,
    // then switch straight back. That way the spear is never left in hand between lunges. The session ends once the
    // key is released and the buffered input is used up, and we return to the slot the player started on.

    private void tickLunge() {
        if (lungeFlashTicks > 0) lungeFlashTicks--;

        boolean tapped = lungeTapped;
        lungeTapped = false;

        if (mc.player == null || mc.level == null) {
            resetLunge();
            return;
        }

        Inventory inv = mc.player.getInventory();

        // Mode switched away from Lunge, or lunging isn't possible right now: clean up (restoring the slot) and stop.
        if (!isLungeMode() || mc.player.isSpectator() || disabledByCreative()) {
            endLungeSession(inv);
            lungeKeyHeld = false;
            lungeStatus = LungeStatus.Off;
            return;
        }

        boolean held = lungeKeyHeld && mc.gui.screen() == null;
        int spearSlot = findSpearSlot(inv);

        if (lungeSession == null) {
            if (!tapped && !held) {
                lungeStatus = lungeFlashTicks > 0 ? LungeStatus.Lunged : evaluateLunge(spearSlot);
                return;
            }

            startLungeSession(inv);
        } else if (tapped) {
            lungeSession.buffered = Math.max(lungeSession.buffered, LUNGE_INPUT_BUFFER_TICKS + 1);
        }

        LungeSession session = lungeSession;

        // Something else (hotbar scroll, another module) moved us off the carrier slot: adopt the new slot and re-pick.
        if (inv.getSelectedSlot() != session.carrierSlot) {
            session.originalSlot = inv.getSelectedSlot();
            session.movedToCarrier = false;
            pickCarrier(inv, session);
        }

        boolean wantsLunge = session.buffered > 0 || (held && lungeHoldToRepeat.get());
        LungeStatus current = evaluateLunge(spearSlot);

        if (wantsLunge && current == LungeStatus.Ready && mc.gui.screen() == null && performLunge(spearSlot)) {
            session.buffered = 0;
            lungeFlashTicks = LUNGE_STATUS_FLASH_TICKS;
            lungeStatus = LungeStatus.Lunged;
        } else {
            if (session.buffered > 0) session.buffered--;
            if (!held && session.buffered <= 0) endLungeSession(inv);
            lungeStatus = lungeFlashTicks > 0 ? LungeStatus.Lunged : current;
        }
    }

    private void startLungeSession(Inventory inv) {
        LungeSession session = new LungeSession(inv.getSelectedSlot());
        lungeSession = session;

        pickCarrier(inv, session);
        session.buffered = (session.movedToCarrier ? LUNGE_CARRIER_SWITCH_BUFFER_TICKS : LUNGE_INPUT_BUFFER_TICKS) + 1;
    }

    /** Ends the active session (if any) and puts the player back on the slot they started on. */
    private void endLungeSession(Inventory inv) {
        LungeSession session = lungeSession;
        if (session == null) return;

        lungeSession = null;

        if (session.movedToCarrier && lungeReturnToOriginal.get() && inv.getSelectedSlot() == session.carrierSlot) {
            lungeSelectSlot(session.originalSlot);
        }
    }

    /** Drops all lunge state. Call {@link #endLungeSession} first if the player's slot needs restoring. */
    private void resetLunge() {
        lungeSession = null;
        lungeStatus = LungeStatus.Off;
        lungeKeyHeld = false;
        lungeTapped = false;
        lungeFlashTicks = 0;
    }

    private void pickCarrier(Inventory inv, LungeSession session) {
        int current = inv.getSelectedSlot();
        session.carrierSlot = chooseCarrier(inv, current);

        if (session.carrierSlot != current) {
            lungeSelectSlot(session.carrierSlot);
            session.movedToCarrier = true;
        }
    }

    private int chooseCarrier(Inventory inv, int current) {
        ItemStack currentStack = inv.getItem(current);
        boolean onSpear = currentStack.is(ItemTags.SPEARS);

        // Already resting on a non-spear slot and either the user wants to stay there or there's nothing to move.
        if (!onSpear && (lungeCarrierMode.get() == CarrierMode.Current || currentStack.isEmpty())) return current;

        int slot = findCarrierSlot(inv, true);
        if (slot != NO_SLOT) return slot;

        if (!onSpear) return current;

        slot = findCarrierSlot(inv, false);
        return slot != NO_SLOT ? slot : current;
    }

    /** First hotbar slot that is empty ({@code emptyOnly}) or at least doesn't hold a spear. */
    private static int findCarrierSlot(Inventory inv, boolean emptyOnly) {
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (emptyOnly ? stack.isEmpty() : !stack.is(ItemTags.SPEARS)) return slot;
        }

        return NO_SLOT;
    }

    /** Hotbar slot of the best usable spear (highest Lunge level), or {@link #NO_SLOT}. */
    private int findSpearSlot(Inventory inv) {
        int bestSlot = NO_SLOT;
        int bestLevel = -1;

        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!stack.is(ItemTags.SPEARS)) continue;

            int level = Utils.getEnchantmentLevel(stack, Enchantments.LUNGE);
            if (lungeRequireEnchant.get() && level <= 0) continue;

            if (level > bestLevel) {
                bestLevel = level;
                bestSlot = slot;
            }
        }

        return bestSlot;
    }

    private LungeStatus evaluateLunge(int spearSlot) {
        if (spearSlot == NO_SLOT) return LungeStatus.NoSpear;

        Player player = mc.player;

        // Creative doesn't use up hunger. This only matters when "disable-in-creative" is off, otherwise we never get here.
        if (!player.getAbilities().instabuild && player.getFoodData().getFoodLevel() < lungeMinHunger.get()) {
            return LungeStatus.Hungry;
        }

        if (lungeWaitForCooldown.get() && player.cannotAttackWithItem(player.getInventory().getItem(spearSlot), 0)) {
            return LungeStatus.Cooldown;
        }

        return LungeStatus.Ready;
    }

    /** Selects the spear, performs the attack click and goes straight back to the slot we were resting on. */
    private boolean performLunge(int spearSlot) {
        if (mc.gameMode == null || mc.getConnection() == null || mc.hitResult == null) return false;
        if (mc.player.isUsingItem() && mc.player.getUsedItemHand() == InteractionHand.MAIN_HAND) return false;

        int restSlot = mc.player.getInventory().getSelectedSlot();
        boolean swapped = spearSlot != restSlot;

        if (swapped) lungeSelectSlot(spearSlot);

        try {
            Utils.leftClick();
        } finally {
            // Never leave the player holding the spear, even if the click throws.
            if (swapped) lungeSelectSlot(restSlot);
        }

        return true;
    }

    private void lungeSelectSlot(int slot) {
        InvUtils.swap(slot, false);
    }

    private static class LungeSession {
        int originalSlot;                // slot selected when the session started (restored at the end)
        int carrierSlot = NO_SLOT;       // slot we rest on between lunges
        boolean movedToCarrier;          // whether we had to leave originalSlot to get onto the carrier
        int buffered;                    // ticks the pending click stays valid while waiting for a lunge

        LungeSession(int originalSlot) {
            this.originalSlot = originalSlot;
        }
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
        Auto,
        Current
    }

    public enum LungeStatus {
        Off,
        NoSpear,
        Hungry,
        Cooldown,
        Ready,
        Lunged
    }
}
