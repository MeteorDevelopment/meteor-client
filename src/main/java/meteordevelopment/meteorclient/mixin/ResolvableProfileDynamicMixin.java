/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Either;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.server.players.ProfileResolver;
import net.minecraft.util.Util;
import net.minecraft.world.item.component.ResolvableProfile;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Includes fixes for <a href="https://bugs.mojang.com/browse/MC/issues/MC-310498">MC-310498</a>
 * @author Crosby
 */
@Mixin(ResolvableProfile.Dynamic.class)
public class ResolvableProfileDynamicMixin {
    @Shadow @Final
    private Either<String, UUID> nameOrId;

    @Inject(method = "resolveProfile", at = @At("HEAD"), cancellable = true)
    private void avoidCme(ProfileResolver profileResolver, CallbackInfoReturnable<CompletableFuture<GameProfile>> cir) {
        cir.setReturnValue(this.nameOrId.map(
            this::resolveByName,
            this::resolveByUuid
        ));
    }

    /// @see ResolvableProfile.Dynamic#resolveProfile(ProfileResolver)
    /// @see ProfileResolver#fetchByNameOrId(Either)
    @Unique
    private CompletableFuture<GameProfile> resolveByName(String name) {
        ResolvableProfile thisAsParent = (ResolvableProfile) (Object) this;
        @Nullable ClientPacketListener connection = Minecraft.getInstance().getConnection();

        CompletableFuture<Optional<GameProfile>> byConnection = connection != null
            ? CompletableFuture.supplyAsync(() -> resolveNameByConnection(name, connection), Minecraft.getInstance())
            : CompletableFuture.completedFuture(Optional.empty());

        return byConnection.thenApplyAsync(opt -> opt.orElseGet(
            () -> resolveNameBySessionServer(name, thisAsParent.partialProfile())
        ), Util.nonCriticalIoPool());
    }

    /// @see net.minecraft.client.player.LocalPlayerResolver#fetchByName(String)
    @Unique
    private Optional<GameProfile> resolveNameByConnection(String name, ClientPacketListener connection) {
        PlayerInfo playerInfo = connection.getPlayerInfoIgnoreCase(name);
        return playerInfo != null ? Optional.of(playerInfo.getProfile()) : Optional.empty();
    }

    @Unique
    private GameProfile resolveNameBySessionServer(String name, GameProfile fallback) {
        return Minecraft.getInstance().services().profileResolver().fetchByName(name).orElse(fallback);
    }

    @Unique
    private CompletableFuture<GameProfile> resolveByUuid(UUID uuid) {
        ResolvableProfile thisAsParent = (ResolvableProfile) (Object) this;
        @Nullable ClientPacketListener connection = Minecraft.getInstance().getConnection();

        CompletableFuture<Optional<GameProfile>> byConnection = connection != null
            ? CompletableFuture.supplyAsync(() -> resolveUuidByConnection(uuid, connection), Minecraft.getInstance())
            : CompletableFuture.completedFuture(Optional.empty());

        return byConnection.thenApplyAsync(opt -> opt.orElseGet(
            () -> resolveUuidBySessionServer(uuid, thisAsParent.partialProfile())
        ), Util.nonCriticalIoPool());
    }

    /// @see net.minecraft.client.player.LocalPlayerResolver#fetchById(UUID)
    @Unique
    private Optional<GameProfile> resolveUuidByConnection(UUID uuid, ClientPacketListener connection) {
        PlayerInfo playerInfo = connection.getPlayerInfo(uuid);
        return playerInfo != null ? Optional.of(playerInfo.getProfile()) : Optional.empty();
    }

    @Unique
    private GameProfile resolveUuidBySessionServer(UUID uuid, GameProfile fallback) {
        return Minecraft.getInstance().services().profileResolver().fetchById(uuid).orElse(fallback);
    }
}
