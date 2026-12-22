package com.surimap.ui.navigation

import com.surimap.core.operationalperiod.ActiveDuty
import com.surimap.testing.dutyShiftIdFixture
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.opIdFixture
import com.surimap.testing.policePhoneIdFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IncidentSessionStateTest {
    @Test
    fun incidentSessionActivatesAndClearsCurrentIncidentContext() {
        val state = IncidentSessionState()
        assertNull(state.incidentContext)

        val context = IncidentContext(
            incidentId = INCIDENT_ID,
            currentOpId = OP_ID,
            currentDutyShiftId = DUTY_SHIFT_ID
        )
        state.activateIncidentContext(context)
        assertEquals(context, state.incidentContext)

        state.clearIncidentContext()
        assertNull(state.incidentContext)
    }

    @Test
    fun selectedIncidentIsNotEnteredUntilTilesAreChecked() {
        val state = IncidentSessionState()

        state.activateIncidentContext(IncidentContext(incidentId = INCIDENT_ID))

        assertFalse(state.entered)
        assertFalse(state.screensOpen)

        state.enterIncident(IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID))

        assertTrue(state.entered)
        assertTrue(state.screensOpen)
        assertEquals(OP_ID, state.incidentContext?.currentOpId)
    }

    @Test
    fun leavingToListKeepsRecordingButRequiresNewEntryCheck() {
        val state = IncidentSessionState()
        state.enterIncident(IncidentContext(incidentId = INCIDENT_ID))

        state.closeIncidentScreens()

        assertTrue(state.entered)
        assertFalse(state.screensOpen)
    }

    @Test
    fun contextUpdateOfEnteredIncidentKeepsScreensOpen() {
        val state = IncidentSessionState()
        state.enterIncident(IncidentContext(incidentId = INCIDENT_ID, currentDutyShiftId = DUTY_SHIFT_ID))

        state.activateIncidentContext(IncidentContext(incidentId = INCIDENT_ID))

        assertTrue(state.screensOpen)
    }

    @Test
    fun movingToNextOperationalPeriodKeepsIncidentAndChecksEntryAgain() {
        val state = IncidentSessionState()
        state.enterIncident(
            IncidentContext(
                incidentId = INCIDENT_ID,
                currentOpId = OP_ID,
                currentOpLabel = "OP 1차",
                currentDutyShiftId = DUTY_SHIFT_ID
            )
        )

        val moved = state.moveToOperationalPeriod(INCIDENT_ID, NEXT_OP_ID)

        assertTrue(moved)
        assertEquals(IncidentContext(incidentId = INCIDENT_ID, currentOpId = NEXT_OP_ID), state.incidentContext)
        assertTrue(state.entered)
        assertFalse(state.screensOpen)
    }

    @Test
    fun movingToOperationalPeriodIgnoresOtherIncidentAndSameOperationalPeriod() {
        val state = IncidentSessionState()
        val context = IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID)
        state.enterIncident(context)

        assertFalse(state.moveToOperationalPeriod("another-incident", NEXT_OP_ID))
        assertFalse(state.moveToOperationalPeriod(INCIDENT_ID, OP_ID))

        assertSame(context, state.incidentContext)
        assertTrue(state.screensOpen)
    }

    @Test
    fun transitionMessageMovesOnlyFromItsPreviousOperationalPeriod() {
        // given: 1차에서 2차, 2차에서 3차로 수색 차수가 연이어 바뀌었다. 앱 세션은 주기 확인으로 이미 3차로 옮겨졌다.
        val state = IncidentSessionState()
        val context = IncidentContext(incidentId = INCIDENT_ID, currentOpId = THIRD_OP_ID)
        state.enterIncident(context)

        // when: 1차에서 2차로 바뀌었다는 FCM 메시지가 늦게 도착한다.
        val moved = state.moveByTransitionMessage(INCIDENT_ID, NEXT_OP_ID, fromOpId = OP_ID)

        // then: 세션은 3차로 남는다. 옮기지 않았으므로 3차의 수색 경로 기록도 멈추지 않는다.
        assertFalse(moved)
        assertSame(context, state.incidentContext)
        assertTrue(state.screensOpen)
    }

    @Test
    fun transitionMessageFromCurrentOperationalPeriodMovesToNextOperationalPeriod() {
        val state = IncidentSessionState()
        state.enterIncident(IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID))

        assertTrue(state.moveByTransitionMessage(INCIDENT_ID, NEXT_OP_ID, fromOpId = OP_ID))
        assertEquals(IncidentContext(incidentId = INCIDENT_ID, currentOpId = NEXT_OP_ID), state.incidentContext)
    }

    @Test
    fun transitionMessageWithoutPreviousOperationalPeriodMovesOnlyIncidentWithoutOperationalPeriod() {
        // fromOpId가 없으면 수색 차수가 없던 사건에 첫 수색 차수가 열린 메시지다.
        val withOp = IncidentSessionState()
        withOp.enterIncident(IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID))
        assertFalse(withOp.moveByTransitionMessage(INCIDENT_ID, NEXT_OP_ID, fromOpId = null))

        val withoutOp = IncidentSessionState()
        withoutOp.enterIncident(IncidentContext(incidentId = INCIDENT_ID, currentOpId = null))
        assertTrue(withoutOp.moveByTransitionMessage(INCIDENT_ID, NEXT_OP_ID, fromOpId = null))
    }

    @Test
    fun selectingAnotherIncidentOrClearingResetsEntry() {
        val state = IncidentSessionState()
        state.enterIncident(IncidentContext(incidentId = INCIDENT_ID))
        state.activateIncidentContext(IncidentContext(incidentId = "another-incident"))
        assertFalse(state.entered)
        assertFalse(state.screensOpen)

        state.activateIncidentContext(IncidentContext(incidentId = INCIDENT_ID))
        assertFalse(state.entered)

        state.enterIncident(IncidentContext(incidentId = INCIDENT_ID))
        state.clearIncidentContext()
        state.activateIncidentContext(IncidentContext(incidentId = INCIDENT_ID))
        assertFalse(state.entered)
        assertFalse(state.screensOpen)
    }

    @Test
    fun selectingCurrentIncidentAgainKeepsItsOperationalPeriod() {
        // 목록에서 수색 차수를 받지 못했거나 목록이 오래돼도 기록 중인 수색 차수가 바뀌지 않아야 한다.
        val state = IncidentSessionState()
        val context = IncidentContext(incidentId = INCIDENT_ID, currentOpId = NEXT_OP_ID, onDuty = true)
        state.enterIncident(context)
        state.closeIncidentScreens()

        state.selectIncident(IncidentContext(incidentId = INCIDENT_ID, currentOpId = null))
        assertSame(context, state.incidentContext)

        state.selectIncident(IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID))
        assertSame(context, state.incidentContext)
        assertTrue(state.entered)
    }

    @Test
    fun selectingIncidentNotEnteredSinceRestartUsesListOperationalPeriod() {
        val state = IncidentSessionState(IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID))
        val selected = IncidentContext(incidentId = INCIDENT_ID, currentOpId = NEXT_OP_ID)

        state.selectIncident(selected)

        assertSame(selected, state.incidentContext)
    }

    @Test
    fun selectingAnotherIncidentUsesListContextUntilEntryCheck() {
        val state = IncidentSessionState()
        state.enterIncident(IncidentContext(incidentId = "another-incident"))
        val selected = IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID)

        state.selectIncident(selected)

        assertSame(selected, state.incidentContext)
        assertFalse(state.entered)
        assertFalse(state.screensOpen)
    }

    @Test
    fun entrySurvivesScreenRecreationButNotAppRestart() {
        val entry = IncidentEntryState()
        IncidentSessionState(entry = entry).enterIncident(IncidentContext(incidentId = INCIDENT_ID))
        val saved = entry.save(processToken = "process-1")

        val recreated = IncidentEntryState.restore(saved, processToken = "process-1")
        val restarted = IncidentEntryState.restore(saved, processToken = "process-2")

        assertEquals(INCIDENT_ID, recreated.enteredIncidentId)
        assertEquals(INCIDENT_ID, recreated.openIncidentId)
        assertNull(restarted.enteredIncidentId)
        assertNull(restarted.openIncidentId)
    }

    @Test
    fun incidentContextIsActivityScopedStateAndDoesNotRequirePersistenceFields() {
        val restoredAtActivityScope = IncidentSessionState(
            initialIncidentContext = IncidentContext(incidentId = INCIDENT_ID)
        )

        assertEquals(INCIDENT_ID, restoredAtActivityScope.incidentContext?.incidentId)
        assertNull(restoredAtActivityScope.incidentContext?.currentOpId)
        assertNull(restoredAtActivityScope.incidentContext?.currentDutyShiftId)
    }

    @Test
    fun policePhoneContextSurvivesIncidentContextClearForApiWiring() {
        val phoneContext =
            PolicePhoneContext(
                policePhoneId = POLICE_PHONE_ID,
                apiBaseUrl = "https://suri-map.internal/api",
                tileBaseUrl = "https://suri-map.internal/tiles",
                objectStorageBaseUrl = "https://suri-map.internal/objects",
                allowedHosts = setOf("suri-map.internal")
            )
        val state = IncidentSessionState()

        state.activatePolicePhoneContext(phoneContext)
        state.activateIncidentContext(IncidentContext(incidentId = INCIDENT_ID))
        state.clearIncidentContext()

        assertNull(state.incidentContext)
        assertSame(phoneContext, state.policePhoneContext)
    }

    @Test
    fun oidcSessionExpiryKeepsIncidentAndAccountButRemovesToken() {
        val incidentContext = IncidentContext(incidentId = INCIDENT_ID)
        val state =
            IncidentSessionState(
                initialIncidentContext = incidentContext,
                initialPolicePhoneContext = phoneContext(accountId = "account-1")
            )

        state.clearOidcSession()

        assertSame(incidentContext, state.incidentContext)
        assertEquals("account-1", state.policePhoneContext?.accountId)
        assertNull(state.policePhoneContext?.accessToken)
        assertNull(state.policePhoneContext?.accessTokenExpiresAtEpochMs)
    }

    @Test
    fun sameAccountLoginKeepsCurrentIncident() {
        val incidentContext = IncidentContext(incidentId = INCIDENT_ID)
        val state =
            IncidentSessionState(
                initialIncidentContext = incidentContext,
                initialPolicePhoneContext = phoneContext(accountId = "account-1")
            )

        state.activatePolicePhoneContext(phoneContext(accountId = "account-1"))

        assertSame(incidentContext, state.incidentContext)
    }

    @Test
    fun startedAndEndedDutyIsShownWithoutEnteringAgain() {
        val state = IncidentSessionState()
        state.enterIncident(IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID))

        state.startDuty(ActiveDuty(INCIDENT_ID, OP_ID))
        assertEquals(IncidentContext(INCIDENT_ID, OP_ID, onDuty = true), state.incidentContext)

        state.startDuty(ActiveDuty(INCIDENT_ID, OP_ID, DUTY_SHIFT_ID))
        assertEquals(DUTY_SHIFT_ID, state.incidentContext?.currentDutyShiftId)

        state.endDuty(INCIDENT_ID, OP_ID)
        assertEquals(IncidentContext(INCIDENT_ID, OP_ID), state.incidentContext)
        assertTrue(state.screensOpen)
    }

    @Test
    fun dutyOfPreviousOperationalPeriodDoesNotChangeCurrentContext() {
        val state = IncidentSessionState()
        val next = IncidentContext(incidentId = INCIDENT_ID, currentOpId = NEXT_OP_ID)
        state.enterIncident(next)

        state.startDuty(ActiveDuty(INCIDENT_ID, OP_ID, DUTY_SHIFT_ID))

        assertEquals(next, state.incidentContext)
    }

    @Test
    fun differentAccountLoginClearsCurrentIncident() {
        val state =
            IncidentSessionState(
                initialIncidentContext = IncidentContext(incidentId = INCIDENT_ID),
                initialPolicePhoneContext = phoneContext(accountId = "account-1")
            )

        state.activatePolicePhoneContext(phoneContext(accountId = "account-2"))

        assertNull(state.incidentContext)
    }

    @Test
    fun offlineStartupUsesOnlyAContextWithAuthentication() {
        val authenticated = phoneContext(accountId = "account-1")

        assertEquals("account-1", authenticated.offlineStartupAccountId())
        assertNull(authenticated.copy(accessToken = null).offlineStartupAccountId())
    }

    private fun phoneContext(accountId: String): PolicePhoneContext = PolicePhoneContext(
        policePhoneId = POLICE_PHONE_ID,
        apiBaseUrl = "https://suri-map.internal/api",
        tileBaseUrl = "https://suri-map.internal/tiles",
        objectStorageBaseUrl = "https://suri-map.internal/objects",
        accessToken = "access-token",
        accessTokenExpiresAtEpochMs = 1_000L,
        accountId = accountId
    )

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val OP_ID = opIdFixture("precinct-001-op1")
        const val NEXT_OP_ID = "70000000-0000-0000-0000-000000007102"
        const val THIRD_OP_ID = "70000000-0000-0000-0000-000000007103"
        val DUTY_SHIFT_ID = dutyShiftIdFixture("precinct-op1-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-car-01")
    }
}
