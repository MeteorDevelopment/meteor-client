/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.utils.player;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/** Shared approximation of an entity's airborne trajectory. */
public final class PredictionUtils {
    private static final double HORIZONTAL_AIR_DRAG = 0.91;
    private static final double VERTICAL_AIR_DRAG = 0.98;

    private PredictionUtils() {
    }

    /** Predicts positions for the requested number of future ticks, excluding the current position. */
    public static List<Vec3> predict(Entity entity, int ticks) {
        if (entity == null) return List.of();
        return predict(entity, ticks, entity.getGravity(), HORIZONTAL_AIR_DRAG, VERTICAL_AIR_DRAG);
    }

    /** Allows callers to provide environment-specific gravity and a uniform drag coefficient. */
    public static List<Vec3> predict(Entity entity, int ticks, double gravity, double drag) {
        return predict(entity, ticks, gravity, drag, drag);
    }

    private static List<Vec3> predict(Entity entity, int ticks, double gravity, double horizontalDrag, double verticalDrag) {
        if (entity == null || ticks <= 0 || !Double.isFinite(gravity)
            || !Double.isFinite(horizontalDrag) || !Double.isFinite(verticalDrag)) return List.of();

        Vec3 position = entity.position();
        Vec3 velocity = entity.getDeltaMovement();
        AABB boundingBox = entity.getBoundingBox();
        List<Vec3> positions = new ArrayList<>(ticks);

        for (int tick = 0; tick < ticks; tick++) {
            Vec3 movement = collide(entity, velocity, boundingBox);
            boundingBox = boundingBox.move(movement);
            position = position.add(movement);
            positions.add(position);

            double xVelocity = movement.x != velocity.x ? 0 : velocity.x;
            double yVelocity = movement.y != velocity.y ? 0 : velocity.y;
            double zVelocity = movement.z != velocity.z ? 0 : velocity.z;
            velocity = new Vec3(xVelocity * horizontalDrag, (yVelocity - gravity) * verticalDrag, zVelocity * horizontalDrag);
        }

        return List.copyOf(positions);
    }

    /** Predicts positions using both block and entity collision shapes. */
    public static List<Vec3> predictWithCollisions(Entity entity, int ticks) {
        return predict(entity, ticks);
    }

    /**
     * Resolves movement against nearby blocks and entities without mutating the entity.
     * Also used by modules that need custom gravity or input simulation.
     */
    public static Vec3 collide(Entity entity, Vec3 movement, AABB boundingBox) {
        if (entity == null || movement == null || boundingBox == null) return Vec3.ZERO;

        Level level = entity.level();
        AABB sweptBox = boundingBox.expandTowards(movement);
        List<VoxelShape> collisions = new ArrayList<>();
        for (VoxelShape shape : level.getBlockCollisions(entity, sweptBox)) collisions.add(shape);
        for (VoxelShape shape : level.getEntityCollisions(entity, sweptBox)) collisions.add(shape);

        return Entity.collideBoundingBox(entity, movement, boundingBox, level, collisions);
    }

    public static Vec3 predictPosition(Entity entity, int ticks) {
        if (entity == null) return Vec3.ZERO;
        if (ticks <= 0) return entity.position();
        List<Vec3> positions = predict(entity, ticks);
        return positions.isEmpty() ? entity.position() : positions.get(positions.size() - 1);
    }
}
