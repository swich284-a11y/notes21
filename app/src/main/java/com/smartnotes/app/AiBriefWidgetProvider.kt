package com.smartnotes.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class AiBriefWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateOne(context, appWidgetManager, id, loading = false)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_AI_BRIEF_REFRESH) {
            val pendingResult = goAsync()
            updateAll(context, loading = true)
            Thread {
                try {
                    val settings = NotesRepository.loadSettings(context)
                    if (settings.hasApiKey()) {
                        val notes = NotesRepository.loadNotes(context)
                        val tasks = NotesRepository.collectAllTasks(context)
                        val brief = AiClient.generateDailyBrief(settings, notes, tasks)
                        NotesRepository.saveAiBrief(context, brief)
                    } else {
                        NotesRepository.saveAiBrief(
                            context,
                            AiDailyBrief(
                                headline = "Нужен API-ключ в настройках",
                                bullets = listOf("Открой SmartNotes → ⋮ → Настройки и вставь ключ"),
                                advice = "",
                                modelUsed = settings.selectedModel,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                } catch (e: Exception) {
                    NotesRepository.saveAiBrief(
                        context,
                        AiDailyBrief(
                            headline = "Не удалось обновить сводку",
                            bullets = listOf(e.message?.take(70) ?: "Проверь интернет и ключ"),
                            advice = "",
                            modelUsed = "",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                } finally {
                    updateAll(context, loading = false)
                    pendingResult.finish()
                }
            }.start()
        }
    }

    companion object {
        const val ACTION_AI_BRIEF_REFRESH = "com.smartnotes.app.ACTION_AI_BRIEF_REFRESH"

        fun updateAll(context: Context, loading: Boolean = false) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, AiBriefWidgetProvider::class.java))
            for (id in ids) updateOne(context, manager, id, loading)
        }

        private fun updateOne(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            loading: Boolean
        ) {
            val settings = NotesRepository.loadSettings(context)
            val p = ThemeHelper.paletteFor(settings.uiTheme, settings.accentColor)
            val accent = p.accent
            val brief = NotesRepository.loadAiBrief(context)

            val views = RemoteViews(context.packageName, R.layout.widget_ai_brief)
            views.setTextColor(R.id.wa_badge, accent)
            views.setTextColor(R.id.wa_headline, p.textMain)
            views.setTextColor(R.id.wa_body, p.textSec)
            views.setTextColor(R.id.wa_footer, p.textMuted)

            if (loading) {
                views.setTextViewText(R.id.wa_badge, "✨ ИИ ДУМАЕТ...")
                views.setTextViewText(R.id.wa_headline, "Анализирую твои заметки и дела...")
                views.setTextViewText(R.id.wa_body, "Модель: ${AppSettings.prettyModelName(settings.selectedModel)}")
            } else if (brief.headline.isBlank()) {
                views.setTextViewText(R.id.wa_badge, "✨ ИИ-СВОДКА ДНЯ")
                views.setTextViewText(R.id.wa_headline, "Нажми «↻ ИИ» справа сверху")
                views.setTextViewText(
                    R.id.wa_body,
                    "Нейросеть прочитает твои заметки, вытащит главные дела и соберёт короткий план дня прямо сюда."
                )
                views.setTextViewText(
                    R.id.wa_footer,
                    "Модель: ${AppSettings.prettyModelName(settings.selectedModel)}"
                )
            } else {
                views.setTextViewText(R.id.wa_badge, "✨ ИИ-СВОДКА ДНЯ")
                views.setTextViewText(R.id.wa_headline, brief.headline)
                val bodyText = buildString {
                    brief.bullets.forEach { b ->
                        append("• ").append(b).append("\n")
                    }
                    if (brief.advice.isNotBlank()) {
                        append("→ ").append(brief.advice)
                    }
                }.trim()
                views.setTextViewText(R.id.wa_body, bodyText)
                val timePart = if (brief.formattedTime().isNotEmpty()) " • ${brief.formattedTime()}" else ""
                val modelPart = if (brief.modelUsed.isNotBlank()) {
                    AppSettings.prettyModelName(brief.modelUsed)
                } else {
                    AppSettings.prettyModelName(settings.selectedModel)
                }
                views.setTextViewText(R.id.wa_footer, "$modelPart$timePart")
            }

            val refreshIntent = Intent(context, AiBriefWidgetProvider::class.java).apply {
                action = ACTION_AI_BRIEF_REFRESH
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                4001,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wa_refresh_btn, refreshPi)

            val openAppPi = PendingIntent.getActivity(
                context,
                4002,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wa_root, openAppPi)

            manager.updateAppWidget(widgetId, views)
        }
    }
}
