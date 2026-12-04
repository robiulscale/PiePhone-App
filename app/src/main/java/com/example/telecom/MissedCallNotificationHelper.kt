package com.example.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object MissedCallNotificationHelper {

    const val CHANNEL_MISSED_CALLS = "piphone_missed_calls"
    const val MISSED_CALL_NOTIFICATION_ID = 8101
    const val EXTRA_OPEN_RECENTS = "extra_open_recents"

    private const val PREFS_NAME = "piphone_missed_call_prefs"
    private const val KEY_UNREAD_COUNT = "unread_missed_count"
    private const val KEY_LAST_CALLER = "last_missed_caller"

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    fun syncFromPrefs(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val count = prefs.getInt(KEY_UNREAD_COUNT, 0).coerceAtLeast(0)
        _unreadCount.value = count
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_MISSED_CALLS,
            "Missed Calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts and icon badge when a call is missed"
            enableVibration(true)
            setShowBadge(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun notifyMissedCall(context: Context, callerDisplay: String, accountLabel: String) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextCount = (prefs.getInt(KEY_UNREAD_COUNT, 0) + 1).coerceAtLeast(1)
        val cleanCaller = callerDisplay.trim().ifBlank { "Unknown Caller" }
        prefs.edit()
            .putInt(KEY_UNREAD_COUNT, nextCount)
            .putString(KEY_LAST_CALLER, cleanCaller)
            .apply()
        _unreadCount.value = nextCount

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel(appCtx)

        val openRecentsIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_RECENTS, true)
        }
        val pi = PendingIntent.getActivity(
            appCtx,
            MISSED_CALL_NOTIFICATION_ID,
            openRecentsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (nextCount > 1) {
            "$nextCount Missed Calls"
        } else {
            "Missed Call"
        }
        val body = if (nextCount > 1) {
            "Latest from $cleanCaller ($accountLabel)"
        } else {
            "$cleanCaller ($accountLabel)"
        }

        val notification = NotificationCompat.Builder(appCtx, CHANNEL_MISSED_CALLS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setNumber(nextCount)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(MISSED_CALL_NOTIFICATION_ID, notification)
        }
    }

    /**
     * Dismisses system-tray missed call notifications (which clears the home-screen launcher badge)
     * when the user checks the app or opens Recents.
     */
    @SuppressLint("MissingPermission")
    fun clearLauncherBadgeNotifications(context: Context, resetInAppCounter: Boolean) {
        val appCtx = context.applicationContext
        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(MISSED_CALL_NOTIFICATION_ID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                nm.activeNotifications.orEmpty().forEach { sbn ->
                    if (sbn.notification?.channelId == CHANNEL_MISSED_CALLS) {
                        nm.cancel(sbn.tag, sbn.id)
                    }
                }
            }
        }
        runCatching {
            val tm = appCtx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (tm != null && tm.defaultDialerPackage == appCtx.packageName) {
                @Suppress("DEPRECATION")
                tm.cancelMissedCallsNotification()
            }
        }
        if (resetInAppCounter) {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_UNREAD_COUNT, 0)
                .apply()
            _unreadCount.value = 0
        }
    }
}
