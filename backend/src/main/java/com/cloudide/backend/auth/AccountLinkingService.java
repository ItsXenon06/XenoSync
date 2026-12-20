package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Service
public class AccountLinkingService {

    private final JdbcClient jdbcClient;

    public AccountLinkingService(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Transactional
    public Resolution resolve(VerifiedIdentity identity) {
        var existingIdentity = jdbcClient.sql("""
                SELECT u.id, u.status
                FROM auth_identities ai
                JOIN users u ON u.id = ai.user_id
                WHERE ai.provider = :provider
                  AND ai.provider_user_id = :providerUserId
                """)
                .param("provider", identity.provider())
                .param("providerUserId", identity.providerUserId())
                .query((rs, n) -> new UserStatusRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("status")
                ))
                .optional();

        if (existingIdentity.isPresent()) {
            UserStatusRow user = existingIdentity.get();
            assertActive(user.status());
            jdbcClient.sql("""
                    UPDATE auth_identities
                    SET provider_email = :email, provider_email_verified = true, last_login_at = now()
                    WHERE provider = :provider AND provider_user_id = :providerUserId
                    """)
                    .param("email", identity.verifiedEmail())
                    .param("provider", identity.provider())
                    .param("providerUserId", identity.providerUserId())
                    .update();
            return new Resolution.ExistingUser(user.id());
        }

        var existingUser = jdbcClient.sql("""
                SELECT id, status, email_verified_at
                FROM users
                WHERE email = :email
                FOR UPDATE
                """)
                .param("email", identity.verifiedEmail())
                .query((rs, n) -> new ExistingUserRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("status"),
                        toInstant(rs.getTimestamp("email_verified_at"))
                ))
                .optional();

        if (existingUser.isPresent()) {
            ExistingUserRow user = existingUser.get();
            assertActive(user.status());

            if (user.emailVerifiedAt() == null) {
                jdbcClient.sql("DELETE FROM password_credentials WHERE user_id = :userId")
                        .param("userId", user.id())
                        .update();
                jdbcClient.sql("UPDATE users SET email_verified_at = now() WHERE id = :userId")
                        .param("userId", user.id())
                        .update();
            }

            try {
                jdbcClient.sql("""
                        INSERT INTO auth_identities (user_id, provider, provider_user_id, provider_email, provider_email_verified)
                        VALUES (:userId, :provider, :providerUserId, :email, true)
                        """)
                        .param("userId", user.id())
                        .param("provider", identity.provider())
                        .param("providerUserId", identity.providerUserId())
                        .param("email", identity.verifiedEmail())
                        .update();
            } catch (DuplicateKeyException ex) {
                throw new ApiException(HttpStatus.CONFLICT, ErrorCode.OAUTH_FAILED, "Could not link account.");
            }
            return new Resolution.ExistingUser(user.id());
        }

        return new Resolution.NeedsSignup(identity);
    }

    private static void assertActive(String status) {
        if (!"ACTIVE".equals(status)) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ACCOUNT_INACTIVE, "Account is not active.");
        }
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    public record VerifiedIdentity(
            String provider,
            String providerUserId,
            String verifiedEmail,
            String displayName,
            String avatarUrl
    ) {}

    public sealed interface Resolution permits Resolution.ExistingUser, Resolution.NeedsSignup {
        record ExistingUser(UUID userId) implements Resolution {}
        record NeedsSignup(VerifiedIdentity identity) implements Resolution {}
    }

    private record UserStatusRow(UUID id, String status) {}
    private record ExistingUserRow(UUID id, String status, Instant emailVerifiedAt) {}
}
