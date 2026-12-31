package com.mct.core.motion;

import java.util.EnumSet;

public final class TickOutput {
    public final EnumSet<MoveKey> desiredKeys;
    public final boolean triggerVanillaUse, releaseAllImmediately;
    public final boolean triggerVanillaAttack = false;

    TickOutput(EnumSet<MoveKey> keys, boolean use, boolean release) {
        desiredKeys = keys.clone();
        triggerVanillaUse = use;
        releaseAllImmediately = release;
    }

    static TickOutput release() {
        return new TickOutput(EnumSet.noneOf(MoveKey.class), false, true);
    }
}
