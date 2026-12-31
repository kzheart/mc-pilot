package com.mct.core.motion;

public final class TickSnapshot extends GameSnapshot {
    public final double posX, posY, posZ;
    public final float yawDeg, pitchDeg;
    public final boolean onGround;
    public final CrosshairSnapshot crosshair;
    public final TargetSnapshot resolvedTarget;

    public TickSnapshot(GameSnapshot game, double posX, double posY, double posZ, float yawDeg, float pitchDeg,
                        boolean onGround, CrosshairSnapshot crosshair, TargetSnapshot resolvedTarget) {
        super(game);
        this.posX = posX;
        this.posY = posY;
        this.posZ = posZ;
        this.yawDeg = yawDeg;
        this.pitchDeg = pitchDeg;
        this.onGround = onGround;
        this.crosshair = crosshair == null ? CrosshairSnapshot.NONE : crosshair;
        this.resolvedTarget = resolvedTarget;
    }
}
