package com.example.remote

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

object BroadcastNotificationHelper {

    const val EXTRA_START_IN_APP_UPDATE = "com.example.START_IN_APP_UPDATE"
    const val EXTRA_IN_APP_UPDATE_URL = "com.example.IN_APP_UPDATE_URL"
    private const val CHANNEL_ID = "piphone_updates_notices"
    private const val PREFS_NAME = "piphone_remote_sync_prefs"
    private const val KEY_NOTIFIED_NOTICE_IDS = "notified_notice_ids"
    private const val KEY_LAST_NOTIFIED_VERSION = "last_notified_version_code"
    private const val KEY_LAST_ANNOUNCEMENT_SIG = "last_announcement_sig"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pi Phone Updates & Notices",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "App updates and important notices from Pi Phone"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun notifyNewBroadcastsIfNeeded(context: Context, notices: List<BroadcastNotice>) {
        if (notices.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val seen = prefs.getStringSet(KEY_NOTIFIED_NOTICE_IDS, emptySet()).orEmpty().toMutableSet()
        var changed = false

        for (notice in notices) {
            if (!notice.published || notice.id.isBlank()) continue
            if (seen.add(notice.id)) {
                changed = true
                postNotification(
                    context = context,
                    notificationId = ("notice_" + notice.id).hashCode(),
                    title = notice.title,
                    body = notice.body,
                    actionUrl = notice.actionUrl,
                    actionLabel = notice.actionLabel.ifBlank { "Open" }
                )
            }
        }
        if (changed) {
            prefs.edit().putStringSet(KEY_NOTIFIED_NOTICE_IDS, seen).apply()
        }
    }

    fun notifyConfigUpdatesIfNeeded(context: Context, config: RemoteAppConfig) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val isAdminOrPublisher = RemoteBannerPrefs.isPublisherDevice(context) ||
            runCatching { isAuthorizedAdmin(Firebase.auth.currentUser) }.getOrDefault(false)

        // 1. Version update notification if newer version published (skip on Admin/publisher phone)
        val currentVersionCode = BuildConfig.VERSION_CODE.toLong()
        val lastNotifiedVersion = prefs.getLong(KEY_LAST_NOTIFIED_VERSION, currentVersionCode)
        if (config.latestVersionCode <= currentVersionCode || isAdminOrPublisher) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(8001)
            }
            if (currentVersionCode > lastNotifiedVersion) {
                prefs.edit().putLong(KEY_LAST_NOTIFIED_VERSION, currentVersionCode).apply()
            }
        } else if (config.latestVersionCode > lastNotifiedVersion) {
            val title = config.updateTitle.ifBlank {
                "Pi Phone v${config.latestVersionName} Available"
            }
            val body = config.updateMessage.ifBlank {
                "A new update (${config.latestVersionName}) is ready for Pi Phone."
            }
            postNotification(
                context = context,
                notificationId = 8001,
                title = title,
                body = body,
                actionUrl = config.updateUrl,
                actionLabel = "Update",
                isUpdateNotification = true
            )
            prefs.edit().putLong(KEY_LAST_NOTIFIED_VERSION, config.latestVersionCode).apply()
        }

        // 2. Announcement notification when newly enabled or edited
        if (config.announcementEnabled &&
            (config.announcementTitle.isNotBlank() || config.announcementBody.isNotBlank())
        ) {
            val sig = "${config.announcementTitle}|${config.announcementBody}".hashCode().toString()
            val prevSig = prefs.getString(KEY_LAST_ANNOUNCEMENT_SIG, null)
            if (sig != prevSig) {
                postNotification(
                    context = context,
                    notificationId = 8002,
                    title = config.announcementTitle.ifBlank { "Pi Phone Notice" },
                    body = config.announcementBody,
                    actionUrl = "",
                    actionLabel = config.announcementActionLabel.ifBlank { "Open" }
                )
                prefs.edit().putString(KEY_LAST_ANNOUNCEMENT_SIG, sig).apply()
            }
        }
    }

    private fun postNotification(
        context: Context,
        notificationId: Int,
        title: String,
        body: String,
        actionUrl: String,
        actionLabel: String = "Open",
        isUpdateNotification: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val cleanLabel = actionLabel.ifBlank { "Open" }
        val isDirectUpdateLink = InAppUpdateManager.isDirectInAppUpdateUrl(actionUrl) ||
            cleanLabel.equals("Update", ignoreCase = true)
        val openInAppUpdater = (isUpdateNotification || isDirectUpdateLink) &&
            (actionUrl.startsWith("https://", ignoreCase = true) || actionUrl.startsWith("http://", ignoreCase = true))

        ensureChannel(context)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (openInAppUpdater) {
                putExtra(EXTRA_START_IN_APP_UPDATE, true)
                putExtra(EXTRA_IN_APP_UPDATE_URL, actionUrl)
            }
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notificationId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setNumber(1)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setAutoCancel(true)
            .setContentIntent(contentPending)

        if (openInAppUpdater) {
            val inAppUpdateIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_START_IN_APP_UPDATE, true)
                putExtra(EXTRA_IN_APP_UPDATE_URL, actionUrl)
            }
            val inAppPending = PendingIntent.getActivity(
                context,
                notificationId + 10000,
                inAppUpdateIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, cleanLabel, inAppPending)
        } else if (actionUrl.startsWith("https://") || actionUrl.startsWith("http://")) {
            val urlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(actionUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val urlPending = PendingIntent.getActivity(
                context,
                notificationId + 10000,
                urlIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, cleanLabel, urlPending)
        }

        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(notificationId, builder.build())
        }
    }

    fun clearPresentedNotifications(context: Context) {
        val appCtx = context.applicationContext
        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(8001)
            nm.cancel(8002)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                nm.activeNotifications.orEmpty().forEach { sbn ->
                    if (sbn.notification?.channelId == CHANNEL_ID) {
                        nm.cancel(sbn.tag, sbn.id)
                    }
                }
            }
        }
    }
}
