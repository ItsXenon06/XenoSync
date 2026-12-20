package com.cloudide.backend.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientIpResolverTest {

    private ClientIpResolver resolverWith(List<String> trustedProxies) {
        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("v1", Map.of(), Duration.ofMinutes(10), Duration.ofDays(30), Duration.ofSeconds(10)),
                new SecurityProperties.Cookies(false, "access_token", "refresh_token", "pending_signup", "/api/v1/auth"),
                List.of("http://localhost:5173"),
                trustedProxies,
                new SecurityProperties.Internal("secret"),
                new SecurityProperties.Encryption((short) 1, Map.of()),
                new SecurityProperties.OAuth("/", "/complete-signup", "/login"),
                new SecurityProperties.Tos("2026-01-01")
        );
        return new ClientIpResolver(props);
    }

    @Test
    void honorsXForwardedForFromTrustedCidrProxy() {
        ClientIpResolver resolver = resolverWith(List.of("127.0.0.1/32", "172.16.0.0/12"));

        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("172.18.0.5"); // Docker bridge IP inside 172.16.0.0/12
        req.addHeader("X-Forwarded-For", "203.0.113.42, 172.18.0.5");

        assertEquals("203.0.113.42", resolver.resolve(req));
    }

    @Test
    void ignoresXForwardedForFromUntrustedIp() {
        ClientIpResolver resolver = resolverWith(List.of("127.0.0.1/32", "172.16.0.0/12"));

        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("198.51.100.99"); // Public / untrusted IP
        req.addHeader("X-Forwarded-For", "1.2.3.4");

        assertEquals("198.51.100.99", resolver.resolve(req));
    }

    @Test
    void detectsPrivateAddressesCorrectly() {
        ClientIpResolver resolver = resolverWith(List.of("127.0.0.1/32"));

        assertTrue(resolver.isPrivateAddress("127.0.0.1"));
        assertTrue(resolver.isPrivateAddress("10.0.0.5"));
        assertTrue(resolver.isPrivateAddress("172.18.0.2"));
        assertTrue(resolver.isPrivateAddress("192.168.1.10"));
        assertFalse(resolver.isPrivateAddress("8.8.8.8"));
        assertFalse(resolver.isPrivateAddress("203.0.113.42"));
    }
}
