package com.example.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.remote.RemoteAppConfig
import com.example.remote.RemoteUiState
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.EmeraldCall

@Composable
internal fun FeatureVisibilityTab(
    configState: RemoteUiState<RemoteAppConfig?>,
    isSaving: Boolean,
    onToggleVoiceChanger: (Boolean) -> Unit,
    onSaveFeatureSettings: (
        portalUrl: String,
        balanceCheckerVisible: Boolean,
        voiceChangerVisible: Boolean,
        developerSectionVisible: Boolean,
        developerSectionTitle: String
    ) -> Unit
) {
    when (configState) {
        RemoteUiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        is RemoteUiState.Error -> {
            Text(
                text = configState.message,
                style = MaterialTheme.typography.bodySmall,
                color = CoralDanger
            )
        }
        is RemoteUiState.Success -> {
            val existing = configState.data
            var voiceChangerVisible by remember(existing) {
                mutableStateOf(existing?.voiceChangerVisible ?: true)
            }
            var portalUrl by remember(existing) {
                mutableStateOf(existing?.portalUrl ?: "https://amarip.net")
            }
            var balanceCheckerVisible by remember(existing) {
                mutableStateOf(existing?.balanceCheckerVisible ?: true)
            }
            var developerSectionVisible by remember(existing) {
                mutableStateOf(existing?.developerSectionVisible ?: true)
            }
            var developerSectionTitle by remember(existing) {
                mutableStateOf(existing?.developerSectionTitle ?: "Developer")
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (voiceChangerVisible) {
                        EmeraldCall.copy(alpha = 0.14f)
                    } else {
                        AmberWarning.copy(alpha = 0.16f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RecordVoiceOver,
                            contentDescription = null,
                            tint = if (voiceChangerVisible) EmeraldCall else AmberWarning,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp)
                        ) {
                            Text(
                                text = "In-Call Voice Changer",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = if (voiceChangerVisible) {
                                    "ON — Girl, Female, Deep, Kid & Robot shown in calls"
                                } else {
                                    "OFF — Hidden on all phones (tap to turn on)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (voiceChangerVisible) EmeraldCall else AmberWarning
                            )
                        }
                        Switch(
                            checked = voiceChangerVisible,
                            enabled = !isSaving,
                            onCheckedChange = { next ->
                                voiceChangerVisible = next
                                onToggleVoiceChanger(next)
                            },
                            modifier = Modifier.testTag("admin_voice_changer_switch")
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Visibility,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Section Visibility & Balance Portal",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedTextField(
                    value = portalUrl,
                    onValueChange = { if (it.length <= 500) portalUrl = it },
                    label = { Text("Remote Balance Portal URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Show Balance Checker Portal",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = balanceCheckerVisible,
                        onCheckedChange = { balanceCheckerVisible = it },
                        modifier = Modifier.testTag("admin_balance_portal_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Show Developer / Social Section",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = developerSectionVisible,
                        onCheckedChange = { developerSectionVisible = it },
                        modifier = Modifier.testTag("admin_developer_section_switch")
                    )
                }

                OutlinedTextField(
                    value = developerSectionTitle,
                    onValueChange = { if (it.length <= 60) developerSectionTitle = it },
                    label = { Text("Developer / Social Section Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = {
                        onSaveFeatureSettings(
                            portalUrl,
                            balanceCheckerVisible,
                            voiceChangerVisible,
                            developerSectionVisible,
                            developerSectionTitle
                        )
                    },
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_save_config_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Feature Settings")
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
