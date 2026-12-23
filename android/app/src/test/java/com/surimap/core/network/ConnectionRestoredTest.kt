package com.surimap.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork

@RunWith(RobolectricTestRunner::class)
class ConnectionRestoredTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val network: Network = ShadowNetwork.newInstance(1)
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private var restored = 0

    @After
    fun cancelScope() = scope.cancel()

    @Test
    fun emitsOncePerRestoredConnection() {
        collect()

        // 이미 연결된 상태에서 등록하면 바로 오는 콜백이다.
        callback().onAvailable(network)
        assertEquals(0, restored)

        callback().onLost(network)
        assertEquals(0, restored)
        callback().onAvailable(network)
        callback().onAvailable(network)
        assertEquals(1, restored)

        callback().onLost(network)
        callback().onAvailable(network)
        assertEquals(2, restored)
    }

    @Test
    fun emitsWhenFirstConnectedAfterStartingOffline() {
        shadowOf(connectivity).setActiveNetworkInfo(null)
        collect()

        callback().onAvailable(network)

        assertEquals(1, restored)
    }

    @Test
    fun unregistersCallbackWhenCollectionStops() {
        collect()
        callback()

        scope.cancel()

        assertTrue(shadowOf(connectivity).networkCallbacks.isEmpty())
    }

    private fun collect() {
        scope.launch { context.connectionRestored().collect { restored += 1 } }
    }

    private fun callback() = shadowOf(connectivity).networkCallbacks.single()
}
