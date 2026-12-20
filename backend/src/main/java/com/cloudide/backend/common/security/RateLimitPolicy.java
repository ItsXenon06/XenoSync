package com.cloudide.backend.common.security;

import java.time.Duration;

public enum RateLimitPolicy {
    LOGIN_IP(10, Duration.ofMinutes(5)),
    REGISTER_IP(10, Duration.ofHours(1)),
    FORGOT_PASSWORD_IP(10, Duration.ofHours(1)),
    RESEND_VERIFICATION_IP(10, Duration.ofHours(1)),
    RESET_PASSWORD_IP(20, Duration.ofMinutes(15)),
    REFRESH_IP(60, Duration.ofMinutes(5)),
    COMPLETE_SIGNUP_IP(20, Duration.ofMinutes(5)),
    INVITE_IP(30, Duration.ofMinutes(5)),

    LOGIN_ACCOUNT(5, Duration.ofMinutes(5)),
    REGISTER_ACCOUNT(3, Duration.ofHours(1)),
    FORGOT_PASSWORD_ACCOUNT(3, Duration.ofHours(1)),
    RESEND_VERIFICATION_ACCOUNT(3, Duration.ofHours(1)),
    RESET_PASSWORD_TOKEN(5, Duration.ofMinutes(15)),
    WS_TICKET_USER(60, Duration.ofMinutes(1)),
    WORKSPACE_START_USER(10, Duration.ofHours(1)),
    RUN_START_USER(30, Duration.ofMinutes(10)),
    REPORTS_USER(5, Duration.ofDays(1)),
    INVITE_USER(20, Duration.ofHours(1));

    private final long capacity;
    private final Duration period;

    RateLimitPolicy(long capacity, Duration period) {
        this.capacity = capacity;
        this.period = period;
    }

    public long capacity() {
        return capacity;
    }

    public Duration period() {
        return period;
    }
}
