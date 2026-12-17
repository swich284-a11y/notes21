package com.smartnotes.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Периодически обновляет ИИ-сводку дня в фоне (если включено в настройках
 * и есть API-ключ). Вызывается планировщиком, чтобы виджет оставался свежим.
 */
class AiBriefWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = NotesRepository.loadSettings(applicationContext)
        if (!settings.autoRefreshAiWidget || !settings.hasApiKey()) {
            return@withContext Result.success()
        }
        try {
            val notes = NotesRepository.loadNotes(applicationContext)
            val tasks = NotesRepository.collectAllTasks(applicationContext)
            val brief = AiClient.generateDailyBrief(settings, notes, tasks)
            NotesRepository.saveAiBrief(applicationContext, brief)
        } catch (_: Exception) {
            // Не роняем worker — следующий запуск попробует снова.
        }
        AiBriefWidgetProvider.updateAll(applicationContext)
        Result.success()
    }
}
