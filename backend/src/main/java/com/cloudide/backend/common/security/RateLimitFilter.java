package com.cloudide.backend.common.security;

import com.cloudide.backend.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;
    private final SecurityEventLogger eventLogger;

    public RateLimitFilter(
            RateLimiter rateLimiter,
            ClientIpResolver clientIpResolver,
            SecurityEventLogger eventLogger
    ) {
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
        this.eventLogger = eventLogger;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        RateLimitPolicy policy = resolvePolicy(request.getMethod(), request.getRequestURI());
        if (policy == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String ip = clientIpResolver.resolve(request);
        RateLimiter.Decision decision = rateLimiter.tryConsume(policy, ip);
        if (!decision.allowed()) {
            eventLogger.rateLimited(null, ip, request.getHeader(HttpHeaders.USER_AGENT), policy.name());
            response.setStatus(429);
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(decision.retryAfterSeconds()));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(
                    "{\"code\":\"" + ErrorCode.RATE_LIMITED.value()
                            + "\",\"message\":\"Too many requests.\",\"details\":{\"retryAfterSeconds\":"
                            + decision.retryAfterSeconds() + "}}"
            );
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static RateLimitPolicy resolvePolicy(String method, String uri) {
        if (!"POST".equals(method)) {
            return null;
        }
        return switch (uri) {
            case "/api/v1/auth/login" -> RateLimitPolicy.LOGIN_IP;
            case "/api/v1/auth/register" -> RateLimitPolicy.REGISTER_IP;
            case "/api/v1/auth/forgot-password" -> RateLimitPolicy.FORGOT_PASSWORD_IP;
            case "/api/v1/auth/resend-verification" -> RateLimitPolicy.RESEND_VERIFICATION_IP;
            case "/api/v1/auth/reset-password" -> RateLimitPolicy.RESET_PASSWORD_IP;
            case "/api/v1/auth/refresh" -> RateLimitPolicy.REFRESH_IP;
            case "/api/v1/auth/complete-signup" -> RateLimitPolicy.COMPLETE_SIGNUP_IP;
            default -> {
                if (uri.matches("^/api/v1/projects/[^/]+/invites$")
                        || uri.matches("^/api/v1/invites/[^/]+/accept$")) {
                    yield RateLimitPolicy.INVITE_IP;
                }
                yield null;
            }
        };
    }
}
