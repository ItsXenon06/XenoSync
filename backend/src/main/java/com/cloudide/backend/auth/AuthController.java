package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import com.cloudide.backend.common.security.ClientIpResolver;
import com.cloudide.backend.common.security.CookieFactory;
import com.cloudide.backend.common.security.CurrentUser;
import com.cloudide.backend.common.security.SecurityProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping(path = "/api/v1/auth", produces = MediaType.APPLICATION_JSON_VALUE)
public class AuthController {

    private final AuthService authService;
    private final RefreshTokenService refreshTokenService;
    private final CookieFactory cookieFactory;
    private final ClientIpResolver clientIpResolver;
    private final CurrentUser currentUser;
    private final String refreshCookieName;
    private final String pendingSignupCookieName;

    public AuthController(
            AuthService authService,
            RefreshTokenService refreshTokenService,
            CookieFactory cookieFactory,
            ClientIpResolver clientIpResolver,
            CurrentUser currentUser,
            SecurityProperties props
    ) {
        this.authService = authService;
        this.refreshTokenService = refreshTokenService;
        this.cookieFactory = cookieFactory;
        this.clientIpResolver = clientIpResolver;
        this.currentUser = currentUser;
        this.refreshCookieName = props.cookies().refreshCookieName();
        this.pendingSignupCookieName = props.cookies().pendingSignupCookieName();
    }

    @PostMapping(path = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, String>> register(@Valid @RequestBody RegisterRequest req) {
        authService.register(req.email(), req.username(), req.displayName(), req.password(), req.tosAccepted());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(Map.of("message", "If that email is eligible, a verification link has been sent."));
    }

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, String>> login(
            @Valid @RequestBody LoginRequest req,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String ip = clientIpResolver.resolve(request);
        String ua = request.getHeader(HttpHeaders.USER_AGENT);
        AuthService.AuthTokens tokens = authService.login(req.email(), req.password(), ip, ua);
        cookieFactory.addAuthCookies(response, tokens.accessJwt(), tokens.refreshToken());
        return ResponseEntity.ok(Map.of("status", "ok"));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Map<String, String>> refresh(
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String rawRefresh = extractCookie(request, refreshCookieName);
        String ip = clientIpResolver.resolve(request);
        String ua = request.getHeader(HttpHeaders.USER_AGENT);
        try {
            AuthService.AuthTokens tokens = authService.refresh(rawRefresh, ip, ua);
            cookieFactory.addAuthCookies(response, tokens.accessJwt(), tokens.refreshToken());
            return ResponseEntity.ok(Map.of("status", "ok"));
        } catch (ApiException ex) {
            if (!ErrorCode.REFRESH_RACE.value().equals(ex.getCode())) {
                cookieFactory.clearAuthCookies(response);
            }
            throw ex;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        String rawRefresh = extractCookie(request, refreshCookieName);
        refreshTokenService.revokeFamilyByToken(rawRefresh);
        cookieFactory.clearAuthCookies(response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout-all")
    public ResponseEntity<Void> logoutAll(HttpServletResponse response) {
        refreshTokenService.revokeAllForUser(currentUser.requireId());
        cookieFactory.clearAuthCookies(response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(path = "/verify", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, String>> verify(@Valid @RequestBody TokenRequest req) {
        authService.verifyEmail(req.token());
        return ResponseEntity.ok(Map.of("status", "verified"));
    }

    @PostMapping(path = "/resend-verification", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, String>> resendVerification(@Valid @RequestBody EmailRequest req) {
        authService.resendVerification(req.email());
        return ResponseEntity.accepted()
                .body(Map.of("message", "If an unverified account exists for that email, a verification link has been sent."));
    }

    @PostMapping(path = "/forgot-password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, String>> forgotPassword(@Valid @RequestBody EmailRequest req) {
        authService.forgotPassword(req.email());
        return ResponseEntity.accepted()
                .body(Map.of("message", "If an account exists for that email, a reset link has been sent."));
    }

    @PostMapping(path = "/reset-password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, String>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest req,
            HttpServletRequest request
    ) {
        String ip = clientIpResolver.resolve(request);
        String ua = request.getHeader(HttpHeaders.USER_AGENT);
        authService.resetPassword(req.token(), req.newPassword(), ip, ua);
        return ResponseEntity.ok(Map.of("status", "password_reset"));
    }

    @PostMapping(path = "/complete-signup", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, String>> completeSignup(
            @Valid @RequestBody CompleteSignupRequest req,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String pendingId = extractCookie(request, pendingSignupCookieName);
        String ip = clientIpResolver.resolve(request);
        String ua = request.getHeader(HttpHeaders.USER_AGENT);
        AuthService.AuthTokens tokens = authService.completeOAuthSignup(pendingId, req.username(), req.tosAccepted(), ip, ua);
        response.addHeader(HttpHeaders.SET_COOKIE, cookieFactory.clearPendingSignupCookie().toString());
        cookieFactory.addAuthCookies(response, tokens.accessJwt(), tokens.refreshToken());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("status", "ok"));
    }

    private static String extractCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{2,31}$") String username,
            @Size(max = 80) String displayName,
            @NotBlank @Size(min = 10, max = 72) String password,
            boolean tosAccepted
    ) {}

    public record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 72) String password
    ) {}

    public record EmailRequest(
            @NotBlank @Email @Size(max = 254) String email
    ) {}

    public record TokenRequest(
            @NotBlank @Size(max = 128) String token
    ) {}

    public record ResetPasswordRequest(
            @NotBlank @Size(max = 128) String token,
            @NotBlank @Size(min = 10, max = 72) String newPassword
    ) {}

    public record CompleteSignupRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{2,31}$") String username,
            boolean tosAccepted
    ) {}
}
