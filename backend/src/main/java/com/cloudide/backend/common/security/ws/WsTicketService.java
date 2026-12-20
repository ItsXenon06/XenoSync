package com.cloudide.backend.common.security.ws;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import com.cloudide.backend.common.security.RateLimitPolicy;
import com.cloudide.backend.common.security.RateLimiter;
import com.cloudide.backend.common.security.TokenGenerator;
import com.cloudide.backend.common.security.access.ProjectAccess;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class WsTicketService {

    private static final Duration TICKET_TTL = Duration.ofSeconds(30);

    private final TokenGenerator tokenGenerator;
    private final ProjectAccess projectAccess;
    private final RateLimiter rateLimiter;
    private final Cache<String, TicketEntry> tickets;

    public WsTicketService(
            TokenGenerator tokenGenerator,
            ProjectAccess projectAccess,
            RateLimiter rateLimiter
    ) {
        this.tokenGenerator = tokenGenerator;
        this.projectAccess = projectAccess;
        this.rateLimiter = rateLimiter;
        this.tickets = Caffeine.newBuilder()
                .maximumSize(50_000)
                .expireAfterWrite(TICKET_TTL)
                .build();
    }

    public IssuedTicket issue(UUID userId, UUID projectId) {
        RateLimiter.Decision decision = rateLimiter.tryConsume(RateLimitPolicy.WS_TICKET_USER, userId.toString());
        if (!decision.allowed()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.RATE_LIMITED,
                    "Too many ticket requests.", Map.of("retryAfterSeconds", decision.retryAfterSeconds()));
        }

        projectAccess.requireRead(projectId, userId);

        String ticket = tokenGenerator.randomToken(32);
        Instant expiresAt = Instant.now().plus(TICKET_TTL);
        tickets.put(ticket, new TicketEntry(userId, projectId, expiresAt));
        return new IssuedTicket(ticket, expiresAt);
    }

    public Optional<TicketEntry> consume(String ticket, UUID expectedProjectId) {
        if (ticket == null || ticket.isBlank()) {
            return Optional.empty();
        }
        TicketEntry entry = tickets.asMap().remove(ticket);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.expiresAt().isBefore(Instant.now())) {
            return Optional.empty();
        }
        if (expectedProjectId != null && !expectedProjectId.equals(entry.projectId())) {
            return Optional.empty();
        }
        return Optional.of(entry);
    }

    public record TicketEntry(UUID userId, UUID projectId, Instant expiresAt) {}

    public record IssuedTicket(String ticket, Instant expiresAt) {}
}
