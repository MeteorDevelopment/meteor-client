/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.player;

import meteordevelopment.meteorclient.mixininterface.IMultiPlayerGameMode;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Range;

import java.util.function.Predicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Util class for dealing inventories and the items in them.
 * See {@link SlotUtils} for details on how slots are referenced.
 */
public class InvUtils {
    private static final Action ACTION = new Action();
    public static int previousSlot = -1;

    private InvUtils() {
    }

    // Predicates

    private static Predicate<ItemStack> isOneOf(Item... items) {
        return itemStack -> {
            for (var item : items) if (itemStack.is(item)) return true;
            return false;
        };
    }

    public static boolean testInMainHand(Predicate<ItemStack> predicate) {
        return predicate.test(mc.player.getMainHandItem());
    }

    public static boolean testInMainHand(Item... items) {
        return testInMainHand(isOneOf(items));
    }

    public static boolean testInOffHand(Predicate<ItemStack> predicate) {
        return predicate.test(mc.player.getOffhandItem());
    }

    public static boolean testInOffHand(Item... items) {
        return testInOffHand(isOneOf(items));
    }

    public static boolean testInHands(Predicate<ItemStack> predicate) {
        return testInMainHand(predicate) || testInOffHand(predicate);
    }

    public static boolean testInHands(Item... items) {
        return testInMainHand(items) || testInOffHand(items);
    }

    public static boolean testInHotbar(Predicate<ItemStack> predicate) {
        if (testInHands(predicate)) return true;

        for (int i = SlotUtils.HOTBAR_START; i <= SlotUtils.HOTBAR_END; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (predicate.test(stack)) return true;
        }

        return false;
    }

    public static boolean testInHotbar(Item... items) {
        return testInHotbar(isOneOf(items));
    }

    // Finding items

    public static FindItemResult findEmpty() {
        return find(ItemStack::isEmpty);
    }

    public static FindItemResult findInHotbar(Item... items) {
        return findInHotbar(isOneOf(items));
    }

    public static FindItemResult findInHotbar(Predicate<ItemStack> isGood) {
        if (testInOffHand(isGood)) {
            return new FindItemResult(SlotUtils.OFFHAND, mc.player.getOffhandItem().getCount());
        }

        if (testInMainHand(isGood)) {
            return new FindItemResult(mc.player.getInventory().getSelectedSlot(), mc.player.getMainHandItem().getCount());
        }

        return find(isGood, 0, 8);
    }

    public static FindItemResult find(Item... items) {
        return find(isOneOf(items));
    }

    public static FindItemResult find(Predicate<ItemStack> isGood) {
        if (mc.player == null) return new FindItemResult(0, 0);
        return find(isGood, 0, mc.player.getInventory().getContainerSize());
    }

    public static FindItemResult find(Predicate<ItemStack> isGood, int start, int end) {
        if (mc.player == null) return new FindItemResult(0, 0);

        int slot = -1, count = 0;

        for (int i = start; i <= end; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);

            if (isGood.test(stack)) {
                if (slot == -1) slot = i;
                count += stack.getCount();
            }
        }

        return new FindItemResult(slot, count);
    }

    public static FindItemResult findFastestTool(BlockState state) {
        float bestScore = 1;
        int slot = -1;

        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isCorrectToolForDrops(state)) continue;

            float score = stack.getDestroySpeed(state);
            if (score > bestScore) {
                bestScore = score;
                slot = i;
            }
        }

        return new FindItemResult(slot, 1);
    }

    // Interactions

    public static boolean swap(int slot, boolean swapBack) {
        if (slot == SlotUtils.OFFHAND) return true;
        if (slot < 0 || slot > 8) return false;
        if (swapBack && previousSlot == -1) previousSlot = mc.player.getInventory().getSelectedSlot();
        else if (!swapBack) previousSlot = -1;

        mc.player.getInventory().setSelectedSlot(slot);
        ((IMultiPlayerGameMode) mc.gameMode).meteor$syncSelected();
        return true;
    }

    /**
     * Runs an action synchronously with a temporary hotbar selection.
     * The selected slot and any pending deferred swap-back are restored even if the action throws.
     *
     * @return Whether the action could be run. Exceptions thrown by the action are propagated.
     */
    public static boolean withSlot(int slot, Runnable action) {
        if (mc.player == null || mc.gameMode == null || slot < 0 || slot > 8 || action == null) return false;

        var player = mc.player;
        var gameMode = mc.gameMode;
        int selectedSlot = player.getInventory().getSelectedSlot();
        int savedPreviousSlot = previousSlot;
        Throwable failure = null;

        try {
            if (selectedSlot != slot) {
                player.getInventory().setSelectedSlot(slot);
                if (mc.player == player && mc.gameMode == gameMode) {
                    ((IMultiPlayerGameMode) gameMode).meteor$syncSelected();
                }
            }

            action.run();
        } catch (RuntimeException | Error exception) {
            failure = exception;
            throw exception;
        } finally {
            try {
                if (player.getInventory().getSelectedSlot() != selectedSlot) {
                    player.getInventory().setSelectedSlot(selectedSlot);
                    if (mc.player == player && mc.gameMode == gameMode) {
                        try {
                            ((IMultiPlayerGameMode) gameMode).meteor$syncSelected();
                        } catch (RuntimeException | Error syncException) {
                            if (failure != null) failure.addSuppressed(syncException);
                            else throw syncException;
                        }
                    }
                }
            } finally {
                previousSlot = savedPreviousSlot;
            }
        }

        return true;
    }

    public static boolean swapBack() {
        if (previousSlot == -1) return false;

        boolean return_ = swap(previousSlot, false);
        previousSlot = -1;
        return return_;
    }

    public static Action move() {
        ACTION.type = ContainerInput.PICKUP;
        ACTION.two = true;
        return ACTION;
    }

    public static Action click() {
        ACTION.type = ContainerInput.PICKUP;
        return ACTION;
    }

    /**
     * When writing code with quickSwap, both to and from should provide the ID of a slot, not the index.
     * From should be the slot in the hotbar, to should be the slot you're switching an item from.
     */
    public static Action quickSwap() {
        ACTION.type = ContainerInput.SWAP;
        return ACTION;
    }

    public static Action shiftClick() {
        ACTION.type = ContainerInput.QUICK_MOVE;
        return ACTION;
    }

    public static Action drop() {
        ACTION.type = ContainerInput.THROW;
        ACTION.data = 1;
        return ACTION;
    }

    public static Action dropOne() {
        ACTION.type = ContainerInput.THROW;
        ACTION.data = 0;
        return ACTION;
    }

    public static void dropHand() {
        if (!mc.player.containerMenu.getCarried().isEmpty())
            mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, AbstractContainerMenu.SLOT_CLICKED_OUTSIDE, 0, ContainerInput.PICKUP, mc.player);
    }

    public static class Action {
        private ContainerInput type = null;
        private boolean two = false;
        private int from = -1;
        private int to = -1;
        private int data = 0;

        private boolean isRecursive = false;

        private Action() {
        }

        // From

        public Action fromId(int id) {
            from = id;
            return this;
        }

        /**
         * @param index The index of one of the slots within the inventory
         */
        public Action from(int index) {
            return fromId(SlotUtils.indexToId(index));
        }

        public Action fromHotbar(@Range(from = 0, to = 8) int i) {
            return from(SlotUtils.HOTBAR_START + i);
        }

        public Action fromOffhand() {
            return from(SlotUtils.OFFHAND);
        }

        public Action fromMain(@Range(from = 0, to = 26) int i) {
            return from(SlotUtils.MAIN_START + i);
        }

        /**
         * @param i The entity slot id of one of the four humanoid armor pieces, as defined in {@link EquipmentSlot}
         */
        public Action fromArmor(int i) {
            return from(SlotUtils.ARMOR_START + (3 - i));
        }

        // To

        public void toId(int id) {
            to = id;
            run();
        }

        /**
         * @param index The index of one of the slots within the inventory
         */
        public void to(int index) {
            toId(SlotUtils.indexToId(index));
        }

        public void toHotbar(@Range(from = 0, to = 8) int i) {
            to(SlotUtils.HOTBAR_START + i);
        }

        public void toOffhand() {
            to(SlotUtils.OFFHAND);
        }

        public void toMain(@Range(from = 0, to = 26) int i) {
            to(SlotUtils.MAIN_START + i);
        }

        /**
         * @param i The entity slot id of one of the four humanoid armor pieces, as defined in {@link EquipmentSlot}
         */
        public void toArmor(int i) {
            to(SlotUtils.ARMOR_START + (3 - i));
        }

        // Slot

        public void slotId(int id) {
            from = to = id;
            run();
        }

        /**
         * @param index The index of one of the slots within the inventory
         */
        public void slot(int index) {
            slotId(SlotUtils.indexToId(index));
        }

        public void slotHotbar(@Range(from = 0, to = 8) int i) {
            slot(SlotUtils.HOTBAR_START + i);
        }

        public void slotOffhand() {
            slot(SlotUtils.OFFHAND);
        }

        public void slotMain(@Range(from = 0, to = 26) int i) {
            slot(SlotUtils.MAIN_START + i);
        }

        /**
         * @param i The entity slot id of one of the four humanoid armor pieces, as defined in {@link EquipmentSlot}
         */
        public void slotArmor(int i) {
            slot(SlotUtils.ARMOR_START + (3 - i));
        }

        // Other

        private void run() {
            boolean hadEmptyCursor = mc.player.containerMenu.getCarried().isEmpty();

            if (type == ContainerInput.SWAP) {
                data = from;
                from = to;
            }

            if (type != null && from != -1 && to != -1) {
                click(from);
                if (two) click(to);
            }

            ContainerInput preType = type;
            boolean preTwo = two;
            int preFrom = from;
            int preTo = to;

            type = null;
            two = false;
            from = -1;
            to = -1;
            data = 0;

            if (!isRecursive && hadEmptyCursor && preType == ContainerInput.PICKUP && preTwo && (preFrom != -1 && preTo != -1) && !mc.player.containerMenu.getCarried().isEmpty()) {
                isRecursive = true;
                InvUtils.click().slotId(preFrom);
                isRecursive = false;
            }
        }

        private void click(int id) {
            mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, id, data, type, mc.player);
        }
    }
}
