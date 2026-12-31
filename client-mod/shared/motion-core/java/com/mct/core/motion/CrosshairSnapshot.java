package com.mct.core.motion;

/** Actual unoccluded vanilla hit, with distance from the eye to the hit point. */
public final class CrosshairSnapshot {
    public static final CrosshairSnapshot NONE = new CrosshairSnapshot(null, 0, 0, 0, 0);
    public final MotionTarget.Kind kind;
    public final int x, y, z, entityId;
    public final double distance;

    public static CrosshairSnapshot entity(int id, double distance) {
        return new CrosshairSnapshot(MotionTarget.Kind.ENTITY, id, 0, 0, distance);
    }

    public static CrosshairSnapshot block(int x, int y, int z, double distance) {
        return new CrosshairSnapshot(MotionTarget.Kind.BLOCK, x, y, z, distance);
    }

    private CrosshairSnapshot(MotionTarget.Kind kind, int x, int y, int z, double distance) {
        this.kind = kind;
        this.entityId = kind == MotionTarget.Kind.ENTITY ? x : 0;
        this.x = x;
        this.y = y;
        this.z = z;
        this.distance = distance;
    }

    boolean matches(MotionAction.Use use) {
        MotionTarget t = use.target;
        if (kind != t.kind || !(distance >= 0 && distance <= use.maxReach)) return false;
        return kind == MotionTarget.Kind.ENTITY ? entityId == t.entityId : x == t.x && y == t.y && z == t.z;
    }
}
