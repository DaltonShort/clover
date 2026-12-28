package com.clover.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.clover.app.data.local.CloverDatabase
import com.clover.app.data.sync.CloverSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        CloverSyncWorker.schedulePeriodic(context)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                CloverDatabase.getInstance(context).calendarEventDao().getAll()
                    .map { it.toDomain() }
                    .filter { !it.deleted && it.reminderMinutesBefore != null }
                    .forEach { ReminderScheduler.schedule(context, it) }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
