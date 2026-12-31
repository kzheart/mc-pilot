package com.mct.core.motion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MotionProgram {
    public final String runId;
    public final MotionStyle style;
    public final long timeoutMs, stallAbortMs;
    public final boolean abortOnManualInput, recordTrace;
    public final List<MotionStage> stages;

    MotionProgram(String runId, MotionStyle style, long timeoutMs, long stallAbortMs,
                  boolean abortOnManualInput, boolean recordTrace, List<MotionStage> stages) {
        this.runId = runId;
        this.style = style;
        this.timeoutMs = timeoutMs;
        this.stallAbortMs = stallAbortMs;
        this.abortOnManualInput = abortOnManualInput;
        this.recordTrace = recordTrace;
        this.stages = Collections.unmodifiableList(new ArrayList<>(stages));
    }
}
