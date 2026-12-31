package com.mct.core.motion;

/** Common guard inputs. All timestamps use the same monotonic nanosecond clock. */
public class GameSnapshot {
    public final long nowNanos;
    public final boolean inWorld, paused, playerDead, manualInput;
    public final int worldEpoch;
    public final String screenClassName;
    public final boolean handledScreenOpen;

    public GameSnapshot(long nowNanos, boolean inWorld, boolean paused, boolean playerDead, int worldEpoch,
                        String screenClassName, boolean handledScreenOpen, boolean manualInput) {
        this.nowNanos = nowNanos;
        this.inWorld = inWorld;
        this.paused = paused;
        this.playerDead = playerDead;
        this.worldEpoch = worldEpoch;
        this.screenClassName = screenClassName;
        this.handledScreenOpen = handledScreenOpen;
        this.manualInput = manualInput;
    }

    GameSnapshot(GameSnapshot game) {
        this(game.nowNanos, game.inWorld, game.paused, game.playerDead, game.worldEpoch,
                game.screenClassName, game.handledScreenOpen, game.manualInput);
    }

    public final boolean screenOpen() { return screenClassName != null || handledScreenOpen; }
}
