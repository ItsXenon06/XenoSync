package com.cloudide.backend.common.error;

import java.util.Map;

public record ApiErrorResponse(
        String code,
        String message,
        Map<String, Object> details
) {
    public static ApiErrorResponse of(String code, String message) {
        return new ApiErrorResponse(code, message, Map.of());
    }

    public static ApiErrorResponse of(String code, String message, Map<String, Object> details) {
        return new ApiErrorResponse(code, message, details == null ? Map.of() : details);
    }
}
