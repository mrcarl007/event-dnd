package com.localtouch.eventdnd

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Runs when an event starts or ends, and after a restart, app update or clock change. */
class SyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            // DND was turned on or off, perhaps by hand. Leave it as it is.
            NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED -> {
                Notices.update(context)
                return
            }
            Intent.ACTION_BOOT_COMPLETED -> Notices.onRestart(context)
        }
        Syncer.sync(context)
    }
}
