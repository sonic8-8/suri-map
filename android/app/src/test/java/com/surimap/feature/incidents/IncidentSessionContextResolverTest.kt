package com.surimap.feature.incidents

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.operationalperiod.DutyShiftQuery
import com.surimap.feature.incidents.data.ActiveDutyShift
import com.surimap.feature.incidents.data.IncidentSessionContextResolver
import com.surimap.feature.incidents.data.ResolvedIncidentContext
import com.surimap.feature.incidents.ui.AssignedIncidentUiModel
import com.surimap.feature.incidents.ui.IncidentPackageStatus
import com.surimap.testing.dutyShiftIdFixture
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.opIdFixture
import com.surimap.testing.policePhoneIdFixture
import com.surimap.ui.navigation.IncidentContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class IncidentSessionContextResolverTest {
    @Test
    fun missingCurrentOpUsesOperationalPeriodsCurrentOpForIncidentContext() = runBlocking {
        val resolver =
            IncidentSessionContextResolver(
                operationalPeriods = { incidentId ->
                    assertEquals(INCIDENT_ID, incidentId)
                    SuriMapApiResponse(
                        statusCode = 200,
                        body = """{"currentOpId":"$OP_ID","items":[{"id":"$OP_ID","sequenceNumber":2}]}""",
                        errorCode = null
                    )
                }
            )

        val context = resolver.resolve(incident(currentOpId = null))

        assertEquals(INCIDENT_ID, context.incidentId)
        assertEquals(OP_ID, context.currentOpId)
        assertEquals("OP 2차", context.currentOpLabel)
        assertNull(context.currentDutyShiftId)
    }

    @Test
    fun missingCurrentDutyShiftUsesActiveDutyShiftForIncidentContext() = runBlocking {
        val resolver =
            IncidentSessionContextResolver(
                operationalPeriods = {
                    SuriMapApiResponse(
                        statusCode = 200,
                        body = """{"currentOpId":"$OP_ID","items":[{"id":"$OP_ID","sequenceNumber":1}]}""",
                        errorCode = null
                    )
                },
                dutyShifts = { query: DutyShiftQuery ->
                    assertEquals(INCIDENT_ID, query.incidentId)
                    assertEquals(OP_ID, query.opId)
                    assertEquals(ACCOUNT_ID, query.accountId)
                    assertEquals("ACTIVE", query.status)
                    SuriMapApiResponse(
                        statusCode = 200,
                        body = """{"items":[{"id":"$DUTY_SHIFT_ID","status":"ACTIVE"}]}""",
                        errorCode = null
                    )
                }
            )

        val context = resolver.resolve(
            incident(currentOpId = null),
            policePhoneId = POLICE_PHONE_ID,
            accountId = ACCOUNT_ID
        )

        assertEquals(OP_ID, context.currentOpId)
        assertEquals("OP 1차", context.currentOpLabel)
        assertEquals(DUTY_SHIFT_ID, context.currentDutyShiftId)
    }

    @Test
    fun missingAccountDoesNotResolveDutyShiftFromPhoneOnly() = runBlocking {
        var dutyShiftQueried = false
        val resolver =
            IncidentSessionContextResolver(
                operationalPeriods = {
                    SuriMapApiResponse(
                        statusCode = 200,
                        body = """{"currentOpId":"$OP_ID","items":[{"id":"$OP_ID","sequenceNumber":1}]}""",
                        errorCode = null
                    )
                },
                dutyShifts = {
                    dutyShiftQueried = true
                    SuriMapApiResponse(
                        statusCode = 200,
                        body = """{"items":[{"id":"other-shift","status":"ACTIVE"}]}""",
                        errorCode = null
                    )
                }
            )

        val context = resolver.resolve(incident(currentOpId = null), policePhoneId = POLICE_PHONE_ID)

        assertEquals(OP_ID, context.currentOpId)
        assertNull(context.currentDutyShiftId)
        assertEquals(false, dutyShiftQueried)
    }

    @Test
    fun storedOpRequestsDutyShiftsWhileOperationalPeriodsAreStillLoading() = runBlocking {
        val dutyShiftsRequested = CompletableDeferred<Unit>()
        val resolver =
            IncidentSessionContextResolver(
                operationalPeriods = {
                    dutyShiftsRequested.await()
                    SuriMapApiResponse(
                        statusCode = 200,
                        body = """{"currentOpId":"$OP_ID","items":[{"id":"$OP_ID","sequenceNumber":1}]}""",
                        errorCode = null
                    )
                },
                dutyShifts = { query ->
                    assertEquals(OP_ID, query.opId)
                    dutyShiftsRequested.complete(Unit)
                    SuriMapApiResponse(
                        statusCode = 200,
                        body = """{"items":[{"id":"$DUTY_SHIFT_ID","status":"ACTIVE"}]}""",
                        errorCode = null
                    )
                }
            )

        val resolved =
            withTimeoutOrNull(1_000L) {
                resolver.resolve(
                    currentContext = IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID),
                    policePhoneId = POLICE_PHONE_ID,
                    accountId = ACCOUNT_ID
                )
            }

        assertEquals(ActiveDutyShift.Found, resolved?.activeDutyShift)
        assertEquals(DUTY_SHIFT_ID, resolved?.context?.currentDutyShiftId)
    }

    @Test
    fun storedOpDifferentFromServerCurrentOpMovesToServerCurrentOp() = runBlocking {
        val dutyShiftsAnswered = CompletableDeferred<Unit>()
        val resolver =
            IncidentSessionContextResolver(
                operationalPeriods = {
                    dutyShiftsAnswered.await()
                    SuriMapApiResponse(
                        statusCode = 200,
                        body =
                        """{"currentOpId":"$NEXT_OP_ID","items":[""" +
                            """{"id":"$OP_ID","sequenceNumber":1},{"id":"$NEXT_OP_ID","sequenceNumber":2}]}""",
                        errorCode = null
                    )
                },
                // 이전 수색 차수의 근무가 먼저 응답으로 와도 새 수색 차수의 근무로 쓰지 않는다.
                dutyShifts = {
                    dutyShiftsAnswered.complete(Unit)
                    SuriMapApiResponse(
                        statusCode = 200,
                        body = """{"items":[{"id":"$DUTY_SHIFT_ID","status":"ACTIVE"}]}""",
                        errorCode = null
                    )
                }
            )

        val resolved =
            withTimeoutOrNull(1_000L) {
                resolver.resolve(
                    currentContext =
                    IncidentContext(
                        incidentId = INCIDENT_ID,
                        currentOpId = OP_ID,
                        currentOpLabel = "OP 1차",
                        currentDutyShiftId = DUTY_SHIFT_ID
                    ),
                    policePhoneId = POLICE_PHONE_ID,
                    accountId = ACCOUNT_ID
                )
            }

        assertEquals(
            ResolvedIncidentContext(
                context =
                IncidentContext(incidentId = INCIDENT_ID, currentOpId = NEXT_OP_ID, currentOpLabel = "OP 2차"),
                activeDutyShift = ActiveDutyShift.Unknown,
                operationalPeriodChanged = true
            ),
            resolved
        )
    }

    @Test
    fun storedOpIsKeptWhenServerCurrentOpIsUnknown() = runBlocking {
        val stored =
            IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID, currentDutyShiftId = DUTY_SHIFT_ID)
        val resolver =
            IncidentSessionContextResolver(
                operationalPeriods = { SuriMapApiResponse(statusCode = 503, body = null, errorCode = null) },
                dutyShifts = { SuriMapApiResponse(statusCode = 503, body = null, errorCode = null) }
            )

        val resolved = resolver.resolve(
            currentContext = stored,
            policePhoneId = POLICE_PHONE_ID,
            accountId = ACCOUNT_ID
        )

        assertFalse(resolved.operationalPeriodChanged)
        assertEquals(stored, resolved.context)
    }

    @Test
    fun storedDutyShiftEndedOnServerIsRemoved() = runBlocking {
        val resolver =
            IncidentSessionContextResolver(
                operationalPeriods = { SuriMapApiResponse(statusCode = 503, body = null, errorCode = null) },
                dutyShifts = { SuriMapApiResponse(statusCode = 200, body = """{"items":[]}""", errorCode = null) }
            )

        val resolved = resolver.resolve(
            currentContext =
            IncidentContext(incidentId = INCIDENT_ID, currentOpId = OP_ID, currentDutyShiftId = DUTY_SHIFT_ID),
            policePhoneId = POLICE_PHONE_ID,
            accountId = ACCOUNT_ID
        )

        assertEquals(ActiveDutyShift.None, resolved.activeDutyShift)
        assertNull(resolved.context.currentDutyShiftId)
    }

    private fun incident(currentOpId: String?): AssignedIncidentUiModel = AssignedIncidentUiModel(
        incidentId = INCIDENT_ID,
        currentOpId = currentOpId,
        currentDutyShiftId = null,
        title = "광주 무등산 실종 신고",
        summary = "상태 OPEN",
        packageStatus = IncidentPackageStatus.NotInstalled
    )

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val OP_ID = opIdFixture("precinct-001-op1")
        val NEXT_OP_ID = opIdFixture("precinct-001-op2")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-car-01")
        const val ACCOUNT_ID = "11111111-1111-1111-1111-111111110005"
        val DUTY_SHIFT_ID = dutyShiftIdFixture("precinct-op1-001")
    }
}
