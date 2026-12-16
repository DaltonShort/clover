package com.clover.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.clover.app.MainActivity
import com.clover.app.R
import com.clover.app.data.local.CloverDatabase
import com.clover.app.domain.MilestoneCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MilestoneWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        CoroutineScope(Dispatchers.IO).launch {
            val milestones = CloverDatabase.getInstance(context).milestoneDao().getAll().map { it.toDomain() }
            val next = MilestoneCalculator.nextUpcoming(milestones)

            val title = next?.milestone?.title ?: "Add your first milestone"
            val subtitle = next?.summaryLabel ?: "Tap to open Clover"

            appWidgetIds.forEach { widgetId ->
                val views = RemoteViews(context.packageName, R.layout.widget_milestone)
                views.setTextViewText(R.id.widget_title, title)
                views.setTextViewText(R.id.widget_countdown, subtitle)

                val tapIntent = Intent(context, MainActivity::class.java)
                val pi = PendingIntent.getActivity(
                    context,
                    0,
                    tapIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, pi)
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }
    }

    companion object {
        fun requestRefresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MilestoneWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val intent = Intent(context, MilestoneWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }
    }
}
