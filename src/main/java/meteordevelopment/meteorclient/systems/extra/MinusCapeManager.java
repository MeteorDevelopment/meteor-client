/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.extra;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.NativeImage;
import meteordevelopment.meteorclient.MeteorClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Discovers bundled and user capes and applies the selected one to the local player's back and elytra. */
public final class MinusCapeManager {
    public static final String DEFAULT_CAPE = "Blue Ender";

    private static final String BUNDLED_DIR = "assets/" + MeteorClient.MOD_ID + "/capes";

    private static final Map<String, ClientAsset.Texture> CAPES = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private static final List<Identifier> USER_TEXTURES = new ArrayList<>();

    private static boolean loaded;

    private static PlayerSkin cachedBase;
    private static ClientAsset.Texture cachedCape;
    private static PlayerSkin cachedResult;

    private MinusCapeManager() {
    }

    public static Path userCapeDir() {
        return MeteorClient.FOLDER.toPath().resolve("capes");
    }

    public static boolean isEnabled() {
        MinusAestheticsConfig config = MinusAestheticsConfig.get();
        return config != null && config.customCape.get();
    }

    /** Display names of all discovered capes, such as "Blue Ender" for blue_ender.png. */
    public static String[] names() {
        ensureLoaded();
        return CAPES.keySet().toArray(String[]::new);
    }

    /** Returns the skin with the selected cape applied for the local player, or the given skin untouched. */
    public static PlayerSkin apply(AbstractClientPlayer player, PlayerSkin skin) {
        if (mc.player == null || !player.getUUID().equals(mc.player.getUUID()) || !isEnabled()) return skin;

        ClientAsset.Texture cape = selected();
        if (cape == null) return skin;

        if (cachedResult == null || cachedBase != skin || cachedCape != cape) {
            cachedBase = skin;
            cachedCape = cape;
            cachedResult = new PlayerSkin(skin.body(), cape, cape, skin.model(), skin.secure());
        }

        return cachedResult;
    }

    /** Rescans both cape folders and frees the textures created for the previous scan. */
    public static void reload() {
        releaseUserTextures();
        CAPES.clear();
        cachedBase = null;
        cachedCape = null;
        cachedResult = null;

        loadBundled();
        loadUser();
        loaded = true;
    }

    public static void openUserFolder() {
        try {
            Files.createDirectories(userCapeDir());
        } catch (IOException e) {
            MeteorClient.LOG.error("Could not create the cape folder", e);
            return;
        }

        Blaze3D.openUri(userCapeDir().toUri());
    }

    private static ClientAsset.Texture selected() {
        ensureLoaded();

        ClientAsset.Texture cape = CAPES.get(displayName(MinusAestheticsConfig.get().selectedCape.get()));
        if (cape != null) return cape;

        cape = CAPES.get(DEFAULT_CAPE);
        if (cape != null) return cape;

        return CAPES.values().stream().findFirst().orElse(null);
    }

    private static void ensureLoaded() {
        if (!loaded) reload();
    }

    private static void releaseUserTextures() {
        for (Identifier id : USER_TEXTURES) mc.getTextureManager().release(id);
        USER_TEXTURES.clear();
    }

    private static void loadBundled() {
        Path dir = FabricLoader.getInstance().getModContainer(MeteorClient.MOD_ID)
            .flatMap(container -> container.findPath(BUNDLED_DIR))
            .orElse(null);
        if (dir == null) return;

        try (Stream<Path> files = Files.list(dir)) {
            files.filter(MinusCapeManager::isPng).forEach(file -> {
                String fileName = file.getFileName().toString();
                Identifier id = Identifier.fromNamespaceAndPath(MeteorClient.MOD_ID, "capes/" + fileName);
                CAPES.put(displayName(baseName(fileName)), new ClientAsset.ResourceTexture(id, id));
            });
        } catch (IOException e) {
            MeteorClient.LOG.error("Could not scan the bundled capes", e);
        }
    }

    private static void loadUser() {
        Path dir = userCapeDir();

        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            MeteorClient.LOG.error("Could not create the cape folder", e);
            return;
        }

        Set<String> usedPaths = new HashSet<>();

        try (Stream<Path> files = Files.list(dir)) {
            files.filter(MinusCapeManager::isPng).sorted().forEach(file -> loadUserCape(file, usedPaths));
        } catch (IOException e) {
            MeteorClient.LOG.error("Could not scan the user capes", e);
        }
    }

    private static void loadUserCape(Path file, Set<String> usedPaths) {
        String name = baseName(file.getFileName().toString());

        // Identifier paths only allow [a-z0-9/._-]
        String path = "user_cape_" + name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
        if (!usedPaths.add(path)) {
            MeteorClient.LOG.warn("Skipping cape '{}', its name clashes with another cape", file.getFileName());
            return;
        }

        NativeImage image;
        try (InputStream in = Files.newInputStream(file)) {
            image = NativeImage.read(in);
        } catch (IOException e) {
            MeteorClient.LOG.warn("Skipping cape '{}', it is not a readable image", file.getFileName());
            return;
        }

        if (image.getWidth() != image.getHeight() * 2) {
            MeteorClient.LOG.warn("Skipping cape '{}', its size {}x{} is not a 2:1 aspect ratio", file.getFileName(), image.getWidth(), image.getHeight());
            image.close();
            return;
        }

        Identifier id = MeteorClient.identifier(path);
        mc.getTextureManager().register(id, new DynamicTexture(() -> id.toString(), image));
        USER_TEXTURES.add(id);
        CAPES.put(displayName(name), new ClientAsset.ResourceTexture(id, id));
    }

    private static boolean isPng(Path file) {
        return Files.isRegularFile(file) && file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png");
    }

    private static String baseName(String fileName) {
        return fileName.substring(0, fileName.length() - ".png".length());
    }

    /** Turns a file name such as blue_ender into the display name Blue Ender. Applying it twice changes nothing. */
    private static String displayName(String name) {
        StringBuilder out = new StringBuilder();

        for (String word : name.trim().split("[\\s_-]+")) {
            if (word.isEmpty()) continue;
            if (!out.isEmpty()) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word, 1, word.length());
        }

        return out.toString();
    }
}
