package com.mct.core.motion;

import com.mct.core.concurrent.TemporaryInputLeases;
import com.mct.core.concurrent.TemporaryInputLeases.Scope;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/** Only close() may run on the worker. All physical key changes are game-thread owned. */
final class KeyHoldLedger {
    private final TemporaryInputLeases leases = TemporaryInputLeases.getInstance();
    private final ConcurrentHashMap<MoveKey, Scope> held = new ConcurrentHashMap<>();
    private final BiConsumer<Scope, MoveKey> acquire;

    KeyHoldLedger(BiConsumer<Scope, MoveKey> acquire) { this.acquire = acquire; }

    void reconcile(EnumSet<MoveKey> desired) {
        boolean drain = false;
        for (MoveKey key : held.keySet()) {
            if (!desired.contains(key) || held.get(key).isClosed()) {
                held.remove(key).close();
                drain = true;
            }
        }
        if (drain) leases.drainClosed();
        for (MoveKey key : desired) {
            if (held.containsKey(key)) continue;
            Scope scope = leases.openScope(this);
            held.put(key, scope);
            acquire.accept(scope, key);
        }
    }

    int residualLeases() { return leases.retainedScopesFor(this); }

    void markAllClosedAsync() {
        for (Scope scope : held.values()) scope.close();
    }

    List<String> releaseAll() {
        if (held.isEmpty()) return Collections.emptyList();
        List<String> released = new ArrayList<>();
        for (MoveKey key : held.keySet()) {
            held.remove(key).close();
            released.add(key.name().toLowerCase(Locale.ROOT));
        }
        leases.drainClosed();
        return released;
    }
}
