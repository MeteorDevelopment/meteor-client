/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.player;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.ListMode;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.List;

public class AntiBreak extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgFilter = settings.createGroup("Filter");

    // General

    private final Setting<ThresholdMode> mode = sgGeneral.add(new EnumSetting.Builder<ThresholdMode>()
        .name("mode")
        .description("How durability threshold is measured.")
        .defaultValue(ThresholdMode.Durability)
        .build()
    );

    private final Setting<Integer> durability = sgGeneral.add(new IntSetting.Builder()
        .name("durability")
        .description("Stop using the held item when remaining durability is at or below this value.")
        .defaultValue(5)
        .min(1)
        .sliderRange(1, 100)
        .visible(() -> mode.get() == ThresholdMode.Durability)
        .build()
    );

    private final Setting<Integer> percentage = sgGeneral.add(new IntSetting.Builder()
        .name("percentage")
        .description("Stop using the held item when remaining durability percentage is at or below this value.")
        .defaultValue(10)
        .range(1, 100)
        .sliderRange(1, 100)
        .visible(() -> mode.get() == ThresholdMode.Percentage)
        .build()
    );

    private final Setting<Boolean> swapSlot = sgGeneral.add(new BoolSetting.Builder()
        .name("swap-slot")
        .description("Automatically switch to a safe hotbar slot using a carried-item packet when the held item is about to break.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> cancelSwing = sgGeneral.add(new BoolSetting.Builder()
        .name("cancel-swing")
        .description("Cancel the arm swing packet paired with a blocked action.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> notify = sgGeneral.add(new BoolSetting.Builder()
        .name("notify")
        .description("Send a chat warning when an item is prevented from breaking.")
        .defaultValue(true)
        .build()
    );

    // Filter

    private final Setting<ListMode> listMode = sgFilter.add(new EnumSetting.Builder<ListMode>()
        .name("list-mode")
        .description("Selection mode for which damageable items to protect.")
        .defaultValue(ListMode.Blacklist)
        .build()
    );

    private final Setting<List<Item>> whitelist = sgFilter.add(new ItemListSetting.Builder()
        .name("whitelist")
        .description("Items to protect from breaking.")
        .visible(() -> listMode.get() == ListMode.Whitelist)
        .filter(AntiBreak::isDamageable)
        .build()
    );

    private final Setting<List<Item>> blacklist = sgFilter.add(new ItemListSetting.Builder()
        .name("blacklist")
        .description("Items to ignore.")
        .visible(() -> listMode.get() == ListMode.Blacklist)
        .filter(AntiBreak::isDamageable)
        .build()
    );

    private @Nullable BlockPos breakingPos;
    private @Nullable Direction breakingDir;
    private boolean cancelNextSwing;
    private long lastNotifyTime;

    public AntiBreak() {
        super(Categories.Player, "anti-break", "Automatically stops using your held item if it is about to break using player packets.");
    }

    @Override
    public void onActivate() {
        resetState();
    }

    @Override
    public void onDeactivate() {
        resetState();
    }

    private void resetState() {
        breakingPos = null;
        breakingDir = null;
        cancelNextSwing = false;
        lastNotifyTime = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        cancelNextSwing = false;

        if (mc.player == null || mc.level == null || mc.getConnection() == null || mc.player.isCreative()) return;

        // If durability dropped below threshold mid-break, abort mining with a player action packet
        if (breakingPos != null && breakingDir != null && shouldProtect(mc.player.getMainHandItem())) {
            mc.getConnection().send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,
                breakingPos,
                breakingDir
            ));
            breakingPos = null;
            breakingDir = null;
            onProtected(mc.player.getMainHandItem(), InteractionHand.MAIN_HAND);
        }

        // If durability dropped below threshold while continuously using an item, cancel usage with a player action packet
        if (mc.player.isUsingItem()) {
            ItemStack useItem = mc.player.getUseItem();
            if (shouldProtect(useItem)) {
                InteractionHand usedHand = mc.player.getUsedItemHand();
                mc.getConnection().send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.CANCEL_USE_ITEM,
                    BlockPos.ZERO,
                    Direction.DOWN
                ));
                mc.player.stopUsingItem();
                onProtected(useItem, usedHand);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onSendPacket(PacketEvent.Send event) {
        if (mc.player == null || mc.level == null || mc.player.isCreative()) return;

        switch (event.packet) {
            case ServerboundPlayerActionPacket packet -> handlePlayerAction(event, packet);
            case ServerboundAttackPacket _ -> {
                ItemStack mainHand = mc.player.getMainHandItem();
                if (shouldProtect(mainHand)) {
                    blockAction(event, mainHand, InteractionHand.MAIN_HAND);
                }
            }
            case ServerboundInteractPacket packet -> {
                InteractionHand hand = packet.hand();
                ItemStack stack = mc.player.getItemInHand(hand);
                if (shouldProtect(stack)) {
                    blockAction(event, stack, hand);
                }
            }
            case ServerboundUseItemOnPacket packet -> {
                InteractionHand hand = packet.hand();
                ItemStack stack = mc.player.getItemInHand(hand);
                if (shouldProtect(stack)) {
                    blockAction(event, stack, hand);
                }
            }
            case ServerboundUseItemPacket packet -> {
                InteractionHand hand = packet.hand();
                ItemStack stack = mc.player.getItemInHand(hand);
                if (shouldProtect(stack)) {
                    blockAction(event, stack, hand);
                }
            }
            case ServerboundPunchPacket _ -> {
                if (cancelNextSwing) {
                    cancelNextSwing = false;
                    if (cancelSwing.get()) event.cancel();
                }
            }
            case ServerboundSetCarriedItemPacket _ -> {
                breakingPos = null;
                breakingDir = null;
            }
            default -> {}
        }
    }

    private void handlePlayerAction(PacketEvent.Send event, ServerboundPlayerActionPacket packet) {
        if (mc.player == null) return;

        switch (packet.getAction()) {
            case START_DESTROY_BLOCK -> {
                ItemStack mainHand = mc.player.getMainHandItem();
                if (shouldProtect(mainHand)) {
                    breakingPos = null;
                    breakingDir = null;
                    blockAction(event, mainHand, InteractionHand.MAIN_HAND);
                } else {
                    breakingPos = packet.getPos();
                    breakingDir = packet.getDirection();
                }
            }
            case CHANGE_DESTROY_DIRECTION -> {
                ItemStack mainHand = mc.player.getMainHandItem();
                if (shouldProtect(mainHand)) {
                    event.cancel();
                } else {
                    breakingPos = packet.getPos();
                    breakingDir = packet.getDirection();
                }
            }
            case STOP_DESTROY_BLOCK -> {
                breakingPos = null;
                breakingDir = null;
                ItemStack mainHand = mc.player.getMainHandItem();
                if (shouldProtect(mainHand)) {
                    event.cancel();
                    event.sendSilently(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,
                        packet.getPos(),
                        packet.getDirection()
                    ));
                    cancelNextSwing = true;
                    onProtected(mainHand, InteractionHand.MAIN_HAND);
                }
            }
            case ABORT_DESTROY_BLOCK -> {
                breakingPos = null;
                breakingDir = null;
            }
            case RELEASE_USE_ITEM -> {
                if (mc.player.isUsingItem()) {
                    ItemStack useItem = mc.player.getUseItem();
                    if (shouldProtect(useItem)) {
                        InteractionHand usedHand = mc.player.getUsedItemHand();
                        event.cancel();
                        event.sendSilently(new ServerboundPlayerActionPacket(
                            ServerboundPlayerActionPacket.Action.CANCEL_USE_ITEM,
                            BlockPos.ZERO,
                            Direction.DOWN
                        ));
                        onProtected(useItem, usedHand);
                    }
                }
            }
            case STAB -> {
                ItemStack mainHand = mc.player.getMainHandItem();
                if (shouldProtect(mainHand)) {
                    blockAction(event, mainHand, InteractionHand.MAIN_HAND);
                }
            }
            default -> {}
        }
    }

    private void blockAction(PacketEvent.Send event, ItemStack stack, InteractionHand hand) {
        event.cancel();
        cancelNextSwing = true;
        onProtected(stack, hand);
    }

    private void onProtected(ItemStack stack, InteractionHand hand) {
        if (hand == InteractionHand.MAIN_HAND && swapSlot.get()) {
            swapToSafeSlot();
        }

        if (notify.get()) {
            long now = System.currentTimeMillis();
            if (now - lastNotifyTime >= 2000L) {
                lastNotifyTime = now;
                int remaining = stack.getMaxDamage() - stack.getDamageValue();
                warning("Stopped using %s (%d/%d durability left).", stack.getHoverName().getString(), remaining, stack.getMaxDamage());
            }
        }
    }

    private void swapToSafeSlot() {
        if (mc.player == null || mc.getConnection() == null) return;

        int currentSlot = mc.player.getInventory().getSelectedSlot();
        int safeSlot = -1;

        for (int i = 0; i < 9; i++) {
            if (i == currentSlot) continue;
            ItemStack candidate = mc.player.getInventory().getItem(i);
            if (!shouldProtect(candidate)) {
                safeSlot = i;
                if (candidate.isEmpty()) break;
            }
        }

        if (safeSlot != -1) {
            mc.player.getInventory().setSelectedSlot(safeSlot);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(safeSlot));
            breakingPos = null;
            breakingDir = null;
        }
    }

    private boolean shouldProtect(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageableItem()) return false;

        boolean inList = (listMode.get() == ListMode.Whitelist ? whitelist.get() : blacklist.get()).contains(stack.getItem());
        if (!listMode.get().allows(inList)) return false;

        int maxDamage = stack.getMaxDamage();
        if (maxDamage <= 0) return false;

        int remaining = maxDamage - stack.getDamageValue();
        return switch (mode.get()) {
            case Durability -> remaining <= durability.get();
            case Percentage -> (remaining * 100.0 / maxDamage) <= percentage.get();
        };
    }

    private static boolean isDamageable(Item item) {
        return item.getDefaultInstance().isDamageableItem();
    }

    public enum ThresholdMode {
        Durability,
        Percentage
    }
}
