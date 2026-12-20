package com.cloudide.backend.common.security;

import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class JwtService {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final String REQUIRED_ALG = "HS256";
    private static final String REQUIRED_TYP = "access";
    private static final Base64.Encoder B64_ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private static final Pattern STRING_FIELD = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern NUMBER_FIELD = Pattern.compile("\"([^\"]+)\"\\s*:\\s*(-?\\d+)");

    private final String activeKid;
    private final Map<String, byte[]> keys;
    private final long accessTtlSeconds;
    private final TokenGenerator tokenGenerator;

    public JwtService(SecurityProperties props, TokenGenerator tokenGenerator) {
        this.tokenGenerator = tokenGenerator;
        SecurityProperties.Jwt jwt = props.jwt();
        this.activeKid = jwt.activeKid();
        this.accessTtlSeconds = jwt.accessTtl().toSeconds();

        Map<String, byte[]> decoded = new LinkedHashMap<>();
        if (jwt.keys() != null) {
            for (Map.Entry<String, String> entry : jwt.keys().entrySet()) {
                byte[] keyBytes = Base64.getDecoder().decode(entry.getValue());
                if (keyBytes.length < 32) {
                    throw new IllegalStateException(
                            "JWT key '" + entry.getKey() + "' must be at least 32 decoded bytes.");
                }
                decoded.put(entry.getKey(), keyBytes);
            }
        }
        if (!decoded.containsKey(activeKid)) {
            throw new IllegalStateException("Active JWT kid '" + activeKid + "' is missing from security.jwt.keys.");
        }
        this.keys = Map.copyOf(decoded);
    }

    public String issueAccessToken(UUID userId) {
        long now = Instant.now().getEpochSecond();
        long exp = now + accessTtlSeconds;

        String headerJson = "{\"alg\":\"HS256\",\"typ\":\"JWT\",\"kid\":\"" + escapeJson(activeKid) + "\"}";
        String payloadJson = "{\"sub\":\"" + userId + "\",\"iat\":" + now + ",\"exp\":" + exp + ",\"typ\":\"access\"}";

        String headerB64 = B64_ENC.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
        String payloadB64 = B64_ENC.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        String signingInput = headerB64 + "." + payloadB64;

        byte[] signature = hmacSha256(keys.get(activeKid), signingInput);
        return signingInput + "." + B64_ENC.encodeToString(signature);
    }

    public Optional<UUID> validateAccessToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return Optional.empty();
        }

        try {
            String headerJson = new String(B64_DEC.decode(parts[0]), StandardCharsets.UTF_8);
            Map<String, String> headerStrings = extractStringFields(headerJson);
            String alg = headerStrings.get("alg");
            String kid = headerStrings.get("kid");

            if (!REQUIRED_ALG.equals(alg) || kid == null) {
                return Optional.empty();
            }
            byte[] key = keys.get(kid);
            if (key == null) {
                return Optional.empty();
            }

            String signingInput = parts[0] + "." + parts[1];
            byte[] expectedSig = hmacSha256(key, signingInput);
            byte[] providedSig = B64_DEC.decode(parts[2]);
            if (!tokenGenerator.constantTimeEquals(expectedSig, providedSig)) {
                return Optional.empty();
            }

            String payloadJson = new String(B64_DEC.decode(parts[1]), StandardCharsets.UTF_8);
            Map<String, String> strClaims = extractStringFields(payloadJson);
            Map<String, Long> numClaims = extractNumberFields(payloadJson);

            if (!REQUIRED_TYP.equals(strClaims.get("typ"))) {
                return Optional.empty();
            }
            String sub = strClaims.get("sub");
            Long exp = numClaims.get("exp");
            Long iat = numClaims.get("iat");
            if (sub == null || exp == null || iat == null) {
                return Optional.empty();
            }
            long now = Instant.now().getEpochSecond();
            if (exp <= now || iat > now + 30) {
                return Optional.empty();
            }
            return Optional.of(UUID.fromString(sub));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private static byte[] hmacSha256(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(key, HMAC_ALG));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256", ex);
        }
    }

    private static Map<String, String> extractStringFields(String json) {
        Map<String, String> map = new LinkedHashMap<>();
        Matcher m = STRING_FIELD.matcher(json);
        while (m.find()) {
            map.put(m.group(1), m.group(2));
        }
        return map;
    }

    private static Map<String, Long> extractNumberFields(String json) {
        Map<String, Long> map = new LinkedHashMap<>();
        Matcher m = NUMBER_FIELD.matcher(json);
        while (m.find()) {
            map.put(m.group(1), Long.parseLong(m.group(2)));
        }
        return map;
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
