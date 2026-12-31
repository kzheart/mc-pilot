package com.mct.core.motion;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Offline simulation. Times are synthetic except for the controller's bounded worker waits. */
public final class MotionCoreTest {
    private static final long MS = 1000000L;
    private static int checks;

    public static void main(String[] args) throws Exception {
        validation();
        camera();
        stressCamera();
        movingTarget();
        movement();
        interaction();
        cursor();
        integratedTimeline();
        guards();
        telemetry();
        controller();
        adapterDispatch();
        System.out.println("MotionCoreTest passed (" + checks + " checks)");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    private static Map<String, Object> plan(Object... steps) {
        return map("runId", "test", "steps", Arrays.asList(steps));
    }

    private static Map<String, Object> parallel(Object... actions) {
        return map("parallel", Arrays.asList(actions));
    }

    private static MotionEngine engine(Object... steps) {
        return new MotionEngine(MotionPlanParser.parse(plan(steps)));
    }

    private static Map<String, Object> look(double yaw, double pitch) {
        return map("action", "look", "target", map("kind", "angles", "yaw", yaw, "pitch", pitch));
    }

    private static Map<String, Object> entity() {
        return map("kind", "entity", "entityId", 42.0, "anchor", "eyes");
    }

    private static Map<String, Object> hold(int duration) {
        return map("action", "hold", "durationMs", duration, "keys", Arrays.asList("forward"));
    }

    private static Map<String, Object> waitFor(int duration) {
        return map("action", "wait", "durationMs", duration);
    }

    private static GameSnapshot game(long nanos) {
        return new GameSnapshot(nanos, true, false, false, 1, null, false, false);
    }

    private static GameSnapshot screen(long ms) {
        return new GameSnapshot(ms * MS, true, false, false, 1, "Chest", true, false);
    }

    private static FrameSnapshot frame(long nanos, float yaw, float pitch) {
        return new FrameSnapshot(game(nanos), yaw, pitch, 0, 0, 0, 0, 0, null, null);
    }

    private static TickSnapshot tick(GameSnapshot game) {
        return new TickSnapshot(game, 0, 0, 0, 0, 0, true, null, null);
    }

    private static void invalid(Map<String, Object> params) {
        try {
            MotionPlanParser.parse(params);
            throw new AssertionError("Accepted invalid motion: " + params);
        } catch (MotionException expected) {
            check("MOTION_INVALID_PLAN".equals(expected.getCode()), expected.toString());
        }
    }

    private static void validation() {
        invalid(plan());
        invalid(map("steps", Collections.nCopies(65, waitFor(1))));
        invalid(map("steps", Arrays.asList(waitFor(1)), "timeoutMs", 99));
        invalid(map("steps", Arrays.asList(waitFor(1)), "timeoutMs", 120001));
        invalid(plan(parallel(look(0, 0), look(1, 2))));
        invalid(plan(parallel(look(0, 0), map("action", "use", "target", entity(), "microTrack", true))));
        invalid(plan(parallel(hold(1), hold(1))));
        invalid(plan(parallel(map("action", "use", "target", entity()), map("action", "use", "target", entity()))));
        invalid(plan(parallel(map("action", "cursor", "to", map("slot", 1)),
                map("action", "cursor", "to", map("slot", 2)))));
        invalid(plan(map("action", "wait", "durationMs", 1.2)));
        invalid(plan(map("action", "look", "target", entity(), "follow", "true")));
        invalid(plan(map("action", "hold", "keys", Arrays.asList("forward", "back"), "durationMs", 1)));
        invalid(plan(map("action", "walk", "waypoints", Arrays.asList(map("x", 1, "y", 2)))));
        invalid(plan(map("action", "cursor", "to", map("slot", 1, "x", 0, "y", 4))));
        invalid(plan(map("action", "use", "target", entity(), "confirmTicks", 0)));
        invalid(plan(map("action", "use", "target", entity(), "expect", "screenClose")));
        invalid(plan(map("action", "use", "target", entity(), "maxReach", Double.POSITIVE_INFINITY)));
        invalid(plan(map("action", "look", "target", map("kind", "block", "x", 0, "y", 0, "z", 0))));
        invalid(plan(map("action", "wait", "durationMs", 1, "extra", 0)));
        invalid(plan(look(Double.NaN, 0)));
        invalid(plan(waitFor(1), map("action", "unknown")));
        Map<String, Object> raw = look(45, 0);
        MotionProgram p = MotionPlanParser.parse(plan(parallel(raw, waitFor(10), waitFor(20))));
        raw.clear();
        check(p.stages.get(0).look.target.yaw == 45 && p.stages.get(0).waitMs == 20, "immutable AST");
        try {
            p.stages.clear();
            throw new AssertionError("mutable stages");
        } catch (UnsupportedOperationException expected) { checks++; }
    }

    private static void camera() {
        MotionStyle style = MotionStyle.CASUAL;
        int[] angles = {5, 30, 90, 180}, lo = {110, 220, 420, 650}, hi = {150, 320, 600, 880};
        for (int i = 0; i < angles.length; i++) {
            long duration = style.durationMs(angles[i]);
            check(duration >= lo[i] && duration <= hi[i], "Fitts duration " + angles[i]);
        }
        for (int fps : new int[] {30, 60, 144}) {
            long nominal = turn(fps, false, 0, 90, 30);
            long dropped = turn(fps, true, 0, 90, 30);
            check(dropped - nominal >= 160, "stall must extend simulated duration");
            turn(fps, false, 179, -179, 0);
            turn(fps, false, 0, 180, 0);
            turn(fps, false, 0, 15, -120);
            System.out.println(fps + " FPS, turn " + nominal + " ms, with 250 ms drop " + dropped + " ms");
        }

        // Re-target midway through a turn at substantial speed. Resetting v0 would visibly stop here.
        CameraMotionModel model = new CameraMotionModel(style);
        model.begin(0, 0, 90, 0, 500);
        float yaw = 0, velocity = 0;
        for (int i = 0; i < 18; i++) {
            FrameOutput out = model.step(yaw, 0, 90, 0, .01, false, false);
            yaw += out.deltaYawDeg;
            velocity = out.deltaYawDeg * 100;
        }
        check(velocity > 300, "retarget near peak");
        model.begin(yaw, 0, -40, 0, 500);
        double next = model.step(yaw, 0, -40, 0, .01, false, false).deltaYawDeg * 100;
        check(Math.abs(next - velocity) < 10, "initial velocity continuity " + velocity + " -> " + next);

        MotionEngine two = engine(look(35, 0), look(-55, 0));
        yaw = 0;
        double previous = 0;
        for (int i = 0; i < 200 && two.isActive(); i++) {
            FrameOutput out = two.stepFrame(frame(i * 10 * MS, yaw, 0));
            yaw += out.deltaYawDeg;
            double current = out.deltaYawDeg * 100;
            check(Math.abs(current - previous) <= 72.001, "discontinuous stage transition");
            previous = current;
        }
        check(!two.isActive() && Math.abs(yaw + 55) < .5, "consecutive stages");
    }

    private static long turn(int fps, boolean drop, float start, float target, float pitch) {
        MotionEngine engine = engine(look(target, pitch));
        float y = start, p = 0;
        double previousYaw = 0, previousPitch = 0, path = 0, peak = 0;
        long time = 0, peakTime = 0;
        for (int i = 0; i < fps * 3 && engine.isActive(); i++) {
            long next = Math.round(i * 1e9 / fps) + (drop && i >= fps / 5 ? 250 * MS : 0);
            double dt = Math.min(.05, (next - time) * 1e-9);
            FrameOutput out = engine.stepFrame(frame(next, y, p));
            y += out.deltaYawDeg;
            p += out.deltaPitchDeg;
            path += Math.abs(out.deltaYawDeg);
            check(Math.abs(p) <= 89.50001, "pitch bound");
            if (dt > 0) {
                double vy = out.deltaYawDeg / dt, vp = out.deltaPitchDeg / dt;
                double v = Math.hypot(vy, vp);
                if (v > peak) { peak = v; peakTime = next; }
                check(v <= MotionStyle.CASUAL.maxAngularSpeed + .001, "speed " + v);
                double a = Math.hypot(vy - previousYaw, vp - previousPitch) / dt;
                check(a <= MotionStyle.CASUAL.maxAngularAccel + .02, "accel " + a);
                previousYaw = vy;
                previousPitch = vp;
            }
            time = next;
        }
        check("completed".equals(engine.report().get("state")), "incomplete turn " + engine.report());
        double error = Math.hypot(CameraMotionModel.wrapDegrees(target - y), Math.max(-89.5, pitch) - p);
        check(error <= .5, "final error " + error);
        if (start == 179) check(Math.abs(path - 2) < .05, "long arc " + path);
        if (!drop && target == 90) check(peakTime > time * .28 && peakTime < time * .43, "peak timing");
        return time / MS;
    }

    private static void stressCamera() {
        for (MotionStyle style : MotionStyle.values()) {
            CameraMotionModel model = new CameraMotionModel(style);
            float yaw = 0, pitch = 0;
            double lastY = 0, lastP = 0, maxSpeed = 0, maxAccel = 0;
            for (int i = 0; i < 1600; i++) {
                double dt = (i % 53 == 0) ? .05 : 1.0 / (i % 2 == 0 ? 144 : 60);
                double targetYaw = (i / 29 % 2 == 0) ? -150 : 110;
                double targetPitch = (i / 37 % 2 == 0) ? 120 : -120;
                if (i % 29 == 0) model.begin(yaw, pitch, targetYaw, targetPitch, 20);
                FrameOutput out = model.step(yaw, pitch, targetYaw, targetPitch, dt, i % 80 < 30, true);
                yaw += out.deltaYawDeg;
                pitch += out.deltaPitchDeg;
                check(Math.abs(pitch) <= 89.50001, "stress pitch overshoot");
                double vy = out.deltaYawDeg / dt, vp = out.deltaPitchDeg / dt;
                maxSpeed = Math.max(maxSpeed, Math.hypot(vy, vp));
                maxAccel = Math.max(maxAccel, Math.hypot(vy - lastY, vp - lastP) / dt);
                lastY = vy;
                lastP = vp;
            }
            check(maxSpeed <= style.maxAngularSpeed + .001, style + " speed " + maxSpeed);
            check(maxAccel <= style.maxAngularAccel + .1, style + " acceleration " + maxAccel);
        }
    }

    private static void movingTarget() {
        MotionEngine e = engine(parallel(map("action", "look", "target", entity(), "follow", true), waitFor(1200)));
        float yaw = 0;
        for (int i = 0; i <= 120; i++) {
            MotionTarget target = e.getActiveTargetRequest().lookTarget;
            check(target != null && target.entityId == 42, "follow target");
            double angle = Math.toRadians(10 + Math.min(40, i * .5));
            TargetSnapshot resolved = new TargetSnapshot(target, -Math.sin(angle), 0, Math.cos(angle));
            FrameOutput out = e.stepFrame(new FrameSnapshot(game(10 * i * MS), yaw, 0, 0, 0, 0, 0, 0, resolved, null));
            yaw += out.deltaYawDeg;
        }
        check(!e.isActive() && Math.abs(yaw - 50) < .5, "moving target spring " + yaw);

        e = engine(parallel(map("action", "look", "target", entity(), "durationMs", 200,
                "holdUntilStageEnd", false), waitFor(800)));
        for (int i = 0; i <= 30; i++) {
            MotionTarget t = e.getActiveTargetRequest().lookTarget;
            e.stepFrame(new FrameSnapshot(game(i * 10 * MS), 0, 0, 0, 0, 0, 0, 0,
                    t == null ? null : new TargetSnapshot(t, 0, 0, 1), null));
        }
        check(e.isActive() && e.getActiveTargetRequest().lookTarget == null, "stop holding camera");
        e = engine(map("action", "look", "target", entity()));
        e.stepFrame(frame(0, 0, 0));
        check("MOTION_TARGET_UNAVAILABLE".equals(e.report().get("code")), "missing entity");
    }

    private static TickSnapshot walkTick(long ms, float yaw, double z) {
        return new TickSnapshot(game(ms * MS), 0, 0, z, yaw, 0, true, null, null);
    }

    private static void movement() {
        MotionEngine e = engine(hold(350), hold(500));
        int presses = 0, releases = 0;
        boolean down = false;
        for (int ms = 0; ms <= 900; ms += 50) {
            boolean desired = e.stepTickStart(tick(game(ms * MS))).desiredKeys.contains(MoveKey.FORWARD);
            if (desired && !down) presses++;
            if (!desired && down) releases++;
            down = desired;
            check(desired == (ms < 850), "hold at " + ms);
        }
        check(!e.isActive() && presses == 1 && releases == 1, "continuous key edges");
        check(Integer.valueOf(2).equals(((Map<?, ?>) e.report().get("telemetry")).get("keyTransitions")), "edges");

        Map<String, Object> walk = map("action", "walk", "sprint", true, "waypoints",
                Arrays.asList(map("x", 0, "y", 0, "z", 3), map("x", 0, "y", 0, "z", 10)));
        e = engine(parallel(walk, look(90, 0)));
        e.stepFrame(frame(0, 90, 0));
        for (int ms = 0; ms <= 200; ms += 50) e.stepFrame(frame(ms * MS, 90, 0));
        check(e.stepTickStart(walkTick(200, 90, 0)).desiredKeys.equals(EnumSet.of(MoveKey.LEFT)), "strafe left");
        check(e.stepTickStart(walkTick(250, -90, .2)).desiredKeys.equals(EnumSet.of(MoveKey.RIGHT)), "strafe right");
        check(e.stepTickStart(walkTick(300, 0, .5)).desiredKeys.contains(MoveKey.SPRINT), "sprint");
        for (int i = 0; i < 10; i++) {
            TickOutput out = e.stepTickStart(walkTick(350 + 50 * i, i % 2 == 0 ? 21 : 24, .7 + .1 * i));
            check(out.desiredKeys.equals(EnumSet.of(MoveKey.FORWARD, MoveKey.SPRINT)), "heading hysteresis");
        }
        check(e.stepTickStart(walkTick(900, 30, 2.9)).desiredKeys.contains(MoveKey.LEFT), "switch after margin");
        check(!e.stepTickStart(walkTick(950, 0, 8)).desiredKeys.contains(MoveKey.SPRINT), "slowdown");
        check(e.stepTickStart(walkTick(1000, 0, 9.5)).desiredKeys.isEmpty() && !e.isActive(), "arrival");
        e = engine(walk);
        for (int ms = 0; ms < 1500; ms += 50)
            check(!e.stepTickStart(walkTick(ms, 0, 0)).desiredKeys.contains(MoveKey.JUMP), "no random jumps");
        TickOutput out = e.stepTickStart(walkTick(1500, 0, 0));
        check(out.releaseAllImmediately && out.desiredKeys.isEmpty() && "STALLED".equals(e.report().get("reason")),
                "stuck " + e.report());
    }

    private static TickOutput aim(MotionEngine e, int ms, CrosshairSnapshot hit) {
        MotionTarget target = e.getActiveTargetRequest().useTarget;
        return e.stepTickStart(new TickSnapshot(game(ms * MS), 0, 0, 0, 0, 0, true, hit,
                target == null ? null : new TargetSnapshot(target, 0, 1, 2)));
    }

    private static void interaction() {
        Map<String, Object> use = map("action", "use", "target", entity(), "expect", "containerOpen", "timeoutMs", 400);
        MotionEngine e = engine(parallel(use, hold(900)));
        CrosshairSnapshot hit = CrosshairSnapshot.entity(42, 2);
        check(!aim(e, 0, hit).triggerVanillaUse, "first hit");
        check(!aim(e, 50, CrosshairSnapshot.entity(41, 2)).triggerVanillaUse, "wrong entity");
        check(!aim(e, 100, hit).triggerVanillaUse, "restarted lock");
        check(!aim(e, 150, CrosshairSnapshot.entity(42, 4.6)).triggerVanillaUse, "reach");
        check(!aim(e, 200, hit).triggerVanillaUse, "first reachable tick");
        TickOutput useNow = aim(e, 250, hit);
        check(useNow.triggerVanillaUse && useNow.releaseAllImmediately && useNow.desiredKeys.isEmpty(), "use once");
        check(!aim(e, 300, hit).triggerVanillaUse && e.isActive(), "pending expectation");
        e.stepTickEnd(tick(screen(315)));
        check("completed".equals(e.report().get("state")), "container confirmation");
        check(!aim(e, 350, hit).triggerVanillaUse, "no post-completion clicks");

        e = engine(use);
        int count = 0;
        for (int ms = 0; ms <= 650; ms += 50) if (aim(e, ms, hit).triggerVanillaUse) count++;
        check(count == 1 && Boolean.TRUE.equals(e.report().get("interactionTriggered"))
                && "MOTION_EXPECTATION_TIMEOUT".equals(e.report().get("code")), "timeout after use");
        e = engine(use);
        e.stepTickStart(tick(game(0)));
        check("MOTION_TARGET_UNAVAILABLE".equals(e.report().get("code")), "target disappeared");
        e = engine(use);
        e.stepTickStart(tick(screen(0)));
        check("UNEXPECTED_SCREEN".equals(e.report().get("reason")), "premature screen");
        e = engine(map("action", "use", "target", map("kind", "block", "x", 4, "y", 1, "z", -9),
                "confirmTicks", 1, "microTrack", true));
        MotionTarget request = e.getActiveTargetRequest().lookTarget;
        check(request == e.getActiveTargetRequest().useTarget, "micro-track request");
        FrameOutput track = e.stepFrame(new FrameSnapshot(game(0), 0, 0, 0, 0, 0, 0, 0,
                new TargetSnapshot(request, 4.5, 1.5, -8.5), null));
        check(track.deltaYawDeg == 0, "first frame");
        check(!aim(e, 0, CrosshairSnapshot.block(4, 1, -8, 4)).triggerVanillaUse, "wrong block");
        check(aim(e, 50, CrosshairSnapshot.block(4, 1, -9, 4)).triggerVanillaUse, "exact block");
        check(e.isActive(), "retain ownership through vanilla call");
        e.stepTickEnd(tick(game(51 * MS)));
        check("completed".equals(e.report().get("state")), "no-expectation dispatch");
        e = engine(map("action", "use", "target", entity(), "confirmTicks", 1, "expect", "screenOpen"));
        check(aim(e, 0, hit).triggerVanillaUse, "non-container click");
        e.stepTickEnd(tick(new GameSnapshot(MS, true, false, false, 1, "Book", false, false)));
        check("completed".equals(e.report().get("state")), "ordinary screen accepted");
    }

    private static void cursor() {
        Map<String, Object> action = map("action", "cursor", "to", map("slot", 12), "durationMs", 200,
                "click", "left", "expect", "screenClose");
        MotionEngine e = engine(action);
        double x = 0, y = 0;
        int clicks = 0;
        for (int ms = 0; ms <= 350; ms += 10) {
            FrameOutput out = e.stepFrame(new FrameSnapshot(screen(ms), 0, 0, 0, 0, 0, x, y, null,
                    TargetSnapshot.slot(12, 200, 100)));
            if (out.moveCursor) {
                check(out.nextCursorScaledX >= x - 1e-7, "forward along curve");
                x = out.nextCursorScaledX;
                y = out.nextCursorScaledY;
            }
            if (ms == 100) check(y - x / 2 > 4, "subtle arc");
            if (ms >= 200) check(Math.hypot(x - 200, y - 100) < .001, "dwell at target");
            if (out.click != MotionAction.Click.NONE) {
                check(ms == 290 && out.click == MotionAction.Click.LEFT, "dwell before click " + ms);
                clicks++;
            }
        }
        check(clicks == 1 && e.isActive(), "single click, pending close");
        e.stepTickEnd(tick(game(360 * MS)));
        check("completed".equals(e.report().get("state")), "screen closed");
        e = engine(action);
        e.stepFrame(new FrameSnapshot(screen(0), 0, 0, 0, 0, 0, 0, 0, null, null));
        check("MOTION_TARGET_UNAVAILABLE".equals(e.report().get("code")), "slot disappeared");
        e = engine(map("action", "cursor", "to", map("x", 4, "y", 9), "durationMs", 100, "dwellMs", 0));
        for (int ms = 0; ms <= 100; ms += 50)
            e.stepFrame(new FrameSnapshot(screen(ms), 0, 0, 0, 0, 0, 0, 0, null, null));
        check(!e.isActive() && Boolean.FALSE.equals(e.report().get("cursorClicked")), "cursor move only");
    }

    private static void integratedTimeline() {
        MotionEngine e = engine(
                parallel(hold(850), map("action", "look", "target", entity(), "durationMs", 550)),
                map("action", "use", "target", entity(), "expect", "containerOpen"),
                map("action", "cursor", "to", map("slot", 2), "click", "right", "expect", "screenClose"));
        float yaw = 0;
        double z = 0, x = 0, y = 0;
        boolean open = false;
        int presses = 0, uses = 0, clicks = 0;
        for (int ms = 0; ms < 3000 && e.isActive(); ms += 10) {
            if (ms % 50 == 0) {
                MotionTarget use = e.getActiveTargetRequest().useTarget;
                TickOutput tick = e.stepTickStart(new TickSnapshot(open ? screen(ms) : game(ms * MS),
                        0, 0, z, yaw, 0, true, CrosshairSnapshot.entity(42, 3),
                        use == null ? null : new TargetSnapshot(use, -2, 0, 3)));
                if (tick.desiredKeys.contains(MoveKey.FORWARD)) {
                    z += .05;
                    presses++;
                }
                if (tick.triggerVanillaUse) {
                    check(ms >= 900 && tick.desiredKeys.isEmpty(), "turn and release before interaction");
                    open = true;
                    uses++;
                }
                e.stepTickEnd(tick(open ? screen(ms) : game(ms * MS)));
            }
            TargetRequest request = e.getActiveTargetRequest();
            FrameOutput out = e.stepFrame(new FrameSnapshot(open ? screen(ms) : game(ms * MS),
                    yaw, 0, 0, 0, z, x, y, request.lookTarget == null ? null
                    : new TargetSnapshot(request.lookTarget, -2, 0, 3),
                    request.slot < 0 ? null : TargetSnapshot.slot(request.slot, 150, 95)));
            yaw += out.deltaYawDeg;
            if (out.moveCursor) {
                x = out.nextCursorScaledX;
                y = out.nextCursorScaledY;
            }
            if (out.click != MotionAction.Click.NONE) {
                check(open && x == 150 && y == 95 && out.click == MotionAction.Click.RIGHT, "click resolved slot");
                open = false;
                clicks++;
            }
        }
        check("completed".equals(e.report().get("state")) && presses == 17 && uses == 1 && clicks == 1,
                "dual-clock timeline " + e.report());
    }

    private static void guards() {
        GameSnapshot[] unsafe = {
            new GameSnapshot(MS, true, false, true, 1, null, false, false),
            new GameSnapshot(MS, true, false, false, 2, null, false, false),
            new GameSnapshot(MS, false, false, false, 1, null, false, false),
            new GameSnapshot(MS, true, true, false, 1, null, false, false),
            screen(1),
            new GameSnapshot(MS, true, false, false, 1, null, false, true),
            game(2001 * MS),
            game(15000 * MS)
        };
        String[] reasons = {"PLAYER_DEAD", "WORLD_CHANGED", "WORLD_CHANGED", "GAME_PAUSED",
                "UNEXPECTED_SCREEN", "MANUAL_TAKEOVER", "STALLED", "TIMEOUT"};
        for (int i = 0; i < unsafe.length; i++) {
            MotionEngine e = engine(parallel(hold(1000), map("action", "use", "target", entity())));
            aim(e, 0, CrosshairSnapshot.entity(42, 1));
            TickOutput out = e.stepTickStart(tick(unsafe[i]));
            check(out.releaseAllImmediately && !out.triggerVanillaUse && out.desiredKeys.isEmpty(), reasons[i]);
            check(!e.isActive() && reasons[i].equals(e.report().get("reason")), e.report().toString());
            check(!aim(e, 50, CrosshairSnapshot.entity(42, 1)).triggerVanillaUse, "no replay");
        }
        Map<String, Object> p = plan(hold(1000));
        p.put("abortOnManualInput", false);
        MotionEngine e = new MotionEngine(MotionPlanParser.parse(p));
        e.stepTickStart(tick(unsafe[5]));
        e.abortExternal("MANUAL_TAKEOVER", "mouse");
        check(e.isActive(), "manual opt-out");
        e = engine(look(30, 0));
        FrameOutput bad = e.stepFrame(frame(0, Float.NaN, 0));
        check(bad == FrameOutput.NOOP && "INVALID_SNAPSHOT".equals(e.report().get("reason")), "NaN input");
        e = engine(map("action", "cursor", "to", map("x", 50, "y", 40), "click", "right"));
        e.stepTickStart(tick(screen(0)));
        e.stepTickEnd(tick(new GameSnapshot(MS, true, false, false, 1, "Book", false, false)));
        check("UNEXPECTED_SCREEN".equals(e.report().get("reason")), "screen replaced before click");
    }

    private static void telemetry() {
        Map<String, Object> p = plan(waitFor(4500));
        p.put("recordTrace", true);
        MotionEngine e = new MotionEngine(MotionPlanParser.parse(p));
        for (int i = 0; i <= 4500; i++) e.stepFrame(frame(i * MS, 0, 0));
        List<?> trace = (List<?>) e.report().get("trace");
        check(trace.size() == 4000 && Long.valueOf(501).equals(((Map<?, ?>) trace.get(0)).get("elapsedMs")),
                "bounded ring, oldest evicted");
        check(!engine(hold(100)).report().containsKey("trace"), "optional trace");
    }

    private static void adapterDispatch() throws Exception {
        MotionController c = MotionController.getInstance();
        for (String name : Arrays.asList("motion.stop", "recording.start", "status.all", "screen.size",
                "position.get", "rotation.get", "hud.title", "chat.send", "capture.screenshot", "entity.list",
                "entity.info", "entity.nearest", "inventory.get", "inventory.slot", "inventory.held", "gui.layout",
                "gui.get", "gui.slots", "block.get", "resourcepack.status", "client.status", "wait.perform"))
            check(MotionController.allowsConcurrent(name), "allowed " + name);
        for (String name : Arrays.asList("look.set", "move.direction", "input.key-press", "entity.attack",
                "entity.interact", "entity.steer", "combat.kill", "block.break", "block.place", "block.interact",
                "craft.craft", "gui.click", "gui.drag", "inventory.select", "inventory.hotbar", "inventory.drop",
                "inventory.use", "sign.edit", "book.write"))
            check(!MotionController.allowsConcurrent(name), "conflict " + name);
        Map<String, Object> program = plan(map("action", "cursor", "to", map("x", 10, "y", 20),
                "durationMs", 10, "dwellMs", 0, "click", "left"));
        AtomicReference<Object> result = new AtomicReference<>();
        program.put("recordTrace", true);
        Thread worker = new Thread(() -> result.set(c.handle("motion.play", program)));
        worker.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!c.isActive() && System.nanoTime() < deadline) Thread.yield();
        Object owner = c.sessionToken();
        check(owner != null, "frame owner");
        c.stepFrame(new Object(), frame(0, 0, 0), out -> { throw new AssertionError("stale frame"); });
        AtomicInteger clicks = new AtomicInteger();
        for (long time : new long[]{0, 20}) {
            FrameSnapshot snapshot = new FrameSnapshot(screen(time), 0, 0, 0, 0, 0, 0, 0, null, null);
            c.stepFrame(owner, snapshot, out -> {
                check(!Thread.holdsLock(c), "game callbacks outside lock");
                check(c.isActive() && result.get() == null, "cannot publish before dispatch");
                if (out.click == MotionAction.Click.LEFT) clicks.incrementAndGet();
            });
        }
        worker.join(2000);
        check(!worker.isAlive() && clicks.get() == 1, "one click delivered");
        Map<?, ?> report = (Map<?, ?>) result.get();
        check(Boolean.TRUE.equals(report.get("supported")) && report.containsKey("inputCleanup"), "report");
        check(report.containsKey("trace") && !c.handle("motion.status", null).containsKey("trace"), "play-only trace");
        check(Boolean.TRUE.equals(c.handle("motion.stop", null).get("supported")), "idle stop");
    }

    private static void controller() throws Exception {
        final MotionController c = MotionController.getInstance();
        AtomicInteger closed = new AtomicInteger();
        c.setOnAsyncCancel(closed::incrementAndGet);
        AtomicInteger residual = new AtomicInteger(1);
        c.setLeaseCounter(residual::get);
        check("idle".equals(c.handle("motion.status", null).get("state")), "idle");
        for (int round = 0; round < 3; round++) {
            AtomicReference<Object> result = new AtomicReference<>();
            Thread worker = new Thread(() -> {
                try {
                    result.set(c.handle("motion.play", plan(hold(500))));
                } catch (MotionException failure) {
                    result.set(failure);
                }
            });
            worker.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (!c.isActive() && System.nanoTime() < deadline) Thread.yield();
            check(c.isActive(), "worker acquired slot");
            check("test".equals(c.handle("motion.status", null).get("runId")), "status");
            check(c.stepTickStart(tick(game(0))).desiredKeys.contains(MoveKey.FORWARD), "held by worker");
            try {
                c.handle("motion.play", plan(waitFor(5)));
                throw new AssertionError("concurrent session admitted");
            } catch (MotionException failure) {
                check("MOTION_ALREADY_ACTIVE".equals(failure.getCode()), "single slot");
            }
            c.handle("motion.stop", map("runId", "unrelated"));
            check(c.isActive(), "foreign run id");
            if (round == 0) {
                Map<?, ?> stop = c.handle("motion.stop", map("runId", "test"));
                check(Integer.valueOf(1).equals(((Map<?, ?>) stop.get("inputCleanup")).get("residualLeases")),
                        "stop reports pending cleanup");
                residual.set(0);
                Map<?, ?> status = c.handle("motion.status", null);
                check(Integer.valueOf(0).equals(((Map<?, ?>) status.get("inputCleanup")).get("residualLeases")),
                        "status reflects a subsequent drain");
                c.handle("motion.stop", map("runId", "test"));
            } else if (round == 1) {
                worker.interrupt();
            } else {
                c.stepTickStart(tick(game(500 * MS)));
            }
            worker.join(2000);
            check(!worker.isAlive() && !c.isActive(), "worker woke");
            if (round < 2) {
                MotionException failure = (MotionException) result.get();
                String reason = round == 0 ? "STOPPED" : "DISCONNECTED";
                check("MOTION_ABORTED".equals(failure.getCode()) && reason.equals(failure.getDetails().get("reason")),
                        "aborted: " + failure);
                check(closed.get() == round + 1, "exactly one cleanup");
            } else {
                check("completed".equals(((Map<?, ?>) result.get()).get("state")), "completion future");
            }
            check(c.stepTickStart(tick(game(550 * MS))).desiredKeys.isEmpty(), "no residual output");
        }
        Map<String, Object> p = plan(waitFor(500));
        p.put("timeoutMs", 100);
        try {
            c.handle("motion.play", p);
            throw new AssertionError("missing worker deadline");
        } catch (MotionException failure) {
            check("TIMEOUT".equals(failure.getDetails().get("reason")) && !c.isActive(), "timeout without ticks");
        }
        check(closed.get() == 3, "deadline cleanup");
        c.setOnAsyncCancel(null);
        c.setLeaseCounter(null);
    }
}
