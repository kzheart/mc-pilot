package com.mct.core.motion;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntSupplier;

/** Session ownership and simulation are serialized. Only the play worker waits, outside the lock. */
public final class MotionController {
    private static final MotionController INSTANCE = new MotionController();

    private static final class Session {
        final MotionEngine engine;
        final CompletableFuture<Map<String, Object>> result = new CompletableFuture<>();

        Session(MotionProgram program) { engine = new MotionEngine(program); }
    }

    private volatile Session active;
    private Map<String, Object> lastResult;
    private Runnable onAsyncCancel;
    private IntSupplier leaseCounter;

    synchronized void setLeaseCounter(IntSupplier counter) { leaseCounter = counter; }

    // A worker can close a scope before the game thread drains it. Re-sample on
    // status instead of caching the pending count returned by an immediate stop.
    private Map<String, Object> withCleanup(Map<String, Object> report) {
        if (leaseCounter == null) return report;
        Map<Object, Object> cleanup = new LinkedHashMap<>((Map<?, ?>) report.get("inputCleanup"));
        cleanup.put("residualLeases", leaseCounter.getAsInt());
        Map<String, Object> result = new LinkedHashMap<>(report);
        result.put("inputCleanup", Collections.unmodifiableMap(cleanup));
        return Collections.unmodifiableMap(result);
    }

    public static MotionController getInstance() { return INSTANCE; }

    /** Register a nonblocking scope-close callback. It must not wait on the game thread. */
    public synchronized void setOnAsyncCancel(Runnable hook) { onAsyncCancel = hook; }

    public boolean isActive() { return active != null; }

    // Identity, not runId: callers may reuse the same id after a stop.
    Object sessionToken() { return active; }

    public static boolean allowsConcurrent(String action) {
        if (action.startsWith("motion.") || action.startsWith("recording.") || action.startsWith("status.")
                || action.startsWith("screen.") || action.startsWith("hud.") || action.startsWith("chat.")) return true;
        switch (action) {
            case "position.get": case "rotation.get": case "capture.screenshot": case "wait.perform":
            case "entity.list": case "entity.nearest": case "entity.info": case "block.get":
            case "inventory.get": case "inventory.slot": case "inventory.held":
            case "gui.get": case "gui.slots": case "gui.info": case "gui.layout": case "gui.snapshot":
            case "gui.slot": case "gui.wait-open": case "gui.wait-update": case "gui.screenshot":
            case "resourcepack.status": case "client.status":
                return true;
            default: return false;
        }
    }

    public synchronized TargetRequest getActiveTargetRequest() {
        return active == null ? TargetRequest.NONE : active.engine.getActiveTargetRequest();
    }

    public Map<String, Object> handle(String action, Map<String, Object> params) {
        Map<String, Object> args = params == null ? Collections.<String, Object>emptyMap() : params;
        switch (action) {
            case "motion.play":
                return play(MotionPlanParser.parse(args));
            case "motion.status":
                if (!args.isEmpty()) throw MotionException.invalid("status takes no arguments");
                return status();
            case "motion.stop":
                if (args.isEmpty()) return stop(null);
                if (args.size() != 1) throw MotionException.invalid("stop accepts only runId");
                return stop(MotionPlanParser.runId(args));
            default:
                throw new MotionException("MOTION_UNSUPPORTED", "Unknown motion command: " + action);
        }
    }

    private Map<String, Object> play(MotionProgram program) {
        Session session = new Session(program);
        synchronized (this) {
            if (Thread.currentThread().isInterrupted()) throw new MotionException("MOTION_ABORTED", "DISCONNECTED");
            if (active != null) throw new MotionException("MOTION_ALREADY_ACTIVE", "A motion program is active");
            active = session;
        }
        Map<String, Object> report;
        try {
            report = session.result.get(program.timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            report = cancel(session, "DISCONNECTED");
        } catch (TimeoutException timeout) {
            report = cancel(session, "TIMEOUT");
        } catch (ExecutionException impossible) {
            throw new IllegalStateException(impossible.getCause());
        }
        if (report.containsKey("code"))
            throw new MotionException((String) report.get("code"), (String) report.get("message"), report);
        return report;
    }

    private synchronized Map<String, Object> cancel(Session session, String reason) {
        // A delayed timeout/interrupt cannot close a replacement session's scopes.
        if (active == session) abortExternal(reason, reason);
        return session.result.join();
    }

    private synchronized Map<String, Object> status() {
        if (active != null) return active.engine.report();
        if (lastResult != null) return withCleanup(lastResult);
        Map<String, Object> idle = new LinkedHashMap<>();
        idle.put("supported", true);
        idle.put("active", false);
        idle.put("state", "idle");
        return idle;
    }

    private synchronized Map<String, Object> stop(String runId) {
        if (active != null && (runId == null || active.engine.getRunId().equals(runId))) abortExternal("STOPPED", "STOPPED");
        return status();
    }

    public synchronized FrameOutput stepFrame(FrameSnapshot snapshot) {
        if (active == null) return FrameOutput.NOOP;
        FrameOutput output = active.engine.stepFrame(snapshot);
        finishIfDone();
        return output;
    }

    /** Game calls may re-enter the mod. Never hold the worker lock during vanilla dispatch. */
    void stepFrame(Object owner, FrameSnapshot snapshot, java.util.function.Consumer<FrameOutput> apply) {
        FrameOutput output;
        synchronized (this) {
            if (active == null || active != owner) return;
            output = active.engine.prepareFrame(snapshot);
            if (!active.engine.isActive()) {
                finishIfDone();
                return;
            }
        }
        if (active == owner && output != FrameOutput.NOOP) apply.accept(output);
        synchronized (this) {
            if (active != owner) return;
            active.engine.commitFrame();
            finishIfDone();
        }
    }

    public synchronized TickOutput stepTickStart(TickSnapshot snapshot) {
        if (active == null) return TickOutput.release();
        TickOutput output = active.engine.stepTickStart(snapshot);
        finishIfDone();
        return output;
    }

    public synchronized void stepTickEnd(TickSnapshot snapshot) {
        if (active == null) return;
        active.engine.stepTickEnd(snapshot);
        finishIfDone();
    }

    public synchronized void abortExternal(String reasonCode, String message) {
        if (active == null) return;
        active.engine.abortExternal(reasonCode, message);
        finishIfDone();
    }

    private void finishIfDone() {
        if (active.engine.isActive()) return;
        Session session = active;
        Map<String, Object> report = session.engine.report();
        // Only the waiting play request owns the trace. Polling status/stop stays bounded.
        if (report.containsKey("trace")) {
            Map<String, Object> summary = new LinkedHashMap<>(report);
            summary.remove("trace");
            lastResult = Collections.unmodifiableMap(summary);
        } else {
            lastResult = report;
        }
        try {
            // Guard failures can happen on a frame without a future tick to reconcile keys.
            if (lastResult.containsKey("code") && onAsyncCancel != null) onAsyncCancel.run();
        } finally {
            active = null;
            session.result.complete(withCleanup(report));
        }
    }
}
