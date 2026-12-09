/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens.extra;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Pill shaped glass buttons of the title screen's top bar: the account switcher and the close button. */
abstract class TopBarButton extends AbstractButton {
    static final int BACKGROUND = 0xB810131A;
    static final int BORDER = 0x30FFFFFF;
    private static final int TEXT = 0xFFE6EAF0;
    private static final int MUTED_TEXT = 0xFF9AA3B2;
    private static final int ONLINE = 0xFF5BE49B;
    private static final int DANGER = 0xFFF0626B;
    private static final float TRANSITION_MILLIS = 140;

    private final Runnable action;

    protected float hover;
    private long lastFrame = Util.getMillis();

    private TopBarButton(int x, int y, int width, int height, Component message, Runnable action) {
        super(x, y, width, height, message);

        this.action = action;
    }

    /** The accent drawn when hovered, also used to tint the border. */
    abstract int accent();

    abstract void renderContents(GuiGraphicsExtractor graphics, int color);

    @Override
    public void onPress(@NonNull InputWithModifiers input) {
        action.run();
    }

    @Override
    protected void extractContents(@NonNull GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        long now = Util.getMillis();
        float step = (now - lastFrame) / TRANSITION_MILLIS;
        lastFrame = now;
        hover = Math.clamp(hover + (isHoveredOrFocused() ? step : -step), 0, 1);

        float radius = height / 2f;

        GlassShapes.roundedRect(graphics, getX(), getY(), width, height, radius, GlassShapes.mix(BACKGROUND, GlassShapes.withAlpha(accent(), 0.3f), hover));
        GlassShapes.roundedBorder(graphics, getX(), getY(), width, height, radius, 1, GlassShapes.mix(BORDER, accent(), hover));

        renderContents(graphics, GlassShapes.mix(TEXT, accent(), hover));
    }

    @Override
    protected void updateWidgetNarration(@NonNull NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }

    /** Shows the current account's face and name; opens the account manager. */
    static class Account extends TopBarButton {
        private static final String CHEVRON = "▾";

        private final String username;
        private final @Nullable Supplier<PlayerSkin> skin;

        Account(int x, int y, int height, String username, @Nullable Supplier<PlayerSkin> skin, Runnable action) {
            super(x, y, mc.font.width(username) + mc.font.width(CHEVRON) + 42, height, Component.literal(username), action);

            this.username = username;
            this.skin = skin;
        }

        @Override
        int accent() {
            return AestheticTitleScreen.BABY_BLUE;
        }

        @Override
        void renderContents(GuiGraphicsExtractor graphics, int color) {
            int textY = getY() + (height - 8) / 2;

            if (skin != null) PlayerFaceExtractor.extractRenderState(graphics, skin.get(), getX() + 6, getY() + (height - 12) / 2, 12);
            graphics.text(mc.font, username, getX() + 22, textY, color);
            graphics.text(mc.font, CHEVRON, getX() + 22 + mc.font.width(username) + 4, textY, MUTED_TEXT);
            GlassShapes.circle(graphics, getX() + width - 8, getY() + height / 2f, 2.5f, ONLINE);
        }
    }

    /** A square close button that exits the game. */
    static class Close extends TopBarButton {
        Close(int x, int y, int size, Runnable action) {
            super(x, y, size, size, Component.literal("Quit"), action);
        }

        @Override
        int accent() {
            return DANGER;
        }

        @Override
        void renderContents(GuiGraphicsExtractor graphics, int color) {
            graphics.centeredText(mc.font, "✕", getX() + width / 2, getY() + (height - 8) / 2, color);
        }
    }
}
