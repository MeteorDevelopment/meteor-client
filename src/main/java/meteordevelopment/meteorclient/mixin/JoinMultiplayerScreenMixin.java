/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.meteorclient.mixininterface.IServerListAdditionalMethods;
import meteordevelopment.meteorclient.mixininterface.ISyncedServerData;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.systems.friends.ServerSync;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.NameProtect;
import meteordevelopment.meteorclient.systems.proxies.Proxies;
import meteordevelopment.meteorclient.systems.proxies.Proxy;
import meteordevelopment.meteorclient.utils.misc.SyncedServerInfo;
import meteordevelopment.meteorclient.utils.render.MeteorToast;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.NonNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static meteordevelopment.meteorclient.MeteorClient.mc;

@Mixin(JoinMultiplayerScreen.class)
public abstract class JoinMultiplayerScreenMixin extends Screen {
    @Shadow
    private ServerList servers;
    @Shadow
    private ServerData editingServer;
    @Unique
    private int textColor1;
    @Unique
    private int textColor2;

    @Unique
    private String loggedInAs;
    @Unique
    private int loggedInAsLength;

    @Unique
    private Button accounts;

    @Unique
    private Button proxies;

    @Unique
    private static final int BUTTON_WIDTH = 75;
    @Unique
    private static final int BUTTON_HEIGHT = 20;
    @Unique
    private static final int MARGIN = 3;
    @Unique
    private static final int GAP = 2;
    @Unique
    private static final long SERVER_SYNC_TIMEOUT_MILLIS = 8000;

    @Unique
    private UUID serverSyncRequestId;
    @Unique
    private boolean serverSyncLoading;

    public JoinMultiplayerScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "repositionElements", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        textColor1 = Color.fromRGBA(255, 255, 255, 255);
        textColor2 = Color.fromRGBA(175, 175, 175, 255);

        loggedInAs = "Logged in as ";
        loggedInAsLength = font.width(loggedInAs);

        if (accounts == null) {
            accounts = addRenderableWidget(
                Button.builder(Component.literal("Accounts"), _ -> minecraft.gui.setScreen(GuiThemes.get().accountsScreen()))
                    .size(BUTTON_WIDTH, BUTTON_HEIGHT)
                    .build()
            );
        }

        if (proxies == null) {
            proxies = addRenderableWidget(
                Button.builder(Component.literal("Proxies"), _ -> minecraft.gui.setScreen(GuiThemes.get().proxiesScreen()))
                    .size(BUTTON_WIDTH, BUTTON_HEIGHT)
                    .build()
            );
        }

        Config config = Config.get();
        Config.ButtonPosition accountPos = config.accountButtonAnchor.get();
        Config.ButtonPosition proxiesPos = config.proxiesButtonAnchor.get();
        boolean accountsVisible = accountPos != Config.ButtonPosition.Hidden;
        boolean proxiesVisible = proxiesPos != Config.ButtonPosition.Hidden;

        accounts.setVisible(accountsVisible);
        proxies.setVisible(proxiesVisible);

        positionButton(accounts, accountPos, proxiesVisible && proxiesPos == accountPos, true);
        positionButton(proxies, proxiesPos, accountsVisible && accountPos == proxiesPos, false);

        setServerListLoading(serverSyncLoading);
    }

    @Inject(method = "init", at = @At(
        value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ServerList;load()V",
        shift = At.Shift.AFTER
    ))
    private void onInitSyncServers(CallbackInfo info) {
        ServerSync sync = ServerSync.get();
        serverSyncRequestId = null;
        serverSyncLoading = false;
        if (!sync.enabled) return;

        UUID requestId = UUID.randomUUID();
        serverSyncRequestId = requestId;
        serverSyncLoading = true;
        String server = sync.server;
        String apiKey = sync.apiKey;

        sync.execute(() -> {
            Optional<SyncedServerInfo[]> response = sync.getServers(server, apiKey);
            mc.execute(() -> finishServerSync(requestId, sync, server, apiKey, response));
        });

        CompletableFuture.delayedExecutor(SERVER_SYNC_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            .execute(() -> mc.execute(() -> onServerSyncTimeout(requestId)));
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInitComplete(CallbackInfo info) {
        setServerListLoading(serverSyncLoading);
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void onRemoved(CallbackInfo info) {
        serverSyncRequestId = null;
        serverSyncLoading = false;
    }

    @Unique
    private void finishServerSync(UUID requestId, ServerSync sync, String server, String apiKey, Optional<SyncedServerInfo[]> response) {
        if (!isCurrentServerSyncRequest(requestId)) return;

        if (!sync.enabled) {
            serverSyncLoading = false;
            setServerListLoading(false);
            return;
        }

        if (!Objects.equals(sync.server, server) || !Objects.equals(sync.apiKey, apiKey)) {
            finishServerSyncWithWarning("Sync settings changed");
            return;
        }

        if (response.isEmpty()) {
            finishServerSyncWithWarning("Failed to fetch servers");
            return;
        }

        updateServers(response.get());

        ServerSelectionList selectionList = ((JoinMultiplayerScreenAccessor) this).meteor$getServerSelectionList();
        if (selectionList != null) selectionList.updateOnlineServers(this.servers);

        serverSyncLoading = false;
        setServerListLoading(false);
    }

    @Unique
    private void onServerSyncTimeout(UUID requestId) {
        if (!isCurrentServerSyncRequest(requestId)) return;
        finishServerSyncWithWarning("Server sync timed out");
    }

    @Unique
    private boolean isCurrentServerSyncRequest(UUID requestId) {
        return requestId.equals(serverSyncRequestId) && serverSyncLoading && mc.gui.screen() == this;
    }

    @Unique
    private void finishServerSyncWithWarning(String message) {
        serverSyncLoading = false;
        setServerListLoading(false);
        mc.gui.toastManager().addToast(new MeteorToast.Builder("Server Sync")
            .text(message)
            .build());
    }

    @Unique
    private void setServerListLoading(boolean loading) {
        ServerSelectionList selectionList = ((JoinMultiplayerScreenAccessor) this).meteor$getServerSelectionList();
        if (selectionList == null) return;

        selectionList.setVisible(!loading);
        selectionList.active = !loading;
    }

    @Unique
    private void updateServers(SyncedServerInfo[] syncedServerInfos) {
        // add or update servers
        for (SyncedServerInfo syncedServerInfo : syncedServerInfos) {
            var existingServerInfo = ((IServerListAdditionalMethods) this.servers).meteor$get(syncedServerInfo.id);

            if (existingServerInfo != null) {
                existingServerInfo.name = syncedServerInfo.name;
                existingServerInfo.ip = syncedServerInfo.address;
            } else {
                ServerData newServerInfo = new ServerData(syncedServerInfo.name, syncedServerInfo.address, ServerData.Type.OTHER);
                ((ISyncedServerData) newServerInfo).meteor$setId(syncedServerInfo.id);
                this.servers.add(newServerInfo, false);
            }
        }

        // remove servers
        var localServersToDelete = new ArrayList<ServerData>();
        ((IServerListAdditionalMethods) this.servers).meteor$stream().forEach(localServerInfo -> {
            var localServerId = ((ISyncedServerData) localServerInfo).meteor$getId();
            if (localServerId == null) return;
            if (Arrays.stream(syncedServerInfos).noneMatch(syncedServerInfo -> syncedServerInfo.id.equals(localServerId))) {
                localServersToDelete.add(localServerInfo);
            }
        });
        localServersToDelete.forEach(this.servers::remove);

        this.servers.save();
    }

    @WrapOperation(method = "addServerCallback", at = @At(
        value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ServerData;copyNameIconFrom(Lnet/minecraft/client/multiplayer/ServerData;)V"
    ))
    private void copySyncIdToUnhiddenServer(ServerData savedServer, ServerData addedServer, Operation<Void> original) {
        original.call(savedServer, addedServer);

        UUID id = ((ISyncedServerData) addedServer).meteor$getId();
        if (id != null) ((ISyncedServerData) savedServer).meteor$setId(id);
    }

    @Inject(method = "editServerCallback", at = @At(
        value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ServerList;save()V"
    ))
    private void onSaveEditedServer(boolean confirmed, CallbackInfo ci, @Local ServerData savedServer) {
        ((ISyncedServerData) savedServer).meteor$setId(((ISyncedServerData) this.editingServer).meteor$getId());
    }

    @Inject(method = "deleteCallback", at = @At(
        value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ServerList;remove(Lnet/minecraft/client/multiplayer/ServerData;)V"
    ))
    private void onRemoveEntry(boolean confirmed, CallbackInfo ci, @Local ServerSelectionList.OnlineServerEntry entry) {
        ServerSync sync = ServerSync.get();
        if (!sync.enabled) return;

        UUID id = ((ISyncedServerData) entry.getServerData()).meteor$getId();
        if (id != null) sync.removeServer(id);
    }

    @Unique
    private void positionButton(Button button, Config.ButtonPosition anchor, boolean sharingCorner, boolean isAccounts) {
        int leftOffset  = sharingCorner && isAccounts  ? BUTTON_WIDTH + GAP : 0;
        int rightOffset = sharingCorner && !isAccounts ? BUTTON_WIDTH + GAP : 0;

        switch (anchor) {
            case TopRight    -> button.setPosition(this.width  - MARGIN - BUTTON_WIDTH - rightOffset, MARGIN);
            case TopLeft     -> button.setPosition(MARGIN + leftOffset, MARGIN);
            case BottomLeft  -> button.setPosition(MARGIN + leftOffset, this.height - MARGIN - BUTTON_HEIGHT);
            case BottomRight -> button.setPosition(this.width  - MARGIN - BUTTON_WIDTH - rightOffset, this.height - MARGIN - BUTTON_HEIGHT);
            default -> button.setPosition(this.width  - MARGIN - BUTTON_WIDTH - rightOffset, MARGIN); // Top right
        }
    }

    @Override
    public void extractRenderState(@NonNull GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);

        if (serverSyncLoading) {
            String loadingText = "Loading synced servers...";
            graphics.text(mc.font, loadingText, (this.width - mc.font.width(loadingText)) / 2, this.height / 2, 0xFFFFFFFF);
        }

        Config config = Config.get();

        if (!config.showAccountStatus.get() && !config.showProxiesStatus.get()) {
            return;
        }

        // Shifts the top left account and proxy text to right if buttons are also top left
        int x = MARGIN;
        if (config.proxiesButtonAnchor.get() != Config.ButtonPosition.Hidden && config.proxiesButtonAnchor.get() == Config.ButtonPosition.TopLeft) {
            x += BUTTON_WIDTH + GAP;
        }
        if (config.accountButtonAnchor.get() != Config.ButtonPosition.Hidden && config.accountButtonAnchor.get() == Config.ButtonPosition.TopLeft) {
            x += BUTTON_WIDTH + GAP;
        }

        int y = MARGIN;

        // Logged in as
        if (config.showAccountStatus.get()) {
            graphics.text(mc.font, loggedInAs, x, y, textColor1);
            graphics.text(mc.font, Modules.get().get(NameProtect.class).getName(minecraft.getUser().getName()), x + loggedInAsLength, y, textColor2);

            y += font.lineHeight + 2;
        }

        if (!config.showProxiesStatus.get()) {
            return;
        }

        // Proxy
        Proxy proxy = Proxies.get().getEnabled();

        String left = proxy != null ? "Using proxy " : "Not using a proxy";
        String right = proxy != null ? (proxy.name.get() != null && !proxy.name.get().isEmpty() ? "(" + proxy.name.get() + ") " : "") + proxy.address.get() + ":" + proxy.port.get() : null;

        graphics.text(mc.font, left, x, y, textColor1);
        if (right != null)
            graphics.text(mc.font, right, x + font.width(left), y, textColor2);
    }
}
