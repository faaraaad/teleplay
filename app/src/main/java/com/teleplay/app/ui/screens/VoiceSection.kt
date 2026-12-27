package com.teleplay.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.teleplay.app.TelePlayApp
import com.teleplay.app.data.VoiceConfig
import com.teleplay.app.voice.VoiceAction
import com.teleplay.app.voice.VoiceSamples
import com.teleplay.app.voice.recordPhrase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun VoiceSection(voice: VoiceConfig, onChange: (VoiceConfig) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as TelePlayApp
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf<VoiceAction?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onChange(voice.copy(enabled = true)) else message = "Allow the microphone to use voice commands."
    }
    fun label(action: VoiceAction) = action.name.lowercase().replaceFirstChar(Char::uppercase)
    fun record(action: VoiceAction) = scope.launch {
        recording = action
        message = "Say your phrase for ${label(action)} now…"
        app.micBusy.value = true // stops the listening service so it releases the mic
        try {
            delay(400)
            val features = withContext(Dispatchers.IO) {
                runCatching { recordPhrase(context.assets) }.getOrNull()
                    ?.also { VoiceSamples.add(VoiceSamples.dir(context.filesDir), action, it) }
            }
            message = if (features == null) "I didn't hear a phrase. Try again, a bit louder." else "Saved."
            app.settings.voiceSamplesChanged()
        } finally {
            app.micBusy.value = false
            recording = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Control playback with phrases trained on your voice. Listens only while music plays, fully offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Switch(
                checked = voice.enabled,
                modifier = Modifier.semantics { contentDescription = "Voice commands" },
                onCheckedChange = { on ->
                    message = ""
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (on && !granted) permission.launch(Manifest.permission.RECORD_AUDIO)
                    else onChange(voice.copy(enabled = on))
                }
            )
        }
        if (!voice.enabled) {
            if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        Text(
            "Record each command at least 3 times, saying the same phrase the way you normally would, e.g. \"player next\".",
            style = MaterialTheme.typography.bodySmall
        )
        VoiceAction.entries.forEach { action ->
            val count = voice.samples[action] ?: 0
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label(action), style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (count >= 3) "$count samples" else "$count of 3 samples",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (count >= 3) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                }
                TextButton(onClick = { record(action) }, enabled = recording == null) {
                    Text(if (recording == action) "Listening…" else "Record")
                }
                TextButton(
                    onClick = {
                        VoiceSamples.clear(VoiceSamples.dir(context.filesDir), action)
                        app.settings.voiceSamplesChanged()
                    },
                    enabled = recording == null && count > 0
                ) { Text("Clear") }
            }
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall)
        var sensitivity by remember(voice.sensitivity) { mutableStateOf(voice.sensitivity) }
        Text("Sensitivity", style = MaterialTheme.typography.titleSmall)
        Text(
            "Raise it if commands are missed, lower it if music or talk triggers them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = sensitivity,
            onValueChange = { sensitivity = it },
            onValueChangeFinished = { onChange(voice.copy(sensitivity = sensitivity)) },
            modifier = Modifier.semantics { contentDescription = "Sensitivity" }
        )
    }
}
