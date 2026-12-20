package com.cloudide.backend.common.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    private static final String KEY_B64 = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final Base64.Encoder URL_ENC = Base64.getUrlEncoder().withoutPadding();

    private JwtService jwtService;
    private TokenGenerator tokenGenerator;

    @BeforeEach
    void setUp() {
        tokenGenerator = new TokenGenerator();
        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("v1", Map.of("v1", KEY_B64), Duration.ofMinutes(10), Duration.ofDays(30), Duration.ofSeconds(10)),
                new SecurityProperties.Cookies(true, "access_token", "refresh_token", "pending_signup", "/api/v1/auth"),
                List.of("http://localhost:5173"),
                List.of("127.0.0.1/32"),
                new SecurityProperties.Internal("secret"),
                new SecurityProperties.Encryption((short) 1, Map.of((short) 1, KEY_B64)),
                new SecurityProperties.OAuth("/", "/complete-signup", "/login"),
                new SecurityProperties.Tos("2026-01-01")
        );
        jwtService = new JwtService(props, tokenGenerator);
    }

    @Test
    void validTokenPasses() {
        UUID userId = UUID.randomUUID();
        String token = jwtService.issueAccessToken(userId);
        assertEquals(userId, jwtService.validateAccessToken(token).orElseThrow());
    }

    @Test
    void rejectsAlgNone() {
        long now = Instant.now().getEpochSecond();
        String header = URL_ENC.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\",\"kid\":\"v1\"}".getBytes(StandardCharsets.UTF_8));
        String payload = URL_ENC.encodeToString(("{\"sub\":\"" + UUID.randomUUID() + "\",\"iat\":" + now + ",\"exp\":" + (now + 600) + ",\"typ\":\"access\"}").getBytes(StandardCharsets.UTF_8));
        assertTrue(jwtService.validateAccessToken(header + "." + payload + ".").isEmpty());
    }

    @Test
    void rejectsWrongKid() {
        String token = jwtService.issueAccessToken(UUID.randomUUID());
        String[] parts = token.split("\\.");
        String badHeader = URL_ENC.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\",\"kid\":\"v999\"}".getBytes(StandardCharsets.UTF_8));
        assertTrue(jwtService.validateAccessToken(badHeader + "." + parts[1] + "." + parts[2]).isEmpty());
    }

    @Test
    void rejectsTamperedSignature() {
        String token = jwtService.issueAccessToken(UUID.randomUUID());
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");
        assertTrue(jwtService.validateAccessToken(tampered).isEmpty());
    }

    @Test
    void rejectsExpiredToken() {
        long past = Instant.now().getEpochSecond() - 600;
        String header = URL_ENC.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\",\"kid\":\"v1\"}".getBytes(StandardCharsets.UTF_8));
        String payload = URL_ENC.encodeToString(("{\"sub\":\"" + UUID.randomUUID() + "\",\"iat\":" + (past - 60) + ",\"exp\":" + past + ",\"typ\":\"access\"}").getBytes(StandardCharsets.UTF_8));
        assertTrue(jwtService.validateAccessToken(sign(header + "." + payload)).isEmpty());
    }

    @Test
    void rejectsWrongTyp() {
        long now = Instant.now().getEpochSecond();
        String header = URL_ENC.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\",\"kid\":\"v1\"}".getBytes(StandardCharsets.UTF_8));
        String payload = URL_ENC.encodeToString(("{\"sub\":\"" + UUID.randomUUID() + "\",\"iat\":" + now + ",\"exp\":" + (now + 600) + ",\"typ\":\"refresh\"}").getBytes(StandardCharsets.UTF_8));
        assertTrue(jwtService.validateAccessToken(sign(header + "." + payload)).isEmpty());
    }

    @Test
    void rejectsFutureIat() {
        long future = Instant.now().getEpochSecond() + 300;
        String header = URL_ENC.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\",\"kid\":\"v1\"}".getBytes(StandardCharsets.UTF_8));
        String payload = URL_ENC.encodeToString(("{\"sub\":\"" + UUID.randomUUID() + "\",\"iat\":" + future + ",\"exp\":" + (future + 600) + ",\"typ\":\"access\"}").getBytes(StandardCharsets.UTF_8));
        assertTrue(jwtService.validateAccessToken(sign(header + "." + payload)).isEmpty());
    }

    @Test
    void rejectsTruncatedToken() {
        String token = jwtService.issueAccessToken(UUID.randomUUID());
        assertTrue(jwtService.validateAccessToken(token.substring(0, token.lastIndexOf('.'))).isEmpty());
        assertTrue(jwtService.validateAccessToken("not.a.valid.jwt.token").isEmpty());
        assertTrue(jwtService.validateAccessToken("").isEmpty());
    }

    private String sign(String signingInput) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(Base64.getDecoder().decode(KEY_B64), "HmacSHA256"));
            byte[] sig = mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
            return signingInput + "." + URL_ENC.encodeToString(sig);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
