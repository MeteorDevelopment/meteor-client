/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.movement;

import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.entity.fakeplayer.FakePlayerEntity;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

public class Blink extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> renderOriginal = sgGeneral.add(new BoolSetting.Builder()
        .name("render-original")
        .description("Renders your player model at the original position.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("pulse-delay")
        .description("After the duration in ticks has elapsed, send all packets and start blinking again. 0 to disable.")
        .defaultValue(0)
        .min(0)
        .sliderMax(60)
        .build()
    );

    @SuppressWarnings("unused")
    private final Setting<Keybind> cancelBlink = sgGeneral.add(new KeybindSetting.Builder()
        .name("cancel-blink")
        .description("Cancels sending packets and sends you back to your original position.")
        .defaultValue(Keybind.none())
        .action(() -> {
            cancelled = true;
            disable();
        })
        .build()
    );

    private final List<ServerboundMovePlayerPacket> packets = new ArrayList<>();
    private final Vector3d start = new Vector3d();
    private final Object flushLock = new Object();

    private FakePlayerEntity model;
    private boolean sending;
    private boolean cancelled;
    private volatile boolean sessionActive;
    private int timer;

    public Blink() {
        super(Categories.Movement, "blink", "Allows you to essentially teleport while suspending motion updates.");

        runInMainMenu = true;
    }

    @Override
    public void onActivate() {
        beginSession();
    }

    @Override
    public void onDeactivate() {
        boolean shouldCancel = cancelled;
        sessionActive = false;

        // Always drain local state, even if the player/world is no longer available.
        flushPackets(!shouldCancel);

        if (shouldCancel && Utils.canUpdate()) {
            mc.player.setPos(start.x, start.y, start.z);
            mc.player.setDeltaMovement(Vec3.ZERO);
        }

        despawnModel();
        cancelled = false;
    }

    private void beginSession() {
        synchronized (flushLock) {
            if (!Utils.canUpdate()) {
                sessionActive = false;
                return;
            }

            synchronized (packets) {
                packets.clear();
            }

            timer = 0;
            cancelled = false;
            Utils.set(start, mc.player.position());
            sessionActive = true;
        }

        refreshModel();
    }

    private void refreshModel() {
        despawnModel();

        if (!renderOriginal.get() || !Utils.canUpdate()) return;

        model = new FakePlayerEntity(mc.player, mc.player.getGameProfile().name(), 20, true);
        model.doNotPush = true;
        model.hideWhenInsideCamera = true;
        model.noHit = true;
        model.spawn();
    }

    private void despawnModel() {
        if (model == null) return;

        model.despawn();
        model = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (!sessionActive || !Utils.canUpdate()) return;

        timer++;

        int pulseDelay = delay.get();
        if (pulseDelay > 0 && timer >= pulseDelay) {
            // Pulse is a packet flush, not a module deactivate/activate cycle.
            flushPackets(true);
            Utils.set(start, mc.player.position());
            refreshModel();
        }
    }

    @EventHandler
    private void onSendPacket(PacketEvent.Send event) {
        if (!(event.packet instanceof ServerboundMovePlayerPacket packet)) return;

        synchronized (packets) {
            // Recheck the lifecycle state while holding the queue lock.
            if (!sessionActive || sending) return;

            // Packets emitted by flushPackets must pass through without being queued again.
            event.cancel();

            ServerboundMovePlayerPacket previous =
                packets.isEmpty() ? null : packets.get(packets.size() - 1);

            if (previous != null
                && packet.isOnGround() == previous.isOnGround()
                && packet.getYRot(-1) == previous.getYRot(-1)
                && packet.getXRot(-1) == previous.getXRot(-1)
                && packet.getX(-1) == previous.getX(-1)
                && packet.getY(-1) == previous.getY(-1)
                && packet.getZ(-1) == previous.getZ(-1)) {
                return;
            }

            packets.add(packet);
        }
    }

    @EventHandler
    private void onJoinGame(GameJoinedEvent event) {
        warning("Blink is currently enabled; you won't be able to interact with anything properly until you disable it!");

        // runInMainMenu allows activation before a world exists.
        if (!sessionActive) beginSession();
    }

    @EventHandler
    private void onLeaveGame(GameLeftEvent event) {
        // Stop accepting packets before clearing state for the departed connection.
        sessionActive = false;
        // Never attempt to send stale movement packets after the connection is gone.
        flushPackets(false);
        despawnModel();

        cancelled = false;
    }

    @Override
    public String getInfoString() {
        return String.format("%.1f", timer / 20f);
    }

    private void flushPackets(boolean send) {
        // Serialize flushes and session resets so a concurrent flush cannot be skipped.
        synchronized (flushLock) {
            List<ServerboundMovePlayerPacket> pending;

            synchronized (packets) {
                sending = true;
                pending = new ArrayList<>(packets);
                packets.clear();
            }

            int sent = 0;
            try {
                if (send && mc.player != null && mc.player.connection != null) {
                    for (; sent < pending.size(); sent++) {
                        mc.player.connection.send(pending.get(sent));
                    }
                }
            } catch (RuntimeException | Error exception) {
                // Keep the unsent tail ahead of packets collected after this flush.
                synchronized (packets) {
                    packets.addAll(0, pending.subList(sent, pending.size()));
                }
                throw exception;
            } finally {
                synchronized (packets) {
                    sending = false;
                }

                timer = 0;
            }
        }
    }
}
