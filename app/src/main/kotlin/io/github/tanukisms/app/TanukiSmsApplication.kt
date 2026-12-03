package io.github.tanukisms.app

import android.app.Application
import io.github.tanukisms.app.data.AppRepository
import io.github.tanukisms.app.data.db.TanukiDatabase
import io.github.tanukisms.app.data.ipc.IpcBridgeClient
import io.github.tanukisms.app.notification.TanukiNotificationHelper

class TanukiSmsApplication : Application() {

    lateinit var repository: AppRepository
        private set

    override fun onCreate() {
        super.onCreate()
        TanukiNotificationHelper.ensureChannels(this)
        val db = TanukiDatabase.create(this)
        val ipc = IpcBridgeClient(this)
        repository = AppRepository(this, db, ipc)
    }
}
