/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import meteordevelopment.meteorclient.mixininterface.IGpuDevice;

import java.util.ArrayList;
import java.util.List;

import static meteordevelopment.meteorclient.utils.Utils.getWindowHeight;
// [Meteor-] start
import static meteordevelopment.meteorclient.utils.Utils.getWindowWidth;
// [Meteor-] end

public class Scissor {
    public int x, y;
    public int width, height;
    // [Meteor-] start
    public double zoom = 1;
    // [Meteor-] end

    public final List<Runnable> postTasks = new ArrayList<>();

    public Scissor set(double x, double y, double width, double height) {
        if (width < 0) width = 0;
        if (height < 0) height = 0;

        this.x = (int) Math.round(x);
        this.y = (int) Math.round(y);
        this.width = (int) Math.round(width);
        this.height = (int) Math.round(height);

        postTasks.clear();

        return this;
    }

    public void push() {
        // [Meteor-] start
        // The device scissor ignores matrices, so apply the zoom around the window center here
        double centerX = getWindowWidth() / 2.0;
        double centerY = getWindowHeight() / 2.0;
        int zoomedX = (int) Math.round(centerX + (x - centerX) * zoom);
        int zoomedY = (int) Math.round(centerY + (y - centerY) * zoom);
        int zoomedWidth = (int) Math.round(width * zoom);
        int zoomedHeight = (int) Math.round(height * zoom);

        ((IGpuDevice) RenderSystem.getDevice()).meteor$pushScissor(zoomedX, getWindowHeight() - zoomedY - zoomedHeight, zoomedWidth, zoomedHeight);
        // [Meteor-] end
    }

    public void pop() {
        ((IGpuDevice) RenderSystem.getDevice()).meteor$popScissor();
    }
}
