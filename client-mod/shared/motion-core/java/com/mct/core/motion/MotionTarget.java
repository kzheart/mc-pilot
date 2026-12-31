package com.mct.core.motion;

/** Entity anchor resolution belongs to the adapter. Block coordinates identify the exact block. */
public final class MotionTarget {
    public enum Kind { ENTITY, BLOCK, POINT, ANGLES }
    public enum Anchor { EYES, CENTER, FEET }

    public final Kind kind;
    public final Anchor anchor;
    public final int entityId;
    public final double x, y, z, yaw, pitch;

    MotionTarget(Kind kind, Anchor anchor, int entityId, double x, double y, double z,
                 double yaw, double pitch) {
        this.kind = kind;
        this.anchor = anchor;
        this.entityId = entityId;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
    }
}
