package com.example.data.database

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.SoftphoneSettings
import com.example.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "mysoftphone_settings")

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ECHO_CANCELLATION = booleanPreferencesKey("echo_cancellation")
        val NOISE_SUPPRESSION = booleanPreferencesKey("noise_suppression")
        val DEFAULT_SPEAKER_VIDEO = booleanPreferencesKey("default_speaker_video")
        val PREFERRED_AUDIO_CODEC = stringPreferencesKey("preferred_audio_codec")
        val PREFERRED_VIDEO_CODEC = stringPreferencesKey("preferred_video_codec")
        val DEFAULT_STUN_SERVER = stringPreferencesKey("default_stun_server")
        val KEEP_ALIVE_SEC = intPreferencesKey("keep_alive_sec")
        val LOCAL_SIP_PORT = intPreferencesKey("local_sip_port")
        val RECORDING_ENABLED = booleanPreferencesKey("recording_enabled")
        val RECORDING_CONSENT_ACCEPTED = booleanPreferencesKey("recording_consent_accepted")
        val FOREGROUND_SERVICE_ENABLED = booleanPreferencesKey("foreground_service_enabled")
        val PUSH_GATEWAY_URL = stringPreferencesKey("push_gateway_url")
        val PUSH_DEVICE_TOKEN = stringPreferencesKey("push_device_token")
        val REDACT_LOGS = booleanPreferencesKey("redact_logs")
    }

    val settingsFlow: Flow<SoftphoneSettings> = context.settingsDataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
        val theme = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.DARK)
        SoftphoneSettings(
            themeMode = theme,
            echoCancellation = prefs[Keys.ECHO_CANCELLATION] ?: true,
            noiseSuppression = prefs[Keys.NOISE_SUPPRESSION] ?: true,
            defaultSpeakerForVideo = prefs[Keys.DEFAULT_SPEAKER_VIDEO] ?: true,
            preferredAudioCodec = prefs[Keys.PREFERRED_AUDIO_CODEC] ?: "PCMU",
            preferredVideoCodec = prefs[Keys.PREFERRED_VIDEO_CODEC] ?: "VP8",
            defaultStunServer = prefs[Keys.DEFAULT_STUN_SERVER] ?: "stun.l.google.com:19302",
            keepAliveIntervalSec = prefs[Keys.KEEP_ALIVE_SEC] ?: 30,
            localSipPort = prefs[Keys.LOCAL_SIP_PORT] ?: 5060,
            recordingEnabled = prefs[Keys.RECORDING_ENABLED] ?: true,
            recordingConsentAccepted = prefs[Keys.RECORDING_CONSENT_ACCEPTED] ?: false,
            foregroundServiceEnabled = prefs[Keys.FOREGROUND_SERVICE_ENABLED] ?: true,
            pushGatewayUrl = prefs[Keys.PUSH_GATEWAY_URL] ?: "",
            pushDeviceToken = prefs[Keys.PUSH_DEVICE_TOKEN] ?: "",
            redactSensitiveLogs = prefs[Keys.REDACT_LOGS] ?: true
        )
    }

    suspend fun updateSettings(transform: (SoftphoneSettings) -> SoftphoneSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = SoftphoneSettings(
                themeMode = runCatching {
                    ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name)
                }.getOrDefault(ThemeMode.DARK),
                echoCancellation = prefs[Keys.ECHO_CANCELLATION] ?: true,
                noiseSuppression = prefs[Keys.NOISE_SUPPRESSION] ?: true,
                defaultSpeakerForVideo = prefs[Keys.DEFAULT_SPEAKER_VIDEO] ?: true,
                preferredAudioCodec = prefs[Keys.PREFERRED_AUDIO_CODEC] ?: "PCMU",
                preferredVideoCodec = prefs[Keys.PREFERRED_VIDEO_CODEC] ?: "VP8",
                defaultStunServer = prefs[Keys.DEFAULT_STUN_SERVER] ?: "stun.l.google.com:19302",
                keepAliveIntervalSec = prefs[Keys.KEEP_ALIVE_SEC] ?: 30,
                localSipPort = prefs[Keys.LOCAL_SIP_PORT] ?: 5060,
                recordingEnabled = prefs[Keys.RECORDING_ENABLED] ?: true,
                recordingConsentAccepted = prefs[Keys.RECORDING_CONSENT_ACCEPTED] ?: false,
                foregroundServiceEnabled = prefs[Keys.FOREGROUND_SERVICE_ENABLED] ?: true,
                pushGatewayUrl = prefs[Keys.PUSH_GATEWAY_URL] ?: "",
                pushDeviceToken = prefs[Keys.PUSH_DEVICE_TOKEN] ?: "",
                redactSensitiveLogs = prefs[Keys.REDACT_LOGS] ?: true
            )
            val updated = transform(current)
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.ECHO_CANCELLATION] = updated.echoCancellation
            prefs[Keys.NOISE_SUPPRESSION] = updated.noiseSuppression
            prefs[Keys.DEFAULT_SPEAKER_VIDEO] = updated.defaultSpeakerForVideo
            prefs[Keys.PREFERRED_AUDIO_CODEC] = updated.preferredAudioCodec
            prefs[Keys.PREFERRED_VIDEO_CODEC] = updated.preferredVideoCodec
            prefs[Keys.DEFAULT_STUN_SERVER] = updated.defaultStunServer
            prefs[Keys.KEEP_ALIVE_SEC] = updated.keepAliveIntervalSec
            prefs[Keys.LOCAL_SIP_PORT] = updated.localSipPort
            prefs[Keys.RECORDING_ENABLED] = updated.recordingEnabled
            prefs[Keys.RECORDING_CONSENT_ACCEPTED] = updated.recordingConsentAccepted
            prefs[Keys.FOREGROUND_SERVICE_ENABLED] = updated.foregroundServiceEnabled
            prefs[Keys.PUSH_GATEWAY_URL] = updated.pushGatewayUrl
            prefs[Keys.PUSH_DEVICE_TOKEN] = updated.pushDeviceToken
            prefs[Keys.REDACT_LOGS] = updated.redactSensitiveLogs
        }
    }
}
