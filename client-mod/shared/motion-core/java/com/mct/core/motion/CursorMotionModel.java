package com.mct.core.motion;

/** A deterministic bowed path in scaled GUI space, followed by a separate dwell phase. */
final class CursorMotionModel {
    private final MotionAction.Cursor cursor;
    private double x, y, dx, dy, duration, elapsed;
    private boolean started, done;

    CursorMotionModel(MotionAction.Cursor cursor) { this.cursor = cursor; }
    boolean done() { return done; }

    FrameOutput step(FrameSnapshot frame, double dt, FrameOutput camera) {
        double tx = cursor.x, ty = cursor.y;
        if (cursor.slot >= 0) {
            TargetSnapshot slot = frame.resolvedSlot;
            if (slot == null || slot.slot != cursor.slot || !slot.valid())
                throw new MotionException("MOTION_TARGET_UNAVAILABLE", "SLOT_UNAVAILABLE");
            tx = slot.x;
            ty = slot.y;
        }
        if (!started || Math.hypot(x + dx - tx, y + dy - ty) > .001) {
            // A layout change invalidates the old dwell and starts a new path.
            started = true;
            x = frame.cursorScaledX;
            y = frame.cursorScaledY;
            dx = tx - x;
            dy = ty - y;
            duration = cursor.durationMs == 0 ? .09 + .105 * Math.log1p(Math.hypot(dx, dy) / 16)
                    : cursor.durationMs / 1000.0;
            elapsed = 0;
        } else {
            elapsed += Math.min(.05, dt);
        }
        double t = CameraMotionModel.minimumJerk(Math.min(1, elapsed / duration));
        double bow = .18 * t * (1 - t);
        done = elapsed + 1e-9 >= duration + cursor.dwellMs / 1000.0;
        return new FrameOutput(camera.deltaYawDeg, camera.deltaPitchDeg, true,
                x + dx * t - dy * bow, y + dy * t + dx * bow,
                done ? cursor.click : MotionAction.Click.NONE);
    }
}
