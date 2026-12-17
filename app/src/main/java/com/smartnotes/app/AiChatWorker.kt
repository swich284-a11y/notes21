package com.smartnotes.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Выполняет ИИ-запрос в фоне через WorkManager, поэтому ответ приходит,
 * даже если пользователь закрыл экран чата или всё приложение.
 *
 * Входные данные (inputData):
 *   chatId       — id сессии чата
 *   organizer    — true/false, режим организатора базы
 *   focusNoteId  — опционально, id заметки в фокусе
 *
 * Результат: пишет ответ прямо в хранилище через NotesRepository.
 */
class AiChatWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val chatId = inputData.getString(KEY_CHAT_ID)
        val organizer = inputData.getBoolean(KEY_ORGANIZER, false)
        val focusNoteId = inputData.getString(KEY_FOCUS_NOTE_ID)

        if (chatId.isNullOrBlank()) return@withContext Result.failure()

        val settings = NotesRepository.loadSettings(applicationContext)
        val chat = NotesRepository.loadChats(applicationContext).firstOrNull { it.id == chatId }
            ?: return@withContext Result.failure()

        // Отмечаем последнее пользовательское сообщение как ожидающее ответ.
        val userMsg = chat.messages.lastOrNull { it.role == "user" && it.pending }
        if (userMsg != null) {
            userMsg.pending = true
        }

        val history = chat.messages.filter { it.role in listOf("user", "assistant") }.toList()
        val focusId = focusNoteId?.takeIf { it.isNotBlank() }

        return@withContext try {
            val reply: ChatMessage = if (organizer) {
                val snapshot = VaultOrganizer.buildVaultSnapshot(applicationContext, focusId)
                val res = AiClient.sendOrganizerChat(settings, history, snapshot)
                ChatMessage(
                    role = "assistant",
                    text = res.reply,
                    actionsJson = VaultAction.listToJson(res.actions)
                )
            } else {
                val text = AiClient.sendChat(settings, history, null)
                ChatMessage(role = "assistant", text = text)
            }

            // Перезагружаем сессию (вдруг она поменялась) и дописываем ответ.
            val fresh = NotesRepository.loadChats(applicationContext).firstOrNull { it.id == chatId }
            if (fresh != null) {
                fresh.messages.forEach { if (it.pending && it.role == "user") it.pending = false }
                fresh.messages.add(reply)
                fresh.updatedAt = System.currentTimeMillis()
                NotesRepository.upsertChat(applicationContext, fresh)
            } else {
                chat.messages.forEach { if (it.pending && it.role == "user") it.pending = false }
                chat.messages.add(reply)
                chat.updatedAt = System.currentTimeMillis()
                NotesRepository.upsertChat(applicationContext, chat)
            }
            Result.success()
        } catch (e: Exception) {
            // Оставляем pending-флаг на пользовательском сообщении, чтобы UI показал ошибку,
            // но не теряем саму сессию. Ошибку кладём как assistant-сообщение с текстом.
            val fresh = NotesRepository.loadChats(applicationContext).firstOrNull { it.id == chatId }
            if (fresh != null) {
                fresh.messages.forEach { if (it.pending && it.role == "user") it.pending = false }
                fresh.messages.add(
                    ChatMessage(
                        role = "assistant",
                        text = "⚠️ Ошибка: ${e.message ?: "не удалось получить ответ"}"
                    )
                )
                fresh.updatedAt = System.currentTimeMillis()
                NotesRepository.upsertChat(applicationContext, fresh)
            }
            Result.success() // не повторяем, ошибка уже сохранена
        }
    }

    companion object {
        const val KEY_CHAT_ID = "chat_id"
        const val KEY_ORGANIZER = "organizer"
        const val KEY_FOCUS_NOTE_ID = "focus_note_id"
        const val WORK_NAME_PREFIX = "ai_chat_"
    }
}
