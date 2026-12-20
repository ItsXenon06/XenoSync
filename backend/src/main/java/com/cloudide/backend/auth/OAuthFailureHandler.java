package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ErrorCode;
import com.cloudide.backend.common.security.SecurityProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

@Component
public class OAuthFailureHandler implements AuthenticationFailureHandler {

    private static final Logger log = LoggerFactory.getLogger(OAuthFailureHandler.class);
    private final String failureRedirect;

    public OAuthFailureHandler(SecurityProperties props) {
        this.failureRedirect = props.oauth().failureRedirect();
    }

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }

        log.warn("OAuth login failed: {}", exception.getMessage());

        String safeCode = ErrorCode.OAUTH_FAILED.value();
        if (exception instanceof OAuth2AuthenticationException oae
                && ErrorCode.NO_VERIFIED_EMAIL.value().equals(oae.getError().getErrorCode())) {
            safeCode = ErrorCode.NO_VERIFIED_EMAIL.value();
        }

        String target = UriComponentsBuilder.fromUriString(failureRedirect)
                .queryParam("error", safeCode)
                .build()
                .toUriString();
        response.sendRedirect(target);
    }
}
