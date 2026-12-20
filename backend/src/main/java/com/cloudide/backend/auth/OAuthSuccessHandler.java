package com.cloudide.backend.auth;

import com.cloudide.backend.common.error.ApiException;
import com.cloudide.backend.common.security.ClientIpResolver;
import com.cloudide.backend.common.security.CookieFactory;
import com.cloudide.backend.common.security.JwtService;
import com.cloudide.backend.common.security.SecurityEventLogger;
import com.cloudide.backend.common.security.SecurityProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class OAuthSuccessHandler implements AuthenticationSuccessHandler {

    private final AccountLinkingService accountLinkingService;
    private final PendingSignupStore pendingSignupStore;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final CookieFactory cookieFactory;
    private final ClientIpResolver clientIpResolver;
    private final SecurityEventLogger eventLogger;
    private final SecurityProperties props;

    public OAuthSuccessHandler(
            AccountLinkingService accountLinkingService,
            PendingSignupStore pendingSignupStore,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            CookieFactory cookieFactory,
            ClientIpResolver clientIpResolver,
            SecurityEventLogger eventLogger,
            SecurityProperties props
    ) {
        this.accountLinkingService = accountLinkingService;
        this.pendingSignupStore = pendingSignupStore;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.cookieFactory = cookieFactory;
        this.clientIpResolver = clientIpResolver;
        this.eventLogger = eventLogger;
        this.props = props;
    }

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication
    ) throws IOException {
        invalidateSession(request);

        if (!(authentication instanceof OAuth2AuthenticationToken oauthToken)) {
            response.sendRedirect(props.oauth().failureRedirect() + "?error=oauth_failed");
            return;
        }

        AccountLinkingService.VerifiedIdentity identity = extractIdentity(oauthToken);
        if (identity == null) {
            response.sendRedirect(props.oauth().failureRedirect() + "?error=oauth_failed");
            return;
        }

        try {
            AccountLinkingService.Resolution resolution = accountLinkingService.resolve(identity);
            if (resolution instanceof AccountLinkingService.Resolution.ExistingUser existing) {
                String ip = clientIpResolver.resolve(request);
                String ua = request.getHeader(HttpHeaders.USER_AGENT);
                String accessJwt = jwtService.issueAccessToken(existing.userId());
                RefreshTokenService.IssuedRefresh refresh = refreshTokenService.issueNewFamily(existing.userId(), ua, ip);
                cookieFactory.addAuthCookies(response, accessJwt, refresh.rawToken());
                eventLogger.loginSuccess(existing.userId(), ip, ua, identity.provider());
                response.sendRedirect(props.oauth().successRedirect());
            } else if (resolution instanceof AccountLinkingService.Resolution.NeedsSignup needsSignup) {
                String pendingId = pendingSignupStore.put(needsSignup.identity());
                response.addHeader(
                        HttpHeaders.SET_COOKIE,
                        cookieFactory.pendingSignupCookie(pendingId, PendingSignupStore.TTL).toString()
                );
                response.sendRedirect(props.oauth().completeSignupRedirect());
            }
        } catch (ApiException ex) {
            response.sendRedirect(props.oauth().failureRedirect() + "?error=oauth_failed");
        }
    }

    private static void invalidateSession(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    private static AccountLinkingService.VerifiedIdentity extractIdentity(OAuth2AuthenticationToken token) {
        String regId = token.getAuthorizedClientRegistrationId().toUpperCase();
        OAuth2User principal = token.getPrincipal();

        if ("GOOGLE".equals(regId) && principal instanceof OidcUser oidc) {
            return new AccountLinkingService.VerifiedIdentity(
                    "GOOGLE",
                    oidc.getSubject(),
                    oidc.getEmail().toLowerCase(),
                    firstNonBlank(oidc.getFullName(), oidc.getGivenName(), oidc.getEmail()),
                    oidc.getPicture()
            );
        }
        if ("GITHUB".equals(regId)) {
            String providerUserId = principal.getAttribute(GithubUserService.ATTR_PROVIDER_USER_ID);
            String email = principal.getAttribute(GithubUserService.ATTR_VERIFIED_EMAIL);
            if (providerUserId == null || email == null) {
                return null;
            }
            String name = principal.getAttribute("name");
            String login = principal.getAttribute("login");
            String avatar = principal.getAttribute("avatar_url");
            return new AccountLinkingService.VerifiedIdentity(
                    "GITHUB",
                    providerUserId,
                    email,
                    firstNonBlank(name, login, email),
                    avatar
            );
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.length() > 80 ? v.substring(0, 80) : v;
            }
        }
        return "User";
    }
}
