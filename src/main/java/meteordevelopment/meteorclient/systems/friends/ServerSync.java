/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2022 Meteor Development.
 */

package meteordevelopment.meteorclient.systems.friends;

import meteordevelopment.meteorclient.systems.System;
import meteordevelopment.meteorclient.systems.Systems;
import meteordevelopment.meteorclient.utils.misc.SyncedServerInfo;
import meteordevelopment.meteorclient.utils.network.Http;
import net.minecraft.nbt.CompoundTag;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import static meteordevelopment.meteorclient.MeteorClient.LOG;

public class ServerSync extends System<ServerSync> {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    // Keep refreshes behind any cloud writes queued by the screen callbacks.
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Meteor-Server-Sync");
        thread.setDaemon(true);
        return thread;
    });

    public boolean enabled = false;
    public String server = "";
    public String apiKey = "";
    public SyncedServerInfo[] syncedServerInfos;

    public ServerSync() {
        super("server-sync");
    }

    @Override
    public void init() {
        this.syncedServerInfos = new SyncedServerInfo[0];
    }

    public static ServerSync get() {
        return Systems.get(ServerSync.class);
    }

    public void execute(Runnable task) {
        this.executor.execute(task);
    }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("enabled", this.enabled);
        tag.putString("server", this.server);
        tag.putString("apiKey", this.apiKey);
        return tag;
    }

    @Override
    public ServerSync fromTag(CompoundTag tag) {
        this.enabled = tag.getBooleanOr("enabled", this.enabled);
        this.server = tag.getStringOr("server", this.server);
        this.apiKey = tag.getStringOr("apiKey", this.apiKey);
        return this;
    }

    public Optional<SyncedServerInfo[]> getServers() {
        return getServers(this.server, this.apiKey);
    }

    public Optional<SyncedServerInfo[]> getServers(String server, String apiKey) {
        try {
            HttpResponse<SyncedServerInfo[]> httpResponse = Http
                .get(server + "/server")
                .timeout(REQUEST_TIMEOUT)
                .apiKey(apiKey)
                .exceptionHandler(e -> LOG.error("Failed to fetch synced servers", e))
                .sendJsonResponse(SyncedServerInfo[].class);

            if (httpResponse.statusCode() != Http.SUCCESS) {
                LOG.warn("Failed to fetch synced servers: HTTP status {}", httpResponse.statusCode());
                return Optional.empty();
            }

            SyncedServerInfo[] response = httpResponse.body();
            if (response == null) {
                LOG.warn("Failed to fetch synced servers: response body was empty");
                return Optional.empty();
            }

            for (SyncedServerInfo serverInfo : response) {
                if (serverInfo == null || serverInfo.id == null || serverInfo.name == null || serverInfo.name.isBlank() || serverInfo.address == null || serverInfo.address.isBlank()) {
                    LOG.warn("Failed to fetch synced servers: response contains an incomplete server entry");
                    return Optional.empty();
                }
            }

            return Optional.of(response);
        } catch (Exception e) {
            LOG.error("Failed to fetch synced servers", e);
        }

        return Optional.empty();
    }

    public void addOrUpdateServer(SyncedServerInfo serverInfo) {
        String endpoint = this.server + "/server";
        String key = this.apiKey;
        execute(() -> sendChange("save", () -> Http.post(endpoint).bodyJson(serverInfo), key));
    }

    public void removeServer(UUID id) {
        String endpoint = this.server + "/server/" + id;
        String key = this.apiKey;
        execute(() -> sendChange("delete", () -> Http.delete(endpoint), key));
    }

    private void sendChange(String action, Supplier<Http.Request> request, String key) {
        try {
            int status = request.get()
                .timeout(REQUEST_TIMEOUT)
                .apiKey(key)
                .exceptionHandler(e -> LOG.error("Failed to " + action + " synced server", e))
                .sendResponse().statusCode();
            if (status < 200 || status >= 300) LOG.warn("Failed to {} synced server: HTTP status {}", action, status);
        } catch (Exception e) {
            LOG.error("Failed to " + action + " synced server", e);
        }
    }
}
