package com.example.telecom

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.example.MainActivity
import com.example.MySoftphoneApp

class SoftphoneInCallService : InCallService() {

    private val simCallManager: SimCallManager
        get() = (application as MySoftphoneApp).simCallManager

    override fun onCreate() {
        super.onCreate()
        simCallManager.attachInCallService(this)
    }

    override fun onDestroy() {
        simCallManager.detachInCallService(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        simCallManager.onTelecomCallAdded(call)
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        runCatching { startActivity(launchIntent) }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        simCallManager.onTelecomCallRemoved(call)
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        @Suppress("DEPRECATION")
        super.onCallAudioStateChanged(audioState)
        simCallManager.onAudioStateChanged(audioState)
    }
}
