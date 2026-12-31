package com.mct.core.motion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public abstract class MotionAction {
    public enum Expect { NONE, SCREEN_OPEN, CONTAINER_OPEN, SCREEN_CLOSE }
    public enum Click { NONE, LEFT, RIGHT, MIDDLE }

    private final Set<MotionTrack> tracks;
    /** Zero selects automatic duration for look/cursor, or a condition for walk/use. */
    public final long durationMs;

    private MotionAction(long durationMs, MotionTrack... claims) {
        this.durationMs = durationMs;
        EnumSet<MotionTrack> set = EnumSet.noneOf(MotionTrack.class);
        Collections.addAll(set, claims);
        tracks = Collections.unmodifiableSet(set);
    }
    public final Set<MotionTrack> tracks() { return tracks; }

    public static final class Look extends MotionAction {
        public final MotionTarget target;
        public final boolean holdUntilStageEnd, follow;

        Look(MotionTarget target, long duration, boolean hold, boolean follow) {
            super(duration, MotionTrack.CAMERA);
            this.target = target;
            this.holdUntilStageEnd = hold;
            this.follow = follow;
        }
    }

    public static final class Hold extends MotionAction {
        public final Set<MoveKey> keys;

        Hold(EnumSet<MoveKey> keys, long duration) {
            super(duration, MotionTrack.MOVEMENT);
            this.keys = Collections.unmodifiableSet(keys.clone());
        }
    }

    public static final class Wait extends MotionAction {
        Wait(long duration) { super(duration); }
    }

    public static final class Walk extends MotionAction {
        public final List<MotionTarget> waypoints;
        public final boolean sprint;
        public final double slowdownDistance, arriveRadius;
        public final long stallTimeoutMs, maxDurationMs;

        Walk(List<MotionTarget> waypoints, boolean sprint, double slowdown, double radius,
             long stallTimeout, long maxDuration) {
            super(0, MotionTrack.MOVEMENT);
            this.waypoints = Collections.unmodifiableList(new ArrayList<>(waypoints));
            this.sprint = sprint;
            this.slowdownDistance = slowdown;
            this.arriveRadius = radius;
            this.stallTimeoutMs = stallTimeout;
            this.maxDurationMs = maxDuration;
        }
    }

    public static final class Use extends MotionAction {
        public final MotionTarget target;
        public final int confirmTicks;
        public final Expect expect;
        public final long timeoutMs;
        public final double maxReach;
        public final boolean microTrack;

        Use(MotionTarget target, int confirmTicks, Expect expect, long timeout, double maxReach, boolean microTrack) {
            super(0, microTrack ? new MotionTrack[] {MotionTrack.INTERACTION, MotionTrack.CAMERA}
                                : new MotionTrack[] {MotionTrack.INTERACTION});
            this.target = target;
            this.confirmTicks = confirmTicks;
            this.expect = expect;
            this.timeoutMs = timeout;
            this.maxReach = maxReach;
            this.microTrack = microTrack;
        }
    }

    public static final class Cursor extends MotionAction {
        /** A negative slot denotes explicit scaled coordinates. */
        public final int slot;
        public final double x, y;
        public final long dwellMs;
        public final Click click;
        public final Expect expect;

        Cursor(int slot, double x, double y, long duration, long dwell, Click click, Expect expect) {
            super(duration, MotionTrack.GUI_CURSOR);
            this.slot = slot;
            this.x = x;
            this.y = y;
            this.dwellMs = dwell;
            this.click = click;
            this.expect = expect;
        }
    }
}
