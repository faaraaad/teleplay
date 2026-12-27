package com.teleplay.app.data

import org.json.JSONObject
import android.content.Context
import com.teleplay.app.voice.VoiceAction
import com.teleplay.app.voice.VoiceSamples
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { DARK, LIGHT, SYSTEM }
enum class ProxyType { NONE, SOCKS5, HTTP, MTPROTO }

data class ProxyConfig(
    val type: ProxyType = ProxyType.NONE,
    val host: String = "",
    val port: Int = 1080,
    val username: String = "",
    val password: String = "",
    val secret: String = ""
) {
    val isConfigured: Boolean
        get() = type != ProxyType.NONE && host.isNotBlank() && port in 1..65535
}

data class VoiceConfig(
    val enabled: Boolean = false,
    val sensitivity: Float = 0.5f,
    /** Recorded samples per action; an action needs 2 or more to be recognised. */
    val samples: Map<VoiceAction, Int> = emptyMap()
)

data class SettingsState(
    val voice: VoiceConfig = VoiceConfig(),
    val apiId: Int = 0,
    val apiHash: String = "",
    val proxy: ProxyConfig = ProxyConfig(),
    val prefetchCount: Int = 1,
    val prefetchWifiOnly: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val playbackSpeed: Float = 1.0f,
    val searchChatId: Long = 0L,
    val searchChatTitle: String = "",
    val searchBot: String = "moozikestan_bot"
)

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("teleplay_prefs", Context.MODE_PRIVATE)
    private val samplesDir = VoiceSamples.dir(context.filesDir)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private fun load(): SettingsState {
        val proxyType = runCatching {
            ProxyType.valueOf(prefs.getString("proxy_type", ProxyType.NONE.name) ?: ProxyType.NONE.name)
        }.getOrDefault(ProxyType.NONE)
        val theme = runCatching {
            ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.DARK.name) ?: ThemeMode.DARK.name)
        }.getOrDefault(ThemeMode.DARK)
        val voiceDefaults = VoiceConfig()
        return SettingsState(
            voice = VoiceConfig(
                enabled = prefs.getBoolean("voice_enabled", false),
                samples = VoiceAction.entries.associateWith { VoiceSamples.count(samplesDir, it) },
                sensitivity = prefs.getFloat("voice_sensitivity", voiceDefaults.sensitivity).coerceIn(0f, 1f)
            ),
            apiId = prefs.getInt("api_id", 0),
            apiHash = prefs.getString("api_hash", "") ?: "",
            proxy = ProxyConfig(
                type = proxyType,
                host = prefs.getString("proxy_host", "") ?: "",
                port = prefs.getInt("proxy_port", 1080),
                username = prefs.getString("proxy_user", "") ?: "",
                password = prefs.getString("proxy_pass", "") ?: "",
                secret = prefs.getString("proxy_secret", "") ?: ""
            ),
            prefetchCount = prefs.getInt("prefetch_count", 1).coerceIn(1, 3),
            prefetchWifiOnly = prefs.getBoolean("prefetch_wifi_only", false),
            themeMode = theme,
            playbackSpeed = prefs.getFloat("playback_speed", 1.0f).coerceIn(0.5f, 2.0f),
            searchChatId = prefs.getLong("search_chat_id", 0L),
            searchChatTitle = prefs.getString("search_chat_title", "") ?: "",
            searchBot = prefs.getString("search_bot", "moozikestan_bot") ?: "moozikestan_bot"
        )
    }

    fun toJson(): JSONObject = JSONObject(prefs.all.filterKeys { it !in setOf("api_id", "api_hash", "voice_enabled") })

    /** Applies settings from a backup. The Telegram API credentials always come from the worker. */
    fun restore(json: JSONObject) {
        val current = state.value
        val edit = prefs.edit()
        listOf("proxy_type", "proxy_host", "proxy_user", "proxy_pass", "proxy_secret", "theme_mode")
            .filter(json::has)
            .forEach { edit.putString(it, json.optString(it)) }
        edit.putInt("proxy_port", json.optInt("proxy_port", current.proxy.port))
            .putInt("prefetch_count", json.optInt("prefetch_count", current.prefetchCount))
            .putBoolean("prefetch_wifi_only", json.optBoolean("prefetch_wifi_only", current.prefetchWifiOnly))
            .putFloat("playback_speed", json.optDouble("playback_speed", current.playbackSpeed.toDouble()).toFloat())
            .putFloat("voice_sensitivity", json.optDouble("voice_sensitivity", current.voice.sensitivity.toDouble()).toFloat())
            .apply()
        _state.value = load()
    }

    /** The on/off switch and the voice samples are deliberately not part of a backup. */
    fun setVoice(voice: VoiceConfig) {
        prefs.edit()
            .putBoolean("voice_enabled", voice.enabled)
            .putFloat("voice_sensitivity", voice.sensitivity)
            .apply()
        _state.value = load()
    }

    fun voiceSamplesChanged() {
        _state.value = load()
    }

    fun saveApiCredentials(apiId: Int, apiHash: String) {
        prefs.edit()
            .putInt("api_id", apiId)
            .putString("api_hash", apiHash.trim())
            .apply()
        _state.value = load()
    }

    fun saveProxy(config: ProxyConfig) {
        prefs.edit()
            .putString("proxy_type", config.type.name)
            .putString("proxy_host", config.host.trim())
            .putInt("proxy_port", config.port)
            .putString("proxy_user", config.username.trim())
            .putString("proxy_pass", config.password)
            .putString("proxy_secret", config.secret.trim())
            .apply()
        _state.value = load()
    }

    fun setPrefetchCount(count: Int) {
        prefs.edit().putInt("prefetch_count", count.coerceIn(1, 3)).apply()
        _state.value = load()
    }

    fun setPrefetchWifiOnly(wifiOnly: Boolean) {
        prefs.edit().putBoolean("prefetch_wifi_only", wifiOnly).apply()
        _state.value = load()
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _state.value = load()
    }

    fun setPlaybackSpeed(speed: Float) {
        prefs.edit().putFloat("playback_speed", speed.coerceIn(0.5f, 2.0f)).apply()
        _state.value = load()
    }

    fun setSearchTarget(chatId: Long, title: String, bot: String) {
        prefs.edit().putLong("search_chat_id", chatId).putString("search_chat_title", title)
            .putString("search_bot", bot.trim().removePrefix("@")).apply()
        _state.value = load()
    }
}
