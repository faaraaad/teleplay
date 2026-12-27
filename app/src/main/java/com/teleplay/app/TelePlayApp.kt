package com.teleplay.app

import com.teleplay.app.data.BackupManager
import android.app.Application
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import com.teleplay.app.data.AppSettings
import com.teleplay.app.data.PublicMusicStorage
import com.teleplay.app.data.TelePlayDatabase
import com.teleplay.app.player.PlayerController
import com.teleplay.app.player.PrefetchManager
import com.teleplay.app.telegram.TdLibManager
import com.teleplay.app.youtube.YouTubeManager

class TelePlayApp : Application() {

    /** True while another feature (voice search) needs the microphone. */
    val micBusy = MutableStateFlow(false)
    /** Bumped when the app becomes visible: Android may only then allow the mic again. */
    val resumes = MutableStateFlow(0)

    lateinit var database: TelePlayDatabase
        private set
    lateinit var settings: AppSettings
        private set
    lateinit var publicStorage: PublicMusicStorage
        private set
    lateinit var tdLibManager: TdLibManager
        private set
    lateinit var youTubeManager: YouTubeManager
        private set
    lateinit var prefetchManager: PrefetchManager
        private set
    lateinit var playerController: PlayerController
        private set

    lateinit var backupManager: BackupManager
        private set

    override fun onCreate() {
        super.onCreate()
        // The voice process only records and recognises; a second TDLib or database there would clash.
        if (File("/proc/self/cmdline").readText().trimEnd('\u0000').endsWith(":voice")) return
        database = TelePlayDatabase.getInstance(this)
        settings = AppSettings(this)
        publicStorage = PublicMusicStorage(this)
        tdLibManager = TdLibManager(this, settings, database.dao(), publicStorage)
        youTubeManager = YouTubeManager(this, settings, database.dao(), publicStorage)
        backupManager = BackupManager(this, database, settings, tdLibManager, youTubeManager)
        prefetchManager = PrefetchManager(this, settings, tdLibManager, youTubeManager)
        playerController = PlayerController(this, database.dao(), settings, prefetchManager)
    }
}
