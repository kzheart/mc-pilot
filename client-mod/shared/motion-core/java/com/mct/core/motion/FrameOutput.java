package com.mct.core.motion;

/** Apply motion first, then click once at the emitted scaled coordinates. */
public final class FrameOutput {
    public static final FrameOutput NOOP = new FrameOutput(0, 0, false, 0, 0, MotionAction.Click.NONE);
    public final float deltaYawDeg, deltaPitchDeg;
    public final boolean moveCursor;
    public final double nextCursorScaledX, nextCursorScaledY;
    public final MotionAction.Click click;

    FrameOutput(float yaw, float pitch, boolean move, double x, double y, MotionAction.Click click) {
        deltaYawDeg = yaw;
        deltaPitchDeg = pitch;
        moveCursor = move;
        nextCursorScaledX = x;
        nextCursorScaledY = y;
        this.click = click;
    }
}
