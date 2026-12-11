/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringRepresentableArgument;
import net.minecraft.core.Direction;

public class DirectionArgumentType extends StringRepresentableArgument<Direction> {
    public static final DirectionArgumentType INSTANCE = new DirectionArgumentType();
    public static final SerializableArgument.Type<DirectionArgumentType> TYPE = SerializableArgument.singletonType(INSTANCE);

    private DirectionArgumentType() {
        super(Direction.CODEC, Direction::values);
    }

    @Override
    public SerializableArgument.Type<DirectionArgumentType> type() {
        return TYPE;
    }

    public static ArgumentType<Direction> create() {
        return INSTANCE.toBrigadier();
    }
}
