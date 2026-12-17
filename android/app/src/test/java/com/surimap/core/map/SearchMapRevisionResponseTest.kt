package com.surimap.core.map

import com.surimap.core.network.SuriMapApiResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchMapRevisionResponseTest {
    @Test
    fun serverCurrentOpDifferentFromKnownOpIsReturned() {
        assertEquals("op-2", revisions(currentOpId = "op-2").changedCurrentOpIdOrNull(knownOpId = "op-1"))
    }

    @Test
    fun sameCurrentOpIsNotChanged() {
        assertNull(revisions(currentOpId = "op-1").changedCurrentOpIdOrNull(knownOpId = "op-1"))
    }

    @Test
    fun unknownCurrentOpIsNotChanged() {
        // 서버의 현재 수색 차수나 저장한 수색 차수를 모르면 저장한 수색 차수를 그대로 쓴다.
        assertNull(revisions(currentOpId = null).changedCurrentOpIdOrNull(knownOpId = "op-1"))
        assertNull(SuriMapApiResponse(503, null, null).changedCurrentOpIdOrNull(knownOpId = "op-1"))
        assertNull(revisions(currentOpId = "op-2").changedCurrentOpIdOrNull(knownOpId = null))
    }

    @Test
    fun nullCurrentOpIsNotChanged() {
        // 사건에 현재 수색 차수가 없으면 응답의 currentOpId는 JSON null이다.
        val response =
            SuriMapApiResponse(
                200,
                """{"incidentId":"incident-1","opId":"op-1","currentOpId":null,"sources":[]}""",
                null
            )

        assertNull(response.changedCurrentOpIdOrNull(knownOpId = "op-1"))
    }

    private fun revisions(currentOpId: String?): SuriMapApiResponse {
        val currentOp = currentOpId?.let { ""","currentOpId":"$it"""" }.orEmpty()
        return SuriMapApiResponse(200, """{"incidentId":"incident-1","opId":"op-1"$currentOp,"sources":[]}""", null)
    }
}
