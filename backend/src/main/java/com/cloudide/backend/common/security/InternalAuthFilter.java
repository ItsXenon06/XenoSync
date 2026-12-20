package com.cloudide.backend.common.security;

import com.cloudide.backend.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class InternalAuthFilter extends OncePerRequestFilter {

    private static final Pattern WORKSPACE_PATH = Pattern.compile("^/internal/workspaces/([0-9a-fA-F-]{36})/.*$");

    private final JdbcClient jdbcClient;
    private final TokenGenerator tokenGenerator;
    private final ClientIpResolver clientIpResolver;
    private final String collabSecret;

    public InternalAuthFilter(
            JdbcClient jdbcClient,
            TokenGenerator tokenGenerator,
            ClientIpResolver clientIpResolver,
            SecurityProperties props
    ) {
        this.jdbcClient = jdbcClient;
        this.tokenGenerator = tokenGenerator;
        this.clientIpResolver = clientIpResolver;
        this.collabSecret = props.internal().collabSecret();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!clientIpResolver.isPrivateAddress(request.getRemoteAddr())) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, ErrorCode.INTERNAL_FORBIDDEN, "Internal endpoint access denied.");
            return;
        }

        String token = extractBearerToken(request.getHeader(HttpHeaders.AUTHORIZATION));
        if (token == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.INTERNAL_UNAUTHORIZED, "Missing internal token.");
            return;
        }

        String uri = request.getRequestURI();
        if (uri.startsWith("/internal/collab/")) {
            if (!tokenGenerator.constantTimeEquals(collabSecret, token)) {
                reject(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.INTERNAL_UNAUTHORIZED, "Invalid collab secret.");
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        Matcher matcher = WORKSPACE_PATH.matcher(uri);
        if (matcher.matches()) {
            UUID projectId;
            try {
                projectId = UUID.fromString(matcher.group(1));
            } catch (IllegalArgumentException ex) {
                reject(response, HttpServletResponse.SC_BAD_REQUEST, ErrorCode.INVALID_WORKSPACE_ID, "Invalid workspace id.");
                return;
            }

            byte[] providedHash = tokenGenerator.sha256(token);
            Optional<byte[]> storedHash = jdbcClient.sql("""
                    SELECT agent_token_hash
                    FROM workspaces
                    WHERE project_id = :projectId
                      AND state IN ('STARTING', 'RUNNING', 'STOPPING')
                      AND agent_token_hash IS NOT NULL
                    """)
                    .param("projectId", projectId)
                    .query((rs, rowNum) -> rs.getBytes("agent_token_hash"))
                    .optional();

            if (storedHash.isEmpty() || !tokenGenerator.constantTimeEquals(storedHash.get(), providedHash)) {
                reject(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.INTERNAL_UNAUTHORIZED, "Invalid agent token.");
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        reject(response, HttpServletResponse.SC_FORBIDDEN, ErrorCode.INTERNAL_FORBIDDEN, "Unknown internal endpoint.");
    }

    private static String extractBearerToken(String header) {
        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }
        String token = header.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    private static void reject(HttpServletResponse response, int status, ErrorCode code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":\"" + code.value() + "\",\"message\":\"" + message + "\",\"details\":{}}");
    }
}
