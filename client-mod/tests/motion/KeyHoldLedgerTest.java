package com.mct.core.motion;

import com.mct.core.concurrent.TemporaryInputLeases;
import com.mct.core.concurrent.TemporaryInputLeases.Scope;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;

import static com.mct.core.motion.MoveKey.*;

/** Run the real adapter ledger against the production lease registry without Minecraft. */
public final class KeyHoldLedgerTest {
    public static void main(String[] args) throws Exception {
        TemporaryInputLeases leases = TemporaryInputLeases.getInstance();
        EnumMap<MoveKey, Scope> scopes = new EnumMap<>(MoveKey.class);
        List<String> writes = new ArrayList<>();
        Thread game = Thread.currentThread();
        KeyHoldLedger ledger = new KeyHoldLedger((scope, key) -> {
            scopes.put(key, scope);
            leases.acquire(scope, key, () -> key == SNEAK, down -> {
                assert Thread.currentThread() == game;
                writes.add(key + "=" + down);
            });
        });
        ledger.reconcile(EnumSet.of(FORWARD, SNEAK));
        Scope forward = scopes.get(FORWARD);
        assert forward != scopes.get(SNEAK);
        ledger.reconcile(EnumSet.of(FORWARD, SNEAK));
        ledger.reconcile(EnumSet.of(FORWARD, JUMP));
        assert forward == scopes.get(FORWARD) && !forward.isClosed();
        assert scopes.get(SNEAK).isClosed();
        assert writes.equals(Arrays.asList("FORWARD=true", "JUMP=true")) : writes;
        Scope other = leases.openScope();
        leases.acquire(other, FORWARD, () -> false, ignored -> { throw new AssertionError("wrong owner"); });
        Thread worker = new Thread(ledger::markAllClosedAsync);
        worker.start();
        worker.join(1000);
        assert !worker.isAlive() && forward.isClosed() && scopes.get(JUMP).isClosed();
        assert writes.size() == 2;
        assert ledger.residualLeases() == 2 : "closed scopes still await the game thread";
        assert ledger.releaseAll().containsAll(Arrays.asList("jump", "forward"));
        assert writes.equals(Arrays.asList("FORWARD=true", "JUMP=true", "JUMP=false")) : writes;
        assert ledger.residualLeases() == 0 : "ignore unrelated leases";
        other.close();
        leases.drainClosed();
        assert writes.get(3).equals("FORWARD=false");
        assert ledger.releaseAll().isEmpty();
        // An immediate replacement run may start before an idle tick drained closed scopes.
        ledger.reconcile(EnumSet.allOf(MoveKey.class));
        ledger.markAllClosedAsync();
        ledger.reconcile(EnumSet.of(FORWARD));
        assert !scopes.get(FORWARD).isClosed();
        assert ledger.residualLeases() == 1;
        assert ledger.releaseAll().equals(Arrays.asList("forward"));
        assert !writes.contains("SNEAK=false") && leases.cleanupFailureCount() == 0;
        System.out.println("KeyHoldLedgerTest passed");
    }
}
