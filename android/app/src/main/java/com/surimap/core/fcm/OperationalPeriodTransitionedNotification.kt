package com.surimap.core.fcm

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.surimap.MainActivity
import com.surimap.R

data class OperationalPeriodTransitionedFcmPayload(
    val incidentId: String,
    val opId: String,
    val fromOpId: String?
)

object OperationalPeriodTransitionedFcmRouter {
    fun payload(data: Map<String, String>): OperationalPeriodTransitionedFcmPayload? {
        val eventType = data["type"] ?: data["eventType"] ?: return null
        if (eventType != "OP_TRANSITIONED") {
            return null
        }
        val incidentId = data["incidentId"]?.takeIf(String::isNotBlank) ?: return null
        val opId = data["opId"]?.takeIf(String::isNotBlank) ?: return null
        return OperationalPeriodTransitionedFcmPayload(
            incidentId = incidentId,
            opId = opId,
            fromOpId = data["fromOpId"]?.takeIf(String::isNotBlank)
        )
    }
}

object OperationalPeriodTransitionedSignal {
    const val Action: String = "com.surimap.OP_TRANSITIONED"
    const val ExtraIncidentId: String = "incidentId"
    const val ExtraOpId: String = "opId"
    const val ExtraFromOpId: String = "fromOpId"

    fun intent(packageName: String, payload: OperationalPeriodTransitionedFcmPayload): Intent =
        Intent(Action)
            .setPackage(packageName)
            .putExtra(ExtraIncidentId, payload.incidentId)
            .putExtra(ExtraOpId, payload.opId)
            .putExtra(ExtraFromOpId, payload.fromOpId)
}

// 화면을 꺼 두었어도 수색 차수가 바뀐 것을 알 수 있도록 시스템 알림을 띄운다.
object OperationalPeriodTransitionedNotification {
    private const val ChannelId = "operational_period_transitioned"
    private const val NotificationId = 11204

    // 앱 안에서 새 수색 차수로 옮긴 경우의 시스템 알림 조건이다. 앱이 화면 앞에 있으면 앱 안 안내만 나온다.
    fun shouldShowAfterMove(moved: Boolean, appResumed: Boolean): Boolean = moved && !appResumed

    // opId는 새 수색 차수 ID다. 알림 태그로 쓰여 수색 차수 전환마다 다른 알림이 된다.
    fun show(context: Context, opId: String?) {
        if (!context.canPostNotifications()) {
            return
        }
        ensureChannel(context)
        showNotification(context, opId)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(ChannelId) != null) {
            return
        }
        manager.createNotificationChannel(
            NotificationChannel(
                ChannelId,
                context.getString(R.string.notification_operational_period_transitioned_channel),
                NotificationManager.IMPORTANCE_HIGH
            )
        )
    }

    @SuppressLint("MissingPermission")
    private fun showNotification(context: Context, opId: String?) {
        val openAppIntent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                NotificationId,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        val notification =
            NotificationCompat.Builder(context, ChannelId)
                .setSmallIcon(R.drawable.ic_stat_suri_assignment)
                .setContentTitle(context.getString(R.string.notification_operational_period_transitioned_title))
                .setAutoCancel(true)
                // 같은 전환의 알림이 FCM 처리와 앱 안 처리에서 한 번씩 올라가도 소리와 진동은 한 번만 난다.
                // 다른 전환의 알림은 태그가 달라 다른 알림으로 올라간다. 그래서 소리와 진동이 다시 난다.
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()

        NotificationManagerCompat.from(context).notify(opId, NotificationId, notification)
    }

    private fun Context.canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
}
