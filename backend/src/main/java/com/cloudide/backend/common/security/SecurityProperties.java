package com.cloudide.backend.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "security")
public record SecurityProperties(
        Jwt jwt,
        Cookies cookies,
        List<String> allowedOrigins,
        List<String> trustedProxies,
        Internal internal,
        Encryption encryption,
        OAuth oauth,
        Tos tos
) {
    public record Jwt(
            String activeKid,
            Map<String, String> keys,
            Duration accessTtl,
            Duration refreshTtl,
            Duration refreshGracePeriod
    ) {}

    public record Cookies(
            boolean secure,
            String accessCookieName,
            String refreshCookieName,
            String pendingSignupCookieName,
            String refreshPath
    ) {}

    public record Internal(
            String collabSecret
    ) {}

    public record Encryption(
            short activeVersion,
            Map<Short, String> keys
    ) {}

    public record OAuth(
            String successRedirect,
            String completeSignupRedirect,
            String failureRedirect
    ) {}

    public record Tos(
            String currentVersion
    ) {}
}
