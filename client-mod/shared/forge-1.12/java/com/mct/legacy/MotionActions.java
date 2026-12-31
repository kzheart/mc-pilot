package com.mct.legacy;

import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MotionActions implements ActionRouter.Handler {
    private static final String REASON = "Motion engine is not supported on Forge 1.12.2";

    @Override public Map<String, Object> handle(String action, JsonObject params) {
        switch (action) {
            case "motion.status":
                Map<String, Object> status = new LinkedHashMap<>();
                status.put("supported", false);
                status.put("active", false);
                status.put("state", "unsupported");
                status.put("reason", REASON);
                return status;
            case "motion.play":
            case "motion.stop":
                throw new LegacyActionException("MOTION_UNSUPPORTED", REASON);
            default:
                throw new LegacyActionException("INVALID_ACTION");
        }
    }
}
