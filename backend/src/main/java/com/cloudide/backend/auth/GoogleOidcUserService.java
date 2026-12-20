package com.cloudide.backend.auth;

import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

@Service
public class GoogleOidcUserService extends OidcUserService {

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser user = super.loadUser(userRequest);
        Boolean verified = user.getEmailVerified();
        String email = user.getEmail();

        if (!Boolean.TRUE.equals(verified) || email == null || email.isBlank()) {
            throw new OAuth2AuthenticationException(new OAuth2Error("no_verified_email"));
        }
        return user;
    }
}
