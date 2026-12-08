/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens.extra;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Random;

/** Drifting bokeh snow. Positions are a pure function of time, so resizing never resets it. */
final class SnowField {
    private static final int COUNT = 75;
    private static final float MARGIN = 8;

    private final Flake[] flakes = new Flake[COUNT];

    SnowField() {
        Random random = new Random();

        for (int i = 0; i < COUNT; i++) {
            float depth = random.nextFloat();

            flakes[i] = new Flake(
                random.nextFloat(),
                random.nextFloat(),
                0.6f + depth * depth * 2.4f,
                6 + depth * 16,
                3 + random.nextFloat() * 9,
                0.3f + random.nextFloat() * 0.8f,
                random.nextFloat() * (float) (Math.PI * 2),
                0.55f - depth * 0.3f,
                random.nextBoolean() ? 0xFFFFFFFF : AestheticTitleScreen.BABY_BLUE
            );
        }
    }

    void render(GuiGraphicsExtractor graphics, int width, int height, double seconds) {
        float travel = height + MARGIN * 2;

        for (Flake flake : flakes) {
            float y = (float) ((flake.y * travel + seconds * flake.fallSpeed) % travel) - MARGIN;
            float x = flake.x * width + (float) Math.sin(seconds * flake.swaySpeed + flake.phase) * flake.sway;

            GlassShapes.circle(graphics, x, y, flake.radius * 1.8f, GlassShapes.withAlpha(flake.color, flake.alpha * 0.25f));
            GlassShapes.circle(graphics, x, y, flake.radius, GlassShapes.withAlpha(flake.color, flake.alpha));
        }
    }

    private record Flake(float x, float y, float radius, float fallSpeed, float sway, float swaySpeed, float phase, float alpha, int color) {
    }
}
