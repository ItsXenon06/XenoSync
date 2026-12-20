package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.error.ErrorCode;
import com.cloudide.backend.common.error.GlobalExceptionHandler;
import com.cloudide.backend.common.security.ClientIpResolver;
import com.cloudide.backend.common.security.CookieFactory;
import com.cloudide.backend.common.security.CurrentUser;
import com.cloudide.backend.common.security.SecurityProperties;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RefreshRaceTest {

    private AuthService authService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);
        ClientIpResolver clientIpResolver = mock(ClientIpResolver.class);
        CurrentUser currentUser = mock(CurrentUser.class);

        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("v1", Map.of(), Duration.ofMinutes(10), Duration.ofDays(30), Duration.ofSeconds(10)),
                new SecurityProperties.Cookies(false, "access_token", "refresh_token", "pending_signup", "/api/v1/auth"),
                List.of("http://localhost:5173"),
                List.of("127.0.0.1/32"),
                new SecurityProperties.Internal("secret"),
                new SecurityProperties.Encryption((short) 1, Map.of()),
                new SecurityProperties.OAuth("/", "/complete-signup", "/login"),
                new SecurityProperties.Tos("2026-01-01")
        );
        CookieFactory cookieFactory = new CookieFactory(props);
        when(clientIpResolver.resolve(any())).thenReturn("127.0.0.1");

        AuthController controller = new AuthController(
                authService, refreshTokenService, cookieFactory, clientIpResolver, currentUser, props
        );
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void refreshRaceDoesNotClearCookies() throws Exception {
        String oldToken = "old-refresh-token";

        when(authService.refresh(eq(oldToken), any(), any()))
                .thenReturn(new AuthService.AuthTokens("new-access-jwt", "new-refresh-token"))
                .thenThrow(new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_RACE, "Session already refreshed."));

        MvcResult first = mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("refresh_token", oldToken)))
                .andExpect(status().isOk())
                .andReturn();

        List<String> firstCookies = first.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertTrue(firstCookies.stream().anyMatch(c -> c.startsWith("access_token=new-access-jwt;")));
        assertTrue(firstCookies.stream().anyMatch(c -> c.startsWith("refresh_token=new-refresh-token;")));

        MvcResult second = mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("refresh_token", oldToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("refresh_race"))
                .andReturn();

        List<String> secondCookies = second.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertTrue(secondCookies.isEmpty());
        assertFalse(secondCookies.stream().anyMatch(c -> c.startsWith("access_token=") || c.startsWith("refresh_token=")));
    }
}
