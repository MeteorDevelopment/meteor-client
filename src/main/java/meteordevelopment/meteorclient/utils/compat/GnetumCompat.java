/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.compat;

public final class GnetumCompat {
    private static volatile boolean flushing;

    private GnetumCompat() {
    }

    public static boolean isFlushing() {
        return flushing;
    }

    public static void setFlushing(boolean flushing) {
        GnetumCompat.flushing = flushing;
    }
}
