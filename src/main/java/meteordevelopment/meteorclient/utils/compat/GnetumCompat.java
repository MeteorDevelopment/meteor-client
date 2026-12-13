/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.compat;

public final class GnetumCompat {
    private static final ScopedValue<Boolean> FLUSHING = ScopedValue.newInstance();

    private GnetumCompat() {
    }

    public static boolean isFlushing() {
        return FLUSHING.isBound() && FLUSHING.get();
    }

    public static void runWhileFlushing(Runnable action) {
        ScopedValue.where(FLUSHING, true).run(action);
    }
}
