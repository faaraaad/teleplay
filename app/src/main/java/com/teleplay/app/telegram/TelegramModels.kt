package com.teleplay.app.telegram

sealed class TdAuthState {
    data object Idle : TdAuthState()
    data object NeedsApiCredentials : TdAuthState()
    data object Connecting : TdAuthState()
    data object WaitingPhoneNumber : TdAuthState()
    data class WaitingCode(val phoneHint: String = "") : TdAuthState()
    data class WaitingPassword(val passwordHint: String = "") : TdAuthState()
    data class Ready(val userName: String = "", val userPhone: String = "") : TdAuthState()
    data class Error(val message: String) : TdAuthState()
}

enum class TelegramChatKind { CHANNEL, SUPERGROUP, BASIC_GROUP }

data class TelegramChat(
    val chatId: Long,
    val title: String,
    val kind: TelegramChatKind,
    val photoPath: String? = null
)

data class DiscoveredAudio(
    val chatId: Long,
    val chatTitle: String,
    val messageId: Long,
    val fileId: Int,
    val remoteId: String,
    val uniqueId: String,
    val displayName: String,
    val title: String,
    val artist: String,
    val fileName: String,
    val mimeType: String,
    val durationSec: Int,
    val fileSize: Long,
    val thumbnailFileId: Int = 0,
    val thumbnailPath: String? = null,
    val alreadyInLibrary: Boolean = false
)

data class FileDownloadState(
    val fileId: Int,
    val downloadedSize: Long,
    val expectedSize: Long,
    val downloadedPrefixSize: Long,
    val localPath: String,
    val isDownloadingActive: Boolean,
    val isDownloadingCompleted: Boolean
) {
    val progress: Float
        get() = if (expectedSize > 0L) (downloadedSize.toFloat() / expectedSize.toFloat()).coerceIn(0f, 1f) else 0f
}
