package com.teleplay.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import com.teleplay.app.TelePlayApp
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.teleplay.app.data.SettingsState
import com.teleplay.app.telegram.BotResult
import com.teleplay.app.telegram.DiscoveredAudio
import com.teleplay.app.telegram.TdAuthState
import com.teleplay.app.telegram.TdLibManager
import com.teleplay.app.telegram.TelegramChat
import com.teleplay.app.youtube.YouTubeManager
import com.teleplay.app.ui.components.EmptyState
import com.teleplay.app.ui.components.ScreenHeader
import kotlinx.coroutines.launch

/** The wording that differs between the music sources. */
private class SearchTexts(val hint: String, val searching: String, val loading: String, val empty: String, val failed: String)

/** Sends a search to a group's music bot, lists its answers, and adds the tapped one to the library. */
@Composable
fun SearchScreen(
    tdLib: TdLibManager,
    authState: TdAuthState,
    settings: SettingsState,
    onSaveTarget: (Long, String, String) -> Unit,
    playingUniqueId: String?,
    isPlaying: Boolean,
    onPlayAudio: (DiscoveredAudio) -> Unit,
    onPlayNext: (DiscoveredAudio) -> Unit,
    onAddAudio: (DiscoveredAudio) -> Unit,
    bottomPadding: Dp
) {
    val ready = authState is TdAuthState.Ready
    val configured = settings.searchChatId != 0L && settings.searchBot.isNotBlank()

    var bot by remember(settings.searchBot) { mutableStateOf(settings.searchBot) }
    var chats by remember { mutableStateOf<List<TelegramChat>>(emptyList()) }
    var menu by remember { mutableStateOf(false) }
    var showSource by remember(configured) { mutableStateOf(!configured) }

    LaunchedEffect(ready) { if (ready) chats = tdLib.loadGroupsAndChannels() }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        ScreenHeader(
            title = "Search",
            subtitle = if (configured) "${settings.searchChatTitle} · @${settings.searchBot}" else "Choose a group and bot to start",
            actions = {
                IconButton(onClick = { showSource = !showSource }) {
                    Icon(if (showSource) Icons.Rounded.Close else Icons.Rounded.Tune, "Search source")
                }
            }
        )

        if (!ready) {
            EmptyState(Icons.Rounded.Search, "Sign in first", "Log in to Telegram to search through a group bot.", Modifier.fillMaxSize())
            return@Column
        }

        AnimatedVisibility(showSource) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Search source", style = MaterialTheme.typography.titleMedium)
                    Box {
                        OutlinedButton({ menu = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                            Text(settings.searchChatTitle.ifBlank { "Pick a group" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(menu, { menu = false }) {
                            chats.forEach { c ->
                                DropdownMenuItem(
                                    text = { Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { menu = false; onSaveTarget(c.chatId, c.title, bot) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        bot, { bot = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Bot username") }, prefix = { Text("@") },
                        shape = RoundedCornerShape(12.dp)
                    )
                    FilledTonalButton(
                        onClick = { onSaveTarget(settings.searchChatId, settings.searchChatTitle, bot); showSource = false },
                        enabled = settings.searchChatId != 0L && bot.isNotBlank(),
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Done") }
                }
            }
        }

        MusicSearch(
            enabled = configured,
            texts = SearchTexts(
                hint = if (configured) "Type a name and press search. Tap a result to add it to your library."
                else "Open the options at the top right and pick the group that has the music bot.",
                searching = "Asking the bot…",
                loading = "Waiting for the file…",
                empty = "The bot did not answer. Try another name.",
                failed = "The bot did not send the file. Try again."
            ),
            onSearch = { text ->
                onSaveTarget(settings.searchChatId, settings.searchChatTitle, bot)
                tdLib.searchViaBot(settings.searchChatId, bot, text).orEmpty()
            },
            onFetch = { tdLib.downloadViaBot(settings.searchChatId, settings.searchChatTitle, bot, it.command) },
            playingUniqueId = playingUniqueId,
            isPlaying = isPlaying,
            onPlayAudio = onPlayAudio,
            onPlayNext = onPlayNext,
            onAddAudio = onAddAudio,
            bottomPadding = bottomPadding
        )
    }
}

/** The same search on YouTube Music; needs no Telegram sign-in. */
@Composable
fun YouTubeScreen(
    youTube: YouTubeManager,
    playingUniqueId: String?,
    isPlaying: Boolean,
    onPlayAudio: (DiscoveredAudio) -> Unit,
    onPlayNext: (DiscoveredAudio) -> Unit,
    onAddAudio: (DiscoveredAudio) -> Unit,
    bottomPadding: Dp
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        ScreenHeader(title = "YouTube Music", subtitle = "Songs and videos")
        MusicSearch(
            enabled = true,
            texts = SearchTexts(
                hint = "Type a name and press search. Tap a result to play it.",
                searching = "Searching YouTube Music…",
                loading = "Getting the song…",
                empty = "Try another name, and check that YouTube opens on this connection.",
                failed = "YouTube did not provide this song. Try another result."
            ),
            onSearch = youTube::search,
            onFetch = { youTube.fetch(it.command) },
            playingUniqueId = playingUniqueId,
            isPlaying = isPlaying,
            onPlayAudio = onPlayAudio,
            onPlayNext = onPlayNext,
            onAddAudio = onAddAudio,
            bottomPadding = bottomPadding
        )
    }
}

/** Search box with voice input, and the results with their play, play next and add buttons. */
@Composable
private fun MusicSearch(
    enabled: Boolean,
    texts: SearchTexts,
    onSearch: suspend (String) -> List<BotResult>,
    onFetch: suspend (BotResult) -> DiscoveredAudio?,
    playingUniqueId: String?,
    isPlaying: Boolean,
    onPlayAudio: (DiscoveredAudio) -> Unit,
    onPlayNext: (DiscoveredAudio) -> Unit,
    onAddAudio: (DiscoveredAudio) -> Unit,
    bottomPadding: Dp
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<BotResult>?>(null) }
    var loadingCmd by remember { mutableStateOf<String?>(null) }
    var added by remember { mutableStateOf(setOf<String>()) }
    var message by remember { mutableStateOf("") }
    var fetched by remember { mutableStateOf(mapOf<String, DiscoveredAudio>()) }
    val busy = searching || loadingCmd != null

    fun search(text: String = query, onFound: (BotResult) -> Unit = {}) {
        if (busy || text.isBlank() || !enabled) return
        focus.clearFocus()
        searching = true; results = null; message = ""
        scope.launch {
            val list = onSearch(text)
            results = list
            searching = false
            list.firstOrNull()?.let(onFound)
        }
    }

    // Asks for the file once per result, then runs [then] with it.
    fun act(r: BotResult, doneMessage: String, then: (DiscoveredAudio) -> Unit) {
        fetched[r.command]?.let { then(it); message = doneMessage; return }
        loadingCmd = r.command; message = ""
        scope.launch {
            val a = onFetch(r)
            if (a == null) message = texts.failed
            else { fetched = fetched + (r.command to a); then(a); message = doneMessage }
            loadingCmd = null
        }
    }

    // Voice: Persian speech becomes the query, is searched as-is, and the first result plays.
    val context = LocalContext.current
    var listening by remember { mutableStateOf(false) }
    val recognizer = remember { if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null }
    val app = context.applicationContext as TelePlayApp
    DisposableEffect(recognizer) { onDispose { recognizer?.destroy(); app.micBusy.value = false } }
    LaunchedEffect(listening) { app.micBusy.value = listening }
    fun listen() {
        val r = recognizer ?: run { message = "Speech recognition is not available on this device."; return }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) {
                listening = false
                val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isBlank()) { message = "I did not hear anything. Try again."; return }
                query = text
                search(text) { first -> act(first, "") { onPlayAudio(it) } }
            }
            override fun onError(error: Int) {
                listening = false
                message = if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
                    "Persian speech recognition is not installed on this device." else "I did not hear anything. Try again."
            }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rms: Float) {}
            override fun onBufferReceived(buf: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(p: Bundle?) {}
            override fun onEvent(type: Int, p: Bundle?) {}
        })
        message = ""; listening = true
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
        })
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else message = "Allow the microphone to search by voice."
    }
    fun onMic() {
        if (listening) { recognizer?.stopListening(); return }
        if (busy) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    TextField(
        value = query,
        onValueChange = { query = it },
        singleLine = true,
        enabled = enabled,
        placeholder = { Text("Song or artist name") },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            Row {
                if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                IconButton(::onMic, enabled = enabled) {
                    Icon(Icons.Rounded.Mic, "Search by voice", tint = if (listening) MaterialTheme.colorScheme.error else LocalContentColor.current)
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() }),
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
    )

    if (searching || loadingCmd != null) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(10.dp))
            Text(
                if (searching) texts.searching else texts.loading,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else if (message.isNotEmpty()) {
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
    }

    val list = results
    when {
        list == null && !searching -> EmptyState(
            Icons.Rounded.MusicNote, "Find any song",
            texts.hint,
            Modifier.fillMaxSize()
        )
        list != null && list.isEmpty() -> EmptyState(Icons.Rounded.Search, "No results", texts.empty, Modifier.fillMaxSize())
        list != null -> LazyColumn(
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(list, key = { _, r -> r.command }) { _, r ->
                val audio = fetched[r.command]
                ResultCard(
                    r,
                    isCurrent = audio != null && audio.uniqueId == playingUniqueId,
                    isPlaying = isPlaying,
                    isAdded = r.command in added,
                    isLoading = loadingCmd == r.command,
                    enabled = !busy,
                    onPlay = { act(r, "") { onPlayAudio(it) } },
                    onPlayNext = { act(r, "Plays next, added to your library.") { onPlayNext(it); added = added + r.command } },
                    onAdd = { act(r, "Added to your library.") { onAddAudio(it); added = added + r.command } }
                )
            }
        }
    }
}

@Composable
private fun ResultCard(
    r: BotResult, isCurrent: Boolean, isPlaying: Boolean, isAdded: Boolean, isLoading: Boolean, enabled: Boolean,
    onPlay: () -> Unit, onPlayNext: () -> Unit, onAdd: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, onClick = onPlay)
    ) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                if (isLoading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                else Icon(if (isCurrent && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play", tint = accent)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface
                )
                if (r.meta.isNotBlank()) {
                    Text(r.meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            IconButton(onPlayNext, enabled = enabled) { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next") }
            IconButton(onAdd, enabled = enabled && !isAdded) {
                if (isAdded) Icon(Icons.Rounded.CheckCircle, "In library", tint = accent)
                else Icon(Icons.Rounded.AddCircleOutline, "Add to library")
            }
        }
    }
}
