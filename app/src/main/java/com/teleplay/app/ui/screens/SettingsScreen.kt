package com.teleplay.app.ui.screens

import android.net.Uri
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.draw.clip
import com.teleplay.app.ui.components.ConfirmDialog
import com.teleplay.app.ui.components.blockTouchesBehind
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.teleplay.app.data.ProxyConfig
import com.teleplay.app.data.ProxyType
import com.teleplay.app.data.SettingsState
import com.teleplay.app.data.ThemeMode
import com.teleplay.app.data.VoiceConfig
import com.teleplay.app.telegram.TdAuthState

@Composable
fun SettingsScreen(
    settings: SettingsState,
    authState: TdAuthState,
    onBack: () -> Unit,
    onOpenProxyDialog: () -> Unit,
    onSetPrefetchCount: (Int) -> Unit,
    onSetPrefetchWifiOnly: (Boolean) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetVoice: (VoiceConfig) -> Unit,
    onScanLocalMusic: () -> Unit,
    onLogoutTelegram: () -> Unit,
    onJoinChat: suspend (String) -> String?,
    onExportData: suspend (Uri, String) -> Unit,
    onImportData: suspend (Uri, String) -> Unit,
    onDataImported: () -> Unit
) {
    BackHandler { onBack() }
    var confirmLogout by remember { mutableStateOf(false) }
    if (confirmLogout) {
        ConfirmDialog(
            title = "Log out of Telegram?",
            message = "You will need a new login code to import or stream again.",
            confirmLabel = "Log out",
            onConfirm = onLogoutTelegram,
            onDismiss = { confirmLogout = false }
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .blockTouchesBehind()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }

        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Telegram Account
            item {
                SettingsSection(title = "TELEGRAM") {
                    val statusText = when (authState) {
                        is TdAuthState.Ready -> "${authState.userName} · ${authState.userPhone}"
                        is TdAuthState.Connecting -> "Connecting…"
                        else -> "Not signed in"
                    }
                    Text(statusText, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onOpenProxyDialog, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (settings.proxy.isConfigured)
                                "Proxy: ${settings.proxy.type.name} (${settings.proxy.host})"
                            else "Configure proxy"
                        )
                    }
                    if (authState is TdAuthState.Ready) {
                        TextButton(onClick = { confirmLogout = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Log out", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Join a channel or group
            item {
                SettingsSection(title = "JOIN A CHANNEL OR GROUP") {
                    if (authState !is TdAuthState.Ready) {
                        Text("Sign in to Telegram to join channels.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        var link by remember { mutableStateOf("") }
                        var joining by remember { mutableStateOf(false) }
                        var message by remember { mutableStateOf<String?>(null) }
                        val scope = rememberCoroutineScope()
                        OutlinedTextField(
                            value = link,
                            onValueChange = { link = it; message = null },
                            label = { Text("@name or t.me/link") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        FilledTonalButton(
                            onClick = {
                                joining = true
                                scope.launch {
                                    val error = onJoinChat(link)
                                    joining = false
                                    message = error ?: "Joined."
                                    if (error == null) link = ""
                                }
                            },
                            enabled = link.isNotBlank() && !joining,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (joining) "Joining…" else "Join")
                        }
                        message?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Streaming & Prefetch
            item {
                SettingsSection(title = "STREAMING & PREFETCH") {
                    Text(
                        "Prefetch ahead",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3).forEach { count ->
                            FilterChip(
                                selected = settings.prefetchCount == count,
                                onClick = { onSetPrefetchCount(count) },
                                label = { Text("$count ${if (count == 1) "track" else "tracks"}") }
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wi-Fi only prefetch", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Skip background prefetch on cellular",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.prefetchWifiOnly,
                            onCheckedChange = onSetPrefetchWifiOnly
                        )
                    }
                }
            }

            // Storage & Local Music
            item {
                SettingsSection(title = "STORAGE") {
                    Text(
                        "Completed tracks are saved to Music/TelePlay/ with their Telegram display names.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onScanLocalMusic, modifier = Modifier.fillMaxWidth()) {
                        Text("Scan device audio")
                    }
                }
            }

            item {
                SettingsSection(title = "BACKUP") {
                    BackupSection(onExportData, onImportData, onDataImported)
                }
            }

            item {
                SettingsSection(title = "VOICE COMMANDS") {
                    VoiceSection(settings.voice, onSetVoice)
                }
            }

            // Appearance
            item {
                SettingsSection(title = "APPEARANCE") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(mode.name.lowercase().replaceFirstChar(Char::uppercase)) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
fun ProxyConfigDialog(
    initial: ProxyConfig,
    onDismiss: () -> Unit,
    onSave: (ProxyConfig) -> Unit
) {
    var type by remember { mutableStateOf(initial.type) }
    var host by remember { mutableStateOf(initial.host) }
    var portText by remember { mutableStateOf(if (initial.port > 0) initial.port.toString() else "1080") }
    var username by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    var secret by remember { mutableStateOf(initial.secret) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Telegram Proxy") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProxyType.entries.forEach { pt ->
                        FilterChip(
                            selected = type == pt,
                            onClick = { type = pt },
                            label = { Text(pt.name) }
                        )
                    }
                }
                if (type != ProxyType.NONE) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Server / Host") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit) },
                        label = { Text("Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (type == ProxyType.MTPROTO) {
                        OutlinedTextField(
                            value = secret,
                            onValueChange = { secret = it },
                            label = { Text("MTProto Secret") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Username (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password (optional)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        ProxyConfig(
                            type = type,
                            host = host.trim(),
                            port = portText.toIntOrNull() ?: 1080,
                            username = username.trim(),
                            password = password,
                            secret = secret.trim()
                        )
                    )
                },
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
