/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.ServerSpoof;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.client.multiplayer.CommonListenerCookie;
import net.minecraft.network.Connection;
import net.minecraft.server.packs.repository.KnownPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(ClientConfigurationPacketListenerImpl.class)
public abstract class ClientConfigurationPacketListenerImplMixin extends ClientCommonPacketListenerImpl {
    protected ClientConfigurationPacketListenerImplMixin(Minecraft minecraft, Connection connection, CommonListenerCookie cookie) {
        super(minecraft, connection, cookie);
    }

    @ModifyExpressionValue(
        method = "handleSelectKnownPacks",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/configuration/ClientboundSelectKnownPacks;knownPacks()Ljava/util/List;")
    )
    private List<KnownPack> onSelectKnownPacks(List<KnownPack> original) {
        if (connection.isMemoryConnection()) return original;

        ServerSpoof serverSpoof = Modules.get().get(ServerSpoof.class);
        if (serverSpoof == null || !serverSpoof.shouldStripKnownPacks()) return original;

        return original.stream().filter(KnownPack::isVanilla).toList();
    }
}
