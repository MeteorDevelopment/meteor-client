/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.InventoryTweaks;
import meteordevelopment.meteorclient.systems.modules.render.BetterTooltips;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.inventory.SlotGroup;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static meteordevelopment.meteorclient.MeteorClient.mc;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin<T extends AbstractContainerMenu> extends Screen implements MenuAccess<T> {
    @Shadow
    protected int leftPos;
    @Shadow
    protected int topPos;

    @Shadow
    public abstract @NonNull T getMenu();

    @Shadow
    private boolean doubleclick;

    @Shadow
    public abstract void onClose();

    @Shadow
    protected abstract @Nullable SlotWidget getHoveredSlot();

    @Shadow
    protected abstract void slotClicked(@Nullable SlotWidget slotWidget, int slotId, int buttonNum, ContainerInput containerInput);

    @Shadow
    @Final
    private List<SlotGroup> slotGroups;

    public AbstractContainerScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        InventoryTweaks invTweaks = Modules.get().get(InventoryTweaks.class);

        if (invTweaks.isActive() && invTweaks.showButtons() && invTweaks.canSteal(getMenu())) {
            addRenderableWidget(
                Button.builder(Component.literal("Steal"), _ -> invTweaks.steal(getMenu()))
                    .pos(leftPos, topPos - 22)
                    .size(40, 20)
                    .build()
            );

            addRenderableWidget(
                Button.builder(Component.literal("Dump"), _ -> invTweaks.dump(getMenu()))
                    .pos(leftPos + 42, topPos - 22)
                    .size(40, 20)
                    .build()
            );
        }
    }

    // Inventory Tweaks
    @Inject(method = "mouseDragged", at = @At("TAIL"))
    private void onMouseDragged(MouseButtonEvent event, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
        if (event.button() != MOUSE_BUTTON_LEFT || doubleclick || !Modules.get().get(InventoryTweaks.class).mouseDragItemMove())
            return;

        SlotWidget slot = getSlotAt(event.x(), event.y());
        if (slot != null && slot.slot().hasItem() && mc.hasShiftDown())
            slotClicked(slot, slot.slot().index, event.button(), ContainerInput.QUICK_MOVE);
    }

    @Unique
    private @Nullable SlotWidget getSlotAt(double x, double y) {
        for (SlotGroup group : this.slotGroups) {
            for (SlotWidget slotWidget : group.children()) {
                if (slotWidget.isMouseOver(x, y)) {
                    return slotWidget;
                }
            }
        }

        return null;
    }

    // Middle click open
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void mouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        BetterTooltips tooltips = Modules.get().get(BetterTooltips.class);

        if (tooltips.shouldOpenContents(event) && getMenu().getCarried().isEmpty()) {
            SlotWidget hoveredSlot = getHoveredSlot();

            if (hoveredSlot != null && !hoveredSlot.slot().getItem().isEmpty() && tooltips.openContent(hoveredSlot.slot().getItem())) {
                cir.setReturnValue(true);
            }
        }
    }

    // Keyboard input for middle click open
    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void keyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        BetterTooltips tooltips = Modules.get().get(BetterTooltips.class);

        if (tooltips.shouldOpenContents(event) && getMenu().getCarried().isEmpty()) {
            SlotWidget hoveredSlot = getHoveredSlot();

            if (hoveredSlot != null && !hoveredSlot.slot().getItem().isEmpty() && tooltips.openContent(hoveredSlot.slot().getItem())) {
                cir.setReturnValue(true);
            }
        }
    }

    // Item Highlight
    // TODO: 26.4
    /*@Inject(method = "extractSlot", at = @At("HEAD"))
    private void onRenderSlot(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        int color = Modules.get().get(ItemHighlight.class).getColor(slot.getItem());
        if (color != -1) graphics.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, color);
    }*/

    // TODO: 26.4
    /*@ModifyReturnValue(method = "showTooltipWithItemInHand", at = @At("RETURN"))
    private boolean showTooltipWithItemInHand(boolean original, ItemStack item) {
        if (item.getTooltipImage().orElse(null) instanceof ClientTooltipComponent component) {
            return original || component.showTooltipWithItemInHand();
        }

        return original;
    }*/
}
