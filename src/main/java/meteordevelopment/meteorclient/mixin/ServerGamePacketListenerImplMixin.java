/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.mixininterface.IServerboundMovePlayerPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow
    private boolean receivedPositionThisTick;

    @Unique
    private boolean allowExtraPositionPackets;

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void onHandleMovePlayer(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (!Minecraft.getInstance().hasSingleplayerServer()) return;

        if (((IServerboundMovePlayerPacket) packet).meteor$getTag() == 1337) {
            allowExtraPositionPackets = true;
        }

        if (allowExtraPositionPackets) {
            receivedPositionThisTick = false;
        }
    }

    @Inject(method = "handleClientTickEnd", at = @At("HEAD"))
    private void onHandleClientTickEnd(ServerboundClientTickEndPacket packet, CallbackInfo ci) {
        allowExtraPositionPackets = false;
    }
}
