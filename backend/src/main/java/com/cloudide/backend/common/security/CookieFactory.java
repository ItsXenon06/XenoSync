package com.cloudide.backend.common.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class CookieFactory {

    private final SecurityProperties props;

    public CookieFactory(SecurityProperties props) {
        this.props = props;
    }

    public ResponseCookie accessCookie(String jwt) {
        return ResponseCookie.from(props.cookies().accessCookieName(), jwt)
                .httpOnly(true)
                .secure(props.cookies().secure())
                .sameSite("Lax")
                .path("/")
                .maxAge(props.jwt().accessTtl())
                .build();
    }

    public ResponseCookie clearAccessCookie() {
        return ResponseCookie.from(props.cookies().accessCookieName(), "")
                .httpOnly(true)
                .secure(props.cookies().secure())
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
    }

    public ResponseCookie refreshCookie(String rawToken) {
        return ResponseCookie.from(props.cookies().refreshCookieName(), rawToken)
                .httpOnly(true)
                .secure(props.cookies().secure())
                .sameSite("Strict")
                .path(props.cookies().refreshPath())
                .maxAge(props.jwt().refreshTtl())
                .build();
    }

    public ResponseCookie clearRefreshCookie() {
        return ResponseCookie.from(props.cookies().refreshCookieName(), "")
                .httpOnly(true)
                .secure(props.cookies().secure())
                .sameSite("Strict")
                .path(props.cookies().refreshPath())
                .maxAge(Duration.ZERO)
                .build();
    }

    public ResponseCookie pendingSignupCookie(String id, Duration ttl) {
        return ResponseCookie.from(props.cookies().pendingSignupCookieName(), id)
                .httpOnly(true)
                .secure(props.cookies().secure())
                .sameSite("Lax")
                .path(props.cookies().refreshPath())
                .maxAge(ttl)
                .build();
    }

    public ResponseCookie clearPendingSignupCookie() {
        return ResponseCookie.from(props.cookies().pendingSignupCookieName(), "")
                .httpOnly(true)
                .secure(props.cookies().secure())
                .sameSite("Lax")
                .path(props.cookies().refreshPath())
                .maxAge(Duration.ZERO)
                .build();
    }

    public void addAuthCookies(HttpServletResponse response, String accessJwt, String refreshToken) {
        response.addHeader(HttpHeaders.SET_COOKIE, accessCookie(accessJwt).toString());
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie(refreshToken).toString());
    }

    public void clearAuthCookies(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, clearAccessCookie().toString());
        response.addHeader(HttpHeaders.SET_COOKIE, clearRefreshCookie().toString());
    }
}
