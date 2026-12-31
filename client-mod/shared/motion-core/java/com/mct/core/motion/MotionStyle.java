package com.mct.core.motion;

public enum MotionStyle {
    CASUAL(630, 7200, 80, 360, 19),
    EXPLORE(440, 4500, 110, 480, 14),
    COMBAT(940, 13500, 55, 260, 27),
    SHOWCASE(350, 3100, 140, 570, 12);

    public final double maxAngularSpeed, maxAngularAccel, springFrequency;
    private final double intercept, slope;

    MotionStyle(double speed, double accel, double intercept, double slope, double springFrequency) {
        maxAngularSpeed = speed;
        maxAngularAccel = accel;
        this.intercept = intercept;
        this.slope = slope;
        this.springFrequency = springFrequency;
    }

    public long durationMs(double degrees) {
        return Math.round(Math.min(1600, intercept + slope * Math.log1p(Math.abs(degrees) / 44)));
    }
}
