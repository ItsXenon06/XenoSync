package com.cloudide.backend.common.security;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class PasswordPolicy {

    public static final int MIN_BYTES = 10;
    public static final int MAX_BYTES = 72;

    private final String dummyHash;

    public PasswordPolicy(PasswordEncoder passwordEncoder) {
        this.dummyHash = passwordEncoder.encode("timing-equalization-dummy-value-do-not-use");
    }

    public void validateOrThrow(String rawPassword) {
        if (rawPassword == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PASSWORD,
                    "Password must be between 10 and 72 bytes.");
        }
        int len = rawPassword.getBytes(StandardCharsets.UTF_8).length;
        if (len < MIN_BYTES || len > MAX_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PASSWORD,
                    "Password must be between 10 and 72 bytes.");
        }
    }

    public String dummyHash() {
        return dummyHash;
    }
}
