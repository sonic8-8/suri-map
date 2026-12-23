package com.surimap.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

// 끊겼던 연결이 돌아올 때마다 한 번 알린다. 처음부터 연결돼 있거나 Wi-Fi와 LTE 사이를 끊김 없이 옮기면 알리지 않는다.
fun Context.connectionRestored(): Flow<Unit> = callbackFlow {
    val connectivity = getSystemService(ConnectivityManager::class.java)
    var disconnected = connectivity.activeNetwork == null
    val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (disconnected) {
                    disconnected = false
                    trySend(Unit)
                }
            }

            override fun onLost(network: Network) {
                disconnected = true
            }
        }
    connectivity.registerDefaultNetworkCallback(callback)
    awaitClose { connectivity.unregisterNetworkCallback(callback) }
}
