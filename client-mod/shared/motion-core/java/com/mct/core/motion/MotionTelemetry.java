package com.mct.core.motion;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MotionTelemetry {
    private static final int CAPACITY = 4000;
    private final ArrayDeque<Map<String, Object>> trace;
    private final EnumSet<MoveKey> held = EnumSet.noneOf(MoveKey.class);
    private final EnumSet<MoveKey> released = EnumSet.noneOf(MoveKey.class);
    private int frames, ticks, transitions;
    private double maxDelta, maxSpeed, finalError;

    MotionTelemetry(boolean recordTrace) {
        trace = recordTrace ? new ArrayDeque<Map<String, Object>>() : null;
    }

    void frame(long ms, int stage, FrameOutput out, double dt, double error) {
        frames++;
        double delta = Math.hypot(out.deltaYawDeg, out.deltaPitchDeg);
        maxDelta = Math.max(maxDelta, delta);
        if (dt > 0) maxSpeed = Math.max(maxSpeed, delta / dt);
        finalError = error;
        if (trace == null) return;
        Map<String, Object> row = sample(ms, stage, "frame");
        row.put("deltaYawDeg", out.deltaYawDeg);
        row.put("deltaPitchDeg", out.deltaPitchDeg);
        row.put("angleErrorDeg", error);
        if (out.moveCursor) {
            row.put("cursorX", out.nextCursorScaledX);
            row.put("cursorY", out.nextCursorScaledY);
            row.put("click", out.click);
        }
    }

    void tick(long ms, int stage, TickOutput out) {
        ticks++;
        keys(out.desiredKeys);
        if (trace == null) return;
        Map<String, Object> row = sample(ms, stage, "tick");
        row.put("keys", Collections.unmodifiableSet(held.clone()));
        row.put("use", out.triggerVanillaUse);
    }

    void keys(EnumSet<MoveKey> desired) {
        if (held.equals(desired)) return;
        for (MoveKey key : MoveKey.values()) {
            if (held.contains(key) == desired.contains(key)) continue;
            transitions++;
            if (!desired.contains(key)) released.add(key);
        }
        held.clear();
        held.addAll(desired);
    }

    private Map<String, Object> sample(long ms, int stage, String kind) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("elapsedMs", ms);
        row.put("step", stage);
        row.put("kind", kind);
        if (trace.size() >= CAPACITY) trace.removeFirst();
        trace.addLast(Collections.unmodifiableMap(row));
        return row;
    }

    void append(Map<String, Object> report, boolean includeTrace) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("renderFrames", frames);
        summary.put("gameTicks", ticks);
        summary.put("maxFrameDeltaDeg", maxDelta);
        summary.put("maxAngularSpeedDegPerSec", maxSpeed);
        summary.put("finalAngleErrorDeg", finalError);
        summary.put("keyTransitions", transitions);
        report.put("telemetry", Collections.unmodifiableMap(summary));
        // Only the adapter can measure physical lease cleanup. These are desired-key edges.
        Map<String, Object> cleanup = new LinkedHashMap<>();
        cleanup.put("releasedKeys", Collections.unmodifiableSet(released.clone()));
        cleanup.put("desiredKeys", Collections.unmodifiableSet(held.clone()));
        report.put("inputCleanup", Collections.unmodifiableMap(cleanup));
        if (includeTrace && trace != null) report.put("trace", Collections.unmodifiableList(new ArrayList<>(trace)));
    }
}
