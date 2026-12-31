package com.mct.core.motion;

import com.mct.core.handler.InputHandler;
import com.mct.core.input.MouseInputBridge;
import com.mct.mixin.MinecraftClientUseInvoker;
import java.lang.ref.WeakReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.lwjgl.glfw.GLFW;

/** Shared game-thread lifecycle. Subclasses only translate mapped game types. */
public abstract class MotionRuntimeBase<C> {
    private static final Logger LOG = Logger.getLogger(MotionRuntimeBase.class.getName());
    private final MotionController controller = MotionController.getInstance();
    private volatile InputHandler input;
    private final KeyHoldLedger ledger = new KeyHoldLedger((scope, key) -> input.acquireMotionKey(scope, key));
    private WeakReference<Object> world = new WeakReference<>(null);
    private int worldEpoch;
    private boolean inSyntheticCursorMove;

    protected MotionRuntimeBase() {
        controller.setOnAsyncCancel(ledger::markAllClosedAsync);
        controller.setLeaseCounter(ledger::residualLeases);
    }

    public final void bindInput(InputHandler handler) { input = handler; }

    protected final GameSnapshot game(Object current, boolean playerPresent, boolean paused, boolean dead,
                                      Object screen, boolean handled) {
        if (world.get() != current) {
            world = new WeakReference<>(current);
            worldEpoch++;
        }
        return new GameSnapshot(System.nanoTime(), current != null && playerPresent, paused, dead,
                worldEpoch, screen == null ? null : screen.getClass().getName(), handled, false);
    }

    protected abstract FrameSnapshot frame(C client, TargetRequest request);
    protected abstract TickSnapshot tick(C client, TargetRequest request);
    protected abstract void applyFrame(C client, FrameOutput output, Object owner);

    public final void onRenderFrame(C client) {
        Object owner = controller.sessionToken();
        if (owner == null) return;
        try {
            FrameSnapshot snapshot = frame(client, controller.getActiveTargetRequest());
            controller.stepFrame(owner, snapshot, output -> applyFrame(client, output, owner));
        } catch (RuntimeException failure) {
            abort(owner, failure);
        } finally {
            if (controller.sessionToken() != owner) ledger.releaseAll();
        }
    }

    public final void onTickStart(C client) {
        Object owner = controller.sessionToken();
        if (owner == null) {
            ledger.releaseAll();
            return;
        }
        try {
            TickSnapshot snapshot = tick(client, controller.getActiveTargetRequest());
            TickOutput output;
            synchronized (controller) {
                if (controller.sessionToken() != owner) return;
                output = controller.stepTickStart(snapshot);
            }
            if (output.releaseAllImmediately) ledger.releaseAll();
            else if (controller.sessionToken() == owner) ledger.reconcile(output.desiredKeys);
            if (output.triggerVanillaUse && controller.sessionToken() == owner)
                ((MinecraftClientUseInvoker) client).mct$useItem();
        } catch (RuntimeException failure) {
            abort(owner, failure);
        } finally {
            // Also covers cancellation racing with openScope()/acquire().
            if (controller.sessionToken() != owner) ledger.releaseAll();
        }
    }

    public final void onTickEnd(C client) {
        Object owner = controller.sessionToken();
        if (owner == null) return;
        try {
            TickSnapshot snapshot = tick(client, controller.getActiveTargetRequest());
            synchronized (controller) {
                if (controller.sessionToken() == owner) controller.stepTickEnd(snapshot);
            }
        } catch (RuntimeException failure) {
            abort(owner, failure);
        } finally {
            if (controller.sessionToken() != owner) ledger.releaseAll();
        }
    }

    private void abort(Object owner, RuntimeException failure) {
        synchronized (controller) {
            if (controller.sessionToken() == owner)
                controller.abortExternal("ADAPTER_FAILURE", "Unable to apply motion to the client");
        }
        LOG.log(Level.WARNING, "Motion adapter failed", failure);
    }

    public final void onPhysicalMouseDelta(double dx, double dy) {
        if (!inSyntheticCursorMove && controller.isActive() && Math.hypot(dx, dy) > 2.0D)
            controller.abortExternal("MANUAL_TAKEOVER", "Physical mouse movement detected");
    }

    protected final void cursor(Object owner, MouseInputBridge mouse, long window, double x, double y,
                                MotionAction.Click click) {
        inSyntheticCursorMove = true;
        try {
            GLFW.glfwSetCursorPos(window, x, y);
            mouse.mct$onCursorPos(window, x, y);
            if (click == MotionAction.Click.NONE || controller.sessionToken() != owner) return;
            int button = switch (click) {
                case LEFT -> GLFW.GLFW_MOUSE_BUTTON_LEFT;
                case RIGHT -> GLFW.GLFW_MOUSE_BUTTON_RIGHT;
                case MIDDLE -> GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
                default -> throw new IllegalArgumentException("Unknown cursor button");
            };
            try {
                mouse.mct$onMouseButton(window, button, GLFW.GLFW_PRESS, 0);
            } finally {
                mouse.mct$onMouseButton(window, button, GLFW.GLFW_RELEASE, 0);
            }
        } finally {
            inSyntheticCursorMove = false;
        }
    }
}
