package com.surimap.support.auth;

import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.guard.IncidentAccessDeniedException;
import com.surimap.common.auth.guard.TeamNotAssignedException;
import com.surimap.global.auth.IncidentAccessPort;
import com.surimap.global.auth.SuriMapPrincipal;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Test-only stub port implementations for guard checks.
 *
 * <p>These stubs are active only when no real implementation is present in the application context.
 * They are keyed on sentinel UUIDs matching the test fixtures in GuardAliasRedTest.
 *
 * <p>This class must NOT be included in {@code src/main}; it lives exclusively in the test source
 * tree so that production builds always require a real port implementation.
 */
@Configuration
public class GuardPortTestStubs {

    /**
     * Stub incident access checker.
     *
     * <p>Rules:
     *
     * <ul>
     *   <li>Non-MISSING_TEAM org type → {@code incident_access_denied}
     *   <li>MISSING_TEAM + accountId {@code ...0098} → {@code team_not_assigned}
     *   <li>Otherwise → pass
     * </ul>
     */
    @Bean
    @ConditionalOnMissingBean(IncidentAccessPort.class)
    IncidentAccessPort stubIncidentAccessPort() {
        return new StubIncidentAccessPort();
    }

    // ---------------------------------------------------------------------------
    // Static inner implementations
    // ---------------------------------------------------------------------------

    static final class StubIncidentAccessPort implements IncidentAccessPort {

        private static final String UNASSIGNED_TEAM_ACCOUNT_ID =
                "00000000-0000-0000-0000-000000000098";

        @Override
        public void checkIncidentAccessBySearchArea(
                SuriMapPrincipal auth, UUID searchAreaIdOrNull) {
            checkAccess(auth, null);
        }

        @Override
        public void checkAccess(SuriMapPrincipal auth, UUID incidentIdOrNull) {
            if (auth.getOrganizationType() != OrganizationType.MISSING_TEAM) {
                throw new IncidentAccessDeniedException();
            }
            if (UNASSIGNED_TEAM_ACCOUNT_ID.equals(auth.getAccountId())) {
                throw new TeamNotAssignedException();
            }
        }
    }
}
