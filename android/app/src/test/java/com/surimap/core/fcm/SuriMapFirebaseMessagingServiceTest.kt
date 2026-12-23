package com.surimap.core.fcm

import com.surimap.SuriMapApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SuriMapFirebaseMessagingServiceTest {
    @Test
    fun deletedMessagesAreSignaledOnce() {
        val application = RuntimeEnvironment.getApplication() as SuriMapApplication
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        var signals = 0
        scope.launch { application.fcmMessagesDeleted.collect { signals += 1 } }

        Robolectric.buildService(SuriMapFirebaseMessagingService::class.java).get().onDeletedMessages()

        assertEquals(1, signals)
        scope.cancel()
    }
}
