package com.mct.core.util;

import com.mct.core.state.ClientStateTracker;
import com.mct.version.ClientVersionModulesHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

public final class SessionReliability {

    private static volatile int reconnectAttempts;
    private static volatile long lastReconnectAttemptAt;

    private SessionReliability() {}

    public static void markInWorld() {
        reconnectAttempts = 0;
    }

    public static boolean tryAutoReconnect(Minecraft client, ClientStateTracker stateTracker) {
        if (client.player != null && client.player.connection != null && ClientVersionModulesHolder.get().clientWorld().getClientWorld(client.player) != null) {
            markInWorld();
            return false;
        }

        if (com.mct.core.resourcepack.ResourcePackLifecycle.blocksAutoReconnect(stateTracker.getResourcePackState())) {
            return false;
        }

        String address = System.getenv("MCT_CLIENT_SERVER");
        if (address == null || address.trim().isEmpty() || !ServerAddress.isValidAddress(address)) {
            return false;
        }

        int maxAttempts = parseMaxAttempts();
        Screen currentScreen = ClientVersionModulesHolder.get().compatibility().getScreen(client);
        if (maxAttempts <= 0 || reconnectAttempts >= maxAttempts || !isReconnectableScreen(currentScreen)) {
            return false;
        }

        long now = System.currentTimeMillis();
        if (now - lastReconnectAttemptAt < 5_000L) {
            return false;
        }

        reconnectAttempts++;
        lastReconnectAttemptAt = now;
        Screen parent = currentScreen != null ? currentScreen : new TitleScreen();
        ClientVersionModulesHolder.get().reconnect().connect(client, parent, ServerAddress.parseString(address), address);
        return true;
    }

    public static String disconnectReason(Minecraft client) {
        Screen screen = ClientVersionModulesHolder.get().compatibility().getScreen(client);
        return screen instanceof DisconnectedScreen && screen.getTitle() != null ? screen.getTitle().getString() : "";
    }

    public static String screenCategory(Minecraft client) {
        Screen screen = ClientVersionModulesHolder.get().compatibility().getScreen(client);
        if (screen == null) return "game";
        if (screen instanceof DisconnectedScreen) return "disconnected";
        if (screen instanceof TitleScreen) return "title";
        if (screen instanceof JoinMultiplayerScreen) return "multiplayer";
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
        return screen instanceof DisconnectedScreen || screen instanceof TitleScreen || screen instanceof JoinMultiplayerScreen;
    }
}
