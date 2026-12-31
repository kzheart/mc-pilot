package com.mct.core.motion;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.mct.core.motion.MotionException.invalid;

/** Decode once, before claiming the active session. Numbers from JSON may all be doubles. */
public final class MotionPlanParser {
    private MotionPlanParser() {}

    public static MotionProgram parse(Map<String, Object> params) {
        Map<?, ?> plan = object(params, "plan");
        fields(plan, "runId", "style", "timeoutMs", "stallAbortMs", "abortOnManualInput", "recordTrace", "steps");
        String id = plan.containsKey("runId") ? runId(plan) : UUID.randomUUID().toString();
        MotionStyle style = choice(MotionStyle.class, text(plan, "style", "casual"));
        int timeout = integer(plan, "timeoutMs", 15000, 100, 120000);
        List<MotionStage> stages = new ArrayList<>();
        for (Object value : list(plan, "steps", 64)) {
            Map<?, ?> step = object(value, "step");
            List<MotionAction> actions = new ArrayList<>();
            if (step.containsKey("parallel")) {
                fields(step, "parallel");
                for (Object item : list(step, "parallel", 64)) actions.add(action(object(item, "action"), timeout));
            } else {
                actions.add(action(step, timeout));
            }
            stages.add(new MotionStage(actions));
        }
        return new MotionProgram(id, style, timeout, integer(plan, "stallAbortMs", 2000, 1, 120000),
                bool(plan, "abortOnManualInput", true), bool(plan, "recordTrace", false), stages);
    }

    static String runId(Map<?, ?> map) {
        String id = text(map, "runId", null);
        if (id.trim().isEmpty() || id.length() > 128) throw invalid("Invalid runId");
        return id;
    }

    private static MotionAction action(Map<?, ?> map, int timeout) {
        String name = text(map, "action", null);
        switch (name) {
            case "look":
                fields(map, "action", "target", "durationMs", "holdUntilStageEnd", "follow");
                return new MotionAction.Look(target(map, false), duration(map, false),
                        bool(map, "holdUntilStageEnd", true), bool(map, "follow", false));
            case "wait":
                fields(map, "action", "durationMs");
                return new MotionAction.Wait(duration(map, true));
            case "hold":
                fields(map, "action", "durationMs", "keys");
                EnumSet<MoveKey> keys = EnumSet.noneOf(MoveKey.class);
                for (Object key : list(map, "keys", MoveKey.values().length)) {
                    if (!(key instanceof String) || !keys.add(choice(MoveKey.class, (String) key)))
                        throw invalid("Invalid or duplicate movement key");
                }
                if ((keys.contains(MoveKey.FORWARD) && keys.contains(MoveKey.BACK))
                        || (keys.contains(MoveKey.LEFT) && keys.contains(MoveKey.RIGHT)))
                    throw invalid("Opposing movement keys");
                return new MotionAction.Hold(keys, duration(map, true));
            case "walk":
                fields(map, "action", "waypoints", "sprint", "slowdownDistance", "arriveRadius",
                        "stallTimeoutMs", "maxDurationMs");
                List<MotionTarget> points = new ArrayList<>();
                for (Object value : list(map, "waypoints", 1024)) {
                    Map<?, ?> point = object(value, "waypoint");
                    fields(point, "x", "y", "z");
                    points.add(point(point));
                }
                return new MotionAction.Walk(points, bool(map, "sprint", false),
                        positive(map, "slowdownDistance", 2.2), positive(map, "arriveRadius", .65),
                        integer(map, "stallTimeoutMs", 1500, 1, 120000),
                        integer(map, "maxDurationMs", timeout, 1, 120000));
            case "use":
                fields(map, "action", "target", "confirmTicks", "expect", "timeoutMs", "maxReach", "microTrack");
                MotionAction.Expect expect;
                switch (text(map, "expect", "none")) {
                    case "containerOpen": expect = MotionAction.Expect.CONTAINER_OPEN; break;
                    case "screenOpen": expect = MotionAction.Expect.SCREEN_OPEN; break;
                    case "none": expect = MotionAction.Expect.NONE; break;
                    default: throw invalid("Invalid use expectation");
                }
                return new MotionAction.Use(target(map, true), integer(map, "confirmTicks", 2, 1, Integer.MAX_VALUE),
                        expect, integer(map, "timeoutMs", 1500, 1, 120000), positive(map, "maxReach", 4.5),
                        bool(map, "microTrack", false));
            case "cursor":
                fields(map, "action", "to", "durationMs", "dwellMs", "click", "expect");
                Map<?, ?> to = object(map.get("to"), "to");
                int slot = -1;
                double x = 0, y = 0;
                if (to.containsKey("slot")) {
                    fields(to, "slot");
                    slot = integer(to, "slot", null, 0, Integer.MAX_VALUE);
                } else {
                    fields(to, "x", "y");
                    x = number(to, "x");
                    y = number(to, "y");
                    if (x < 0 || y < 0) throw invalid("Cursor coordinates must be nonnegative");
                }
                String result = text(map, "expect", "none");
                if (!"none".equals(result) && !"screenClose".equals(result)) throw invalid("Invalid cursor expectation");
                return new MotionAction.Cursor(slot, x, y, duration(map, false),
                        integer(map, "dwellMs", 90, 0, 120000), choice(MotionAction.Click.class, text(map, "click", "none")),
                        "none".equals(result) ? MotionAction.Expect.NONE : MotionAction.Expect.SCREEN_CLOSE);
            default: throw invalid("Unknown motion action: " + name);
        }
    }

    private static MotionTarget target(Map<?, ?> map, boolean use) {
        Map<?, ?> t = object(map.get("target"), "target");
        MotionTarget.Kind kind = choice(MotionTarget.Kind.class, text(t, "kind", null));
        switch (kind) {
            case ENTITY:
                fields(t, "kind", "entityId", "anchor");
                return new MotionTarget(kind, choice(MotionTarget.Anchor.class, text(t, "anchor", "eyes")),
                        integer(t, "entityId", null, Integer.MIN_VALUE, Integer.MAX_VALUE), 0, 0, 0, 0, 0);
            case BLOCK:
                if (!use) throw invalid("look requires a point, entity or angles");
                fields(t, "kind", "x", "y", "z");
                return new MotionTarget(kind, MotionTarget.Anchor.CENTER, 0,
                        coordinate(t, "x"), coordinate(t, "y"), coordinate(t, "z"), 0, 0);
            case POINT:
                if (use) throw invalid("use requires an entity or block");
                fields(t, "kind", "x", "y", "z");
                return point(t);
            case ANGLES:
                if (use) throw invalid("use requires an entity or block");
                fields(t, "kind", "yaw", "pitch");
                return new MotionTarget(kind, null, 0, 0, 0, 0, number(t, "yaw"), number(t, "pitch"));
            default: throw invalid("Invalid target");
        }
    }

    private static MotionTarget point(Map<?, ?> t) {
        return new MotionTarget(MotionTarget.Kind.POINT, null, 0,
                number(t, "x"), number(t, "y"), number(t, "z"), 0, 0);
    }

    private static int coordinate(Map<?, ?> t, String key) {
        return integer(t, key, null, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    private static int duration(Map<?, ?> map, boolean required) {
        return integer(map, "durationMs", required ? null : Integer.valueOf(0), 1, 120000);
    }

    private static <T extends Enum<T>> T choice(Class<T> type, String value) {
        for (T option : type.getEnumConstants()) {
            if (option.name().toLowerCase(Locale.ROOT).equals(value)) return option;
        }
        throw invalid("Invalid " + type.getSimpleName() + ": " + value);
    }

    private static Map<?, ?> object(Object value, String name) {
        if (!(value instanceof Map)) throw invalid(name + " must be an object");
        return (Map<?, ?>) value;
    }

    private static void fields(Map<?, ?> map, String... keys) {
        List<String> allowed = Arrays.asList(keys);
        for (Object key : map.keySet()) if (!allowed.contains(key)) throw invalid("Unknown field: " + key);
    }

    private static List<?> list(Map<?, ?> map, String name, int max) {
        Object value = map.get(name);
        if (!(value instanceof List)) throw invalid(name + " must be an array");
        List<?> items = (List<?>) value;
        if (items.isEmpty() || items.size() > max) throw invalid(name + " must contain 1.." + max + " entries");
        return items;
    }

    private static String text(Map<?, ?> map, String key, String fallback) {
        if (!map.containsKey(key) && fallback != null) return fallback;
        Object value = map.get(key);
        if (!(value instanceof String)) throw invalid(key + " must be a string");
        return (String) value;
    }

    private static boolean bool(Map<?, ?> map, String key, boolean fallback) {
        if (!map.containsKey(key)) return fallback;
        Object value = map.get(key);
        if (!(value instanceof Boolean)) throw invalid(key + " must be boolean");
        return (Boolean) value;
    }

    private static double number(Map<?, ?> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof Number)) throw invalid(key + " must be numeric");
        double n = ((Number) value).doubleValue();
        if (!Double.isFinite(n)) throw invalid(key + " must be finite");
        return n;
    }

    private static double positive(Map<?, ?> map, String key, double fallback) {
        if (!map.containsKey(key)) return fallback;
        double n = number(map, key);
        if (n <= 0) throw invalid(key + " must be positive");
        return n;
    }

    private static int integer(Map<?, ?> map, String key, Integer fallback, int min, int max) {
        if (!map.containsKey(key) && fallback != null) return fallback;
        double n = number(map, key);
        if (n < min || n > max || n != Math.rint(n)) throw invalid(key + " must be an integer in " + min + ".." + max);
        return (int) n;
    }
}
