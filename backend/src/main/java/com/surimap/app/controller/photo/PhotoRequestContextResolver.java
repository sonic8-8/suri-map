package com.surimap.app.controller.photo;

import com.surimap.app.service.photo.PhotoRequestContext;
import com.surimap.global.auth.SuriMapAuthentication;
import com.surimap.global.auth.SuriMapAuthenticationResolver;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import org.springframework.stereotype.Component;

@Component
public class PhotoRequestContextResolver {

    private final SuriMapAuthenticationResolver authenticationResolver;

    public PhotoRequestContextResolver(SuriMapAuthenticationResolver authenticationResolver) {
        this.authenticationResolver = authenticationResolver;
    }

    public PhotoRequestContext resolve(
            String authorization, String channel, String idempotencyKey) {
        requireAppChannel(channel);
        requireIdempotencyKey(idempotencyKey);
        requireAuthorization(authorization);

        SuriMapAuthentication authentication =
                authenticationResolver.resolve(authorization, channel);
        requireAppChannel(authentication.channel());

        return new PhotoRequestContext(authentication, idempotencyKey);
    }

    private void requireAppChannel(String channel) {
        if ("APP".equals(channel)) {
            return;
        }
        throw new BusinessException(ErrorCode.CHANNEL_NOT_ALLOWED);
    }

    private void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            return;
        }
        throw new BusinessException(ErrorCode.WRITE_CONFLICT);
    }

    private void requireAuthorization(String authorization) {
        if (authorization != null && !authorization.isBlank()) {
            return;
        }
        throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
    }
}
