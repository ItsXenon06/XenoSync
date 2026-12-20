package com.cloudide.backend.common.security.access;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Service
public class ProjectAccess {

    private final JdbcClient jdbcClient;

    public ProjectAccess(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public ProjectAccessContext requireRead(UUID projectId, UUID userId) {
        return requireRole(projectId, userId, ProjectRole.VIEWER, false);
    }

    public ProjectAccessContext requireWrite(UUID projectId, UUID userId) {
        return requireRole(projectId, userId, ProjectRole.EDITOR, true);
    }

    public ProjectAccessContext requireOwner(UUID projectId, UUID userId, boolean allowArchivedOrFrozen) {
        return requireRole(projectId, userId, ProjectRole.OWNER, !allowArchivedOrFrozen);
    }

    public ProjectAccessContext requireRole(
            UUID projectId,
            UUID userId,
            ProjectRole minimumRole,
            boolean mustBeWritable
    ) {
        ProjectAccessContext ctx = load(projectId, userId);

        if (!ctx.isActiveUser()) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ACCOUNT_INACTIVE, "Account is not active.");
        }
        if (ctx.isDeleted() || ctx.role() == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.PROJECT_NOT_FOUND, "Project not found.");
        }
        if (!ctx.role().isAtLeast(minimumRole)) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.INSUFFICIENT_ROLE, "You do not have permission for this action.");
        }
        if (mustBeWritable) {
            if (ctx.isFrozen()) {
                throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.PROJECT_FROZEN, "This project is frozen.");
            }
            if (ctx.isArchived()) {
                throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.PROJECT_ARCHIVED, "This project is archived and read-only.");
            }
        }
        return ctx;
    }

    public void requirePlatformAdmin(UUID userId) {
        var row = jdbcClient.sql("""
                SELECT role, status
                FROM users
                WHERE id = :userId
                """)
                .param("userId", userId)
                .query((rs, n) -> new String[]{rs.getString("role"), rs.getString("status")})
                .optional();

        if (row.isEmpty() || !"ACTIVE".equals(row.get()[1]) || !"ADMIN".equals(row.get()[0])) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ADMIN_REQUIRED, "Administrator access required.");
        }
    }

    public ProjectAccessContext load(UUID projectId, UUID userId) {
        return jdbcClient.sql("""
                SELECT u.status AS user_status,
                       pm.role AS member_role,
                       p.deleted_at,
                       p.archived_at,
                       p.frozen_at
                FROM users u
                LEFT JOIN projects p ON p.id = :projectId
                LEFT JOIN project_members pm ON pm.project_id = :projectId AND pm.user_id = u.id
                WHERE u.id = :userId
                """)
                .param("projectId", projectId)
                .param("userId", userId)
                .query((rs, n) -> new ProjectAccessContext(
                        projectId,
                        userId,
                        parseRole(rs.getString("member_role")),
                        rs.getString("user_status"),
                        toInstant(rs.getTimestamp("deleted_at")),
                        toInstant(rs.getTimestamp("archived_at")),
                        toInstant(rs.getTimestamp("frozen_at"))
                ))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "User not found."));
    }

    private static ProjectRole parseRole(String value) {
        return value == null ? null : ProjectRole.valueOf(value);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
