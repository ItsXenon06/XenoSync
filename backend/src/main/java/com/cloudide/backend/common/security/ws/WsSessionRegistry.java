package com.cloudide.backend.common.security.ws;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class WsSessionRegistry {

    private final Set<TrackedSession> sessions = ConcurrentHashMap.newKeySet();

    public void register(UUID userId, UUID projectId, WebSocketSession session) {
        sessions.add(new TrackedSession(userId, projectId, session));
    }

    public void unregister(WebSocketSession session) {
        sessions.removeIf(entry -> entry.session().getId().equals(session.getId()));
    }

    public int countByUser(UUID userId) {
        int count = 0;
        for (TrackedSession entry : sessions) {
            if (entry.userId().equals(userId) && entry.session().isOpen()) {
                count++;
            }
        }
        return count;
    }

    public void closeAllForUser(UUID userId, CloseStatus status) {
        for (TrackedSession entry : sessions) {
            if (entry.userId().equals(userId)) {
                closeQuietly(entry, status);
                sessions.remove(entry);
            }
        }
    }

    public void closeAllForUserInProject(UUID userId, UUID projectId, CloseStatus status) {
        for (TrackedSession entry : sessions) {
            if (entry.userId().equals(userId) && entry.projectId().equals(projectId)) {
                closeQuietly(entry, status);
                sessions.remove(entry);
            }
        }
    }

    public void closeAllForProject(UUID projectId, CloseStatus status) {
        for (TrackedSession entry : sessions) {
            if (entry.projectId().equals(projectId)) {
                closeQuietly(entry, status);
                sessions.remove(entry);
            }
        }
    }

    private static void closeQuietly(TrackedSession entry, CloseStatus status) {
        try {
            if (entry.session().isOpen()) {
                entry.session().close(status != null ? status : CloseStatus.POLICY_VIOLATION);
            }
        } catch (IOException ignored) {
            // Best-effort forced close
        }
    }

    private record TrackedSession(UUID userId, UUID projectId, WebSocketSession session) {}
}
