package com.mct.core.motion;

/** Resolve lookTarget for frames, useTarget for ticks, and slot (if >= 0) in scaled GUI space. */
public final class TargetRequest {
    public static final TargetRequest NONE = new TargetRequest(null, null, -1);
    public final MotionTarget lookTarget, useTarget;
    public final int slot;

    TargetRequest(MotionTarget lookTarget, MotionTarget useTarget, int slot) {
        this.lookTarget = lookTarget;
        this.useTarget = useTarget;
        this.slot = slot;
    }
}
