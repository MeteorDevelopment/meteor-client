/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixininterface;

public interface IEntity {
    boolean meteor$isInWater();
    void meteor$setInWater(boolean inWater);
}
