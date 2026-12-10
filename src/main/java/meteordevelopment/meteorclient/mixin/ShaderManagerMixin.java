/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.google.common.collect.ImmutableMap;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShaderManager.class)
public abstract class ShaderManagerMixin {
    @ModifyExpressionValue(
        method = "loadShader",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/Resource;readAllAsString()Ljava/lang/String;")
    )
    private static String meteor$patchTerrainShaderAlpha(String source, Identifier location, Resource resource, ShaderType type, ImmutableMap.Builder<?, ?> builder) {
        if (type == ShaderType.VERTEX && "minecraft".equals(location.getNamespace()) && "shaders/core/terrain.vsh".equals(location.getPath())) {
            return source.replace(
                "vec4(unpackUnorm(colorPacked).yzw * brightness, 1.0f)",
                "vec4(unpackUnorm(colorPacked).yzw * brightness, unpackUnorm(colorPacked).x)"
            );
        }

        return source;
    }

    @Inject(method = "apply", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setCurrentPipelineCache(Lcom/mojang/blaze3d/pipeline/PipelineCache;)Lcom/mojang/blaze3d/pipeline/PipelineCache;"))
    private void meteor$reloadPipelines(CallbackInfo ci, @Local(name = "pipelineCache") PipelineCache pipelineCache) {
        MeteorRenderPipelines.precompile(pipelineCache);
    }
}
