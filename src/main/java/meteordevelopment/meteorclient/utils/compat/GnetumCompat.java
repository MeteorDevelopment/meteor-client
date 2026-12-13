/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

public final class GnetumCompat {
    private static final Field FLUSHING_FIELD = findFlushingField();

    private GnetumCompat() {
    }

    public static boolean isFlushing() {
        if (FLUSHING_FIELD == null) return false;

        try {
            return FLUSHING_FIELD.getBoolean(null);
        } catch (IllegalAccessException | LinkageError ignored) {
            return false;
        }
    }

    private static Field findFlushingField() {
        try {
            Class<?> gnetumClass = Class.forName(
                "me.decce.gnetum.Gnetum",
                false,
                GnetumCompat.class.getClassLoader()
            );
            Field field = gnetumClass.getField("flushing");

            if (field.getType() != boolean.class || !Modifier.isStatic(field.getModifiers())) return null;
            return field;
        } catch (ClassNotFoundException | NoSuchFieldException | LinkageError ignored) {
            return null;
        }
    }
}
