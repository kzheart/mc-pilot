package com.mct.core.motion;

/** Retain the request identity so a stale resolution cannot match a new stage or session.
 * Pass null to the snapshot when an entity, block or slot no longer exists. */
public final class TargetSnapshot {
    public final MotionTarget target;
    public final int slot;
    public final double x, y, z;

    public TargetSnapshot(MotionTarget target, double x, double y, double z) {
        this(target, -1, x, y, z);
    }

    public static TargetSnapshot slot(int index, double scaledX, double scaledY) {
        return new TargetSnapshot(null, index, scaledX, scaledY, 0);
    }

    private TargetSnapshot(MotionTarget target, int slot, double x, double y, double z) {
        this.target = target;
        this.slot = slot;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    boolean valid() { return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z); }
}
