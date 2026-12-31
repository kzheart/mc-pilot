package com.mct.core.handler;

import com.mct.core.state.ClientStateTracker;
import com.mct.core.util.ActionException;
import com.mct.core.util.ClientDataHelper;
import com.mct.core.util.ParamHelper;
import com.mct.core.util.SessionReliability;
import com.mct.version.ClientVersionModulesHolder;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.mct.core.concurrent.ClientTaskQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

public abstract class ActionHandler {

    protected final MinecraftClient client;
    protected final ClientStateTracker stateTracker;

    protected ActionHandler(MinecraftClient client, ClientStateTracker stateTracker) {
        this.client = client;
        this.stateTracker = stateTracker;
    }

    public abstract Map<String, Object> handle(String action, Map<String, Object> params);

    // --- Client thread helpers ---

    protected <T> T runOnClientThread(Task<T> task) {
        if (client.isOnThread()) {
            return task.run();
        }
        try {
            return ClientTaskQueue.getInstance().call(task::run, 30_000L);
        } catch (TimeoutException exception) {
            throw new ActionException("TIMEOUT");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ActionException("TIMEOUT");
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof ActionException actionException) {
                throw actionException;
            }
            throw new ActionException("INTERNAL_ERROR");
        }
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new ActionException("TIMEOUT");
    }

    protected <T> T pollOnClientThread(double timeoutSeconds, java.util.function.Supplier<T> supplier, java.util.function.Predicate<T> done, String timeoutCode) {
        long deadline = System.currentTimeMillis() + (long) (timeoutSeconds * 1000.0D);
        T latest = null;
        checkInterrupted();
        while (System.currentTimeMillis() < deadline) {
            latest = runOnClientThread(supplier::get);
            checkInterrupted();
            if (done.test(latest)) {
                return latest;
            }
            safeSleep(100L);
        }
        throw new ActionException(timeoutCode);
    }

    protected <T> T pollUntil(double timeoutSeconds, java.util.function.Supplier<T> supplier, java.util.function.Predicate<T> done) {
        long deadline = System.currentTimeMillis() + (long) (timeoutSeconds * 1000.0D);
        T latest = null;
        checkInterrupted();
        while (System.currentTimeMillis() < deadline) {
            latest = runOnClientThread(supplier::get);
            checkInterrupted();
            if (done.test(latest)) {
                return latest;
            }
            safeSleep(100L);
        }
        return latest;
    }

    protected <T> T waitForCondition(Map<String, Object> params, java.util.function.Supplier<T> supplier, java.util.function.Predicate<T> done) {
        double waitSeconds = ParamHelper.getDouble(params, "wait", 0.0D);
        if (waitSeconds <= 0.0D) {
            return runOnClientThread(supplier::get);
        }
        return pollOnClientThread(waitSeconds, supplier, done, "TIMEOUT");
    }

    // --- Require helpers ---

    protected ClientPlayerEntity requirePlayer() {
        ClientPlayerEntity player = client.player;
        if (player == null || player.networkHandler == null || ClientVersionModulesHolder.get().clientWorld().getClientWorld(player) == null) {
            SessionReliability.tryAutoReconnect(client, stateTracker);
            throw new ActionException("NOT_IN_WORLD");
        }
        SessionReliability.markInWorld();
        return player;
    }

    protected ClientWorld clientWorld(ClientPlayerEntity player) {
        return ClientVersionModulesHolder.get().clientWorld().getClientWorld(player);
    }

    protected ClientWorld requireClientWorld() {
        return clientWorld(requirePlayer());
    }

    protected ClientPlayerInteractionManager requireInteractionManager() {
        ClientPlayerInteractionManager interactionManager = client.interactionManager;
        if (interactionManager == null) {
            throw new ActionException("NOT_IN_WORLD");
        }
        return interactionManager;
    }

    protected HandledScreen<?> requireHandledScreen() {
        if (!(client.currentScreen instanceof HandledScreen<?> handledScreen)) {
            throw new ActionException("GUI_NOT_OPEN");
        }
        return handledScreen;
    }

    protected <T extends ScreenHandler> T requireScreenHandler(Class<T> type) {
        HandledScreen<?> screen = requireHandledScreen();
        if (!type.isInstance(screen.getScreenHandler())) {
            throw new ActionException("INVALID_STATE");
        }
        return type.cast(screen.getScreenHandler());
    }

    // --- Data conversion helpers ---

    protected Map<String, Object> positionMap(ClientPlayerEntity player) {
        return com.mct.core.util.MctMaps.mapOf(
            "x", player.getX(),
            "y", player.getY(),
            "z", player.getZ(),
            "yaw", player.getYaw(),
            "pitch", player.getPitch(),
            "onGround", player.isOnGround()
        );
    }

    protected Map<String, Object> rotationMap(ClientPlayerEntity player) {
        return com.mct.core.util.MctMaps.mapOf("yaw", player.getYaw(), "pitch", player.getPitch());
    }

    protected Map<String, Object> blockPosMap(BlockPos pos) {
        return com.mct.core.util.MctMaps.mapOf("x", pos.getX(), "y", pos.getY(), "z", pos.getZ());
    }

    protected BlockPos blockPos(Map<String, Object> params) {
        return new BlockPos(ParamHelper.getInt(params, "x"), ParamHelper.getInt(params, "y"), ParamHelper.getInt(params, "z"));
    }

    // --- Utility ---

    protected void safeSleep(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            throw new ActionException("TIMEOUT");
        }
        checkInterrupted();
    }

    protected double elapsedSeconds(Instant startedAt) {
        return Duration.between(startedAt, Instant.now()).toMillis() / 1000.0D;
    }

    @FunctionalInterface
    protected interface Task<T> {
        T run();
    }
}
