/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens.extra;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Rounded translucent button showing either its label or an icon, with an eased hover state. */
class GlassButton extends AbstractButton {
    private static final float TRANSITION_MILLIS = 140;

    private final Runnable action;
    private final @Nullable Icon icon;

    private float hover;
    private long lastFrame = Util.getMillis();

    GlassButton(int x, int y, int width, int height, Component message, @Nullable Icon icon, Runnable action) {
        super(x, y, width, height, message);

        this.icon = icon;
        this.action = action;
    }

    @Override
    public void onPress(@NonNull InputWithModifiers input) {
        action.run();
    }

    @Override
    protected void extractContents(@NonNull GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        long now = Util.getMillis();
        float step = (now - lastFrame) / TRANSITION_MILLIS;
        lastFrame = now;
        hover = Math.clamp(hover + (active && isHoveredOrFocused() ? step : -step), 0, 1);

        float radius = icon == null ? height / 2f : 6;

        if (icon != null && hover > 0) {
            for (int i = 3; i > 0; i--) {
                GlassShapes.roundedRect(graphics, getX() - i, getY() - i, width + i * 2, height + i * 2, radius + i,
                    GlassShapes.withAlpha(AestheticTitleScreen.BABY_BLUE, hover * 0.1f));
            }
        }

        GlassShapes.roundedRect(graphics, getX(), getY(), width, height, radius, GlassShapes.mix(0x8010141C, 0xB0213444, hover));
        GlassShapes.roundedBorder(graphics, getX(), getY(), width, height, radius, 0.5f, GlassShapes.mix(0x30FFFFFF, AestheticTitleScreen.BABY_BLUE, hover));

        int color = active ? GlassShapes.mix(0xFFE6EAF0, AestheticTitleScreen.BABY_BLUE, hover) : 0xFF6B7280;

        if (icon == null) graphics.centeredText(mc.font, getMessage(), getX() + width / 2, getY() + (height - 8) / 2, color);
        else icon.render(graphics, getX() + width / 2f, getY() + height / 2f, color);
    }

    @Override
    protected void updateWidgetNarration(@NonNull NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }

    /** Dock icons, drawn within a 12x12 box around the given center. */
    enum Icon {
        Singleplayer {
            @Override
            void render(GuiGraphicsExtractor graphics, float x, float y, int color) {
                person(graphics, x, y, color);
            }
        },
        Multiplayer {
            @Override
            void render(GuiGraphicsExtractor graphics, float x, float y, int color) {
                person(graphics, x - 4, y, color);
                person(graphics, x + 4, y, color);
            }
        },
        Accounts {
            @Override
            void render(GuiGraphicsExtractor graphics, float x, float y, int color) {
                GlassShapes.roundedBorder(graphics, x - 6, y - 4.5f, 12, 9, 2, 1, color);
                GlassShapes.circle(graphics, x - 2.5f, y, 1.5f, color);
                GlassShapes.roundedRect(graphics, x + 0.5f, y - 2, 3.5f, 1, 0.5f, color);
                GlassShapes.roundedRect(graphics, x + 0.5f, y + 1, 3.5f, 1, 0.5f, color);
            }
        },
        ClickGui {
            @Override
            void render(GuiGraphicsExtractor graphics, float x, float y, int color) {
                for (int column = 0; column < 2; column++) {
                    for (int row = 0; row < 2; row++) {
                        GlassShapes.roundedRect(graphics, x - 5.5f + column * 6, y - 5.5f + row * 6, 5, 5, 1.5f, color);
                    }
                }
            }
        },
        Aesthetics {
            @Override
            void render(GuiGraphicsExtractor graphics, float x, float y, int color) {
                GlassShapes.crescent(graphics, x, y, 5.5f, 2.5f, -1.5f, 4.5f, color);
                GlassShapes.circle(graphics, x + 3.5f, y - 2.5f, 1.25f, color);
            }
        },
        Options {
            @Override
            void render(GuiGraphicsExtractor graphics, float x, float y, int color) {
                for (int i = 0; i < 3; i++) {
                    float lineY = y - 4 + i * 4;
                    GlassShapes.roundedRect(graphics, x - 6, lineY - 0.5f, 12, 1, 0.5f, color);
                    GlassShapes.circle(graphics, x + (i == 1 ? -2.5f : 2.5f), lineY, 1.75f, color);
                }
            }
        };

        abstract void render(GuiGraphicsExtractor graphics, float x, float y, int color);

        private static void person(GuiGraphicsExtractor graphics, float x, float y, int color) {
            GlassShapes.circle(graphics, x, y - 2.5f, 2.5f, color);
            GlassShapes.roundedRect(graphics, x - 3.5f, y + 1, 7, 4.5f, 2.25f, color);
        }
    }
}
