package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import com.cloudide.backend.common.security.TokenGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@TestPropertySource(properties = {
        "security.jwt.active-kid=v1",
        "security.jwt.keys.v1=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "security.cookies.secure=false",
        "security.allowed-origins[0]=http://localhost:5173",
        "security.trusted-proxies=127.0.0.1/32,172.16.0.0/12",
        "security.internal.collab-secret=test-internal-secret",
        "security.encryption.active-version=1",
        "security.encryption.keys.1=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "spring.security.oauth2.client.registration.github.client-id=dummy",
        "spring.security.oauth2.client.registration.github.client-secret=dummy",
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy"
})
class RefreshReuseTest {

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TokenGenerator tokenGenerator;

    @Test
    void reusingRevokedTokenPastGraceWindowRevokesWholeFamily() {
        UUID userId = UUID.randomUUID();
        String suffix = userId.toString().substring(0, 8);

        jdbcClient.sql("""
                INSERT INTO users (id, email, email_verified_at, username, display_name, tos_accepted_at, tos_version)
                VALUES (:id, :email, now(), :username, 'Test User', now(), '2026-01-01')
                """)
                .param("id", userId)
                .param("email", "reuse-" + suffix + "@example.com")
                .param("username", "reuse_" + suffix)
                .update();

        try {
            RefreshTokenService.IssuedRefresh first =
                    refreshTokenService.issueNewFamily(userId, "JUnit", "127.0.0.1");
            RefreshTokenService.RotationResult rotated =
                    refreshTokenService.rotate(first.rawToken(), "JUnit", "127.0.0.1");

            // Age the revoked timestamp past the 10-second grace window
            jdbcClient.sql("""
                    UPDATE refresh_tokens
                    SET revoked_at = now() - interval '30 seconds'
                    WHERE token_hash = :hash
                    """)
                    .param("hash", tokenGenerator.sha256(first.rawToken()))
                    .update();

            ApiException ex = assertThrows(ApiException.class,
                    () -> refreshTokenService.rotate(first.rawToken(), "JUnit", "127.0.0.1"));
            assertEquals(ErrorCode.REFRESH_REUSE_DETECTED.value(), ex.getCode());

            // The newer token in the same family must now be revoked in DB (not rolled back!)
            var revokedAt = jdbcClient.sql("""
                    SELECT revoked_at FROM refresh_tokens WHERE token_hash = :hash
                    """)
                    .param("hash", tokenGenerator.sha256(rotated.newRawToken()))
                    .query((rs, n) -> rs.getTimestamp("revoked_at"))
                    .optional();

            assertTrue(revokedAt.isPresent() && revokedAt.get() != null
                    && revokedAt.get().toInstant().isBefore(Instant.now().plusSeconds(5)));
        } finally {
            jdbcClient.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
        }
    }
}
