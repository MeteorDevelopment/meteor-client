/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin.indigo;

import com.mojang.blaze3d.vertex.QuadInstance;
import meteordevelopment.meteorclient.systems.modules.render.Xray;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainAltModelBlockRendererImpl;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@SuppressWarnings("UnstableApiUsage")
@Mixin(TerrainAltModelBlockRendererImpl.class)
public abstract class TerrainAltModelBlockRendererImplMixin {
    @Shadow
    @Final
    private QuadInstance quadInstance;

    @Inject(method = "transform", at = @At("RETURN"), cancellable = true)
    private void fixTransformForXray(MutableQuadView quad, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) return;

        AltModelBlockRendererImplAccessor renderer = (AltModelBlockRendererImplAccessor) this;
        int alpha = Xray.getAlpha(renderer.meteor$getBlockState(), renderer.meteor$getPos());

        if (alpha == 0) {
            cir.setReturnValue(false);
        } else if (alpha != -1) {
            if (alpha < 255) quad.chunkLayer(ChunkSectionLayer.TRANSLUCENT);
            quadInstance.setColor(ARGB.color(alpha, quadInstance.getColor()));
        }
    }
}
