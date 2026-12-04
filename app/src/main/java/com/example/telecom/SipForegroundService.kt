package com.example.telecom

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class SipForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                clearIncomingNotification(this)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_INCOMING_CALL -> {
                val caller = intent.getStringExtra(EXTRA_CALLER) ?: "Unknown Caller"
                val account = intent.getStringExtra(EXTRA_ACCOUNT) ?: "SIP"
                val notification = buildIncomingCallNotification(this, caller, account)
                startWithType(INCOMING_NOTIFICATION_ID, notification, includeMic = false)
            }
            else -> {
                clearIncomingNotification(this)
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Pi Phone Ready"
                val body = intent?.getStringExtra(EXTRA_BODY) ?: "Listening for incoming SIP calls"
                val notification = buildOngoingNotification(this, title, body)
                val isCallActive = title.startsWith("Call:")
                startWithType(ONGOING_NOTIFICATION_ID, notification, includeMic = isCallActive)
            }
        }
        return START_STICKY
    }

    private fun startWithType(id: Int, notification: Notification, includeMic: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val hasMicPerm = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val fgsType = if (includeMic && hasMicPerm) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            }
            runCatching {
                startForeground(id, notification, fgsType)
            }.onFailure {
                runCatching {
                    startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
                }
            }
        } else {
            startForeground(id, notification)
        }
    }

    companion object {
        private const val LEGACY_CHANNEL_ONGOING = "mysoftphone_sip_ongoing"
        private const val LEGACY_CHANNEL_INCOMING = "mysoftphone_sip_incoming"

        const val CHANNEL_ONGOING = "piphone_sip_status_v2"
        const val CHANNEL_INCOMING = "piphone_sip_incoming_v2"
        const val ONGOING_NOTIFICATION_ID = 4101
        const val INCOMING_NOTIFICATION_ID = 4102

        const val ACTION_START_OR_UPDATE = "com.example.telecom.ACTION_START_OR_UPDATE"
        const val ACTION_INCOMING_CALL = "com.example.telecom.ACTION_INCOMING_CALL"
        const val ACTION_STOP = "com.example.telecom.ACTION_STOP"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_BODY = "extra_body"
        const val EXTRA_CALLER = "extra_caller"
        const val EXTRA_ACCOUNT = "extra_account"

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // Remove legacy channels whose showBadge defaulted to true on earlier installs
            runCatching { mgr.deleteNotificationChannel(LEGACY_CHANNEL_ONGOING) }
            runCatching { mgr.deleteNotificationChannel(LEGACY_CHANNEL_INCOMING) }

            val ongoing = NotificationChannel(
                CHANNEL_ONGOING,
                "SIP Registration & Active Calls",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps SIP signaling and active voice calls running in the background"
                setShowBadge(false)
            }
            val incoming = NotificationChannel(
                CHANNEL_INCOMING,
                "Incoming SIP Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts for incoming VoIP calls"
                enableVibration(true)
                setShowBadge(false)
            }
            mgr.createNotificationChannel(ongoing)
            mgr.createNotificationChannel(incoming)
        }

        fun buildOngoingNotification(context: Context, title: String, body: String): Notification {
            ensureChannels(context)
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                100,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(context, CHANNEL_ONGOING)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setOngoing(true)
                .setNumber(0)
                .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setContentIntent(pi)
                .build()
        }

        fun buildIncomingCallNotification(context: Context, caller: String, account: String): Notification {
            ensureChannels(context)
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val pi = PendingIntent.getActivity(
                context,
                101,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(context, CHANNEL_INCOMING)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Incoming Call")
                .setContentText("$caller via $account")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setNumber(0)
                .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
        }

        fun clearIncomingNotification(context: Context) {
            runCatching {
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                mgr.cancel(INCOMING_NOTIFICATION_ID)
            }
        }

        fun startOrUpdate(context: Context, title: String, body: String) {
            val intent = Intent(context, SipForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun notifyIncomingCall(context: Context, caller: String, account: String) {
            val intent = Intent(context, SipForegroundService::class.java).apply {
                action = ACTION_INCOMING_CALL
                putExtra(EXTRA_CALLER, caller)
                putExtra(EXTRA_ACCOUNT, account)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            clearIncomingNotification(context)
            val intent = Intent(context, SipForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
        }
    }
}
