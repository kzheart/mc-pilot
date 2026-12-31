package com.mct.core.util;

import com.mct.core.protocol.WebSocketRequestService;
import java.util.Collections;
import java.util.Map;

public final class ActionException extends RuntimeException implements WebSocketRequestService.DetailedFailure {

    private final Map<String, Object> details;

    private final String code;

    public ActionException(String code) {
        this(code, null);
    }

    public ActionException(String code, String message) {
        this(code, message, Collections.emptyMap());
    }

    public ActionException(String code, String message, Map<String, Object> details) {
        super(message);
        this.details = details;
        this.code = code;
    }

    @Override public Map<String, Object> getDetails() { return details; }

    public String getCode() {
        return code;
    }
}
