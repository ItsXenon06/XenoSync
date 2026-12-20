package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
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
public class EmailTokenService {

    public enum Purpose {
        VERIFY_EMAIL(Duration.ofHours(24)),
        RESET_PASSWORD(Duration.ofHours(1));

        private final Duration ttl;

        Purpose(Duration ttl) {
            this.ttl = ttl;
        }

        public Duration ttl() {
            return ttl;
        }
    }

    private final JdbcClient jdbcClient;
    private final TokenGenerator tokenGenerator;

    public EmailTokenService(JdbcClient jdbcClient, TokenGenerator tokenGenerator) {
        this.jdbcClient = jdbcClient;
        this.tokenGenerator = tokenGenerator;
    }

    @Transactional
    public String issue(UUID userId, String email, Purpose purpose) {
        jdbcClient.sql("""
                UPDATE email_tokens
                SET used_at = now()
                WHERE user_id = :userId
                  AND purpose = :purpose
                  AND used_at IS NULL
                """)
                .param("userId", userId)
                .param("purpose", purpose.name())
                .update();

        String raw = tokenGenerator.randomToken(32);
        byte[] hash = tokenGenerator.sha256(raw);
        Instant expiresAt = Instant.now().plus(purpose.ttl());

        jdbcClient.sql("""
                INSERT INTO email_tokens (user_id, purpose, email, token_hash, expires_at)
                VALUES (:userId, :purpose, :email, :hash, :expiresAt)
                """)
                .param("userId", userId)
                .param("purpose", purpose.name())
                .param("email", email)
                .param("hash", hash)
                .param("expiresAt", Timestamp.from(expiresAt))
                .update();

        return raw;
    }

    @Transactional
    public ConsumedToken consume(String rawToken, Purpose expectedPurpose) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_TOKEN, "Invalid or expired token.");
        }
        byte[] hash = tokenGenerator.sha256(rawToken);

        return jdbcClient.sql("""
                UPDATE email_tokens
                SET used_at = now()
                WHERE token_hash = :hash
                  AND purpose = :purpose
                  AND used_at IS NULL
                  AND expires_at > now()
                RETURNING user_id, email
                """)
                .param("hash", hash)
                .param("purpose", expectedPurpose.name())
                .query((rs, n) -> new ConsumedToken(
                        rs.getObject("user_id", UUID.class),
                        rs.getString("email")
                ))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_TOKEN, "Invalid or expired token."));
    }

    public record ConsumedToken(UUID userId, String email) {}
}
