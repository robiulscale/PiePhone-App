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
import org.json.JSONObject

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
        val SAVED_BALANCES_JSON = stringPreferencesKey("saved_balances_json")
        val DEVICE_INSTALL_ID = stringPreferencesKey("device_install_id")
        val PRO_LICENSE_KEY = stringPreferencesKey("pro_license_key")
    }

    val settingsFlow: Flow<SoftphoneSettings> = context.settingsDataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val theme = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.SYSTEM)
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
                    ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
                }.getOrDefault(ThemeMode.SYSTEM),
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

    val savedBalancesFlow: Flow<Map<Long, String>> = context.settingsDataStore.data.map { prefs ->
        parseBalancesJson(prefs[Keys.SAVED_BALANCES_JSON])
    }

    val proLicenseKeyFlow: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.PRO_LICENSE_KEY].orEmpty()
    }

    suspend fun getOrCreateDeviceInstallId(): String {
        var resolved = ""
        context.settingsDataStore.edit { prefs ->
            val existing = prefs[Keys.DEVICE_INSTALL_ID]?.trim().orEmpty()
            if (existing.length >= 8) {
                resolved = existing
            } else {
                val created = "DEV-${java.util.UUID.randomUUID().toString().replace("-", "").take(20).uppercase()}"
                prefs[Keys.DEVICE_INSTALL_ID] = created
                resolved = created
            }
        }
        return resolved
    }

    suspend fun saveProLicenseKey(key: String) {
        val clean = key.trim().uppercase()
        if (clean.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.PRO_LICENSE_KEY] = clean
        }
    }

    suspend fun clearProLicenseKey() {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(Keys.PRO_LICENSE_KEY)
        }
    }

    suspend fun saveAccountBalance(accountId: Long, balanceText: String) {
        val clean = balanceText.trim()
        if (clean.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val current = parseBalancesJson(prefs[Keys.SAVED_BALANCES_JSON]).toMutableMap()
            current[accountId] = clean
            val json = JSONObject()
            current.forEach { (id, value) -> json.put(id.toString(), value) }
            prefs[Keys.SAVED_BALANCES_JSON] = json.toString()
        }
    }

    private fun parseBalancesJson(raw: String?): Map<Long, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val id = key.toLongOrNull() ?: continue
                    val value = json.optString(key).trim()
                    if (value.isNotBlank()) put(id, value)
                }
            }
        }.getOrDefault(emptyMap())
    }
}
