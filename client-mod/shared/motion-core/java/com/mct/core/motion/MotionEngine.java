package com.mct.core.motion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** Single-owner simulation. No wall clock reads, scheduling, or game calls. */
public final class MotionEngine {
    private static final long MS = 1000000L;
    private final MotionProgram program;
    private final CameraMotionModel camera;
    private final MotionTelemetry telemetry;
    private int completed, epoch;
    private boolean started, sawFrame, sawTick, interactionTriggered, cursorClicked;
    private long start, now, lastFrame, lastTick;
    private StageState stage;
    private String failureCode, reason, message;

    private static final class StageState {
        final MotionStage plan;
        final LocomotionPlanner walk;
        final CursorMotionModel cursor;
        long start;
        boolean cameraStarted, looked, moved, used, triggered, cursorDone;
        int hits;
        String cursorScreen;

        StageState(MotionStage plan, long start) {
            this.plan = plan;
            this.start = start;
            walk = plan.walk == null ? null : new LocomotionPlanner(plan.walk);
            cursor = plan.cursor == null ? null : new CursorMotionModel(plan.cursor);
            moved = walk == null && plan.hold == null;
            looked = plan.look == null;
            used = plan.use == null;
            cursorDone = cursor == null;
        }

        boolean expectingScreen() {
            return triggered && plan.use.expect != MotionAction.Expect.NONE;
        }

        MotionTarget cameraTarget() {
            if (expectingScreen()) return null;
            MotionAction.Look look = plan.look;
            if (look != null && (!looked || (look.follow ? look.durationMs == 0 : look.holdUntilStageEnd)))
                return look.target;
            return !used && !triggered && plan.use.microTrack ? plan.use.target : null;
        }
    }

    public MotionEngine(MotionProgram program) {
        this.program = program;
        camera = new CameraMotionModel(program.style);
        telemetry = new MotionTelemetry(program.recordTrace);
        stage = new StageState(program.stages.get(0), 0);
    }

    public boolean isActive() { return failureCode == null && completed < program.stages.size(); }
    public String getRunId() { return program.runId; }
    public boolean abortOnManualInput() { return program.abortOnManualInput; }

    public TargetRequest getActiveTargetRequest() {
        if (!isActive()) return TargetRequest.NONE;
        return new TargetRequest(stage.cameraTarget(), stage.used || stage.triggered ? null : stage.plan.use.target,
                stage.cursor == null || stage.cursor.done() ? -1 : stage.plan.cursor.slot);
    }

    private long elapsedMs() { return (now - start) / MS; }
    private long stageMs() { return (now - stage.start) / MS; }

    private boolean guard(GameSnapshot sample) {
        if (!isActive()) return false;
        if (!started) {
            started = true;
            start = now = stage.start = sample.nowNanos;
            epoch = sample.worldEpoch;
        }
        long gap = sample.nowNanos - now;
        if (gap < 0) return abort("CLOCK_REVERSED");
        now = sample.nowNanos;
        if (!sample.inWorld || sample.worldEpoch != epoch) return abort("WORLD_CHANGED");
        if (sample.playerDead) return abort("PLAYER_DEAD");
        if (sample.paused) return abort("GAME_PAUSED");
        if (program.abortOnManualInput && sample.manualInput) return abort("MANUAL_TAKEOVER");
        if (elapsedMs() >= program.timeoutMs) return abort("TIMEOUT");
        long stall = program.stallAbortMs * MS;
        if (gap > stall || (sawFrame && now - lastFrame > stall) || (sawTick && now - lastTick > stall))
            return abort("STALLED");

        if (sample.screenOpen()) {
            if (stage.cursor != null && !stage.cursor.done()) {
                if (stage.cursorScreen == null) stage.cursorScreen = sample.screenClassName;
                else if (!stage.cursorScreen.equals(sample.screenClassName)) return abort("UNEXPECTED_SCREEN");
            }
            if (stage.cursor == null && (!stage.expectingScreen()
                    || (stage.plan.use.expect == MotionAction.Expect.CONTAINER_OPEN && !sample.handledScreenOpen)))
                return abort("UNEXPECTED_SCREEN");
        } else if (stage.cursor != null && !(stage.cursor.done()
                && stage.plan.cursor.expect == MotionAction.Expect.SCREEN_CLOSE)) {
            return abort("UNEXPECTED_SCREEN");
        }
        if (!stage.used && (!stage.triggered || stage.expectingScreen()) && stageMs() >= stage.plan.use.timeoutMs)
            return fail("MOTION_EXPECTATION_TIMEOUT", stage.triggered ? "EXPECTATION_TIMEOUT" : "CROSSHAIR_TIMEOUT");
        if (!stage.moved && stage.walk != null && stageMs() >= stage.plan.walk.maxDurationMs)
            return abort("WALK_TIMEOUT");
        return true;
    }

    public FrameOutput stepFrame(FrameSnapshot frame) {
        FrameOutput output = prepareFrame(frame);
        commitFrame();
        return output;
    }

    // The runtime dispatches the last turn/click before publishing completion.
    void commitFrame() {
        if (isActive()) advance();
    }

    FrameOutput prepareFrame(FrameSnapshot frame) {
        if (!guard(frame)) return FrameOutput.NOOP;
        if (!Float.isFinite(frame.yawDeg) || !Float.isFinite(frame.pitchDeg) || !Double.isFinite(frame.eyeX)
                || !Double.isFinite(frame.eyeY) || !Double.isFinite(frame.eyeZ)
                || (stage.cursor != null && (!Double.isFinite(frame.cursorScaledX) || !Double.isFinite(frame.cursorScaledY)))) {
            abort("INVALID_SNAPSHOT");
            return FrameOutput.NOOP;
        }
        double dt = sawFrame ? Math.min(.05, (now - lastFrame) * 1e-9) : 0;
        lastFrame = now;
        sawFrame = true;
        FrameOutput out = FrameOutput.NOOP;
        try {
            MotionTarget target = stage.cameraTarget();
            if (target != null) out = rotate(frame, target, dt);
            else camera.rest();
            if (stage.cursor != null && !stage.cursor.done()) {
                out = stage.cursor.step(frame, dt, out);
                if (out.click != MotionAction.Click.NONE) cursorClicked = true;
                stage.cursorDone = stage.cursor.done() && stage.plan.cursor.expect == MotionAction.Expect.NONE;
            }
        } catch (MotionException failure) {
            fail(failure.getCode(), failure.getMessage());
            return FrameOutput.NOOP;
        }
        telemetry.frame(elapsedMs(), completed, out, dt, camera.errorDegrees());
        return out;
    }

    private FrameOutput rotate(FrameSnapshot frame, MotionTarget target, double dt) {
        double yaw = target.yaw, pitch = target.pitch;
        if (target.kind != MotionTarget.Kind.ANGLES) {
            double x = target.x, y = target.y, z = target.z;
            if (target.kind == MotionTarget.Kind.ENTITY || target.kind == MotionTarget.Kind.BLOCK) {
                TargetSnapshot resolved = frame.resolvedLookTarget;
                requireTarget(target, resolved);
                x = resolved.x;
                y = resolved.y;
                z = resolved.z;
            }
            x -= frame.eyeX;
            y -= frame.eyeY;
            z -= frame.eyeZ;
            double horizontal = Math.hypot(x, z);
            yaw = horizontal < 1e-9 ? frame.yawDeg : Math.toDegrees(Math.atan2(-x, z));
            pitch = Math.toDegrees(Math.atan2(-y, horizontal));
        }
        MotionAction.Look look = stage.plan.look;
        if (look != null && !stage.cameraStarted) {
            stage.cameraStarted = true;
            // A long follow duration is the tracking window. Acquire promptly and use
            // the remainder for spring corrections instead of stretching the initial turn.
            long turn = look.durationMs;
            if (look.follow && turn > 0) {
                double distance = Math.hypot(CameraMotionModel.wrapDegrees(yaw - frame.yawDeg), pitch - frame.pitchDeg);
                turn = Math.min(turn, program.style.durationMs(distance));
            }
            camera.begin(frame.yawDeg, frame.pitchDeg, yaw, pitch, turn);
        }
        FrameOutput out = camera.step(frame.yawDeg, frame.pitchDeg, yaw, pitch, dt, look == null,
                look != null && look.follow);
        if (look != null && camera.turnFinished() && (look.follow ? stageMs() >= look.durationMs : camera.settled()))
            stage.looked = true;
        return out;
    }

    private static void requireTarget(MotionTarget target, TargetSnapshot resolved) {
        if (resolved == null || resolved.target != target || !resolved.valid())
            throw new MotionException("MOTION_TARGET_UNAVAILABLE", "TARGET_UNAVAILABLE");
    }

    public TickOutput stepTickStart(TickSnapshot tick) {
        if (!guard(tick)) return TickOutput.release();
        if (!Float.isFinite(tick.yawDeg) || !Float.isFinite(tick.pitchDeg) || !Double.isFinite(tick.posX)
                || !Double.isFinite(tick.posY) || !Double.isFinite(tick.posZ)) {
            abort("INVALID_SNAPSHOT");
            return TickOutput.release();
        }
        lastTick = now;
        sawTick = true;
        EnumSet<MoveKey> keys = EnumSet.noneOf(MoveKey.class);
        boolean trigger = false;
        int index = completed;
        try {
            if (!stage.moved) keys = movement(tick);
            if (!stage.used && !stage.triggered && !tick.screenOpen()) {
                MotionAction.Use use = stage.plan.use;
                requireTarget(use.target, tick.resolvedTarget);
                stage.hits = tick.crosshair.matches(use) ? stage.hits + 1 : 0;
                if (stage.hits >= use.confirmTicks) {
                    interactionTriggered = stage.triggered = trigger = true;
                    // Keep ownership through the adapter's vanilla call. Tick end confirms
                    // dispatch even when there is no UI expectation.
                    if (stage.expectingScreen()) {
                        stage.moved = stage.looked = true;
                        keys.clear();
                    }
                }
            }
        } catch (MotionException failure) {
            fail(failure.getCode(), failure.getMessage());
            return TickOutput.release();
        }
        boolean release = stage.expectingScreen() || tick.screenOpen();
        if (release) keys.clear();
        advance();
        // Preserve a shared key across adjacent holds. Other actions require a fresh resolution.
        if (!release && isActive() && completed != index && stage.plan.hold != null && stage.cursor == null)
            keys.addAll(stage.plan.hold.keys);
        TickOutput out = new TickOutput(keys, trigger, release || !isActive());
        telemetry.tick(elapsedMs(), index, out);
        return out;
    }

    private EnumSet<MoveKey> movement(TickSnapshot tick) {
        if (stage.walk != null) {
            EnumSet<MoveKey> keys = stage.walk.keys(tick);
            stage.moved = stage.walk.arrived();
            return keys;
        }
        stage.moved = stageMs() >= stage.plan.hold.durationMs;
        return stage.moved ? EnumSet.noneOf(MoveKey.class) : EnumSet.copyOf(stage.plan.hold.keys);
    }

    public void stepTickEnd(TickSnapshot tick) {
        if (!guard(tick)) return;
        if (stage.triggered && (!stage.expectingScreen() || tick.screenOpen())) stage.used = true;
        if (stage.cursor != null && stage.cursor.done() && !tick.screenOpen()) stage.cursorDone = true;
        advance();
    }

    private void advance() {
        if (!stage.looked || !stage.moved || !stage.used || !stage.cursorDone || stageMs() < stage.plan.waitMs)
            return;
        if (++completed < program.stages.size()) stage = new StageState(program.stages.get(completed), now);
        else telemetry.keys(EnumSet.noneOf(MoveKey.class));
    }

    private boolean abort(String why) { return fail("MOTION_ABORTED", why); }

    private boolean fail(String code, String why) {
        if (isActive()) {
            failureCode = code;
            reason = message = why;
            telemetry.keys(EnumSet.noneOf(MoveKey.class));
        }
        return false;
    }

    public void abortExternal(String why, String detail) {
        if (!isActive() || ("MANUAL_TAKEOVER".equals(why) && !program.abortOnManualInput)) return;
        abort(why);
        if (detail != null) message = detail;
    }

    public Map<String, Object> report() {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("supported", true);
        report.put("runId", program.runId);
        report.put("active", isActive());
        report.put("state", isActive() ? "running" : failureCode == null ? "completed" : "aborted");
        report.put("completedSteps", completed);
        report.put("totalSteps", program.stages.size());
        report.put("elapsedMs", elapsedMs());
        report.put("interactionTriggered", interactionTriggered);
        report.put("cursorClicked", cursorClicked);
        if (failureCode != null) {
            report.put("code", failureCode);
            report.put("reason", reason);
            report.put("abortReason", reason);
            report.put("message", message);
        }
        telemetry.append(report, !isActive());
        return Collections.unmodifiableMap(report);
    }
}
