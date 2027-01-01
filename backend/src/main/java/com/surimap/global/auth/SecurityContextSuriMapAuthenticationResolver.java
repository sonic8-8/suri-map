package com.surimap.global.auth;

import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class SecurityContextSuriMapAuthenticationResolver implements SuriMapAuthenticationResolver {

    @Override
    public FieldWriteContext resolve(String authorization, String channel) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof SuriMapPrincipal principal)
                || !principal.isAuthenticated()) {
            throw denied();
        }

        try {
            UUID accountId = UUID.fromString(principal.getAccountId());
            // 업무폰 ID는 요청을 거절하는 근거가 아니다(ADR-0037). 형식이 틀린 값은 null로 둔다.
            UUID policePhoneId =
                    PolicePhoneIdFormat.parse(principal.getPolicePhoneId()).orElse(null);
            return new FieldWriteContext(accountId, principal.getChannel().name(), policePhoneId);
        } catch (IllegalArgumentException exception) {
            throw denied();
        }
    }

    private static BusinessException denied() {
        return new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
    }
}
