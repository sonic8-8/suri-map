package com.surimap.core.fcm

import android.Manifest
import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OperationalPeriodTransitionedNotificationTest {

    @Test
    fun movedWhileAppIsNotOnScreenShowsSystemNotification() {
        assertTrue(OperationalPeriodTransitionedNotification.shouldShowAfterMove(moved = true, appResumed = false))
    }

    @Test
    fun movedWhileAppIsOnScreenLeavesOnlyInAppNotice() {
        assertFalse(OperationalPeriodTransitionedNotification.shouldShowAfterMove(moved = true, appResumed = true))
    }

    @Test
    fun notMovedShowsNothing() {
        assertFalse(OperationalPeriodTransitionedNotification.shouldShowAfterMove(moved = false, appResumed = false))
    }

    @Test
    fun differentTransitionsArePostedAsSeparateNotifications() {
        // 앞 전환의 알림이 알림 창에 남아 있어도 다음 전환은 다른 알림이라 소리와 진동이 다시 난다.
        OperationalPeriodTransitionedNotification.show(context(), "op-2")
        OperationalPeriodTransitionedNotification.show(context(), "op-3")

        assertEquals(2, postedNotificationCount())
    }

    @Test
    fun sameTransitionPostedTwiceStaysOneNotification() {
        // 같은 전환의 알림은 FCM 처리와 앱 안 처리에서 한 번씩 올라가도 하나로 남는다.
        OperationalPeriodTransitionedNotification.show(context(), "op-2")
        OperationalPeriodTransitionedNotification.show(context(), "op-2")

        assertEquals(1, postedNotificationCount())
    }

    private fun context() =
        RuntimeEnvironment.getApplication().also {
            shadowOf(it).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        }

    private fun postedNotificationCount(): Int =
        shadowOf(context().getSystemService(NotificationManager::class.java)).size()
}
