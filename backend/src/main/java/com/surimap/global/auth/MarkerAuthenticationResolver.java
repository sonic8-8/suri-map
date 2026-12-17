package com.surimap.global.auth;

import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import org.springframework.stereotype.Component;

@Component
public class MarkerAuthenticationResolver {

    private final SuriMapAuthenticationResolver authenticationResolver;

    public MarkerAuthenticationResolver(SuriMapAuthenticationResolver authenticationResolver) {
        this.authenticationResolver = authenticationResolver;
    }

    public SuriMapAuthentication resolveForAppWrite(
            String authorization, String channel, String idempotencyKey) {
        requireAppChannel(channel);
        requireIdempotencyKey(idempotencyKey);
        requireAuthorization(authorization);

        SuriMapAuthentication authentication =
                authenticationResolver.resolve(authorization, channel);
        requireMatchingChannel(authentication, channel);

        return authentication;
    }

    public SuriMapAuthentication resolveForAppOrWebWrite(
            String authorization, String channel, String idempotencyKey) {
        requireAppOrWebChannel(channel);
        requireIdempotencyKey(idempotencyKey);
        requireAuthorization(authorization);

        SuriMapAuthentication authentication =
                authenticationResolver.resolve(authorization, channel);
        requireMatchingChannel(authentication, channel);

        return authentication;
    }

    private void requireAppChannel(String channel) {
        if ("APP".equals(channel)) {
            return;
        }
        throw new BusinessException(ErrorCode.CHANNEL_NOT_ALLOWED);
    }

    private void requireAppOrWebChannel(String channel) {
        if ("APP".equals(channel) || "WEB".equals(channel)) {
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

    private void requireMatchingChannel(SuriMapAuthentication authentication, String channel) {
        if (channel.equals(authentication.channel())) {
            return;
        }
        throw new BusinessException(ErrorCode.CHANNEL_NOT_ALLOWED);
    }
}
