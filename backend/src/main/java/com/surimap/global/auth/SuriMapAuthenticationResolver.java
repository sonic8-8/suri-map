package com.surimap.global.auth;

public interface SuriMapAuthenticationResolver {

    FieldWriteContext resolve(String authorization, String channel);
}
