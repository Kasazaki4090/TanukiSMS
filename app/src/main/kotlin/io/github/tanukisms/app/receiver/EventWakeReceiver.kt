package io.github.tanukisms.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.tanukisms.app.TanukiSmsApplication
import io.github.tanukisms.ipc.IpcConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Triggered by Zygisk Companion via `am broadcast` after an event is fsynced
 * into `/data/adb/tanukisms/events/`.
 */
class EventWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != IpcConstants.ACTION_NEW_EVENT) return
        val app = context.applicationContext as? TanukiSmsApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.repository.refreshAll()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
