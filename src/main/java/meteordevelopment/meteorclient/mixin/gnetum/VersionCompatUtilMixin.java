/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin.gnetum;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import meteordevelopment.meteorclient.utils.compat.GnetumCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "me.decce.gnetum.VersionCompatUtil", remap = false)
public abstract class VersionCompatUtilMixin {
    @WrapOperation(
        method = "flush",
        at = @At(
            value = "INVOKE",
            target = "Lme/decce/gnetum/compat/iris/IrisCompat;runOutsideLevel(Ljava/lang/Runnable;)V"
        )
    )
    private static void meteor$wrapRunOutsideLevel(Runnable runnable, Operation<Void> original) {
        boolean wasFlushing = GnetumCompat.isFlushing();
        GnetumCompat.setFlushing(true);

        try {
            original.call(runnable);
        } finally {
            GnetumCompat.setFlushing(wasFlushing);
        }
    }
}
