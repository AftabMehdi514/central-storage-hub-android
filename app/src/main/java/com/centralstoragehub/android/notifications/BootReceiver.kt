package com.centralstoragehub.android.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.centralstoragehub.android.data.ConfigStore

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            val persisted = ConfigStore(context.applicationContext).loadState()
            if (persisted.accounts.isNotEmpty()) {
                MessageSyncService.start(context.applicationContext)
            }
        }
    }
}
