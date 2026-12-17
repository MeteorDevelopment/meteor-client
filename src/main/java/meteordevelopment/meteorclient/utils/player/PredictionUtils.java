/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.utils.player;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/** Shared approximation of an entity's trajectory. */
public final class PredictionUtils {
    private static final double HORIZONTAL_AIR_DRAG = 0.91;
    private static final double VERTICAL_AIR_DRAG = 0.98;
    private static final double GROUND_PROBE_DISTANCE = 1.0E-5;
    private static final double SUPPORT_HEIGHT_EPSILON = 1.0E-4;
    private static final int MAX_PREDICTION_TICKS = 200;

    private PredictionUtils() {
    }

    /** Predicts positions for the requested number of future ticks, excluding the current position. */
    public static List<Vec3> predict(Entity entity, int ticks) {
        return predict(entity, ticks, entity == null ? Double.NaN : entity.getGravity(),
            HORIZONTAL_AIR_DRAG, VERTICAL_AIR_DRAG);
    }

    /** Allows callers to provide environment-specific gravity and a uniform drag coefficient. */
    public static List<Vec3> predict(Entity entity, int ticks, double gravity, double drag) {
        return predict(entity, ticks, gravity, drag, drag);
    }

    private static List<Vec3> predict(Entity entity, int ticks, double gravity, double horizontalDrag, double verticalDrag) {
        if (!isValid(entity, ticks, gravity, horizontalDrag, verticalDrag)) return List.of();

        int predictionTicks = Math.min(ticks, MAX_PREDICTION_TICKS);
        List<Vec3> positions = new ArrayList<>(predictionTicks);
        simulate(entity, predictionTicks, gravity, horizontalDrag, verticalDrag, positions);
        return List.copyOf(positions);
    }

    private static boolean isValid(Entity entity, int ticks, double gravity, double horizontalDrag, double verticalDrag) {
        return entity != null && ticks > 0 && Double.isFinite(gravity) && gravity >= 0
            && isValidDrag(horizontalDrag) && isValidDrag(verticalDrag);
    }

    private static boolean isValidDrag(double drag) {
        return Double.isFinite(drag) && drag >= 0 && drag <= 1;
    }

    /**
     * Simulates movement without mutating the entity. When positions is null, only the final
     * position is retained, avoiding a temporary list for callers that need one point.
     */
    private static Vec3 simulate(Entity entity, int ticks, double gravity, double horizontalDrag,
                                 double verticalDrag, List<Vec3> positions) {
        Vec3 position = entity.position();
        Vec3 velocity = getInitialVelocity(entity);
        boolean onGround = entity.onGround();
        if (onGround) velocity = new Vec3(velocity.x, 0, velocity.z);

        AABB boundingBox = entity.getBoundingBox();

        for (int tick = 0; tick < ticks; tick++) {
            // Blocks such as soul sand and honey apply a speed factor in addition to friction.
            Vec3 movementVelocity = velocity;
            if (onGround) {
                BlockState groundState = getGroundBlockState(entity, boundingBox);
                if (groundState != null) {
                    double speedFactor = groundState.getBlock().getSpeedFactor();
                    movementVelocity = new Vec3(velocity.x * speedFactor, velocity.y, velocity.z * speedFactor);
                }
            }

            Vec3 movement = collide(entity, movementVelocity, boundingBox);
            boundingBox = boundingBox.move(movement);
            position = position.add(movement);
            if (positions != null) positions.add(position);

            double xVelocity = movement.x != movementVelocity.x ? 0 : movementVelocity.x;
            double yVelocity = movement.y != movementVelocity.y ? 0 : movementVelocity.y;
            double zVelocity = movement.z != movementVelocity.z ? 0 : movementVelocity.z;

            // A vertical collision only counts as landing when the simulated box is supported by a block.
            boolean supported = isSupported(entity, boundingBox);
            onGround = supported && (onGround || (movementVelocity.y < 0 && movement.y != movementVelocity.y));

            if (onGround) {
                // Re-sample after movement: the entity may have crossed onto a different block this tick.
                double groundDrag = getGroundDrag(entity, boundingBox);
                velocity = new Vec3(xVelocity * groundDrag, 0, zVelocity * groundDrag);
            } else {
                velocity = new Vec3(xVelocity * horizontalDrag,
                    (yVelocity - gravity) * verticalDrag, zVelocity * horizontalDrag);
            }
        }

        return position;
    }

    private static boolean isSupported(Entity entity, AABB boundingBox) {
        Vec3 probe = new Vec3(0, -GROUND_PROBE_DISTANCE, 0);
        // Exclude entity collisions: support must come from a block, not another entity.
        return collideWithBlocks(entity, probe, boundingBox).y == 0;
    }

    private static double getGroundDrag(Entity entity, AABB boundingBox) {
        BlockState groundState = getGroundBlockState(entity, boundingBox);
        // Preserve vanilla's default friction when no support block can be sampled at the footprint.
        double friction = groundState == null ? 0.6 : groundState.getBlock().getFriction();
        return friction * HORIZONTAL_AIR_DRAG;
    }

    /**
     * Samples the center and inset footprint corners. This still finds a supporting block when
     * the entity's center has moved just beyond an edge while part of its bounding box is supported.
     */
    private static BlockState getGroundBlockState(Entity entity, AABB boundingBox) {
        double inset = Math.min(1.0E-4, Math.min(boundingBox.getXsize(), boundingBox.getZsize()) * 0.25);
        double minX = boundingBox.minX + inset;
        double maxX = boundingBox.maxX - inset;
        double minZ = boundingBox.minZ + inset;
        double maxZ = boundingBox.maxZ - inset;
        double y = boundingBox.minY - GROUND_PROBE_DISTANCE;

        double[][] samples = {
            {(minX + maxX) * 0.5, (minZ + maxZ) * 0.5},
            {minX, minZ},
            {minX, maxZ},
            {maxX, minZ},
            {maxX, maxZ}
        };

        Level level = entity.level();
        for (double[] sample : samples) {
            BlockPos pos = BlockPos.containing(sample[0], y, sample[1]);
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;

            VoxelShape collisionShape = state.getCollisionShape(level, pos, CollisionContext.empty());
            if (collisionShape.isEmpty()) continue;

            double shapeTop = pos.getY() + collisionShape.max(Direction.Axis.Y);
            if (Math.abs(shapeTop - boundingBox.minY) <= SUPPORT_HEIGHT_EPSILON) return state;
        }

        return null;
    }

    /**
     * Uses the last observed position delta for networked entities. Their client-side
     * deltaMovement is not reliably populated by server movement updates.
     */
    private static Vec3 getInitialVelocity(Entity entity) {
        Vec3 velocity = new Vec3(entity.getX() - entity.xo, entity.getY() - entity.yo, entity.getZ() - entity.zo);
        if (velocity.lengthSqr() < 1.0E-7) velocity = entity.getDeltaMovement();
        return velocity;
    }

    /**
     * Resolves movement against nearby blocks and entities without mutating the entity.
     * Entity.collideBoundingBox gathers block collisions itself; only entity collisions
     * should be supplied here.
     */
    public static Vec3 collide(Entity entity, Vec3 movement, AABB boundingBox) {
        if (entity == null || movement == null || boundingBox == null) return Vec3.ZERO;

        Level level = entity.level();
        AABB sweptBox = boundingBox.expandTowards(movement);
        return Entity.collideBoundingBox(entity, movement, boundingBox, level,
            level.getEntityCollisions(entity, sweptBox));
    }

    private static Vec3 collideWithBlocks(Entity entity, Vec3 movement, AABB boundingBox) {
        return Entity.collideBoundingBox(entity, movement, boundingBox, entity.level(), List.of());
    }

    /** Predicts only the final position, without allocating an intermediate positions list. */
    public static Vec3 predictPosition(Entity entity, int ticks) {
        if (entity == null) return Vec3.ZERO;
        if (ticks <= 0) return entity.position();

        double gravity = entity.getGravity();
        if (!isValid(entity, ticks, gravity, HORIZONTAL_AIR_DRAG, VERTICAL_AIR_DRAG)) return entity.position();

        return simulate(entity, Math.min(ticks, MAX_PREDICTION_TICKS), gravity,
            HORIZONTAL_AIR_DRAG, VERTICAL_AIR_DRAG, null);
    }
}
