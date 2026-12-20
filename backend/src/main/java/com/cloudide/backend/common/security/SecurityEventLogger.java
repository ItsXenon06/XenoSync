package com.cloudide.backend.common.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class SecurityEventLogger {

    private static final Logger log = LoggerFactory.getLogger("SECURITY_EVENTS");

    public void loginSuccess(UUID userId, String ip, String userAgent, String method) {
        log.info("event=LOGIN_SUCCESS userId={} ip={} method={} ua=\"{}\"", userId, ip, method, sanitize(userAgent));
    }

    public void loginFailure(UUID userId, String ip, String userAgent, String reason) {
        log.warn("event=LOGIN_FAILURE userId={} ip={} reason={} ua=\"{}\"", userId, ip, reason, sanitize(userAgent));
    }

    public void lockout(UUID userId, String ip, String userAgent) {
        log.warn("event=ACCOUNT_LOCKOUT userId={} ip={} ua=\"{}\"", userId, ip, sanitize(userAgent));
    }

    public void refreshReuse(UUID userId, UUID familyId, String ip, String userAgent) {
        log.warn("event=REFRESH_REUSE userId={} familyId={} ip={} ua=\"{}\"", userId, familyId, ip, sanitize(userAgent));
    }

    public void passwordChanged(UUID userId, String ip, String userAgent, String reason) {
        log.info("event=PASSWORD_CHANGED userId={} ip={} reason={} ua=\"{}\"", userId, ip, reason, sanitize(userAgent));
    }

    public void roleChanged(UUID actorId, UUID targetUserId, UUID projectId, String oldRole, String newRole) {
        log.info("event=ROLE_CHANGED actorId={} targetUserId={} projectId={} oldRole={} newRole={}",
                actorId, targetUserId, projectId, oldRole, newRole);
    }

    public void userSuspended(UUID adminId, UUID targetUserId, String reason) {
        log.warn("event=USER_SUSPENDED adminId={} targetUserId={} reason=\"{}\"", adminId, targetUserId, sanitize(reason));
    }

    public void adminAction(UUID adminId, String action, String targetType, String targetId) {
        log.info("event=ADMIN_ACTION adminId={} action={} targetType={} targetId={}",
                adminId, action, targetType, targetId);
    }

    public void rateLimited(UUID userId, String ip, String userAgent, String policy) {
        log.warn("event=RATE_LIMITED userId={} ip={} policy={} ua=\"{}\"", userId, ip, policy, sanitize(userAgent));
    }

    private static String sanitize(String input) {
        if (input == null) {
            return "";
        }
        String clean = input.replace('\n', ' ').replace('\r', ' ').replace('"', '\'');
        return clean.length() > 300 ? clean.substring(0, 300) : clean;
    }
}
