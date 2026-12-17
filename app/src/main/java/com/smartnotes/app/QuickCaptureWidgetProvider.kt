package com.smartnotes.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class QuickCaptureWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateOne(context, appWidgetManager, id)
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, QuickCaptureWidgetProvider::class.java))
            for (id in ids) updateOne(context, manager, id)
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val settings = NotesRepository.loadSettings(context)
            val p = ThemeHelper.paletteFor(settings.uiTheme, settings.accentColor)
            val openCount = NotesRepository.collectAllTasks(context).count { !it.done }
            val modelName = AppSettings.prettyModelName(settings.selectedModel)

            val views = RemoteViews(context.packageName, R.layout.widget_quick_capture)
            views.setTextViewText(R.id.wq_sub, "$modelName • дел: $openCount")
            views.setTextColor(R.id.wq_title, p.textMain)
            views.setTextColor(R.id.wq_sub, p.textMuted)

            val writePi = PendingIntent.getActivity(
                context,
                5001,
                Intent(context, CreateNoteActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wq_write_btn, writePi)

            val voicePi = PendingIntent.getActivity(
                context,
                5002,
                Intent(context, CreateNoteActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(CreateNoteActivity.EXTRA_AUTO_VOICE, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wq_voice_btn, voicePi)

            val dailyPi = PendingIntent.getActivity(
                context,
                5004,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_OPEN_DAILY, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wq_daily_btn, dailyPi)

            val homePi = PendingIntent.getActivity(
                context,
                5003,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wq_home_btn, homePi)

            manager.updateAppWidget(widgetId, views)
        }
    }
}
