package com.surimap.account.security;

import com.surimap.global.auth.SuriMapPrincipal;
import java.util.Optional;
import org.springframework.security.oauth2.jwt.Jwt;

public interface OidcIdentityAuthenticationConverter {

    Optional<SuriMapPrincipal> convert(Jwt jwt, String channelHeader, String policePhoneHeader);
}
