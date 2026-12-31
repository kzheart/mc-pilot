package com.mct.core.util;

import com.mct.core.state.ClientStateTracker;
import com.mct.version.ClientVersionModulesHolder;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.network.ServerAddress;

public final class SessionReliability {

    private static volatile int reconnectAttempts;
    private static volatile long lastReconnectAttemptAt;

    private SessionReliability() {}

    public static void markInWorld() {
        reconnectAttempts = 0;
    }

    public static boolean tryAutoReconnect(MinecraftClient client, ClientStateTracker stateTracker) {
        if (client.player != null && client.player.networkHandler != null && ClientVersionModulesHolder.get().clientWorld().getClientWorld(client.player) != null) {
            markInWorld();
            return false;
        }

        // A retry must not clear a pending decision/download or conceal a pack failure/refusal.
        if (com.mct.core.resourcepack.ResourcePackLifecycle.blocksAutoReconnect(stateTracker.getResourcePackState())) {
            return false;
        }

        String address = System.getenv("MCT_CLIENT_SERVER");
        if (address == null || address.trim().isEmpty() || !ServerAddress.isValid(address)) {
            return false;
        }

        int maxAttempts = parseMaxAttempts();
        if (maxAttempts <= 0 || reconnectAttempts >= maxAttempts || !isReconnectableScreen(client.currentScreen)) {
            return false;
        }

        long now = System.currentTimeMillis();
        if (now - lastReconnectAttemptAt < 5_000L) {
            return false;
        }

        reconnectAttempts++;
        lastReconnectAttemptAt = now;
        Screen parent = client.currentScreen != null ? client.currentScreen : new TitleScreen();
        ClientVersionModulesHolder.get().reconnect().connect(client, parent, ServerAddress.parse(address), address);
        return true;
    }

    public static String disconnectReason(MinecraftClient client) {
        Screen screen = client.currentScreen;
        return screen instanceof DisconnectedScreen && screen.getTitle() != null ? screen.getTitle().getString() : "";
    }

    public static String screenCategory(MinecraftClient client) {
        Screen screen = client.currentScreen;
        if (screen == null) return "game";
        if (screen instanceof DisconnectedScreen) return "disconnected";
        if (screen instanceof TitleScreen) return "title";
        if (screen instanceof MultiplayerScreen) return "multiplayer";
        return "screen";
    }

    private static int parseMaxAttempts() {
        String value = System.getenv("MCT_CLIENT_AUTO_RECONNECTS");
        if (value == null || value.trim().isEmpty()) {
            return 2;
        }
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException ignored) {
            return 2;
        }
    }

    private static boolean isReconnectableScreen(Screen screen) {
        return screen instanceof DisconnectedScreen || screen instanceof TitleScreen || screen instanceof MultiplayerScreen;
    }
}
