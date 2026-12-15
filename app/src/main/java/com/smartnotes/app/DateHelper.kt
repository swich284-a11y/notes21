package com.smartnotes.app

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class TaskBucket(val title: String, val emoji: String) {
    OVERDUE("Просрочено", "🔥"),
    TODAY("Сегодня", "☀️"),
    TOMORROW("Завтра", "🌤"),
    AFTER_TOMORROW("Послезавтра", "📆"),
    THIS_WEEK("На неделе", "🗓"),
    LATER("Позже", "⏳"),
    NO_DATE("Без даты", "📌")
}

object DateHelper {
    private val ISO_FMT get() = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val SHORT_RU get() = SimpleDateFormat("d MMM", Locale("ru"))
    private val WEEKDAY_RU get() = SimpleDateFormat("EEE, d MMM", Locale("ru"))
    private val FULL_WEEKDAY_RU get() = SimpleDateFormat("EEEE, d MMMM yyyy", Locale("ru"))

    private val DUE_REGEX = Regex("(?:📅\\s*|@due\\(|due:)(\\d{4}-\\d{2}-\\d{2})\\)?")

    fun todayIso(): String = offsetIso(0)

    fun offsetIso(daysFromToday: Int): String {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 12)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_YEAR, daysFromToday)
        return ISO_FMT.format(cal.time)
    }

    fun formatIso(year: Int, monthZeroBased: Int, dayOfMonth: Int): String {
        val cal = Calendar.getInstance()
        cal.set(year, monthZeroBased, dayOfMonth, 12, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return ISO_FMT.format(cal.time)
    }

    fun shiftIso(iso: String, deltaDays: Int): String? {
        val cal = parseIso(iso) ?: return null
        cal.add(Calendar.DAY_OF_YEAR, deltaDays)
        return ISO_FMT.format(cal.time)
    }

    fun parseIso(iso: String): Calendar? {
        return try {
            val parts = iso.trim().split("-")
            if (parts.size != 3) return null
            val y = parts[0].toInt()
            val m = parts[1].toInt() - 1
            val d = parts[2].toInt()
            Calendar.getInstance().apply {
                isLenient = false
                set(y, m, d, 12, 0, 0)
                set(Calendar.MILLISECOND, 0)
                time // validate
            }
        } catch (_: Exception) {
            null
        }
    }

    fun daysFromToday(dueIso: String?): Int? {
        if (dueIso.isNullOrBlank()) return null
        val target = parseIso(dueIso) ?: return null
        val today = parseIso(todayIso()) ?: return null
        val diffMs = target.timeInMillis - today.timeInMillis
        return (diffMs.toDouble() / 86_400_000.0).roundToInt()
    }

    fun bucketFor(dueIso: String?): TaskBucket {
        val diff = daysFromToday(dueIso) ?: return TaskBucket.NO_DATE
        return when {
            diff < 0 -> TaskBucket.OVERDUE
            diff == 0 -> TaskBucket.TODAY
            diff == 1 -> TaskBucket.TOMORROW
            diff == 2 -> TaskBucket.AFTER_TOMORROW
            diff in 3..7 -> TaskBucket.THIS_WEEK
            else -> TaskBucket.LATER
        }
    }

    fun extractDueDate(line: String): String? {
        val match = DUE_REGEX.find(line) ?: return null
        val iso = match.groupValues[1]
        return if (parseIso(iso) != null) iso else null
    }

    fun stripDueDate(text: String): String {
        return DUE_REGEX.replace(text, "").replace(Regex("\\s{2,}"), " ").trim()
    }

    fun applyDueDateToLine(line: String, newDueIso: String?): String {
        val cleaned = DUE_REGEX.replace(line, "").trimEnd()
        return if (newDueIso.isNullOrBlank()) cleaned else "$cleaned 📅 $newDueIso"
    }

    fun formatDueBadge(dueIso: String?): String? {
        if (dueIso.isNullOrBlank()) return null
        val diff = daysFromToday(dueIso) ?: return dueIso
        val cal = parseIso(dueIso) ?: return dueIso
        return when {
            diff < -1 -> "Просрочено · ${SHORT_RU.format(cal.time)}"
            diff == -1 -> "Вчера"
            diff == 0 -> "Сегодня"
            diff == 1 -> "Завтра"
            diff == 2 -> "Послезавтра"
            diff in 3..7 -> WEEKDAY_RU.format(cal.time).replaceFirstChar { it.uppercase() }
            else -> SHORT_RU.format(cal.time)
        }
    }

    fun sectionHeader(bucket: TaskBucket): String {
        return when (bucket) {
            TaskBucket.TODAY -> "${bucket.emoji} ${bucket.title} · ${shortOffset(0)}"
            TaskBucket.TOMORROW -> "${bucket.emoji} ${bucket.title} · ${shortOffset(1)}"
            TaskBucket.AFTER_TOMORROW -> "${bucket.emoji} ${bucket.title} · ${shortOffset(2)}"
            else -> "${bucket.emoji} ${bucket.title}"
        }
    }

    private fun shortOffset(days: Int): String {
        val cal = parseIso(offsetIso(days)) ?: return ""
        return SHORT_RU.format(cal.time)
    }

    fun aiDateContext(): String {
        val todayCal = Calendar.getInstance()
        val todayFull = FULL_WEEKDAY_RU.format(todayCal.time)
        return "Текущая дата: $todayFull (${offsetIso(0)}). Завтра: ${offsetIso(1)}. Послезавтра: ${offsetIso(2)}. Через неделю: ${offsetIso(7)}."
    }

    fun todayPrettyShort(): String = SHORT_RU.format(Date())
}
