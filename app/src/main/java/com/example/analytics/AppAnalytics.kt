package com.example.analytics

import android.content.Context
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Google Analytics (via Firebase Analytics SDK) wrapper for tracking active users,
 * screen views, and non-PII calling events without blocking offline SIM calls or Robolectric tests.
 */
class AppAnalytics(context: Context) {

    private val appContext = context.applicationContext

    private val analytics: FirebaseAnalytics? = runCatching {
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            FirebaseApp.initializeApp(appContext)
        }
        FirebaseAnalytics.getInstance(appContext).apply {
            setAnalyticsCollectionEnabled(true)
        }
    }.getOrNull()

    val isEnabled: Boolean
        get() = analytics != null

    val hasMeasurementId: Boolean = runCatching {
        val resId = appContext.resources.getIdentifier("ga_trackingId", "string", appContext.packageName)
        resId != 0 && appContext.getString(resId).isNotBlank()
    }.getOrDefault(false)

    fun logAppOpen() {
        runCatching {
            analytics?.logEvent(FirebaseAnalytics.Event.APP_OPEN, Bundle())
        }
    }

    fun logScreenView(screenName: String) {
        runCatching {
            val bundle = Bundle().apply {
                putString(FirebaseAnalytics.Param.SCREEN_NAME, screenName)
                putString(FirebaseAnalytics.Param.SCREEN_CLASS, "MySoftphoneRoot")
            }
            analytics?.logEvent(FirebaseAnalytics.Event.SCREEN_VIEW, bundle)
        }
    }

    fun logCallPlaced(channel: String, isVideo: Boolean) {
        runCatching {
            val bundle = Bundle().apply {
                putString("call_channel", channel)
                putString("call_media", if (isVideo) "video" else "audio")
            }
            analytics?.logEvent("call_placed", bundle)
        }
    }

    fun logSipAccountSaved(transport: String) {
        runCatching {
            val bundle = Bundle().apply {
                putString("sip_transport", transport)
            }
            analytics?.logEvent("sip_account_saved", bundle)
        }
    }
}
