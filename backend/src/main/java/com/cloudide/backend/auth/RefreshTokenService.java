package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import com.cloudide.backend.common.security.SecurityEventLogger;
import com.cloudide.backend.common.security.SecurityProperties;
import com.cloudide.backend.common.security.TokenGenerator;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private final JdbcClient jdbcClient;
    private final TokenGenerator tokenGenerator;
    private final SecurityEventLogger eventLogger;
    private final Duration refreshTtl;
    private final Duration gracePeriod;

    public RefreshTokenService(
            JdbcClient jdbcClient,
            TokenGenerator tokenGenerator,
            SecurityEventLogger eventLogger,
            SecurityProperties props
    ) {
        this.jdbcClient = jdbcClient;
        this.tokenGenerator = tokenGenerator;
        this.eventLogger = eventLogger;
        this.refreshTtl = props.jwt().refreshTtl();
        this.gracePeriod = props.jwt().refreshGracePeriod();
    }

    @Transactional
    public IssuedRefresh issueNewFamily(UUID userId, String userAgent, String ip) {
        UUID familyId = UUID.randomUUID();
        return insertToken(userId, familyId, userAgent, ip);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public RotationResult rotate(String rawToken, String userAgent, String ip) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_REFRESH_TOKEN, "Invalid session.");
        }

        byte[] hash = tokenGenerator.sha256(rawToken);
        TokenRow row = jdbcClient.sql("""
                SELECT rt.id, rt.user_id, rt.family_id, rt.expires_at, rt.revoked_at, u.status AS user_status
                FROM refresh_tokens rt
                JOIN users u ON u.id = rt.user_id
                WHERE rt.token_hash = :hash
                FOR UPDATE OF rt
                """)
                .param("hash", hash)
                .query((rs, n) -> new TokenRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getObject("family_id", UUID.class),
                        rs.getTimestamp("expires_at").toInstant(),
                        toInstant(rs.getTimestamp("revoked_at")),
                        rs.getString("user_status")
                ))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_REFRESH_TOKEN, "Invalid session."));

        if (!"ACTIVE".equals(row.userStatus())) {
            revokeAllForUser(row.userId());
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.ACCOUNT_INACTIVE, "Account is not active.");
        }

        Instant now = Instant.now();
        if (row.revokedAt() != null) {
            Duration sinceRevoked = Duration.between(row.revokedAt(), now);
            if (sinceRevoked.compareTo(gracePeriod) < 0) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_RACE, "Session already refreshed.");
            }
            revokeFamily(row.familyId());
            eventLogger.refreshReuse(row.userId(), row.familyId(), ip, userAgent);
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_REUSE_DETECTED, "Session revoked for security.");
        }

        if (row.expiresAt().isBefore(now)) {
            revokeToken(row.id(), null);
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_EXPIRED, "Session expired.");
        }

        IssuedRefresh next = insertToken(row.userId(), row.familyId(), userAgent, ip);
        revokeToken(row.id(), next.id());
        return new RotationResult(row.userId(), next.rawToken());
    }

    @Transactional
    public void revokeFamilyByToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        byte[] hash = tokenGenerator.sha256(rawToken);
        jdbcClient.sql("""
                UPDATE refresh_tokens
                SET revoked_at = now()
                WHERE family_id = (
                    SELECT family_id FROM refresh_tokens WHERE token_hash = :hash
                )
                  AND revoked_at IS NULL
                """)
                .param("hash", hash)
                .update();
    }

    @Transactional
    public void revokeFamily(UUID familyId) {
        jdbcClient.sql("""
                UPDATE refresh_tokens
                SET revoked_at = now()
                WHERE family_id = :familyId
                  AND revoked_at IS NULL
                """)
                .param("familyId", familyId)
                .update();
    }

    @Transactional
    public void revokeAllForUser(UUID userId) {
        jdbcClient.sql("""
                UPDATE refresh_tokens
                SET revoked_at = now()
                WHERE user_id = :userId
                  AND revoked_at IS NULL
                """)
                .param("userId", userId)
                .update();
    }

    private IssuedRefresh insertToken(UUID userId, UUID familyId, String userAgent, String ip) {
        UUID id = UUID.randomUUID();
        String raw = tokenGenerator.randomToken(32);
        byte[] hash = tokenGenerator.sha256(raw);
        Instant expiresAt = Instant.now().plus(refreshTtl);
        String ua = userAgent == null ? null : (userAgent.length() > 300 ? userAgent.substring(0, 300) : userAgent);

        jdbcClient.sql("""
                INSERT INTO refresh_tokens (id, user_id, family_id, token_hash, expires_at, user_agent, ip)
                VALUES (:id, :userId, :familyId, :hash, :expiresAt, :ua, CAST(:ip AS inet))
                """)
                .param("id", id)
                .param("userId", userId)
                .param("familyId", familyId)
                .param("hash", hash)
                .param("expiresAt", Timestamp.from(expiresAt))
                .param("ua", ua)
                .param("ip", ip)
                .update();

        return new IssuedRefresh(id, raw);
    }

    private void revokeToken(UUID id, UUID replacedBy) {
        jdbcClient.sql("""
                UPDATE refresh_tokens
                SET revoked_at = now(), replaced_by = :replacedBy
                WHERE id = :id
                """)
                .param("id", id)
                .param("replacedBy", replacedBy)
                .update();
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private record TokenRow(
            UUID id,
            UUID userId,
            UUID familyId,
            Instant expiresAt,
            Instant revokedAt,
            String userStatus
    ) {}

    public record IssuedRefresh(UUID id, String rawToken) {}

    public record RotationResult(UUID userId, String newRawToken) {}
}
