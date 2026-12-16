package com.clover.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class EventReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Clover Reminder"
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: "You have an upcoming event together"
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, System.currentTimeMillis().toInt())
        NotificationHelper.showNotification(
            context = context,
            channelId = NotificationHelper.CHANNEL_REMINDERS,
            notificationId = notifId,
            title = title,
            message = message
        )
    }

    companion object {
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_MESSAGE = "extra_message"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
    }
}
