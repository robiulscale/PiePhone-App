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
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.MySoftphoneApp
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SipForegroundService : Service() {

    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onDestroy() {
        releaseCallLocks()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseCallLocks()
                clearIncomingNotification(this)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DECLINE_SIP_CALL -> {
                val app = application as? MySoftphoneApp
                app?.incomingRingtonePlayer?.stop()
                val activeSip = app?.sipEngine?.activeCall?.value
                if (activeSip != null && !activeSip.isSimCall) {
                    serviceScope.launch {
                        runCatching { app.sipEngine.rejectCall(activeSip.callId) }
                    }
                }
                clearIncomingNotification(this)
                releaseCallLocks()
                val notification = buildOngoingNotification(
                    this,
                    "Pi Phone Ready",
                    "Listening for incoming SIP calls"
                )
                startWithType(ONGOING_NOTIFICATION_ID, notification, includeMic = false)
            }
            ACTION_INCOMING_CALL -> {
                val caller = intent.getStringExtra(EXTRA_CALLER) ?: "Unknown Caller"
                val account = intent.getStringExtra(EXTRA_ACCOUNT) ?: "SIP"
                val isSipIncoming = !account.equals("SIM", ignoreCase = true)
                if (isSipIncoming) {
                    acquireCallLocks()
                }
                val notification = buildIncomingCallNotification(this, caller, account)
                startWithType(INCOMING_NOTIFICATION_ID, notification, includeMic = false)
            }
            else -> {
                clearIncomingNotification(this)
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Pi Phone Ready"
                val body = intent?.getStringExtra(EXTRA_BODY) ?: "Listening for incoming SIP calls"
                val isCallActive = intent?.getBooleanExtra(EXTRA_IS_ACTIVE_CALL, title.startsWith("Call:"))
                    ?: title.startsWith("Call:")
                if (isCallActive) {
                    acquireCallLocks()
                } else {
                    releaseCallLocks()
                }
                val notification = buildOngoingNotification(this, title, body)
                startWithType(ONGOING_NOTIFICATION_ID, notification, includeMic = isCallActive)
            }
        }
        return START_STICKY
    }

    private fun acquireCallLocks() {
        runCatching {
            val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = cpuWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "PiPhone:ActiveCallWakeLock"
            ).apply {
                setReferenceCounted(false)
                cpuWakeLock = this
            }
            if (!wl.isHeld) {
                // Max safety timeout (4 hours) so it never leaks permanently, renewed on state updates
                wl.acquire(4L * 60L * 60L * 1000L)
            }
        }

        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return@runCatching
            val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            val wfl = wifiLock ?: wm.createWifiLock(lockMode, "PiPhone:ActiveCallWifiLock").apply {
                setReferenceCounted(false)
                wifiLock = this
            }
            if (!wfl.isHeld) {
                wfl.acquire()
            }
        }
    }

    private fun releaseCallLocks() {
        runCatching {
            cpuWakeLock?.let { if (it.isHeld) it.release() }
        }
        runCatching {
            wifiLock?.let { if (it.isHeld) it.release() }
        }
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
        private const val LEGACY_CHANNEL_INCOMING_V2 = "piphone_sip_incoming_v2"

        const val CHANNEL_ONGOING = "piphone_sip_status_v2"
        const val CHANNEL_INCOMING = "piphone_sip_incoming_v3"
        const val ONGOING_NOTIFICATION_ID = 4101
        const val INCOMING_NOTIFICATION_ID = 4102

        const val ACTION_START_OR_UPDATE = "com.example.telecom.ACTION_START_OR_UPDATE"
        const val ACTION_INCOMING_CALL = "com.example.telecom.ACTION_INCOMING_CALL"
        const val ACTION_DECLINE_SIP_CALL = "com.example.telecom.ACTION_DECLINE_SIP_CALL"
        const val ACTION_STOP = "com.example.telecom.ACTION_STOP"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_BODY = "extra_body"
        const val EXTRA_IS_ACTIVE_CALL = "extra_is_active_call"
        const val EXTRA_CALLER = "extra_caller"
        const val EXTRA_ACCOUNT = "extra_account"
        const val EXTRA_ANSWER_SIP_CALL = "extra_answer_sip_call"

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // Remove legacy channels whose showBadge or default notification sound interfered with call ringing
            runCatching { mgr.deleteNotificationChannel(LEGACY_CHANNEL_ONGOING) }
            runCatching { mgr.deleteNotificationChannel(LEGACY_CHANNEL_INCOMING) }
            runCatching { mgr.deleteNotificationChannel(LEGACY_CHANNEL_INCOMING_V2) }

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
                "Incoming Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts for incoming voice and video calls"
                // Telecom handles SIM ringtone/vibration; IncomingRingtonePlayer handles SIP ringtone/vibration
                setSound(null, null)
                enableVibration(false)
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
            val isSipIncoming = !account.equals("SIM", ignoreCase = true)
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                101,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Incoming Call")
                .setContentText("$caller via $account")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setSilent(true)
                .setOngoing(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setNumber(0)
                .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(false)

            if (isSipIncoming) {
                val answerIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_ANSWER_SIP_CALL, true)
                }
                val answerPi = PendingIntent.getActivity(
                    context,
                    102,
                    answerIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val declineIntent = Intent(context, SipForegroundService::class.java).apply {
                    action = ACTION_DECLINE_SIP_CALL
                }
                val declinePi = PendingIntent.getService(
                    context,
                    103,
                    declineIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declinePi)
                builder.addAction(android.R.drawable.ic_menu_call, "Answer", answerPi)
            }
            return builder.build()
        }

        fun clearIncomingNotification(context: Context) {
            runCatching {
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                mgr.cancel(INCOMING_NOTIFICATION_ID)
            }
        }

        fun startOrUpdate(
            context: Context,
            title: String,
            body: String,
            isActiveCall: Boolean = title.startsWith("Call:")
        ) {
            val intent = Intent(context, SipForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
                putExtra(EXTRA_IS_ACTIVE_CALL, isActiveCall)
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
