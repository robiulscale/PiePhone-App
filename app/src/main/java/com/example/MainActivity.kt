package com.example

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.core.model.CallState
import com.example.remote.BroadcastNotificationHelper
import com.example.telecom.MissedCallNotificationHelper
import com.example.telecom.SipForegroundService
import com.example.ui.MySoftphoneRoot
import com.example.ui.SoftphoneViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: SoftphoneViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val myApp = application as MySoftphoneApp
        val initialCall = myApp.sipEngine.activeCall.value ?: myApp.simCallManager.activeSimCall.value
        val initialShowOverLock = initialCall != null &&
            initialCall.state != CallState.ENDED &&
            initialCall.state != CallState.IDLE
        updateLockScreenFlags(initialShowOverLock)

        enableEdgeToEdge()
        handleDialIntent(intent)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.activeCall.collect { call ->
                    val hasCall = call != null &&
                        call.state != CallState.ENDED &&
                        call.state != CallState.IDLE
                    updateLockScreenFlags(hasCall)
                }
            }
        }

        setContent {
            MySoftphoneRoot(viewModel = viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDialIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
            viewModel.activeCall.value?.let { !it.isSimCall && it.state == CallState.RINGING_INCOMING } == true
        ) {
            viewModel.silenceIncomingRingtone()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun updateLockScreenFlags(showOverLockScreen: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(showOverLockScreen)
            setTurnScreenOn(showOverLockScreen)
        } else {
            @Suppress("DEPRECATION")
            val lockFlags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (showOverLockScreen) {
                window.addFlags(lockFlags)
            } else {
                window.clearFlags(lockFlags)
            }
        }
    }

    private fun handleDialIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(SipForegroundService.EXTRA_ANSWER_SIP_CALL, false) == true) {
            intent.removeExtra(SipForegroundService.EXTRA_ANSWER_SIP_CALL)
            viewModel.answerIncomingCall(isVideo = false)
        }
        if (intent?.getBooleanExtra(MissedCallNotificationHelper.EXTRA_OPEN_RECENTS, false) == true) {
            intent.removeExtra(MissedCallNotificationHelper.EXTRA_OPEN_RECENTS)
            viewModel.requestOpenRecents()
            viewModel.onRecentsViewed()
        }
        if (intent?.getBooleanExtra(BroadcastNotificationHelper.EXTRA_START_IN_APP_UPDATE, false) == true) {
            val directUrl = intent.getStringExtra(BroadcastNotificationHelper.EXTRA_IN_APP_UPDATE_URL)
            intent.removeExtra(BroadcastNotificationHelper.EXTRA_START_IN_APP_UPDATE)
            intent.removeExtra(BroadcastNotificationHelper.EXTRA_IN_APP_UPDATE_URL)
            viewModel.requestInAppUpdateFromNotification(directUrl)
        }
        val data = intent?.data ?: return
        if (data.scheme.equals("tel", ignoreCase = true)) {
            val number = data.schemeSpecificPart.orEmpty().trim()
            if (number.isNotBlank()) {
                viewModel.setDialInput(number)
            }
        }
    }
}
