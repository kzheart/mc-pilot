package com.mct.core.motion;

/** One velocity state per run. The adapter feeds back the actual orientation each frame. */
public final class CameraMotionModel {
    private static final double WARP = .38;
    private static final double DEAD_ZONE = .35;
    private final MotionStyle style;
    private double startYaw, startPitch, initialYawSpeed, initialPitchSpeed;
    private double elapsed, duration, yawSpeed, pitchSpeed;
    private double yawTravel, pitchTravel, error;

    public CameraMotionModel(MotionStyle style) { this.style = style; }

    public static double wrapDegrees(double degrees) {
        double d = degrees % 360;
        return d > 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    private static double pitch(double degrees) { return Math.max(-89.5, Math.min(89.5, degrees)); }

    public void begin(double yaw, double pitch, double targetYaw, double targetPitch, long durationMs) {
        startYaw = yaw;
        startPitch = pitch;
        initialYawSpeed = yawSpeed;
        initialPitchSpeed = pitchSpeed;
        elapsed = 0;
        yawTravel = wrapDegrees(targetYaw - yaw);
        pitchTravel = pitch(targetPitch) - pitch;
        error = Math.hypot(yawTravel, pitchTravel);
        double requested = (durationMs == 0 ? style.durationMs(error) : durationMs) / 1000.0;
        // Leave headroom for the asymmetric peak and the faster pitch axis.
        duration = Math.max(requested, Math.max(2.4 * error / style.maxAngularSpeed,
                Math.sqrt(11 * error / style.maxAngularAccel)));
    }

    public boolean turnFinished() { return elapsed >= duration; }
    public boolean settled() { return error <= .45 && Math.hypot(yawSpeed, pitchSpeed) < 2; }
    public double errorDegrees() { return error; }

    void rest() { yawSpeed = pitchSpeed = 0; }

    /** trackOnly bypasses the ballistic turn for small corrections while waiting to use a target. */
    public FrameOutput step(double yaw, double pitch, double targetYaw, double targetPitch,
                            double deltaSeconds, boolean trackOnly, boolean follow) {
        double dt = Math.min(.05, deltaSeconds);
        double dy = wrapDegrees(targetYaw - yaw), dp = pitch(targetPitch) - pitch;
        error = Math.hypot(dy, dp);
        if (dt <= 0) return FrameOutput.NOOP;

        double vy, vp;
        if (!trackOnly && elapsed < duration) {
            elapsed = Math.min(duration, elapsed + dt);
            if (follow) {
                // Unwrap against the last endpoint, even if a moving entity crosses north.
                yawTravel += wrapDegrees(targetYaw - startYaw - yawTravel);
                pitchTravel = pitch(targetPitch) - startPitch;
            }
            vy = wrapDegrees(startYaw + curve(yawTravel, initialYawSpeed, duration) - yaw) / dt;
            vp = (startPitch + curve(pitchTravel, initialPitchSpeed, duration * .88) - pitch) / dt;
        } else {
            boolean quiet = error <= DEAD_ZONE;
            vy = quiet ? 0 : spring(dy, yawSpeed, dt);
            vp = quiet ? 0 : spring(dp, pitchSpeed, dt);
        }
        limit(vy, vp, pitch, dt);
        float outYaw = (float) (yawSpeed * dt);
        float outPitch = (float) (pitch(pitch + pitchSpeed * dt) - pitch);
        error = Math.hypot(wrapDegrees(dy - outYaw), dp - outPitch);
        return new FrameOutput(outYaw, outPitch, false, 0, 0, MotionAction.Click.NONE);
    }

    // C2 quintic Hermite basis under a front-loaded time warp. Correct both derivatives
    // at u=0 so the warped curve still starts at v0 with zero angular acceleration.
    private double curve(double displacement, double v0, double seconds) {
        double u = Math.min(1, elapsed / seconds);
        double t = u + WARP * u * (1 - u);
        double s = 1 - t, scale = 1 + WARP;
        double tangent = t * s * s * s * (1 + (3 + WARP / (scale * scale)) * t);
        return displacement * minimumJerk(t) + v0 * seconds * tangent / scale;
    }

    static double minimumJerk(double t) { return t * t * t * (10 + t * (-15 + 6 * t)); }

    // Exact mean velocity of the critically damped solution over this frame.
    private double spring(double distance, double speed, double dt) {
        double w = style.springFrequency;
        return (distance + ((speed - w * distance) * dt - distance) * Math.exp(-w * dt)) / dt;
    }

    private void limit(double vy, double vp, double pitch, double dt) {
        double speedScale = Math.max(1, Math.hypot(vy, vp) / style.maxAngularSpeed);
        double dy = vy / speedScale - yawSpeed, dp = vp / speedScale - pitchSpeed;
        double budget = style.maxAngularAccel * dt;
        double accelScale = Math.max(1, Math.hypot(dy, dp) / budget);
        dy /= accelScale;
        dp /= accelScale;

        // Reserve enough pitch braking distance for even a sudden reversal near a pole:
        // v*dt + v^2/(2a) <= remaining angle. Spend only the unused acceleration on yaw.
        double candidate = pitchSpeed + dp;
        double margin = Math.max(0, 89.5 - Math.copySign(1, candidate) * pitch);
        double safe = Math.sqrt(budget * budget + 2 * style.maxAngularAccel * margin) - budget;
        if (Math.abs(candidate) > safe) {
            dp = Math.copySign(safe, candidate) - pitchSpeed;
            double spare = Math.sqrt(Math.max(0, budget * budget - dp * dp));
            dy = Math.copySign(Math.min(Math.abs(dy), spare), dy);
        }
        yawSpeed += dy;
        pitchSpeed += dp;
    }
}
