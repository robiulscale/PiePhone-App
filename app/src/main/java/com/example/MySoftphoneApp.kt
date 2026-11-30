package com.example

import android.app.Application
import com.example.audio.AudioRouteManager
import com.example.audio.DtmfTonePlayer
import com.example.core.security.KeystoreSecretStore
import com.example.data.database.SettingsDataStore
import com.example.data.database.SoftphoneDatabase
import com.example.data.repositories.SoftphoneRepository
import com.example.push.PushGatewayClient
import com.example.sip.KotlinSipEngine
import com.example.sip.SipEngine
import com.example.telecom.SimCallManager
import com.example.telecom.SipForegroundService
import com.example.telecom.SoftphoneConnectionService

class MySoftphoneApp : Application() {

    lateinit var repository: SoftphoneRepository
        private set
    lateinit var sipEngine: SipEngine
        private set
    lateinit var audioRouteManager: AudioRouteManager
        private set
    lateinit var dtmfTonePlayer: DtmfTonePlayer
        private set
    lateinit var pushGatewayClient: PushGatewayClient
        private set
    lateinit var simCallManager: SimCallManager
        private set
    lateinit var analytics: com.example.analytics.AppAnalytics
        private set

    override fun onCreate() {
        super.onCreate()
        analytics = com.example.analytics.AppAnalytics(this).apply {
            logAppOpen()
        }
        val database = SoftphoneDatabase.getInstance(this)
        val secretStore = KeystoreSecretStore(this)
        val settingsDataStore = SettingsDataStore(this)
        repository = SoftphoneRepository(
            context = this,
            dao = database.softphoneDao(),
            secretStore = secretStore,
            settingsDataStore = settingsDataStore
        )
        sipEngine = KotlinSipEngine()
        audioRouteManager = AudioRouteManager(this)
        dtmfTonePlayer = DtmfTonePlayer()
        pushGatewayClient = PushGatewayClient()
        simCallManager = SimCallManager(this)

        SipForegroundService.ensureChannels(this)
        SoftphoneConnectionService.registerPhoneAccount(this)
    }

    override fun onTerminate() {
        dtmfTonePlayer.release()
        sipEngine.shutdown()
        super.onTerminate()
    }
}
