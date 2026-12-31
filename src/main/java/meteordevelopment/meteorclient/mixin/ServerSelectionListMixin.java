/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2022 Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.systems.friends.PlayStatus;
import meteordevelopment.meteorclient.utils.misc.PlayStatusEntry;
import meteordevelopment.meteorclient.utils.misc.PlayStatusSeparatorEntry;
import meteordevelopment.meteorclient.utils.misc.PlayStatusServerEntry;
import meteordevelopment.meteorclient.utils.network.MeteorExecutor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.server.LanServer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;

import static meteordevelopment.meteorclient.MeteorClient.mc;

@Mixin(ServerSelectionList.class)
public class ServerSelectionListMixin extends ObjectSelectionList<ServerSelectionList.Entry> {
    @Shadow
    @Final
    private JoinMultiplayerScreen screen;

    @Unique
    private int playStatusRequestId;

    public ServerSelectionListMixin(final JoinMultiplayerScreen screen, final Minecraft minecraft, final int width, final int height, final int y, final int itemHeight) {
        super(minecraft, width, height, y, itemHeight);
    }

    @Inject(method = "refreshEntries", at = @At("TAIL"))
    private void onRefreshEntries(CallbackInfo callbackInfo) {
        int requestId = ++this.playStatusRequestId;
        PlayStatus playStatus = PlayStatus.get();
        if (!playStatus.enabled) return;

        MeteorExecutor.execute(() -> {
            PlayStatusEntry[] entries = playStatus.fetchPlayStatusEntries();
            mc.execute(() -> updatePlayStatusEntries(requestId, entries));
        });
    }

    @Unique
    private void updatePlayStatusEntries(int requestId, PlayStatusEntry[] playStatusEntries) {
        if (requestId != this.playStatusRequestId || !PlayStatus.get().enabled || mc.gui.screen() != this.screen
            || ((JoinMultiplayerScreenAccessor) this.screen).meteor$getServerSelectionList() != (Object) this) return;

        String ownName = mc.getUser().getName();
        var visibleEntries = new ArrayList<PlayStatusServerEntry>();
        for (PlayStatusEntry status : playStatusEntries) {
            if (ownName.equalsIgnoreCase(status.playerName)) continue;
            visibleEntries.add(new PlayStatusServerEntry(this.screen, new LanServer(status.playerName, status.server), status.name));
        }

        if (visibleEntries.isEmpty()) return;

        this.addEntryToTop(new PlayStatusSeparatorEntry());
        for (int i = visibleEntries.size() - 1; i >= 0; i--) {
            this.addEntryToTop(visibleEntries.get(i));
        }
    }
}


