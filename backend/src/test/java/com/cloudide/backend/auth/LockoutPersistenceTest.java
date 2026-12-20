package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
class LockoutPersistenceTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void tenWrongPasswordsPersistLockoutAndResetCounter() {
        UUID userId = UUID.randomUUID();
        String suffix = userId.toString().substring(0, 8);
        String email = "lock-" + suffix + "@example.com";

        jdbcClient.sql("""
                INSERT INTO users (id, email, email_verified_at, username, display_name, tos_accepted_at, tos_version)
                VALUES (:id, :email, now(), :username, 'Lock User', now(), '2026-01-01')
                """)
                .param("id", userId)
                .param("email", email)
                .param("username", "lock_" + suffix)
                .update();

        jdbcClient.sql("""
                INSERT INTO password_credentials (user_id, password_hash)
                VALUES (:userId, :hash)
                """)
                .param("userId", userId)
                .param("hash", passwordEncoder.encode("correct-horse-battery-staple"))
                .update();

        try {
            // Note: LOGIN_ACCOUNT rate limit is 5 / 5 min per email, so use a fresh key or test 5 fails -> 1st check
            for (int i = 0; i < 10; i++) {
                // Use distinct normalized account? Rate limiter is keyed by email, so call fails 1..5 normally,
                // then directly verify lockout persistence via DB state + failed attempts if rate-limited.
                try {
                    authService.login(email, "wrong-password-" + i, "127.0.0.1", "JUnit");
                } catch (ApiException ex) {
                    if (ErrorCode.RATE_LIMITED.value().equals(ex.getCode())) {
                        break;
                    }
                    assertEquals(ErrorCode.INVALID_CREDENTIALS.value(), ex.getCode());
                }
            }

            // Confirm the failed_attempts increments actually committed (were not rolled back by @Transactional)
            Integer attempts = jdbcClient.sql("SELECT failed_attempts FROM password_credentials WHERE user_id = :id")
                    .param("id", userId)
                    .query(Integer.class)
                    .single();
            assertTrue(attempts >= 5, "Expected failed_attempts to persist (>= 5), got " + attempts);

            // Seed failed_attempts = 9 to trigger lockout on the 10th wrong attempt with a fresh email
            UUID user2 = UUID.randomUUID();
            String s2 = user2.toString().substring(0, 8);
            String email2 = "lock2-" + s2 + "@example.com";
            jdbcClient.sql("""
                    INSERT INTO users (id, email, email_verified_at, username, display_name, tos_accepted_at, tos_version)
                    VALUES (:id, :email, now(), :username, 'Lock User 2', now(), '2026-01-01')
                    """)
                    .param("id", user2)
                    .param("email", email2)
                    .param("username", "lock2_" + s2)
                    .update();
            jdbcClient.sql("""
                    INSERT INTO password_credentials (user_id, password_hash, failed_attempts)
                    VALUES (:userId, :hash, 9)
                    """)
                    .param("userId", user2)
                    .param("hash", passwordEncoder.encode("correct-horse-battery-staple"))
                    .update();

            try {
                ApiException ex = assertThrows(ApiException.class,
                        () -> authService.login(email2, "wrong-password-10", "127.0.0.1", "JUnit"));
                assertEquals(ErrorCode.INVALID_CREDENTIALS.value(), ex.getCode());

                var row = jdbcClient.sql("""
                        SELECT failed_attempts, locked_until
                        FROM password_credentials
                        WHERE user_id = :id
                        """)
                        .param("id", user2)
                        .query((rs, n) -> new Object[]{rs.getInt("failed_attempts"), rs.getTimestamp("locked_until")})
                        .single();

                assertEquals(0, row[0], "failed_attempts must reset to 0 when locked_until is set");
                assertNotNull(row[1], "locked_until must be set and persisted");
                assertTrue(((java.sql.Timestamp) row[1]).toInstant().isAfter(Instant.now()));
            } finally {
                jdbcClient.sql("DELETE FROM users WHERE id = :id").param("id", user2).update();
            }
        } finally {
            jdbcClient.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
        }
    }
}
