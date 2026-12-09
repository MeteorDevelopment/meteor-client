/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.extra;

import meteordevelopment.meteorclient.gui.screens.extra.AestheticTitleScreen;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.ProvidedStringSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.Settings;
import meteordevelopment.meteorclient.systems.System;
import meteordevelopment.meteorclient.systems.Systems;
import net.minecraft.nbt.CompoundTag;

public class MinusAestheticsConfig extends System<MinusAestheticsConfig> {
    public final Settings settings = new Settings();

    private final SettingGroup sgClickGui = settings.createGroup("ClickGUI");

    public final Setting<OpenAnimation> openAnimation = sgClickGui.add(new EnumSetting.Builder<OpenAnimation>()
        .name("open-animation")
        .description("Animation played when the ClickGUI opens, reversed when it closes.")
        .defaultValue(OpenAnimation.FadeAndScale)
        .build()
    );

    private final SettingGroup sgTitleScreen = settings.createGroup("Title Screen");

    public final Setting<Boolean> customTitleScreen = sgTitleScreen.add(new BoolSetting.Builder()
        .name("custom-title-screen")
        .description("Replace the vanilla title screen with the Meteor- one.")
        .defaultValue(true)
        .onChanged(value -> AestheticTitleScreen.refresh())
        .build()
    );

    private final SettingGroup sgCape = settings.createGroup("Cape");

    public final Setting<Boolean> customCape = sgCape.add(new BoolSetting.Builder()
        .name("custom-cape")
        .description("Show the Meteor- custom cape on your back and elytra.")
        .defaultValue(true)
        .build()
    );

    public final Setting<String> selectedCape = sgCape.add(new ProvidedStringSetting.Builder()
        .name("cape")
        .description("The cape to wear, taken from the bundled capes and the meteor-client/capes folder.")
        .defaultValue(MinusCapeManager.DEFAULT_CAPE)
        .supplier(MinusCapeManager::names)
        .build()
    );

    public MinusAestheticsConfig() {
        super("minus-aesthetics");
    }

    public static MinusAestheticsConfig get() {
        return Systems.get(MinusAestheticsConfig.class);
    }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.put("settings", settings.toTag());

        return tag;
    }

    @Override
    public MinusAestheticsConfig fromTag(CompoundTag tag) {
        tag.getCompound("settings").ifPresent(settings::fromTag);

        return this;
    }

    public enum OpenAnimation {
        None(false, false),
        Fade(true, false),
        Scale(false, true),
        FadeAndScale(true, true);

        private static final double START_ZOOM = 0.9;

        private final boolean fade, scale;

        OpenAnimation(boolean fade, boolean scale) {
            this.fade = fade;
            this.scale = scale;
        }

        /** Advances the linear animation progress, which stays within 0 and 1. */
        public double advance(double progress, double seconds, boolean closing) {
            if (this == None) return closing ? 0 : 1;

            // Scaling is slower than the stock fade so that the movement is visible
            double speed = scale ? 8 : 14;
            return Math.clamp(progress + seconds * speed * (closing ? -1 : 1), 0, 1);
        }

        public double alpha(double progress) {
            if (fade) return progress;
            return progress > 0 ? 1 : 0;
        }

        public double zoom(double progress) {
            if (!scale) return 1;

            double eased = 1 - Math.pow(1 - progress, 3);
            return START_ZOOM + (1 - START_ZOOM) * eased;
        }
    }
}
