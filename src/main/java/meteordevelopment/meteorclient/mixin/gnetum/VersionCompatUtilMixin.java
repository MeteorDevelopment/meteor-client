/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin.gnetum;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import meteordevelopment.meteorclient.utils.compat.GnetumCompat;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = "me.decce.gnetum.VersionCompatUtil", remap = false)
public abstract class VersionCompatUtilMixin {
    @WrapMethod(method = "flush")
    private static void meteor$wrapFlush(GuiGraphics guiGraphics, Operation<Void> original) {
        boolean wasFlushing = GnetumCompat.isFlushing();
        GnetumCompat.setFlushing(true);

        try {
            original.call(guiGraphics);
        } finally {
            GnetumCompat.setFlushing(wasFlushing);
        }
    }
}
