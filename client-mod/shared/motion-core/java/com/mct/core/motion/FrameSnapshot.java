package com.mct.core.motion;

public final class FrameSnapshot extends GameSnapshot {
    public final float yawDeg, pitchDeg;
    public final double eyeX, eyeY, eyeZ, cursorScaledX, cursorScaledY;
    public final TargetSnapshot resolvedLookTarget, resolvedSlot;

    public FrameSnapshot(GameSnapshot game, float yawDeg, float pitchDeg, double eyeX, double eyeY, double eyeZ,
                         double cursorScaledX, double cursorScaledY, TargetSnapshot resolvedLookTarget,
                         TargetSnapshot resolvedSlot) {
        super(game);
        this.yawDeg = yawDeg;
        this.pitchDeg = pitchDeg;
        this.eyeX = eyeX;
        this.eyeY = eyeY;
        this.eyeZ = eyeZ;
        this.cursorScaledX = cursorScaledX;
        this.cursorScaledY = cursorScaledY;
        this.resolvedLookTarget = resolvedLookTarget;
        this.resolvedSlot = resolvedSlot;
    }
}
