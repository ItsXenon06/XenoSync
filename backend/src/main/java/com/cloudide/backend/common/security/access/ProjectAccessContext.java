package com.cloudide.backend.common.security.access;

import java.time.Instant;
import java.util.UUID;

public record ProjectAccessContext(
        UUID projectId,
        UUID userId,
        ProjectRole role,
        String userStatus,
        Instant deletedAt,
        Instant archivedAt,
        Instant frozenAt
) {
    public boolean isActiveUser() {
        return "ACTIVE".equals(userStatus);
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    public boolean isFrozen() {
        return frozenAt != null;
    }
}
