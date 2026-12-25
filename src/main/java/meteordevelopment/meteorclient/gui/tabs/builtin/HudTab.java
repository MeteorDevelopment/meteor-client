/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.tabs.builtin;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.tabs.Tab;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import meteordevelopment.meteorclient.gui.tabs.WindowTabScreen;
import meteordevelopment.meteorclient.gui.widgets.containers.WContainer;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WCheckbox;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.screens.HudEditorScreen;
import meteordevelopment.meteorclient.utils.misc.NbtUtils;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import org.jspecify.annotations.NonNull;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class HudTab extends Tab {
    public HudTab() {
        super("HUD");
    }

    @Override
    public TabScreen createScreen(GuiTheme theme) {
        return new HudScreen(theme, this);
    }

    @Override
    public boolean isScreen(Screen screen) {
        return screen instanceof HudScreen;
    }

    public static class HudScreen extends WindowTabScreen {
        private WContainer settingsContainer;
        private WCheckbox activeCheckbox;
        private boolean activeCheckboxPressed;
        private final Hud hud;

        public HudScreen(GuiTheme theme, Tab tab) {
            super(theme, tab);

            hud = Hud.get();
            hud.settings.onActivated();
        }

        @Override
        public void initWidgets() {
            activeCheckbox = null;
            activeCheckboxPressed = false;

            settingsContainer = add(theme.verticalList()).expandX().widget();
            settingsContainer.add(theme.settings(hud.settings)).expandX().widget();

            add(theme.horizontalSeparator()).expandX();

            WButton openEditor = add(theme.button("Edit")).expandX().widget();
            openEditor.action = () -> mc.gui.setScreen(new HudEditorScreen(theme));

            WHorizontalList buttons = add(theme.horizontalList()).expandX().widget();
            buttons.add(theme.confirmedButton("Clear", "Confirm")).expandX().widget().action = hud::clear;
            buttons.add(theme.confirmedButton("Reset to default elements", "Confirm")).expandX().widget().action = hud::resetToDefaultElements;

            add(theme.horizontalSeparator()).expandX();

            WHorizontalList bottom = add(theme.horizontalList()).expandX().widget();

            bottom.add(theme.label("Active: "));
            activeCheckbox = bottom.add(theme.checkbox(hud.active)).expandCellX().widget();
            activeCheckbox.action = () -> hud.active = activeCheckbox.checked;

            WButton resetSettings = bottom.add(theme.button(GuiRenderer.RESET)).widget();
            resetSettings.action = hud.settings::reset;
            resetSettings.tooltip = "Reset";
        }

        @Override
        public boolean mouseClicked(@NonNull MouseButtonEvent click, boolean doubled) {
            // The scroll view can miss this row, so WPressable never sees mouseOver and
            // the click is dropped. Dispatch it straight to the checkbox when the cursor
            // is on it. Every other widget still goes through the normal screen path.
            if (!locked && activeCheckbox != null) {
                MouseButtonEvent guiClick = toGuiEvent(click);

                if (activeCheckbox.isOver(guiClick.x(), guiClick.y())) {
                    refreshHover(guiClick);
                    activeCheckbox.mouseOver = true;
                    activeCheckboxPressed = activeCheckbox.mouseClicked(guiClick, doubled);
                    if (activeCheckboxPressed) return true;
                }
            }

            return super.mouseClicked(click, doubled);
        }

        @Override
        public boolean mouseReleased(@NonNull MouseButtonEvent click) {
            if (activeCheckboxPressed && activeCheckbox != null) {
                activeCheckboxPressed = false;
                activeCheckbox.mouseReleased(toGuiEvent(click));
                return true;
            }

            activeCheckboxPressed = false;
            return super.mouseReleased(click);
        }

        @Override
        public void tick() {
            super.tick();

            // Follow the HUD bind while this screen is open. Skip during a press so
            // release still toggles from the value the click started with.
            if (activeCheckbox != null && !activeCheckboxPressed) activeCheckbox.checked = hud.active;
            hud.settings.tick(settingsContainer, theme);
        }

        @Override
        public boolean toClipboard() {
            return NbtUtils.toClipboard(hud);
        }

        @Override
        public boolean fromClipboard() {
            return NbtUtils.fromClipboard(hud);
        }
    }
}
