package com.cloudide.backend.auth;

import com.cloudide.backend.common.security.TokenGenerator;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

@Component
public class PendingSignupStore {

    public static final Duration TTL = Duration.ofMinutes(5);

    private final TokenGenerator tokenGenerator;
    private final Cache<String, AccountLinkingService.VerifiedIdentity> store;

    public PendingSignupStore(TokenGenerator tokenGenerator) {
        this.tokenGenerator = tokenGenerator;
        this.store = Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(TTL)
                .build();
    }

    public String put(AccountLinkingService.VerifiedIdentity identity) {
        String id = tokenGenerator.randomToken(32);
        store.put(id, identity);
        return id;
    }

    public Optional<AccountLinkingService.VerifiedIdentity> peek(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(store.getIfPresent(id));
    }

    public void remove(String id) {
        if (id != null && !id.isBlank()) {
            store.invalidate(id);
        }
    }
}
