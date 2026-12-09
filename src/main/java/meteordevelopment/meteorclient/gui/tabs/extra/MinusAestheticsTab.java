/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.tabs.extra;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.tabs.Tab;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import meteordevelopment.meteorclient.gui.tabs.WindowTabScreen;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.systems.extra.MinusAestheticsConfig;
import meteordevelopment.meteorclient.systems.extra.MinusCapeManager;
import meteordevelopment.meteorclient.utils.misc.NbtUtils;
import net.minecraft.client.gui.screens.Screen;

public class MinusAestheticsTab extends Tab {
    public MinusAestheticsTab() {
        super("MinusAesthetics");
    }

    @Override
    public TabScreen createScreen(GuiTheme theme) {
        return new MinusAestheticsScreen(theme, this);
    }

    @Override
    public boolean isScreen(Screen screen) {
        return screen instanceof MinusAestheticsScreen;
    }

    private static class MinusAestheticsScreen extends WindowTabScreen {
        public MinusAestheticsScreen(GuiTheme theme, Tab tab) {
            super(theme, tab);

            MinusAestheticsConfig.get().settings.onActivated();
        }

        @Override
        public void initWidgets() {
            add(theme.settings(MinusAestheticsConfig.get().settings)).expandX();

            WHorizontalList capeButtons = add(theme.horizontalList()).expandX().widget();
            capeButtons.add(theme.button("Reload Capes")).expandX().widget().action = () -> {
                MinusCapeManager.reload();
                reload();
            };
            capeButtons.add(theme.button("Open Cape Folder")).expandX().widget().action = MinusCapeManager::openUserFolder;
        }

        @Override
        public void tick() {
            super.tick();

            MinusAestheticsConfig.get().settings.tick(window, theme);
        }

        @Override
        public boolean toClipboard() {
            return NbtUtils.toClipboard(MinusAestheticsConfig.get());
        }

        @Override
        public boolean fromClipboard() {
            return NbtUtils.fromClipboard(MinusAestheticsConfig.get());
        }
    }
}
