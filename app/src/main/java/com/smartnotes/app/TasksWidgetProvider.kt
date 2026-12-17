package com.smartnotes.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.widget.RemoteViews

class TasksWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateOne(context, appWidgetManager, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE_TASK -> {
                val noteId = intent.getStringExtra(EXTRA_NOTE_ID)
                val lineIdx = intent.getIntExtra(EXTRA_LINE_IDX, -1)
                if (!noteId.isNullOrEmpty() && lineIdx >= 0) {
                    NotesRepository.toggleTaskLine(context, noteId, lineIdx)
                }
                WidgetUpdater.refreshAll(context)
            }
            ACTION_REFRESH_TASKS -> updateAll(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_TASK = "com.smartnotes.app.ACTION_TOGGLE_TASK"
        const val ACTION_REFRESH_TASKS = "com.smartnotes.app.ACTION_REFRESH_TASKS"
        const val EXTRA_NOTE_ID = "extra_note_id"
        const val EXTRA_LINE_IDX = "extra_line_idx"

        private val ROW_IDS = intArrayOf(
            R.id.wt_row_0, R.id.wt_row_1, R.id.wt_row_2,
            R.id.wt_row_3, R.id.wt_row_4, R.id.wt_row_5
        )

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TasksWidgetProvider::class.java))
            for (id in ids) updateOne(context, manager, id)
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val settings = NotesRepository.loadSettings(context)
            val p = ThemeHelper.paletteFor(settings.uiTheme, settings.accentColor)
            val accent = p.accent
            val allTasks = NotesRepository.collectAllTasks(context)

            val openTasks = allTasks.filter { !it.done }
                .sortedWith(compareBy<TaskRef> { it.bucket.ordinal }.thenBy { it.dueDate ?: "9999-99-99" })
            val overdueCount = openTasks.count { it.bucket == TaskBucket.OVERDUE }
            val todayOpen = openTasks.count { it.bucket == TaskBucket.TODAY }
            val tomorrowOpen = openTasks.count { it.bucket == TaskBucket.TOMORROW }

            val todayAll = allTasks.filter { it.bucket == TaskBucket.TODAY || it.bucket == TaskBucket.OVERDUE }
            val doneCount = if (todayAll.isNotEmpty()) todayAll.count { it.done } else allTasks.count { it.done }
            val totalCount = if (todayAll.isNotEmpty()) todayAll.size else allTasks.size

            val views = RemoteViews(context.packageName, R.layout.widget_tasks)
            // Текст под текущую тему, чтобы виджет не выбивался из светлой палитры.
            views.setTextColor(R.id.wt_title, p.textMain)
            views.setTextColor(R.id.wt_empty, p.textMuted)
            views.setTextColor(R.id.wt_tag, if (overdueCount > 0) p.danger else accent)
            val tagText = when {
                overdueCount > 0 -> "🔥 ПРОСР. $overdueCount · СЕГ. $todayOpen"
                todayOpen > 0 -> "СЕГОДНЯ · $todayOpen"
                tomorrowOpen > 0 -> "ЗАВТРА · $tomorrowOpen"
                else -> "ДЕЛА · ${openTasks.size}"
            }
            views.setTextViewText(R.id.wt_tag, tagText)
            views.setTextViewText(
                R.id.wt_title,
                if (openTasks.isEmpty()) "Готово" else DateHelper.todayPrettyShort()
            )

            val progress = if (totalCount == 0) 1f else doneCount.toFloat() / totalCount.toFloat()
            val ringLabel = if (totalCount == 0) "✓" else "$doneCount/$totalCount"
            views.setImageViewBitmap(
                R.id.wt_ring,
                drawProgressRing(progress, ringLabel, accent, p)
            )

            val ordered = (openTasks + allTasks.filter { it.done }).take(ROW_IDS.size)

            if (ordered.isEmpty()) {
                views.setViewVisibility(R.id.wt_empty, View.VISIBLE)
                for (rowId in ROW_IDS) views.setViewVisibility(rowId, View.GONE)
            } else {
                views.setViewVisibility(R.id.wt_empty, View.GONE)
                for (i in ROW_IDS.indices) {
                    val rowId = ROW_IDS[i]
                    if (i < ordered.size) {
                        val t = ordered[i]
                        val prefix = when {
                            t.done -> "✓ "
                            t.bucket == TaskBucket.OVERDUE -> "! "
                            t.bucket == TaskBucket.TOMORROW -> "→ "
                            else -> "○ "
                        }
                        val suffix = when {
                            t.done -> ""
                            t.bucket == TaskBucket.TOMORROW -> " (завтра)"
                            t.bucket == TaskBucket.AFTER_TOMORROW -> " (послезавтра)"
                            else -> ""
                        }
                        views.setTextViewText(rowId, "$prefix${t.text}$suffix")
                        val rowColor = when {
                            t.done -> p.textMuted
                            t.bucket == TaskBucket.OVERDUE -> p.danger
                            else -> p.textMain
                        }
                        views.setTextColor(rowId, rowColor)
                        views.setViewVisibility(rowId, View.VISIBLE)

                        val toggleIntent = Intent(context, TasksWidgetProvider::class.java).apply {
                            action = ACTION_TOGGLE_TASK
                            putExtra(EXTRA_NOTE_ID, t.noteId)
                            putExtra(EXTRA_LINE_IDX, t.lineIndex)
                        }
                        val togglePi = PendingIntent.getBroadcast(
                            context,
                            3000 + widgetId * 10 + i,
                            toggleIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        views.setOnClickPendingIntent(rowId, togglePi)
                    } else {
                        views.setViewVisibility(rowId, View.GONE)
                    }
                }
            }

            val openMain = PendingIntent.getActivity(
                context,
                3100,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_SHORTCUT, "tasks")
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wt_left, openMain)

            val openCreate = PendingIntent.getActivity(
                context,
                3101,
                Intent(context, CreateNoteActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(CreateNoteActivity.EXTRA_DEFAULT_STYLE, NoteStyle.TASKS.name)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wt_add_btn, openCreate)

            // Кнопка принудительного обновления виджета.
            val refreshPi = PendingIntent.getBroadcast(
                context,
                3102,
                Intent(context, TasksWidgetProvider::class.java).apply {
                    action = ACTION_REFRESH_TASKS
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wt_refresh_btn, refreshPi)

            manager.updateAppWidget(widgetId, views)
        }

        private fun drawProgressRing(progress: Float, centerText: String, accentColor: Int, p: ThemePalette): Bitmap {
            val size = 160
            val stroke = 15f
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val pad = stroke / 2f + 4f
            val rect = RectF(pad, pad, size - pad, size - pad)

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                color = p.cardAlt
            }
            canvas.drawArc(rect, 0f, 360f, false, bgPaint)

            if (progress > 0f) {
                val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = stroke
                    strokeCap = Paint.Cap.ROUND
                    color = accentColor
                }
                canvas.drawArc(rect, -90f, progress.coerceIn(0f, 1f) * 360f, false, fgPaint)
            }

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = p.textMain
                textSize = if (centerText.length >= 4) 34f else 44f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val fm = textPaint.fontMetrics
            val y = size / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(centerText, size / 2f, y, textPaint)
            return bmp
        }
    }
}
