package com.mct.core.motion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

public final class MotionStage {
    public final List<MotionAction> actions;
    public final MotionAction.Look look;
    public final MotionAction.Hold hold;
    public final MotionAction.Walk walk;
    public final MotionAction.Use use;
    public final MotionAction.Cursor cursor;
    public final long waitMs;

    MotionStage(List<MotionAction> actions) {
        EnumSet<MotionTrack> claimed = EnumSet.noneOf(MotionTrack.class);
        long wait = 0;
        for (MotionAction action : actions) {
            for (MotionTrack track : action.tracks()) {
                if (!claimed.add(track)) throw MotionException.invalid("Conflicting track: " + track);
            }
            if (action instanceof MotionAction.Wait) wait = Math.max(wait, action.durationMs);
        }
        this.actions = Collections.unmodifiableList(new ArrayList<>(actions));
        waitMs = wait;
        look = find(MotionAction.Look.class);
        hold = find(MotionAction.Hold.class);
        walk = find(MotionAction.Walk.class);
        use = find(MotionAction.Use.class);
        cursor = find(MotionAction.Cursor.class);
    }

    private <T> T find(Class<T> type) {
        for (MotionAction action : actions) if (type.isInstance(action)) return type.cast(action);
        return null;
    }
}
