package com.surimap.ui.session

import com.surimap.ui.navigation.IncidentContext
import com.surimap.ui.navigation.PolicePhoneContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SuriMapSessionSnapshotStoreTest {
    private val store = SuriMapSessionSnapshotStore(RuntimeEnvironment.getApplication())

    @Test
    fun storedIncidentMovesToNextOperationalPeriod() {
        store.save(IncidentContext("incident-1", "op-1", currentDutyShiftId = "duty-1"), POLICE_PHONE)

        assertTrue(store.moveToOperationalPeriod("incident-1", "op-2", fromOpId = "op-1"))

        assertEquals(IncidentContext("incident-1", "op-2"), store.load()?.toIncidentContext())
    }

    @Test
    fun activityRecreationKeepsDutyUntilOperationalPeriodChanges() {
        val onDuty = IncidentContext("incident-1", "op-1", currentDutyShiftId = "duty-1", onDuty = true)
        store.save(onDuty, POLICE_PHONE)

        assertEquals(onDuty, store.load()?.toIncidentContext())

        store.moveToOperationalPeriod("incident-1", "op-2", fromOpId = "op-1")

        assertEquals(IncidentContext("incident-1", "op-2"), store.load()?.toIncidentContext())
    }

    @Test
    fun otherIncidentOrSameOperationalPeriodIsNotMoved() {
        // 다른 사건의 수색 차수가 바뀌었거나 이미 새 수색 차수로 넘어갔으면 알림을 띄우지 않는다.
        store.save(IncidentContext("incident-1", "op-2"), POLICE_PHONE)

        assertFalse(store.moveToOperationalPeriod("incident-2", "op-9", fromOpId = "op-8"))
        assertFalse(store.moveToOperationalPeriod("incident-1", "op-2", fromOpId = "op-1"))

        assertEquals(IncidentContext("incident-1", "op-2"), store.load()?.toIncidentContext())
    }

    @Test
    fun lateMessageOfEarlierTransitionDoesNotMoveBackStoredOperationalPeriod() {
        // given: 수색 차수가 두 번 바뀌어 저장한 세션은 이미 3차에 있다.
        store.save(IncidentContext("incident-1", "op-3"), POLICE_PHONE)

        // when: 1차에서 2차로 바뀌었다는 FCM 메시지가 늦게 도착한다.
        val moved = store.moveToOperationalPeriod("incident-1", "op-2", fromOpId = "op-1")

        // then: 저장한 세션은 3차로 남는다.
        assertFalse(moved)
        assertEquals(IncidentContext("incident-1", "op-3"), store.load()?.toIncidentContext())
    }

    private companion object {
        val POLICE_PHONE =
            PolicePhoneContext(
                policePhoneId = "police-phone-1",
                apiBaseUrl = "https://api.example.test",
                tileBaseUrl = "https://api.example.test",
                objectStorageBaseUrl = "https://api.example.test"
            )
    }
}
