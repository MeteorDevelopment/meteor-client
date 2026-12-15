/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.PostInit;
import meteordevelopment.meteorclient.utils.misc.Pool;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fStack;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class RenderUtils {
    public static Vec3 center;
    public static final Matrix4f projection = new Matrix4f();

    private static final Pool<RenderBlock> renderBlockPool = new Pool<>(RenderBlock::new);
    private static final Map<Long, RenderBlock> renderBlocks = new LinkedHashMap<>();

    // Reused on the render thread to avoid allocating matrix/vector scratch objects per update.
    private static final Matrix4f inverseProjection = new Matrix4f();
    private static final Matrix4f inverseView = new Matrix4f();
    private static final Vector4f screenCenter = new Vector4f();

    private RenderUtils() {
    }

    @PostInit
    public static void init() {
        MeteorClient.EVENT_BUS.subscribe(RenderUtils.class);
    }

    public static boolean isShaderPackInUse() {
        return IrisApi.getInstance().isShaderPackInUse();
    }

    // Items
    public static void drawItem(GuiGraphicsExtractor graphics, ItemStack itemStack, int x, int y, float scale, boolean overlay, String countOverride, boolean disableGuiScale) {
        Matrix3x2fStack matrices = graphics.pose();
        matrices.pushMatrix();

        try {
            if (disableGuiScale) {
                matrices.scale(1.0f / mc.getWindow().getGuiScale());
            }

            matrices.scale(scale, scale);

            int scaledX = (int) (x / scale);
            int scaledY = (int) (y / scale);

            graphics.item(itemStack, scaledX, scaledY);
            if (overlay) graphics.itemDecorations(mc.font, itemStack, scaledX, scaledY, countOverride);
        } finally {
            matrices.popMatrix();
        }
    }

    public static void drawItem(GuiGraphicsExtractor graphics, ItemStack itemStack, int x, int y, float scale, boolean overlay) {
        drawItem(graphics, itemStack, x, y, scale, overlay, null, true);
    }

    public static void updateScreenCenter(Matrix4fc projection, Matrix4fc view) {
        RenderUtils.projection.set(projection);

        inverseProjection.set(projection).invert();
        inverseView.set(view).invert();

        screenCenter.set(0, 0, 0, 1).mul(inverseProjection).mul(inverseView);
        screenCenter.div(screenCenter.w);

        Vec3 camera = mc.gameRenderer.mainCamera().position();
        center = new Vec3(camera.x + screenCenter.x, camera.y + screenCenter.y, camera.z + screenCenter.z);
    }

    public static void renderTickingBlock(BlockPos blockPos, Color sideColor, Color lineColor, ShapeMode shapeMode, int excludeDir, int duration, boolean fade, boolean shrink) {
        long positionKey = blockPos.asLong();

        // Replace an existing effect at this position in constant time.
        RenderBlock previous = renderBlocks.remove(positionKey);
        if (previous != null) renderBlockPool.free(previous);

        renderBlocks.put(positionKey, renderBlockPool.get().set(blockPos, sideColor, lineColor, shapeMode, excludeDir, duration, fade, shrink));
    }

    @EventHandler
    private static void onTick(TickEvent.Pre event) {
        if (renderBlocks.isEmpty()) return;

        Iterator<RenderBlock> iterator = renderBlocks.values().iterator();
        while (iterator.hasNext()) {
            RenderBlock renderBlock = iterator.next();
            renderBlock.tick();

            if (renderBlock.ticks <= 0) {
                iterator.remove();
                renderBlockPool.free(renderBlock);
            }
        }
    }

    @EventHandler
    private static void onRender(Render3DEvent event) {
        for (RenderBlock renderBlock : renderBlocks.values()) renderBlock.render(event);
    }

    public static class RenderBlock {
        public BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        public Color sideColor, lineColor;
        public ShapeMode shapeMode;
        public int excludeDir;

        public int ticks, duration;
        public boolean fade, shrink;

        public RenderBlock set(BlockPos blockPos, Color sideColor, Color lineColor, ShapeMode shapeMode, int excludeDir, int duration, boolean fade, boolean shrink) {
            pos.set(blockPos);
            this.sideColor = sideColor;
            this.lineColor = lineColor;
            this.shapeMode = shapeMode;
            this.excludeDir = excludeDir;
            this.fade = fade;
            this.shrink = shrink;
            this.duration = Math.max(1, duration);
            this.ticks = this.duration;

            return this;
        }

        public void tick() {
            ticks--;
        }

        public void render(Render3DEvent event) {
            int preSideA = sideColor.a;
            int preLineA = lineColor.a;
            double x1 = pos.getX(), y1 = pos.getY(), z1 = pos.getZ(),
                x2 = pos.getX() + 1, y2 = pos.getY() + 1, z2 = pos.getZ() + 1;

            double d = Math.max(0.0, Math.min(1.0, (ticks - event.tickDelta) / (double) duration));

            try {
                if (fade) {
                    sideColor.a = (int) (sideColor.a * d);
                    lineColor.a = (int) (lineColor.a * d);
                }
                if (shrink) {
                    x1 += d;
                    y1 += d;
                    z1 += d;
                    x2 -= d;
                    y2 -= d;
                    z2 -= d;
                }

                event.renderer.box(x1, y1, z1, x2, y2, z2, sideColor, lineColor, shapeMode, excludeDir);
            } finally {
                sideColor.a = preSideA;
                lineColor.a = preLineA;
            }
        }
    }
}
