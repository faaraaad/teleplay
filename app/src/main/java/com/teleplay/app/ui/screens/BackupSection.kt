package com.teleplay.app.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val MIN_PASSWORD = 8

/** Export and import buttons with their password dialogs. */
@Composable
fun BackupSection(
    onExport: suspend (Uri, String) -> Unit,
    onImport: suspend (Uri, String) -> Unit,
    onImported: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askExportPassword by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf("") }
    var importSource by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun run(success: String, work: suspend () -> Unit, then: () -> Unit = {}) {
        busy = true
        scope.launch {
            val result = runCatching { work() }
            busy = false
            val message = result.fold({ success }, { "Failed: ${it.message}" })
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            if (result.isSuccess) then()
        }
    }

    // After an import, audio permission lets the app find files that are already on this device.
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onImported()
    }
    val createFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = exportPassword
        exportPassword = ""
        if (uri != null && password.isNotEmpty()) {
            run("Backup saved", { onExport(uri, password) })
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        importSource = uri
    }

    Text(
        "Library, playlists, notes, settings and your Telegram sign-in, in one password-protected file. Music files are not included.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(10.dp))
    Button(onClick = { askExportPassword = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Export data")
    }
    OutlinedButton(onClick = { openFile.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
        Text("Import data")
    }

    if (askExportPassword) {
        PasswordDialog(
            title = "Protect the backup",
            message = "Anyone with this file and its password can use your Telegram account. A forgotten password cannot be recovered.",
            confirmLabel = "Choose location",
            confirmTwice = true,
            onDismiss = { askExportPassword = false },
            onConfirm = {
                askExportPassword = false
                exportPassword = it
                createFile.launch("teleplay-${LocalDate.now()}.tpbackup")
            }
        )
    }
    importSource?.let { source ->
        PasswordDialog(
            title = "Import backup?",
            message = "This replaces the library, playlists, notes and settings in this app. A Telegram sign-in in the backup replaces the current one. Use that sign-in on one device only, or Telegram may end it.",
            confirmLabel = "Replace data",
            confirmTwice = false,
            onDismiss = { importSource = null },
            onConfirm = { password ->
                importSource = null
                run("Backup imported", { onImport(source, password) }) {
                    audioPermission.launch(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Manifest.permission.READ_MEDIA_AUDIO
                        } else {
                            Manifest.permission.READ_EXTERNAL_STORAGE
                        }
                    )
                }
            }
        )
    }
    if (busy) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Working…") },
            text = { CircularProgressIndicator() }
        )
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    message: String,
    confirmLabel: String,
    confirmTwice: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    // The length rule applies to new passwords only.
    val valid = if (confirmTwice) password.length >= MIN_PASSWORD && password == repeat else password.isNotEmpty()

    @Composable
    fun field(value: String, label: String, onChange: (String) -> Unit) = OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                field(password, if (confirmTwice) "Password (at least $MIN_PASSWORD characters)" else "Password") {
                    password = it
                }
                if (confirmTwice) field(repeat, "Repeat password") { repeat = it }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(password) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
