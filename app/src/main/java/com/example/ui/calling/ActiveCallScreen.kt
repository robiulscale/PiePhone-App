package com.example.ui.calling

import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.DialerSip
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Face3
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.model.ActiveCallSession
import com.example.core.model.AudioRoute
import com.example.core.model.CallState
import com.example.core.model.VoiceChangerPreset
import com.example.ui.components.SimNumberBadge
import com.example.ui.components.formatDurationSeconds
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LiquidGlassBackdrop
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LiquidGlassCircleButton
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.SimOneBlue
import com.example.ui.theme.SimTwoPurple
import com.example.ui.theme.glassBorderBrush
import com.example.ui.theme.glassContainerColor
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveCallScreen(
    call: ActiveCallSession,
    heldCalls: List<ActiveCallSession>,
    currentAudioRoute: AudioRoute,
    availableAudioRoutes: List<AudioRoute>,
    recordingConsentAccepted: Boolean,
    hasCameraPermission: Boolean,
    voiceChangerVisible: Boolean = true,
    onRequestCameraPermission: () -> Unit,
    onAnswerCall: (Boolean) -> Unit,
    onRejectCall: () -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleHold: () -> Unit,
    onToggleSpeakerphone: () -> Unit,
    onSelectAudioRoute: (AudioRoute) -> Unit,
    onSelectVoicePreset: (VoiceChangerPreset) -> Unit = {},
    onSendDtmf: (Char) -> Unit,
    onToggleVideoMute: () -> Unit,
    onToggleCameraFacing: () -> Unit,
    onToggleRecording: () -> Unit,
    onAcceptRecordingConsentAndStart: () -> Unit,
    onBlindTransfer: (String) -> Unit,
    onAttendedTransfer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var elapsedSeconds by remember(call.callId, call.connectedTimeMs) { mutableIntStateOf(0) }
    var showDtmfSheet by remember { mutableStateOf(false) }
    var showAudioSheet by remember { mutableStateOf(false) }
    var showVoiceChangerSheet by remember { mutableStateOf(false) }
    var showTransferDialog by remember { mutableStateOf(false) }

    LaunchedEffect(voiceChangerVisible, call.isSimCall) {
        if (!voiceChangerVisible || call.isSimCall) {
            showVoiceChangerSheet = false
        }
    }

    LaunchedEffect(call.callId, call.connectedTimeMs, call.state) {
        val connectedAt = call.connectedTimeMs
        if (connectedAt != null && (call.state == CallState.CONNECTED || call.state == CallState.ON_HOLD)) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - connectedAt) / 1000L).toInt().coerceAtLeast(0)
                delay(1000L)
            }
        }
    }

    val pulse = rememberInfiniteTransition(label = "call_pulse")
    val recAlpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "rec_alpha"
    )

    val statusText = when {
        call.state == CallState.CONNECTED && call.connectedTimeMs != null ->
            formatDurationSeconds(elapsedSeconds)
        call.state == CallState.ON_HOLD ->
            "On Hold • ${formatDurationSeconds(elapsedSeconds)}"
        else -> call.statusMessage.ifBlank { call.state.label }
    }

    val simSlotNum = remember(call.accountName) {
        if (call.accountName.contains("2")) 2 else 1
    }

    val isDark = LocalIsDarkTheme.current
    val primaryInk = MaterialTheme.colorScheme.onBackground
    val secondaryInk = MaterialTheme.colorScheme.onSurfaceVariant

    LiquidGlassBackdrop(
        modifier = modifier.fillMaxSize(),
        isCallAtmosphere = true
    ) {
        CompositionLocalProvider(LocalContentColor provides primaryInk) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .safeDrawingPadding()
                .align(Alignment.TopCenter)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Status Row: SIM/SIP Badge + Duration + Transfer/REC
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (call.isSimCall) {
                        SimNumberBadge(
                            slotNumber = simSlotNum,
                            color = if (simSlotNum == 2) SimTwoPurple else SimOneBlue,
                            compact = true
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.DialerSip,
                            contentDescription = "SIP",
                            tint = EmeraldCall,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Medium,
                            color = when (call.state) {
                                CallState.CONNECTED -> primaryInk
                                CallState.ON_HOLD -> AmberWarning
                                else -> secondaryInk
                            }
                        ),
                        modifier = Modifier.testTag("active_call_status_text")
                    )
                }

                if (call.isRecording) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = CoralDanger.copy(alpha = if (isDark) 0.25f else 0.16f),
                        border = androidx.compose.foundation.BorderStroke(0.8.dp, CoralDanger.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .testTag("active_call_recording_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.FiberManualRecord,
                                contentDescription = "Recording active",
                                tint = CoralDanger,
                                modifier = Modifier
                                    .size(10.dp)
                                    .alpha(recAlpha)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "REC",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = CoralDanger
                            )
                        }
                    }
                } else if (!call.isSimCall && !call.isVideoCall && call.state == CallState.CONNECTED) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = primaryInk.copy(alpha = 0.10f),
                        border = androidx.compose.foundation.BorderStroke(0.8.dp, glassBorderBrush()),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { showTransferDialog = true }
                            .testTag("call_transfer_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.SwapCalls,
                                contentDescription = "Transfer call",
                                tint = primaryInk,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Transfer",
                                style = MaterialTheme.typography.labelSmall,
                                color = primaryInk
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Large Centered Caller Identity
            Text(
                text = call.remoteDisplayName,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 31.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = primaryInk,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (call.isSimCall) {
                    "${call.accountName}  ${call.remoteUri.removePrefix("tel:")}"
                } else {
                    "${call.accountName} • ${call.remoteUri}"
                },
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = secondaryInk,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Video Preview Area when active video call
            if (call.isVideoCall && !call.isVideoMuted) {
                Spacer(modifier = Modifier.height(20.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF101826))
                ) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Filled.Videocam,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.45f),
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Remote SIP SDP Video (${call.negotiatedCodec})",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f),
                            textAlign = TextAlign.Center
                        )
                    }

                    if (hasCameraPermission) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .size(width = 88.dp, height = 120.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black)
                        ) {
                            CameraXLocalPreview(
                                isFrontCamera = call.isFrontCamera,
                                modifier = Modifier.fillMaxSize()
                            )
                            IconButton(
                                onClick = onToggleCameraFacing,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(34.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Cameraswitch,
                                    contentDescription = "Switch camera",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = onRequestCameraPermission,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                        ) {
                            Text("Enable Camera", color = Color.White)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            if (call.state == CallState.RINGING_INCOMING) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 28.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = onRejectCall,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = CoralDanger,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .size(68.dp)
                                .testTag("incoming_reject_button")
                        ) {
                            Icon(Icons.Filled.CallEnd, contentDescription = "Decline call", modifier = Modifier.size(30.dp))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Decline", color = secondaryInk)
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = { onAnswerCall(false) },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = EmeraldCall,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .size(68.dp)
                                .testTag("incoming_answer_voice_button")
                        ) {
                            Icon(Icons.Filled.Call, contentDescription = "Answer voice call", modifier = Modifier.size(30.dp))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Answer", color = secondaryInk)
                    }

                    if (call.isVideoCall) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = { onAnswerCall(true) },
                                colors = IconButtonDefaults.iconButtonColors(
                                    containerColor = CyanPrimary,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .size(68.dp)
                                    .testTag("incoming_answer_video_button")
                            ) {
                                Icon(Icons.Filled.Videocam, contentDescription = "Answer video call", modifier = Modifier.size(30.dp))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Video", color = secondaryInk)
                        }
                    }
                }
            } else {
                if (!call.isSimCall && voiceChangerVisible) {
                    val isVoiceModified = call.voicePreset != VoiceChangerPreset.NORMAL
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isVoiceModified) {
                            CyanPrimary.copy(alpha = if (isDark) 0.24f else 0.16f)
                        } else {
                            glassContainerColor(elevated = false, alphaBoost = 0.04f)
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            brush = if (isVoiceModified) {
                                Brush.horizontalGradient(listOf(CyanPrimary, EmeraldCall))
                            } else {
                                glassBorderBrush()
                            }
                        ),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { showVoiceChangerSheet = true }
                            .testTag("call_voice_changer_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = "Voice Changer",
                                tint = if (isVoiceModified) CyanPrimary else primaryInk,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (isVoiceModified) {
                                    "Voice: ${call.voicePreset.label}"
                                } else {
                                    "Voice Changer"
                                },
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isVoiceModified) CyanPrimary else primaryInk
                            )
                            if (isVoiceModified) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = CyanPrimary.copy(alpha = 0.22f)
                                ) {
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = CyanPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = "Normal",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = secondaryInk
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // iPhone Liquid Glass Translucent Control Card (3x2 grid + Red End Call button)
                LiquidGlassCard(
                    shape = RoundedCornerShape(32.dp),
                    elevated = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Row 1: Record (or Video Cam / Audio), Hold call, Bluetooth / Audio Route
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            if (!call.isSimCall && call.isVideoCall) {
                                OneUiCallTile(
                                    icon = if (call.isVideoMuted) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                                    label = if (call.isVideoMuted) "Cam Off" else "Video",
                                    isActive = !call.isVideoMuted,
                                    onClick = onToggleVideoMute,
                                    tag = "call_video_mute_button"
                                )
                            } else {
                                OneUiCallTile(
                                    icon = Icons.Filled.FiberManualRecord,
                                    label = if (call.isRecording) "Recording" else "Record",
                                    isActive = call.isRecording,
                                    activeColor = CoralDanger,
                                    onClick = onToggleRecording,
                                    tag = "call_record_button"
                                )
                            }

                            OneUiCallTile(
                                icon = if (call.state == CallState.ON_HOLD) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                label = if (call.state == CallState.ON_HOLD) "Resume" else "Hold call",
                                isActive = call.state == CallState.ON_HOLD,
                                activeColor = AmberWarning,
                                onClick = onToggleHold,
                                tag = "call_hold_button"
                            )

                            OneUiCallTile(
                                icon = Icons.Filled.Bluetooth,
                                label = "Bluetooth",
                                isActive = currentAudioRoute == AudioRoute.BLUETOOTH,
                                activeColor = CyanPrimary,
                                onClick = {
                                    if (availableAudioRoutes.contains(AudioRoute.BLUETOOTH)) {
                                        val next = if (currentAudioRoute == AudioRoute.BLUETOOTH) {
                                            AudioRoute.EARPIECE
                                        } else {
                                            AudioRoute.BLUETOOTH
                                        }
                                        onSelectAudioRoute(next)
                                    } else {
                                        showAudioSheet = true
                                    }
                                },
                                tag = "call_audio_route_button"
                            )
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        // Row 2: Speaker, Mute, Keypad
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            OneUiCallTile(
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                label = "Speaker",
                                isActive = currentAudioRoute == AudioRoute.SPEAKER,
                                activeColor = EmeraldCall,
                                onClick = onToggleSpeakerphone,
                                tag = "call_speaker_button"
                            )
                            OneUiCallTile(
                                icon = Icons.Filled.MicOff,
                                label = if (call.isMuted) "Unmute" else "Mute",
                                isActive = call.isMuted,
                                activeColor = CyanPrimary,
                                onClick = onToggleMute,
                                tag = "call_mute_button"
                            )
                            OneUiCallTile(
                                icon = Icons.Filled.Dialpad,
                                label = "Keypad",
                                isActive = showDtmfSheet,
                                activeColor = CyanPrimary,
                                onClick = { showDtmfSheet = true },
                                tag = "call_keypad_button"
                            )
                        }

                        Spacer(modifier = Modifier.height(26.dp))

                        // Centered Red End Call Button inside Card
                        Surface(
                            shape = CircleShape,
                            color = CoralDanger,
                            modifier = Modifier
                                .size(66.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onEndCall)
                                .testTag("call_end_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.CallEnd,
                                    contentDescription = "End Call",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showDtmfSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDtmfSheet = false },
            containerColor = glassContainerColor(elevated = true, alphaBoost = 0.14f),
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            val rows = listOf(
                listOf('1', '2', '3'),
                listOf('4', '5', '6'),
                listOf('7', '8', '9'),
                listOf('*', '0', '#')
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp, top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("In-Call Keypad", style = MaterialTheme.typography.titleMedium)
                rows.forEach { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        r.forEach { d ->
                            FilledTonalIconButton(
                                onClick = { onSendDtmf(d) },
                                modifier = Modifier.size(64.dp)
                            ) {
                                Text(
                                    text = d.toString(),
                                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMono)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAudioSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAudioSheet = false },
            containerColor = glassContainerColor(elevated = true, alphaBoost = 0.14f),
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text("Audio Output Route", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(10.dp))
                availableAudioRoutes.forEach { route ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable {
                                onSelectAudioRoute(route)
                                showAudioSheet = false
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = if (route == currentAudioRoute) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when (route) {
                                    AudioRoute.BLUETOOTH -> Icons.Filled.Bluetooth
                                    AudioRoute.WIRED_HEADSET -> Icons.Filled.Headset
                                    AudioRoute.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
                                    AudioRoute.EARPIECE -> Icons.Filled.PhoneInTalk
                                },
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(route.label, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showVoiceChangerSheet && !call.isSimCall && voiceChangerVisible) {
        ModalBottomSheet(
            onDismissRequest = { showVoiceChangerSheet = false },
            containerColor = glassContainerColor(elevated = true, alphaBoost = 0.14f),
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Voice Changer",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Real-time voice effect for this SIP call",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (call.voicePreset != VoiceChangerPreset.NORMAL) {
                        TextButton(
                            onClick = {
                                onSelectVoicePreset(VoiceChangerPreset.NORMAL)
                                showVoiceChangerSheet = false
                            }
                        ) {
                            Text("Reset")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                VoiceChangerPreset.entries.forEach { preset ->
                    val selected = call.voicePreset == preset
                    val presetIcon = when (preset) {
                        VoiceChangerPreset.NORMAL -> Icons.Filled.RecordVoiceOver
                        VoiceChangerPreset.GIRL -> Icons.Filled.Face3
                        VoiceChangerPreset.FEMALE -> Icons.Filled.AutoAwesome
                        VoiceChangerPreset.DEEP -> Icons.Filled.GraphicEq
                        VoiceChangerPreset.CHILD -> Icons.Filled.ChildCare
                        VoiceChangerPreset.GIANT -> Icons.Filled.Campaign
                        VoiceChangerPreset.ROBOT -> Icons.Filled.SmartToy
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable {
                                onSelectVoicePreset(preset)
                                showVoiceChangerSheet = false
                            }
                            .testTag("voice_preset_${preset.name.lowercase()}"),
                        shape = RoundedCornerShape(16.dp),
                        border = if (selected) {
                            BorderStroke(1.2.dp, CyanPrimary)
                        } else {
                            null
                        },
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) {
                                CyanPrimary.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = presetIcon,
                                contentDescription = null,
                                tint = if (selected) CyanPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = if (selected) CyanPrimary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = preset.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = CyanPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(22.dp))
            }
        }
    }

    if (showTransferDialog) {
        var targetInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTransferDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text("SIP Call Transfer (REFER)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter a target extension or SIP URI for Blind Transfer:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = targetInput,
                        onValueChange = { targetInput = it },
                        label = { Text("Transfer target") },
                        placeholder = { Text("102 or sip:alice@domain") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (heldCalls.isNotEmpty()) {
                        Text("Or complete Attended Transfer with held call:", style = MaterialTheme.typography.labelLarge)
                        heldCalls.forEach { held ->
                            OutlinedButton(
                                onClick = {
                                    onAttendedTransfer(held.callId)
                                    showTransferDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Transfer to ${held.remoteDisplayName}")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onBlindTransfer(targetInput)
                        showTransferDialog = false
                    }
                ) {
                    Text("Blind Transfer")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTransferDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun OneUiCallTile(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    activeColor: Color = EmeraldCall,
    onClick: () -> Unit,
    tag: String
) {
    val isDark = LocalIsDarkTheme.current
    val idleTint = MaterialTheme.colorScheme.onSurface
    val circleFill = when {
        isActive -> activeColor.copy(alpha = if (isDark) 0.28f else 0.18f)
        else -> null
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(88.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag(tag)
    ) {
        LiquidGlassCircleButton(
            size = 56.dp,
            fillColor = circleFill,
            elevated = !isDark,
            onClick = onClick
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isActive) activeColor else idleTint,
                modifier = Modifier.size(25.dp)
            )
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (isActive) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CameraXLocalPreview(
    isFrontCamera: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }

    LaunchedEffect(isFrontCamera) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val selector = if (isFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}
