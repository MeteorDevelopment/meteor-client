/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.ARGB;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SectionBufferBuilder.class)
public abstract class SectionBufferBuilderMixin {
    //Store alpha in byte 4
    @Inject(
        method = "addQuad(Lnet/minecraft/client/resources/model/geometry/BakedQuad;FFFIIJ)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;toABGR(I)I")
    )
    private void meteor$storeAlpha(BakedQuad quad, float x, float y, float z, int color, int brightnessPacked, long lightCoordsPacked, CallbackInfo ci, @Local(name = "pointer") long pointer) {
        MemoryUtil.memPutByte(pointer + 4, (byte) ARGB.alpha(color));
    }
}
