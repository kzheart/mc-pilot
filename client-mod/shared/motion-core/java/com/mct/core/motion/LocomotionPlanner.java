package com.mct.core.motion;

import java.util.EnumSet;

/** Quantize world heading into eight local sectors with a six-degree Schmitt margin. */
final class LocomotionPlanner {
    private final MotionAction.Walk walk;
    private int waypoint, sector = -1;
    private long lastProgress;
    private double bestDistance = Double.POSITIVE_INFINITY;

    LocomotionPlanner(MotionAction.Walk walk) { this.walk = walk; }

    boolean arrived() { return waypoint == walk.waypoints.size(); }

    EnumSet<MoveKey> keys(TickSnapshot tick) {
        EnumSet<MoveKey> keys = EnumSet.noneOf(MoveKey.class);
        while (!arrived()) {
            MotionTarget point = walk.waypoints.get(waypoint);
            double x = point.x - tick.posX, z = point.z - tick.posZ;
            double distance = Math.hypot(x, z);
            if (distance <= walk.arriveRadius) {
                waypoint++;
                bestDistance = Double.POSITIVE_INFINITY;
                continue;
            }
            if (distance < bestDistance - .025) {
                bestDistance = distance;
                lastProgress = tick.nowNanos;
            } else if (tick.nowNanos - lastProgress >= walk.stallTimeoutMs * 1000000L) {
                throw new MotionException("MOTION_ABORTED", "STALLED");
            }

            double relative = CameraMotionModel.wrapDegrees(Math.toDegrees(Math.atan2(-x, z)) - tick.yawDeg);
            if (sector < 0 || Math.abs(CameraMotionModel.wrapDegrees(relative - sector * 45)) > 28.5)
                sector = (int) Math.round(relative / 45) & 7;
            if (sector == 0 || sector == 1 || sector == 7) keys.add(MoveKey.FORWARD);
            if (sector >= 3 && sector <= 5) keys.add(MoveKey.BACK);
            if (sector >= 1 && sector <= 3) keys.add(MoveKey.RIGHT);
            if (sector >= 5) keys.add(MoveKey.LEFT);
            boolean approaching = waypoint == walk.waypoints.size() - 1 && distance <= walk.slowdownDistance;
            if (walk.sprint && !approaching && keys.contains(MoveKey.FORWARD)) keys.add(MoveKey.SPRINT);
            break;
        }
        return keys;
    }
}
