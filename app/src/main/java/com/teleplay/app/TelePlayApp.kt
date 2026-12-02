package com.teleplay.app

import com.teleplay.app.data.BackupManager
import android.app.Application
import com.teleplay.app.data.AppSettings
import com.teleplay.app.data.PublicMusicStorage
import com.teleplay.app.data.TelePlayDatabase
import com.teleplay.app.player.PlayerController
import com.teleplay.app.player.PrefetchManager
import com.teleplay.app.telegram.TdLibManager

class TelePlayApp : Application() {

    lateinit var database: TelePlayDatabase
        private set
    lateinit var settings: AppSettings
        private set
    lateinit var publicStorage: PublicMusicStorage
        private set
    lateinit var tdLibManager: TdLibManager
        private set
    lateinit var prefetchManager: PrefetchManager
        private set
    lateinit var playerController: PlayerController
        private set

    lateinit var backupManager: BackupManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = TelePlayDatabase.getInstance(this)
        settings = AppSettings(this)
        publicStorage = PublicMusicStorage(this)
        tdLibManager = TdLibManager(this, settings, database.dao(), publicStorage)
        backupManager = BackupManager(this, database, settings, tdLibManager)
        prefetchManager = PrefetchManager(this, settings, tdLibManager)
        playerController = PlayerController(this, database.dao(), settings, prefetchManager)
    }
}
