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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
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
import com.teleplay.app.ui.components.EmptyState
import com.teleplay.app.ui.components.ScreenHeader
import kotlinx.coroutines.launch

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
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val ready = authState is TdAuthState.Ready
    val configured = settings.searchChatId != 0L && settings.searchBot.isNotBlank()

    var query by remember { mutableStateOf("") }
    var bot by remember(settings.searchBot) { mutableStateOf(settings.searchBot) }
    var chats by remember { mutableStateOf<List<TelegramChat>>(emptyList()) }
    var menu by remember { mutableStateOf(false) }
    var showSource by remember(configured) { mutableStateOf(!configured) }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<BotResult>?>(null) }
    var loadingCmd by remember { mutableStateOf<String?>(null) }
    var added by remember { mutableStateOf(setOf<String>()) }
    var message by remember { mutableStateOf("") }
    var fetched by remember { mutableStateOf(mapOf<String, DiscoveredAudio>()) }
    val busy = searching || loadingCmd != null

    LaunchedEffect(ready) { if (ready) chats = tdLib.loadGroupsAndChannels() }

    fun search() {
        if (busy || query.isBlank() || !configured) return
        focus.clearFocus()
        onSaveTarget(settings.searchChatId, settings.searchChatTitle, bot)
        searching = true; results = null; message = ""
        scope.launch {
            results = tdLib.searchViaBot(settings.searchChatId, bot, query).orEmpty()
            searching = false
        }
    }

    // Asks the bot for the file once per result, then runs [then] with it.
    fun act(r: BotResult, doneMessage: String, then: (DiscoveredAudio) -> Unit) {
        fetched[r.command]?.let { then(it); message = doneMessage; return }
        loadingCmd = r.command; message = ""
        scope.launch {
            val a = tdLib.downloadViaBot(settings.searchChatId, settings.searchChatTitle, bot, r.command)
            if (a == null) message = "The bot did not send the file. Try again."
            else { fetched = fetched + (r.command to a); then(a); message = doneMessage }
            loadingCmd = null
        }
    }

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

        TextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            enabled = configured,
            placeholder = { Text("Song or artist name") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear") } }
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
                    if (searching) "Asking the bot…" else "Waiting for the file…",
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
                if (configured) "Type a name and press search. Tap a result to add it to your library."
                else "Open the options at the top right and pick the group that has the music bot.",
                Modifier.fillMaxSize()
            )
            list != null && list.isEmpty() -> EmptyState(Icons.Rounded.Search, "No results", "The bot did not answer. Try another name.", Modifier.fillMaxSize())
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
