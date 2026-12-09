/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.extra;

import meteordevelopment.meteorclient.MeteorClient;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Supplies the custom cape shown on the local player's back and elytra. */
public final class MinusCapeManager {
    public static final Identifier CAPE_ID = Identifier.fromNamespaceAndPath("meteor-client", "testcape.png");

    private static final ClientAsset.Texture CAPE = new ClientAsset.ResourceTexture(CAPE_ID, CAPE_ID);

    private MinusCapeManager() {
    }

    public static boolean isEnabled() {
        MinusAestheticsConfig config = MinusAestheticsConfig.get();
        return config != null && config.customCape.get();
    }

    /** Returns the skin with the custom cape applied for the local player, or the given skin untouched. */
    public static PlayerSkin apply(AbstractClientPlayer player, PlayerSkin skin) {
        if (mc.player == null || player.getUUID() != mc.player.getUUID() || !isEnabled()) return skin;
        if (skin.cape() == CAPE && skin.elytra() == CAPE) return skin;

        return new PlayerSkin(skin.body(), CAPE, CAPE, skin.model(), skin.secure());
    }
}
