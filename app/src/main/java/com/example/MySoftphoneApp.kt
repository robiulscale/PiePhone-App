package com.example

import android.app.Application
import android.net.ConnectivityManager
import com.example.audio.AudioRouteManager
import com.example.audio.DtmfTonePlayer
import com.example.audio.IncomingRingtonePlayer
import com.example.core.security.KeystoreSecretStore
import com.example.data.database.SettingsDataStore
import com.example.data.database.SoftphoneDatabase
import com.example.data.repositories.SoftphoneRepository
import com.example.push.PushGatewayClient
import com.example.remote.BroadcastNotificationHelper
import com.example.remote.InAppUpdateManager
import com.example.remote.RemoteControlRepository
import com.example.remote.resolveFirestoreDatabaseId
import com.example.sip.KotlinSipEngine
import com.example.sip.SipEngine
import com.example.telecom.MissedCallNotificationHelper
import com.example.telecom.SimCallManager
import com.example.telecom.SipForegroundService
import com.example.telecom.SoftphoneConnectionService
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

class MySoftphoneApp : Application() {

    lateinit var repository: SoftphoneRepository
        private set
    lateinit var sipEngine: SipEngine
        private set
    lateinit var audioRouteManager: AudioRouteManager
        private set
    lateinit var dtmfTonePlayer: DtmfTonePlayer
        private set
    lateinit var incomingRingtonePlayer: IncomingRingtonePlayer
        private set
    lateinit var pushGatewayClient: PushGatewayClient
        private set
    lateinit var simCallManager: SimCallManager
        private set
    lateinit var analytics: com.example.analytics.AppAnalytics
        private set
    lateinit var inAppUpdateManager: InAppUpdateManager
        private set

    var remoteControlRepository: RemoteControlRepository? = null
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        val connectivityManager = getSystemService(ConnectivityManager::class.java)
        sipEngine = KotlinSipEngine(activeNetworkProvider = { connectivityManager?.activeNetwork })
        audioRouteManager = AudioRouteManager(this)
        dtmfTonePlayer = DtmfTonePlayer()
        incomingRingtonePlayer = IncomingRingtonePlayer(this)
        pushGatewayClient = PushGatewayClient()
        simCallManager = SimCallManager(this)

        SipForegroundService.ensureChannels(this)
        MissedCallNotificationHelper.ensureChannel(this)
        MissedCallNotificationHelper.syncFromPrefs(this)
        BroadcastNotificationHelper.ensureChannel(this)
        inAppUpdateManager = InAppUpdateManager(this)
        SoftphoneConnectionService.registerPhoneAccount(this)

        initRemoteControlSync()
    }

    private fun initRemoteControlSync() {
        val repo = runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
            val databaseId = resolveFirestoreDatabaseId(this) ?: return
            val db = FirebaseFirestore.getInstance(databaseId)
            RemoteControlRepository(db)
        }.getOrNull() ?: return

        remoteControlRepository = repo

        appScope.launch {
            repo.observeGlobalConfig()
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                }
                .collect { config ->
                    if (config != null) {
                        BroadcastNotificationHelper.notifyConfigUpdatesIfNeeded(this@MySoftphoneApp, config)
                    }
                }
        }

        appScope.launch {
            repo.observePublishedNotices()
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                }
                .collect { notices ->
                    BroadcastNotificationHelper.notifyNewBroadcastsIfNeeded(this@MySoftphoneApp, notices)
                }
        }
    }

    override fun onTerminate() {
        appScope.cancel()
        incomingRingtonePlayer.stop()
        dtmfTonePlayer.release()
        sipEngine.shutdown()
        super.onTerminate()
    }
}
