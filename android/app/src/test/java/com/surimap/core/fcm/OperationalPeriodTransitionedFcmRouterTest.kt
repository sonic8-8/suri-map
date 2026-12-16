package com.surimap.core.fcm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OperationalPeriodTransitionedFcmRouterTest {

    @Test
    fun opTransitionedDataMessageCreatesPayloadWithNextOperationalPeriod() {
        val payload =
            OperationalPeriodTransitionedFcmRouter.payload(
                mapOf(
                    "type" to "OP_TRANSITIONED",
                    "incidentId" to INCIDENT_ID,
                    "opId" to NEXT_OP_ID,
                    "fromOpId" to PREVIOUS_OP_ID
                )
            )

        assertEquals(OperationalPeriodTransitionedFcmPayload(INCIDENT_ID, NEXT_OP_ID, PREVIOUS_OP_ID), payload)
    }

    @Test
    fun messageWithoutPreviousOperationalPeriodHasNullFromOpId() {
        val payload =
            OperationalPeriodTransitionedFcmRouter.payload(
                mapOf("type" to "OP_TRANSITIONED", "incidentId" to INCIDENT_ID, "opId" to NEXT_OP_ID)
            )

        assertEquals(OperationalPeriodTransitionedFcmPayload(INCIDENT_ID, NEXT_OP_ID, null), payload)
    }

    @Test
    fun opTransitionedRequiresIncidentAndOperationalPeriod() {
        assertNull(
            OperationalPeriodTransitionedFcmRouter.payload(
                mapOf("type" to "OP_TRANSITIONED", "incidentId" to INCIDENT_ID)
            )
        )
        assertNull(
            OperationalPeriodTransitionedFcmRouter.payload(
                mapOf("type" to "OP_TRANSITIONED", "opId" to NEXT_OP_ID)
            )
        )
    }

    @Test
    fun otherMessageDoesNotCreatePayload() {
        assertNull(
            OperationalPeriodTransitionedFcmRouter.payload(
                mapOf("type" to "INCIDENT_CLOSED", "incidentId" to INCIDENT_ID, "opId" to NEXT_OP_ID)
            )
        )
    }

    private companion object {
        const val INCIDENT_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa7101"
        const val PREVIOUS_OP_ID = "88888888-8888-8888-8888-888888887101"
        const val NEXT_OP_ID = "88888888-8888-8888-8888-888888887102"
    }
}
