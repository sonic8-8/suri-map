package com.surimap.global.auth;

import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Bridges the shared bearer-session SecurityContext into the S5 marker/photo auth record. */
@Component
public class SecurityContextSuriMapAuthenticationResolver implements SuriMapAuthenticationResolver {

    @Override
    public SuriMapAuthentication resolve(String authorization, String channel) {
        var principal = SecurityContextHolder.getContext().getAuthentication();
        if (!(principal instanceof com.surimap.common.auth.SuriMapAuthentication authentication)
                || !authentication.isAuthenticated()) {
            throw denied();
        }

        try {
            UUID accountId = UUID.fromString(authentication.getAccountId());
            // 업무폰 ID는 요청을 거절하는 근거가 아니다(ADR-0037). 형식이 틀린 값은 null로 둔다.
            UUID policePhoneId =
                    PolicePhoneIdFormat.parse(authentication.getPolicePhoneId()).orElse(null);
            return new SuriMapAuthentication(
                    accountId, authentication.getChannel().name(), policePhoneId);
        } catch (IllegalArgumentException exception) {
            throw denied();
        }
    }

    private static BusinessException denied() {
        return new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
    }
}
