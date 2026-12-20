package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import com.cloudide.backend.common.security.JwtService;
import com.cloudide.backend.common.security.PasswordPolicy;
import com.cloudide.backend.common.security.RateLimitPolicy;
import com.cloudide.backend.common.security.RateLimiter;
import com.cloudide.backend.common.security.SecurityEventLogger;
import com.cloudide.backend.common.security.SecurityProperties;
import com.cloudide.backend.common.security.TokenGenerator;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 10;
    private static final Duration LOCKOUT_DURATION = Duration.ofMinutes(15);

    private final JdbcClient jdbcClient;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final EmailTokenService emailTokenService;
    private final EmailSender emailSender;
    private final PendingSignupStore pendingSignupStore;
    private final RateLimiter rateLimiter;
    private final TokenGenerator tokenGenerator;
    private final SecurityEventLogger eventLogger;
    private final String currentTosVersion;

    public AuthService(
            JdbcClient jdbcClient,
            PasswordEncoder passwordEncoder,
            PasswordPolicy passwordPolicy,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            EmailTokenService emailTokenService,
            EmailSender emailSender,
            PendingSignupStore pendingSignupStore,
            RateLimiter rateLimiter,
            TokenGenerator tokenGenerator,
            SecurityEventLogger eventLogger,
            SecurityProperties props
    ) {
        this.jdbcClient = jdbcClient;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.emailTokenService = emailTokenService;
        this.emailSender = emailSender;
        this.pendingSignupStore = pendingSignupStore;
        this.rateLimiter = rateLimiter;
        this.tokenGenerator = tokenGenerator;
        this.eventLogger = eventLogger;
        this.currentTosVersion = props.tos().currentVersion();
    }

    @Transactional
    public void register(String email, String username, String displayName, String password, boolean tosAccepted) {
        String normEmail = normalizeEmail(email);
        checkRateLimit(RateLimitPolicy.REGISTER_ACCOUNT, normEmail);

        if (!tosAccepted) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.TOS_REQUIRED, "Terms of Service must be accepted.");
        }
        passwordPolicy.validateOrThrow(password);
        validateUsernameAvailable(username);

        Boolean emailExists = jdbcClient.sql("SELECT EXISTS(SELECT 1 FROM users WHERE email = :email)")
                .param("email", normEmail)
                .query(Boolean.class)
                .single();

        if (Boolean.TRUE.equals(emailExists)) {
            passwordEncoder.matches(password, passwordPolicy.dummyHash());
            emailSender.sendExistingAccountRegistrationNotice(normEmail);
            return;
        }

        UUID userId = UUID.randomUUID();
        String safeDisplayName = (displayName == null || displayName.isBlank()) ? username : displayName.trim();
        String hash = passwordEncoder.encode(password);

        try {
            jdbcClient.sql("""
                    INSERT INTO users (id, email, username, display_name, tos_accepted_at, tos_version)
                    VALUES (:id, :email, :username, :displayName, now(), :tosVersion)
                    """)
                    .param("id", userId)
                    .param("email", normEmail)
                    .param("username", username)
                    .param("displayName", safeDisplayName)
                    .param("tosVersion", currentTosVersion)
                    .update();
        } catch (DuplicateKeyException ex) {
            String msg = ex.getMessage() == null ? "" : ex.getMessage();
            if (msg.contains("uq_users_email")) {
                emailSender.sendExistingAccountRegistrationNotice(normEmail);
                return;
            }
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.USERNAME_UNAVAILABLE, "Username is not available.");
        }

        jdbcClient.sql("""
                INSERT INTO password_credentials (user_id, password_hash)
                VALUES (:userId, :hash)
                """)
                .param("userId", userId)
                .param("hash", hash)
                .update();

        String verifyToken = emailTokenService.issue(userId, normEmail, EmailTokenService.Purpose.VERIFY_EMAIL);
        emailSender.sendVerificationEmail(normEmail, verifyToken);
    }

    // Intentionally NOT @Transactional: failed_attempts and locked_until must commit before throwing ApiException
    public AuthTokens login(String email, String password, String ip, String userAgent) {
        String normEmail = normalizeEmail(email);
        checkRateLimit(RateLimitPolicy.LOGIN_ACCOUNT, normEmail);

        var rowOpt = jdbcClient.sql("""
                SELECT u.id, u.status, u.email_verified_at,
                       pc.password_hash, pc.failed_attempts, pc.locked_until
                FROM users u
                LEFT JOIN password_credentials pc ON pc.user_id = u.id
                WHERE u.email = :email
                """)
                .param("email", normEmail)
                .query((rs, n) -> new LoginRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("status"),
                        toInstant(rs.getTimestamp("email_verified_at")),
                        rs.getString("password_hash"),
                        rs.getShort("failed_attempts"),
                        toInstant(rs.getTimestamp("locked_until"))
                ))
                .optional();

        if (rowOpt.isEmpty() || rowOpt.get().passwordHash() == null) {
            passwordEncoder.matches(password == null ? "" : password, passwordPolicy.dummyHash());
            eventLogger.loginFailure(rowOpt.map(LoginRow::id).orElse(null), ip, userAgent, "invalid_credentials");
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_CREDENTIALS, "Invalid email or password.");
        }

        LoginRow row = rowOpt.get();
        if (row.lockedUntil() != null && row.lockedUntil().isAfter(Instant.now())) {
            eventLogger.loginFailure(row.id(), ip, userAgent, "locked_out");
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_CREDENTIALS, "Invalid email or password.");
        }

        boolean matches = password != null
                && password.getBytes(StandardCharsets.UTF_8).length <= PasswordPolicy.MAX_BYTES
                && passwordEncoder.matches(password, row.passwordHash());

        if (!matches) {
            recordFailedAttempt(row.id(), ip, userAgent);
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_CREDENTIALS, "Invalid email or password.");
        }

        jdbcClient.sql("""
                UPDATE password_credentials
                SET failed_attempts = 0, locked_until = NULL
                WHERE user_id = :userId
                """)
                .param("userId", row.id())
                .update();

        if (!"ACTIVE".equals(row.status())) {
            eventLogger.loginFailure(row.id(), ip, userAgent, "account_inactive");
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ACCOUNT_INACTIVE, "Account is not active.");
        }
        if (row.emailVerifiedAt() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.EMAIL_NOT_VERIFIED,
                    "Please verify your email address before signing in.");
        }

        String accessJwt = jwtService.issueAccessToken(row.id());
        RefreshTokenService.IssuedRefresh refresh = refreshTokenService.issueNewFamily(row.id(), userAgent, ip);
        eventLogger.loginSuccess(row.id(), ip, userAgent, "PASSWORD");
        return new AuthTokens(accessJwt, refresh.rawToken());
    }

    private void recordFailedAttempt(UUID userId, String ip, String userAgent) {
        Timestamp lockUntil = Timestamp.from(Instant.now().plus(LOCKOUT_DURATION));
        jdbcClient.sql("""
                UPDATE password_credentials
                SET failed_attempts = CASE
                        WHEN failed_attempts + 1 >= :maxAttempts THEN 0
                        ELSE failed_attempts + 1
                    END,
                    locked_until = CASE
                        WHEN failed_attempts + 1 >= :maxAttempts THEN :lockUntil
                        ELSE locked_until
                    END
                WHERE user_id = :userId
                RETURNING failed_attempts
                """)
                .param("maxAttempts", MAX_FAILED_ATTEMPTS)
                .param("lockUntil", lockUntil)
                .param("userId", userId)
                .query(Integer.class)
                .optional()
                .ifPresent(attempts -> {
                    if (attempts == 0) {
                        eventLogger.lockout(userId, ip, userAgent);
                    }
                });

        eventLogger.loginFailure(userId, ip, userAgent, "invalid_credentials");
    }

    public AuthTokens refresh(String rawRefreshToken, String ip, String userAgent) {
        RefreshTokenService.RotationResult result = refreshTokenService.rotate(rawRefreshToken, userAgent, ip);
        String accessJwt = jwtService.issueAccessToken(result.userId());
        return new AuthTokens(accessJwt, result.newRawToken());
    }

    @Transactional
    public void verifyEmail(String rawToken) {
        EmailTokenService.ConsumedToken consumed = emailTokenService.consume(rawToken, EmailTokenService.Purpose.VERIFY_EMAIL);
        jdbcClient.sql("""
                UPDATE users
                SET email_verified_at = COALESCE(email_verified_at, now())
                WHERE id = :userId AND email = :email
                """)
                .param("userId", consumed.userId())
                .param("email", consumed.email())
                .update();
    }

    @Transactional
    public void resendVerification(String email) {
        String normEmail = normalizeEmail(email);
        checkRateLimit(RateLimitPolicy.RESEND_VERIFICATION_ACCOUNT, normEmail);

        jdbcClient.sql("""
                SELECT id FROM users
                WHERE email = :email AND status = 'ACTIVE' AND email_verified_at IS NULL
                """)
                .param("email", normEmail)
                .query(UUID.class)
                .optional()
                .ifPresent(userId -> {
                    String token = emailTokenService.issue(userId, normEmail, EmailTokenService.Purpose.VERIFY_EMAIL);
                    emailSender.sendVerificationEmail(normEmail, token);
                });
    }

    @Transactional
    public void forgotPassword(String email) {
        String normEmail = normalizeEmail(email);
        checkRateLimit(RateLimitPolicy.FORGOT_PASSWORD_ACCOUNT, normEmail);

        jdbcClient.sql("""
                SELECT id FROM users
                WHERE email = :email AND status = 'ACTIVE'
                """)
                .param("email", normEmail)
                .query(UUID.class)
                .optional()
                .ifPresent(userId -> {
                    String token = emailTokenService.issue(userId, normEmail, EmailTokenService.Purpose.RESET_PASSWORD);
                    emailSender.sendPasswordResetEmail(normEmail, token);
                });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword, String ip, String userAgent) {
        String tokenHashHex = HexFormat.of().formatHex(tokenGenerator.sha256(rawToken == null ? "" : rawToken));
        checkRateLimit(RateLimitPolicy.RESET_PASSWORD_TOKEN, tokenHashHex);

        passwordPolicy.validateOrThrow(newPassword);
        EmailTokenService.ConsumedToken consumed = emailTokenService.consume(rawToken, EmailTokenService.Purpose.RESET_PASSWORD);
        String newHash = passwordEncoder.encode(newPassword);

        jdbcClient.sql("""
                INSERT INTO password_credentials (user_id, password_hash, failed_attempts, locked_until)
                VALUES (:userId, :hash, 0, NULL)
                ON CONFLICT (user_id) DO UPDATE
                SET password_hash = EXCLUDED.password_hash, failed_attempts = 0, locked_until = NULL
                """)
                .param("userId", consumed.userId())
                .param("hash", newHash)
                .update();

        refreshTokenService.revokeAllForUser(consumed.userId());
        eventLogger.passwordChanged(consumed.userId(), ip, userAgent, "PASSWORD_RESET");
    }

    @Transactional
    public AuthTokens completeOAuthSignup(
            String pendingSignupId,
            String username,
            boolean tosAccepted,
            String ip,
            String userAgent
    ) {
        if (!tosAccepted) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.TOS_REQUIRED, "Terms of Service must be accepted.");
        }
        AccountLinkingService.VerifiedIdentity identity = pendingSignupStore.peek(pendingSignupId)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.SIGNUP_EXPIRED,
                        "Signup session expired. Please sign in again."));

        validateUsernameAvailable(username);

        UUID userId = UUID.randomUUID();
        try {
            jdbcClient.sql("""
                    INSERT INTO users (id, email, email_verified_at, username, display_name, avatar_url, tos_accepted_at, tos_version)
                    VALUES (:id, :email, now(), :username, :displayName, :avatarUrl, now(), :tosVersion)
                    """)
                    .param("id", userId)
                    .param("email", identity.verifiedEmail())
                    .param("username", username)
                    .param("displayName", identity.displayName())
                    .param("avatarUrl", identity.avatarUrl())
                    .param("tosVersion", currentTosVersion)
                    .update();

            jdbcClient.sql("""
                    INSERT INTO auth_identities (user_id, provider, provider_user_id, provider_email, provider_email_verified)
                    VALUES (:userId, :provider, :providerUserId, :email, true)
                    """)
                    .param("userId", userId)
                    .param("provider", identity.provider())
                    .param("providerUserId", identity.providerUserId())
                    .param("email", identity.verifiedEmail())
                    .update();
        } catch (DuplicateKeyException ex) {
            String msg = ex.getMessage() == null ? "" : ex.getMessage();
            if (msg.contains("uq_users_username")) {
                throw new ApiException(HttpStatus.CONFLICT, ErrorCode.USERNAME_UNAVAILABLE, "Username is not available.");
            }
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.OAUTH_FAILED, "Account already exists.");
        }

        pendingSignupStore.remove(pendingSignupId);

        String accessJwt = jwtService.issueAccessToken(userId);
        RefreshTokenService.IssuedRefresh refresh = refreshTokenService.issueNewFamily(userId, userAgent, ip);
        eventLogger.loginSuccess(userId, ip, userAgent, identity.provider());
        return new AuthTokens(accessJwt, refresh.rawToken());
    }

    private void validateUsernameAvailable(String username) {
        Boolean reserved = jdbcClient.sql("SELECT EXISTS(SELECT 1 FROM reserved_usernames WHERE name = :name)")
                .param("name", username)
                .query(Boolean.class)
                .single();
        if (Boolean.TRUE.equals(reserved)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.USERNAME_UNAVAILABLE, "Username is not available.");
        }

        Boolean taken = jdbcClient.sql("SELECT EXISTS(SELECT 1 FROM users WHERE username = :name)")
                .param("name", username)
                .query(Boolean.class)
                .single();
        if (Boolean.TRUE.equals(taken)) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.USERNAME_UNAVAILABLE, "Username is not available.");
        }
    }

    private void checkRateLimit(RateLimitPolicy policy, String key) {
        RateLimiter.Decision decision = rateLimiter.tryConsume(policy, key);
        if (!decision.allowed()) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    ErrorCode.RATE_LIMITED,
                    "Too many requests.",
                    Map.of("retryAfterSeconds", decision.retryAfterSeconds())
            );
        }
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private record LoginRow(
            UUID id,
            String status,
            Instant emailVerifiedAt,
            String passwordHash,
            short failedAttempts,
            Instant lockedUntil
    ) {}

    public record AuthTokens(String accessJwt, String refreshToken) {}
}
