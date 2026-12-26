/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Estimates stronghold locations from Eye of Ender flight paths. */
public final class StrongholdLocator {
    private static final int CHUNK = 16;
    private static final int RINGS = 8;
    /** Biome snapping can move a stronghold this far out of its ring. */
    private static final int RING_MARGIN = 112;
    private static final int MAX_DISTANCE = 1280 + 3072 * RINGS;
    private static final double MAX_ANGLE_ERROR = Math.toRadians(0.5);
    private static final double MIN_CROSSING_ANGLE = Math.toRadians(2);

    private StrongholdLocator() {
    }

    /** Chunks in the nearest ring ahead of the throw, best angular match first. */
    public static List<Prediction> predictFromTrajectory(double startX, double startZ, double endX, double endZ, int maximumPredictions) {
        Ray ray = Ray.of(startX, startZ, endX, endZ);
        if (ray == null || maximumPredictions <= 0) return List.of();

        boolean majorX = Math.abs(ray.dirX) >= Math.abs(ray.dirZ);
        double origin = majorX ? startX : startZ;
        double otherOrigin = majorX ? startZ : startX;
        double dir = majorX ? ray.dirX : ray.dirZ;
        double otherDir = majorX ? ray.dirZ : ray.dirX;
        int step = dir > 0 ? CHUNK : -CHUNK;
        long major = Math.round(origin / CHUNK) * CHUNK;

        List<Prediction> candidates = new ArrayList<>();
        int ring = -1;

        for (int i = 0; i <= MAX_DISTANCE * 2 / CHUNK; i++, major += step) {
            long minor = Math.round((otherOrigin + (major - origin) * otherDir / dir) / CHUNK) * CHUNK;
            long x = majorX ? major : minor;
            long z = majorX ? minor : major;

            int current = ringAt(x, z);
            if (current < 0) continue;

            double relX = x - startX, relZ = z - startZ;
            double forward = relX * ray.dirX + relZ * ray.dirZ;
            if (forward <= 0) continue;

            double error = Math.atan2(Math.abs(relX * ray.dirZ - relZ * ray.dirX), forward);
            if (error > MAX_ANGLE_ERROR) continue;

            // The Eye points to the nearest stronghold, so don't look past the first ring hit.
            if (ring < 0) ring = current;
            else if (current != ring) break;

            candidates.add(new Prediction((int) x, (int) z, error));
        }

        candidates.sort(Comparator.comparingDouble(Prediction::angleError));
        return List.copyOf(candidates.subList(0, Math.min(maximumPredictions, candidates.size())));
    }

    /** Crossing point of two throws, or null if they are too parallel or cross behind a throw. */
    public static Prediction intersect(Ray first, Ray second) {
        double cross = first.dirX * second.dirZ - first.dirZ * second.dirX;
        if (Math.abs(cross) < Math.sin(MIN_CROSSING_ANGLE)) return null;

        double dx = second.x - first.x, dz = second.z - first.z;
        double t = (dx * second.dirZ - dz * second.dirX) / cross;
        double u = (dx * first.dirZ - dz * first.dirX) / cross;
        if (t <= 0 || u <= 0) return null;

        int x = (int) Math.round((first.x + first.dirX * t) / CHUNK) * CHUNK;
        int z = (int) Math.round((first.z + first.dirZ * t) / CHUNK) * CHUNK;
        return new Prediction(x, z, 0);
    }

    private static int ringAt(double x, double z) {
        double distance = Math.hypot(x, z);
        for (int ring = 0; ring < RINGS; ring++) {
            int inner = 1280 + 3072 * ring;
            if (distance >= inner - RING_MARGIN && distance <= inner + 1536 + RING_MARGIN) return ring;
        }
        return -1;
    }

    /** A throw: start position and normalized horizontal direction. */
    public record Ray(double x, double z, double dirX, double dirZ) {
        public static Ray of(double startX, double startZ, double endX, double endZ) {
            double dx = endX - startX, dz = endZ - startZ;
            double length = Math.hypot(dx, dz);
            if (!Double.isFinite(startX) || !Double.isFinite(startZ) || !Double.isFinite(length) || length < 2) return null;
            return new Ray(startX, startZ, dx / length, dz / length);
        }
    }

    public record Prediction(int blockX, int blockZ, double angleError) {
    }
}
