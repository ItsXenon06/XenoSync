package com.cloudide.backend.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class GithubUserService extends DefaultOAuth2UserService {

    public static final String ATTR_VERIFIED_EMAIL = "cloudide_verified_email";
    public static final String ATTR_PROVIDER_USER_ID = "cloudide_provider_user_id";

    private static final Logger log = LoggerFactory.getLogger(GithubUserService.class);
    private final RestClient restClient;

    public GithubUserService() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User user = super.loadUser(userRequest);
        String token = userRequest.getAccessToken().getTokenValue();

        String verifiedEmail = fetchVerifiedEmail(token);
        if (verifiedEmail == null) {
            throw new OAuth2AuthenticationException(new OAuth2Error("no_verified_email"));
        }

        Object idAttr = user.getAttribute("id");
        if (idAttr == null) {
            throw new OAuth2AuthenticationException(new OAuth2Error("oauth_failed"));
        }

        Map<String, Object> attrs = new LinkedHashMap<>(user.getAttributes());
        attrs.put(ATTR_VERIFIED_EMAIL, verifiedEmail.toLowerCase());
        attrs.put(ATTR_PROVIDER_USER_ID, String.valueOf(idAttr));

        return new DefaultOAuth2User(
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                attrs,
                "id"
        );
    }

    private String fetchVerifiedEmail(String accessToken) {
        try {
            List<Map<String, Object>> emails = restClient.get()
                    .uri("https://api.github.com/user/emails")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .header(HttpHeaders.ACCEPT, "application/vnd.github+json")
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});

            if (emails == null || emails.isEmpty()) {
                return null;
            }
            String fallback = null;
            for (Map<String, Object> entry : emails) {
                boolean verified = Boolean.TRUE.equals(entry.get("verified"));
                boolean primary = Boolean.TRUE.equals(entry.get("primary"));
                Object emailObj = entry.get("email");
                if (verified && emailObj instanceof String email && !email.isBlank()) {
                    if (primary) {
                        return email;
                    }
                    if (fallback == null) {
                        fallback = email;
                    }
                }
            }
            return fallback;
        } catch (RestClientException ex) {
            log.warn("Failed to fetch GitHub user emails: {}", ex.getMessage());
            throw new OAuth2AuthenticationException(new OAuth2Error("email_fetch_failed"), ex);
        }
    }
}
