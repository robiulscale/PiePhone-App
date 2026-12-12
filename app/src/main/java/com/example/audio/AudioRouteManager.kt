package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import com.example.core.model.AudioRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/**
 * Manages Android AudioManager focus, communication mode, Bluetooth SCO / communication device,
 * wired headset, speakerphone (loudspeaker), and earpiece routing.
 */
class AudioRouteManager(context: Context) {

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _currentRoute = MutableStateFlow(AudioRoute.EARPIECE)
    val currentRoute: StateFlow<AudioRoute> = _currentRoute.asStateFlow()

    private val _availableRoutes = MutableStateFlow(listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER))
    val availableRoutes: StateFlow<List<AudioRoute>> = _availableRoutes.asStateFlow()

    private val _preferredDevice = MutableStateFlow<AudioDeviceInfo?>(null)
    val preferredDevice: StateFlow<AudioDeviceInfo?> = _preferredDevice.asStateFlow()

    private var focusRequest: AudioFocusRequest? = null
    private val callbackExecutor = Executors.newSingleThreadExecutor()
    private var commDeviceListener: Any? = null

    @Volatile
    private var inCallSessionActive: Boolean = false

    @Volatile
    private var expectedCallMuted: Boolean = false

    @Suppress("DEPRECATION")
    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        if (!inCallSessionActive) return@OnAudioFocusChangeListener
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK -> {
                ensureCommunicationAudioActive(expectedCallMuted)
                reapplyCurrentRoute()
            }
        }
    }

    fun startCallAudioSession(preferSpeaker: Boolean = false) {
        inCallSessionActive = true
        expectedCallMuted = false
        requestAudioFocus()
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        runCatching { audioManager.isMicrophoneMute = false }
        runCatching {
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
            if (currentVol == 0) {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
                if (maxVol > 0) {
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_VOICE_CALL,
                        (maxVol / 2).coerceAtLeast(1),
                        0
                    )
                }
            }
        }
        registerCommDeviceListenerIfNeeded()
        refreshAvailableRoutes()
        val initialRoute = when {
            availableRoutes.value.contains(AudioRoute.BLUETOOTH) -> AudioRoute.BLUETOOTH
            availableRoutes.value.contains(AudioRoute.WIRED_HEADSET) -> AudioRoute.WIRED_HEADSET
            preferSpeaker -> AudioRoute.SPEAKER
            else -> AudioRoute.EARPIECE
        }
        setAudioRoute(initialRoute)
    }

    fun ensureCommunicationAudioActive(expectedMuted: Boolean) {
        if (!inCallSessionActive) return
        expectedCallMuted = expectedMuted
        var restored = false
        if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
            runCatching { audioManager.mode = AudioManager.MODE_IN_COMMUNICATION }
            restored = true
        }
        if (!expectedMuted && runCatching { audioManager.isMicrophoneMute }.getOrDefault(false)) {
            runCatching { audioManager.isMicrophoneMute = false }
            restored = true
        }
        if (restored) {
            requestAudioFocus()
            reapplyCurrentRoute()
        }
    }

    fun endCallAudioSession() {
        inCallSessionActive = false
        expectedCallMuted = false
        unregisterCommDeviceListener()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = AudioManager.MODE_NORMAL
            abandonAudioFocus()
        }
        _preferredDevice.value = null
        _currentRoute.value = AudioRoute.EARPIECE
    }

    fun refreshAvailableRoutes() {
        val routes = mutableListOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val hasWired = devices.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        val hasBt = devices.any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
        if (hasWired) routes.add(AudioRoute.WIRED_HEADSET)
        if (hasBt) routes.add(AudioRoute.BLUETOOTH)
        _availableRoutes.value = routes
    }

    fun toggleSpeakerphone() {
        val next = if (_currentRoute.value == AudioRoute.SPEAKER) {
            refreshAvailableRoutes()
            when {
                _availableRoutes.value.contains(AudioRoute.BLUETOOTH) -> AudioRoute.BLUETOOTH
                _availableRoutes.value.contains(AudioRoute.WIRED_HEADSET) -> AudioRoute.WIRED_HEADSET
                else -> AudioRoute.EARPIECE
            }
        } else {
            AudioRoute.SPEAKER
        }
        setAudioRoute(next)
    }

    fun reapplyCurrentRoute() {
        setAudioRoute(_currentRoute.value)
    }

    fun setAudioRoute(route: AudioRoute) {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        if (!expectedCallMuted) {
            runCatching { audioManager.isMicrophoneMute = false }
        }
        refreshAvailableRoutes()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val commDevices = audioManager.availableCommunicationDevices
            val commMatch = matchDevice(commDevices, route)
            val matching = commMatch ?: findDeviceForRoute(route)
            _preferredDevice.value = matching
            var applied = false
            if (matching != null) {
                applied = runCatching { audioManager.setCommunicationDevice(matching) }.getOrDefault(false)
            }
            if (!applied) {
                if (route == AudioRoute.EARPIECE) {
                    runCatching { audioManager.clearCommunicationDevice() }
                }
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = (route == AudioRoute.SPEAKER)
            }
        } else {
            val outputDevice = findDeviceForRoute(route)
            _preferredDevice.value = outputDevice
            @Suppress("DEPRECATION")
            when (route) {
                AudioRoute.BLUETOOTH -> {
                    audioManager.isSpeakerphoneOn = false
                    audioManager.startBluetoothSco()
                    audioManager.isBluetoothScoOn = true
                }
                AudioRoute.SPEAKER -> {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = true
                }
                AudioRoute.WIRED_HEADSET, AudioRoute.EARPIECE -> {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = false
                }
            }
        }
        _currentRoute.value = route
    }

    private fun findDeviceForRoute(route: AudioRoute): AudioDeviceInfo? {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        return matchDevice(outputs, route)
    }

    private fun matchDevice(devices: List<AudioDeviceInfo>, route: AudioRoute): AudioDeviceInfo? {
        return when (route) {
            AudioRoute.SPEAKER -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            AudioRoute.EARPIECE -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            AudioRoute.BLUETOOTH -> devices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            AudioRoute.WIRED_HEADSET -> devices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
        }
    }

    private fun registerCommDeviceListenerIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || commDeviceListener != null) return
        runCatching {
            val listener = AudioManager.OnCommunicationDeviceChangedListener { device ->
                if (device == null) return@OnCommunicationDeviceChangedListener
                val mapped = when (device.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.SPEAKER
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute.EARPIECE
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> AudioRoute.BLUETOOTH
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> AudioRoute.WIRED_HEADSET
                    else -> null
                }
                if (mapped != null) {
                    _currentRoute.value = mapped
                    _preferredDevice.value = device
                }
            }
            audioManager.addOnCommunicationDeviceChangedListener(callbackExecutor, listener)
            commDeviceListener = listener
        }
    }

    private fun unregisterCommDeviceListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val listener = commDeviceListener as? AudioManager.OnCommunicationDeviceChangedListener ?: return
        runCatching {
            audioManager.removeOnCommunicationDeviceChangedListener(listener)
        }
        commDeviceListener = null
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_VOICE_CALL,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            )
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
    }
}
