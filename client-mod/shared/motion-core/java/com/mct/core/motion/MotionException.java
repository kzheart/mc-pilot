package com.mct.core.motion;

import java.util.Collections;
import java.util.Map;

public final class MotionException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String code;
    @SuppressWarnings("serial") // Local JSON report, never sent through Java serialization.
    private final Map<String, Object> details;

    public MotionException(String code, String message) {
        this(code, message, Collections.<String, Object>emptyMap());
    }

    MotionException(String code, String message, Map<String, Object> details) {
        super(message);
        this.code = code;
        this.details = details;
    }

    public String getCode() { return code; }
    public Map<String, Object> getDetails() { return details; }

    static MotionException invalid(String message) {
        return new MotionException("MOTION_INVALID_PLAN", message);
    }
}
