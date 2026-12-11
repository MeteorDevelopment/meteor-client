/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.InventoryTweaks;
import meteordevelopment.meteorclient.systems.modules.render.BetterTooltips;
import net.minecraft.client.gui.components.Button;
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
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static meteordevelopment.meteorclient.MeteorClient.mc;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin<T extends AbstractContainerMenu> extends Screen implements MenuAccess<T> {
    @Shadow
    protected int leftPos;
    @Shadow
    protected int topPos;

    @Shadow
    @Nullable
    protected abstract SlotWidget getHoveredSlot();

    @Shadow
    public abstract @NonNull T getMenu();

    @Shadow
    private boolean doubleclick;

    @Shadow
    protected abstract void slotClicked(SlotWidget slot, int slotId, int buttonNum, ContainerInput containerInput);

    @Shadow
    public abstract void onClose();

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

        SlotWidget slot = getHoveredSlot();
        if (slot != null && slot.slot().hasItem() && mc.hasShiftDown())
            slotClicked(slot, slot.slot().index, event.button(), ContainerInput.QUICK_MOVE);
    }

    // Middle click open
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void mouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        BetterTooltips tooltips = Modules.get().get(BetterTooltips.class);
        SlotWidget hoveredSlot = getHoveredSlot();

        if (tooltips.shouldOpenContents(event) && hoveredSlot != null && !hoveredSlot.slot().getItem().isEmpty() && getMenu().getCarried().isEmpty()) {
            if (tooltips.openContent(hoveredSlot.slot().getItem())) {
                cir.setReturnValue(true);
            }
        }
    }

    // Keyboard input for middle click open
    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void keyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        BetterTooltips tooltips = Modules.get().get(BetterTooltips.class);
        SlotWidget hoveredSlot = getHoveredSlot();

        if (tooltips.shouldOpenContents(event) && hoveredSlot != null && !hoveredSlot.slot().getItem().isEmpty() && getMenu().getCarried().isEmpty()) {
            if (tooltips.openContent(hoveredSlot.slot().getItem())) {
                cir.setReturnValue(true);
            }
        }
    }
}
