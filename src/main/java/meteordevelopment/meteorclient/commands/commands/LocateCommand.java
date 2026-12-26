/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.commands.commands;

import baritone.api.BaritoneAPI;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.events.entity.EntityRemovedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.pathing.BaritoneUtils;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.StrongholdLocator;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class LocateCommand extends Command {
    private final EyeTracker eyeTracker = new EyeTracker();
    /** Previous throws are kept so later eyes can be compared with every earlier trajectory. */
    private final List<StrongholdLocator.Ray> previousThrows = new ArrayList<>();
    private Level previousThrowLevel;

    private final List<Block> netherFortressBlocks = List.of(
        Blocks.NETHER_BRICKS,
        Blocks.NETHER_BRICK_FENCE,
        Blocks.NETHER_WART
    );

    private final List<Block> monumentBlocks = List.of(
        Blocks.PRISMARINE_BRICKS,
        Blocks.SEA_LANTERN,
        Blocks.DARK_PRISMARINE
    );

    private final List<Block> strongholdBlocks = List.of(
        Blocks.END_PORTAL_FRAME
    );

    private final List<Block> endCityBlocks = List.of(
        Blocks.PURPUR_BLOCK,
        Blocks.PURPUR_PILLAR,
        Blocks.PURPUR_SLAB,
        Blocks.PURPUR_STAIRS,
        Blocks.END_STONE_BRICKS,
        Blocks.END_ROD
    );

    public LocateCommand() {
        super("locate", "Locates structures", "loc");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        // Overworld structures

        builder.then(literal("buried_treasure").executes(_ -> {
            ItemStack stack = mc.player.getInventory().getSelectedItem();
            if (stack.getItem() != Items.FILLED_MAP
                || stack.get(DataComponents.ITEM_NAME) == null
                || !stack.get(DataComponents.ITEM_NAME).getString().equals(Component.translatable("item.minecraft.buried_treasure_map").getString())) {
                error("You need to hold a (highlight)buried treasure map(default)!");
                return SINGLE_SUCCESS;
            }

            MapDecorations mapDecorationsComponent = stack.get(DataComponents.MAP_DECORATIONS);
            if (mapDecorationsComponent == null) {
                error("Couldn't locate the map icons!");
                return SINGLE_SUCCESS;
            }

            for (MapDecorations.Entry decoration : mapDecorationsComponent.decorations().values()) {
                if (decoration.type().value().assetId().toString().equals("minecraft:red_x")) {
                    Vec3 coords = new Vec3(decoration.x(), 62, decoration.z());
                    MutableComponent text = Component.literal("Buried Treasure located at ");
                    text.append(ChatUtils.formatCoords(coords));
                    text.append(".");
                    info(text);
                    return SINGLE_SUCCESS;
                }
            }

            error("Couldn't locate the buried treasure!");
            return SINGLE_SUCCESS;
        }));

        builder.then(literal("mansion").executes(_ -> {
            ItemStack stack = mc.player.getInventory().getSelectedItem();
            if (stack.getItem() != Items.FILLED_MAP
                || stack.get(DataComponents.ITEM_NAME) == null
                || !stack.get(DataComponents.ITEM_NAME).getString().equals(Component.translatable("item.minecraft.woodland_mansion_map").getString())) {
                error("You need to hold a (highlight)woodland mansion map(default)!");
                return SINGLE_SUCCESS;
            }

            MapDecorations mapDecorationsComponent = stack.get(DataComponents.MAP_DECORATIONS);
            if (mapDecorationsComponent == null) {
                error("Couldn't locate the map icons!");
                return SINGLE_SUCCESS;
            }

            for (MapDecorations.Entry decoration : mapDecorationsComponent.decorations().values()) {
                if (decoration.type().value().assetId().toString().equals("minecraft:woodland_mansion")) {
                    Vec3 coords = new Vec3(decoration.x(), 62, decoration.z());
                    MutableComponent text = Component.literal("Mansion located at ");
                    text.append(ChatUtils.formatCoords(coords));
                    text.append(".");
                    info(text);
                    return SINGLE_SUCCESS;
                }
            }

            error("Couldn't locate the mansion!");
            return SINGLE_SUCCESS;
        }));

        builder.then(literal("monument").executes(_ -> {
            ItemStack stack = mc.player.getInventory().getSelectedItem();
            if (stack.getItem() == Items.FILLED_MAP
                && stack.get(DataComponents.ITEM_NAME) != null
                && stack.get(DataComponents.ITEM_NAME).getString().equals(Component.translatable("item.minecraft.ocean_monument_map").getString())) {

                MapDecorations mapDecorationsComponent = stack.get(DataComponents.MAP_DECORATIONS);
                if (mapDecorationsComponent == null) {
                    error("Couldn't locate the map icons!");
                    return SINGLE_SUCCESS;
                }

                for (MapDecorations.Entry decoration : mapDecorationsComponent.decorations().values()) {
                    if (decoration.type().value().assetId().toString().equals("minecraft:ocean_monument")) {
                        Vec3 coords = new Vec3(decoration.x(), 62, decoration.z());
                        MutableComponent text = Component.literal("Monument located at ");
                        text.append(ChatUtils.formatCoords(coords));
                        text.append(".");
                        info(text);
                        return SINGLE_SUCCESS;
                    }
                }

                error("Couldn't locate the monument!");
                return SINGLE_SUCCESS;
            }

            // If the player is not holding a valid map, try to locate the monument using Baritone
            if (BaritoneUtils.IS_AVAILABLE) {
                Vec3 coords = findByBlockList(monumentBlocks);
                if (coords == null) {
                    error("No monument found. Try using an (highlight)ocean monument map(default) for more success.");
                    return SINGLE_SUCCESS;
                }
                MutableComponent text = Component.literal("Monument located at ");
                text.append(ChatUtils.formatCoords(coords));
                text.append(".");
                info(text);
                return SINGLE_SUCCESS;
            }

            error("Locating this structure without an (highlight)ocean monument map(default) requires Baritone.");
            return SINGLE_SUCCESS;
        }));

        builder.then(literal("stronghold").executes(_ -> {
            boolean foundEye = InvUtils.testInHotbar(Items.ENDER_EYE);

            if (mc.level == null || mc.level.dimension() != Level.OVERWORLD) {
                error("You need to be in the Overworld to locate a stronghold.");
                return SINGLE_SUCCESS;
            }

            if (foundEye) {
                eyeTracker.start(this::onEyeFlight, this::error);
                info("Throw an Eye of Ender to get a rough idea of where the stronghold is. Throw another from a different spot to get a more accurate location.");
            } else if (BaritoneUtils.IS_AVAILABLE) {
                Vec3 coords = findByBlockList(strongholdBlocks);
                if (coords == null) {
                    error("No stronghold found nearby. You can use (highlight)Ender Eyes(default) for more success.");
                    return SINGLE_SUCCESS;
                }
                MutableComponent text = Component.literal("Stronghold located at ");
                text.append(ChatUtils.formatCoords(coords));
                text.append(".");
                info(text);
            } else {
                error("No Eyes of Ender found in hotbar.");
            }

            return SINGLE_SUCCESS;
        }));

        // Nether structures

        builder.then(literal("nether_fortress").executes(_ -> {
            if (mc.level.dimension() != Level.NETHER) {
                error("You need to be in the nether to locate a nether fortress.");
                return SINGLE_SUCCESS;
            }

            if (!BaritoneUtils.IS_AVAILABLE) {
                error("Locating this structure requires Baritone.");
                return SINGLE_SUCCESS;
            }

            Vec3 coords = findByBlockList(netherFortressBlocks);
            if (coords == null) {
                error("No nether fortress found.");
                return SINGLE_SUCCESS;
            }
            MutableComponent text = Component.literal("Fortress located at ");
            text.append(ChatUtils.formatCoords(coords));
            text.append(".");
            info(text);
            return SINGLE_SUCCESS;
        }));

        // End structures

        builder.then(literal("end_city").executes(_ -> {
            if (mc.level.dimension() != Level.END) {
                error("You need to be in the end to locate an end city.");
                return SINGLE_SUCCESS;
            }

            if (!BaritoneUtils.IS_AVAILABLE) {
                error("Locating this structure requires Baritone.");
                return SINGLE_SUCCESS;
            }

            Vec3 coords = findByBlockList(endCityBlocks);
            if (coords == null) {
                error("No end city found.");
                return SINGLE_SUCCESS;
            }
            MutableComponent text = Component.literal("End city located at ");
            text.append(ChatUtils.formatCoords(coords));
            text.append(".");
            info(text);
            return SINGLE_SUCCESS;
        }));

        // Misc structures

        builder.then(literal("lodestone").executes(_ -> {
            ItemStack stack = mc.player.getInventory().getSelectedItem();
            if (stack.getItem() != Items.COMPASS) {
                error("You need to hold a (highlight)lodestone(default) compass!");
                return SINGLE_SUCCESS;
            }
            DataComponentMap components = stack.getComponents();
            if (components == null) {
                error("Couldn't get the components data. Are you holding a (highlight)lodestone(default) compass?");
                return SINGLE_SUCCESS;
            }
            LodestoneTracker lodestoneTrackerComponent = components.get(DataComponents.LODESTONE_TRACKER);
            if (lodestoneTrackerComponent == null) {
                error("Couldn't get the components data. Are you holding a (highlight)lodestone(default) compass?");
                return SINGLE_SUCCESS;
            }

            if (lodestoneTrackerComponent.target().isEmpty()) {
                error("Couldn't get the lodestone's target!");
                return SINGLE_SUCCESS;
            }

            Vec3 coords = Vec3.atLowerCornerOf(lodestoneTrackerComponent.target().get().pos());
            MutableComponent text = Component.literal("Lodestone located at ");
            text.append(ChatUtils.formatCoords(coords));
            text.append(".");
            info(text);
            return SINGLE_SUCCESS;
        }));

        builder.then(literal("cancel").executes(_ -> {
            cancel();
            return SINGLE_SUCCESS;
        }));
    }

    private void cancel() {
        warning("Locate canceled");
        eyeTracker.stop();
        previousThrows.clear();
        previousThrowLevel = null;
    }

    private @Nullable Vec3 findByBlockList(List<Block> blockList) {
        List<BlockPos> posList = BaritoneAPI.getProvider().getWorldScanner().scanChunkRadius(BaritoneAPI.getProvider().getPrimaryBaritone().getPlayerContext(), blockList, 64, 10, 32);
        if (posList.isEmpty()) {
            return null;
        }
        if (posList.size() < 3) {
            warning("Only %d block(s) found. This search might be a false positive.", posList.size());
        }
        return new Vec3(posList.getFirst().getX(), posList.getFirst().getY(), posList.getFirst().getZ());
    }

    private void onEyeFlight(Vec3 start, Vec3 end) {
        StrongholdLocator.Ray ray = StrongholdLocator.Ray.of(start.x, start.z, end.x, end.z);
        if (ray == null) {
            error("The Eye didn't travel very far sideways. You might already be close to the stronghold.");
            return;
        }

        if (previousThrowLevel != mc.level) {
            previousThrows.clear();
            previousThrowLevel = mc.level;
        }

        // Check the new trajectory against every earlier throw, not just the most recent one.
        for (StrongholdLocator.Ray previous : previousThrows) {
            StrongholdLocator.Prediction crossing = StrongholdLocator.intersect(previous, ray);
            if (crossing != null) {
                previousThrows.clear();
                previousThrows.add(ray);
                printPrediction("Stronghold location (2+ eyes): ", crossing);
                return;
            }
        }

        if (previousThrows.size() >= 10) previousThrows.removeFirst();
        previousThrows.add(ray);

        List<StrongholdLocator.Prediction> predictions = StrongholdLocator.predictFromTrajectory(start.x, start.z, end.x, end.z, 3);
        if (predictions.isEmpty()) {
            error("Couldn't get a clear reading. Try throwing the Eye again from somewhere else.");
            return;
        }

        printPrediction("Possible stronghold location (1 eye): ", predictions.getFirst());
        for (int i = 1; i < predictions.size(); i++) printPrediction("Alternative: ", predictions.get(i));
        info("This is just an estimate for now. Throw another Eye of Ender from a different spot to narrow down the location.");
    }

    private void printPrediction(String label, StrongholdLocator.Prediction prediction) {
        MutableComponent text = Component.literal(label);
        text.append(ChatUtils.formatCoords(new Vec3(prediction.blockX(), 0, prediction.blockZ())));
        info(text);
    }

    /** Follows the next Eye of Ender thrown by the player and reports its flight path. */
    private static class EyeTracker {
        private static final int TIMEOUT_TICKS = 200;
        private static final int MIN_FLIGHT_TICKS = 20;
        /** Allows for the player moving between the throw and the server spawning the Eye. */
        private static final double MAX_SPAWN_DISTANCE_SQUARED = 36;

        private BiConsumer<Vec3, Vec3> onFlight;
        private Consumer<String> onFail;

        private Vec3 throwPosition;
        private Vec3 spawnPosition;
        private int entityId;
        private int ticksSinceThrow;
        private int flightTicks;

        private void start(BiConsumer<Vec3, Vec3> onFlight, Consumer<String> onFail) {
            stop();
            this.onFlight = onFlight;
            this.onFail = onFail;
            MeteorClient.EVENT_BUS.subscribe(this);
        }

        private void stop() {
            MeteorClient.EVENT_BUS.unsubscribe(this);
            throwPosition = null;
            spawnPosition = null;
            entityId = -1;
            ticksSinceThrow = 0;
            flightTicks = 0;
        }

        private void fail(String reason) {
            stop();
            onFail.accept(reason);
        }

        @EventHandler
        private void onSendPacket(PacketEvent.Send event) {
            if (spawnPosition != null || mc.player == null) return;

            if (event.packet instanceof ServerboundUseItemPacket packet && mc.player.getItemInHand(packet.hand()).is(Items.ENDER_EYE)) {
                throwPosition = mc.player.getEyePosition();
                ticksSinceThrow = 0;
            }
        }

        @EventHandler
        private void onReceivePacket(PacketEvent.Receive event) {
            if (!(event.packet instanceof ClientboundAddEntityPacket packet) || packet.getType() != EntityTypes.EYE_OF_ENDER) return;

            int id = packet.getId();
            Vec3 position = new Vec3(packet.getX(), packet.getY(), packet.getZ());

            // Packet events can run on the network thread.
            mc.execute(() -> {
                if (throwPosition == null || spawnPosition != null) return;
                if (throwPosition.distanceToSqr(position) > MAX_SPAWN_DISTANCE_SQUARED) return;

                entityId = id;
                spawnPosition = position;
            });
        }

        @EventHandler
        private void onTick(TickEvent.Post event) {
            if (mc.level == null || throwPosition == null) return;

            if (mc.level.dimension() != Level.OVERWORLD) fail("You need to stay in the Overworld while tracking the Eye.");
            else if (++ticksSinceThrow > TIMEOUT_TICKS) fail("Lost track of the Eye. Give it another try.");
            else if (spawnPosition != null && mc.level.getEntity(entityId) != null) flightTicks++;
        }

        @EventHandler
        private void onEntityRemoved(EntityRemovedEvent event) {
            if (spawnPosition == null || !(event.entity instanceof EyeOfEnder eye) || eye.getId() != entityId) return;

            if (flightTicks < MIN_FLIGHT_TICKS) {
                fail("The Eye disappeared too soon to get a reliable reading. Try again.");
                return;
            }

            Vec3 start = spawnPosition;
            Vec3 end = eye.position();
            stop();
            onFlight.accept(start, end);
        }

        @EventHandler
        private void onGameLeft(GameLeftEvent event) {
            stop();
        }
    }
}
