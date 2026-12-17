package com.smartnotes.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object NotesRepository {
    private const val PREFS_NOTES = "smart_notes_v3_data"
    private const val KEY_NOTES = "notes_json"
    private const val KEY_CHATS = "chats_json"
    private const val KEY_AI_BRIEF = "ai_brief_json"
    private const val KEY_DRAFT = "create_draft"
    private const val PREFS_SETTINGS = "smart_notes_v3_settings"

    const val TRASH_KEEP_DAYS = 30
    private const val TRASH_KEEP_MS = TRASH_KEEP_DAYS * 24L * 60 * 60 * 1000
    private const val PLANNER_NOTE_TITLE = "Планировщик задач"

    private val lock = Any()

    private fun loadAllRaw(context: Context): MutableList<NoteItem> {
        val raw = context.getSharedPreferences(PREFS_NOTES, Context.MODE_PRIVATE)
            .getString(KEY_NOTES, null)
        if (raw.isNullOrBlank()) {
            val welcome = welcomeNotes()
            saveAllRaw(context, welcome)
            return welcome
        }
        val list = mutableListOf<NoteItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                runCatching { list.add(NoteItem.fromJson(arr.getJSONObject(i))) }
            }
        } catch (_: Exception) {
            return mutableListOf()
        }
        val cutoff = System.currentTimeMillis() - TRASH_KEEP_MS
        if (list.any { it.isTrashed && it.deletedAt < cutoff }) {
            list.removeAll { it.isTrashed && it.deletedAt < cutoff }
            saveAllRaw(context, list)
        }
        return list
    }

    private fun saveAllRaw(context: Context, notes: List<NoteItem>) {
        val arr = JSONArray()
        for (n in notes) arr.put(n.toJson())
        context.getSharedPreferences(PREFS_NOTES, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NOTES, arr.toString())
            .apply()
    }

    private fun welcomeNotes(): MutableList<NoteItem> {
        val now = System.currentTimeMillis()
        val today = DateHelper.todayIso()
        val tomorrow = DateHelper.offsetIso(1)
        val guideNote = NoteItem(
            id = UUID.randomUUID().toString(),
            title = "Фишки SmartNotes",
            markdown = "Здесь собраны лучшие штуки из Obsidian, планировщика и ИИ-чата:\n\n## Задачи по дням\nДобавляй дату к чекбоксу в формате `📅 YYYY-MM-DD` — во вкладке **Дела** всё само разложится на Сегодня, Завтра, Послезавтра и дальше. Эти же даты понимает плагин Obsidian Tasks.\n\n## ИИ-чат и любой API\nНажми **🤖** в шапке, чтобы открыть чат с нейросетью и в один тап сохранить диалог или отдельный ответ в заметку и Obsidian. В настройках можно подключить любой API (OpenAI-совместимый, Gemini Native, Claude Native) и сохранить профили.\n\n## Таблицы и связи\n| Функция | Как работает |\n| --- | --- |\n| Связи | Пиши `[[Название]]`, как в [[Стартовый чеклист]] |\n| Обновления | Укажи свой GitHub-репозиторий в настройках |\n| Синхронизация | Выгрузка всех заметок и подтягивание из папки Obsidian |",
            tags = mutableListOf("гайд", "obsidian"),
            colorTag = "green",
            createdAt = now - 60_000L,
            updatedAt = now - 60_000L
        )
        val startNote = NoteItem(
            id = UUID.randomUUID().toString(),
            title = "Стартовый чеклист",
            markdown = "Кидай сюда поток мыслей текстом или голосом — нейросеть оформит заметку, расставит даты задач и разложит по тегам. Подробнее смотри в [[Фишки SmartNotes]].\n\n## Настроить за 2 минуты\n- [ ] Зайти в ⋮ → Настройки и подключить свой API-ключ 📅 $today\n- [ ] Добавить на рабочий стол виджеты **Мои дела** и **ИИ-сводка дня** 📅 $today\n- [ ] Попробовать перенести задачу на другой день долгим нажатием 📅 $tomorrow",
            tags = mutableListOf("старт", "дела"),
            pinned = true,
            colorTag = "orange",
            createdAt = now,
            updatedAt = now
        )
        return mutableListOf(startNote, guideNote)
    }

    fun loadNotes(context: Context): MutableList<NoteItem> {
        return loadAllRaw(context)
            .filter { !it.isTrashed }
            .sortedWith(compareByDescending<NoteItem> { it.pinned }.thenByDescending { it.updatedAt })
            .toMutableList()
    }

    fun sortNotes(notes: List<NoteItem>, mode: String): List<NoteItem> {
        val pinnedFirst = compareByDescending<NoteItem> { it.pinned }
        return when (mode) {
            AppSettings.SORT_CREATED -> notes.sortedWith(pinnedFirst.thenByDescending { it.createdAt })
            AppSettings.SORT_TITLE -> notes.sortedWith(pinnedFirst.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            else -> notes.sortedWith(pinnedFirst.thenByDescending { it.updatedAt })
        }
    }

    fun getNoteById(context: Context, id: String): NoteItem? {
        return loadAllRaw(context).firstOrNull { it.id == id }
    }

    fun findNoteByTitle(context: Context, title: String): NoteItem? {
        val target = title.trim()
        return loadNotes(context).firstOrNull { it.title.equals(target, ignoreCase = true) }
    }

    fun findNoteByFileName(context: Context, fileName: String): NoteItem? {
        val target = fileName.trim()
        if (target.isEmpty()) return null
        return loadAllRaw(context).firstOrNull { it.fileName.equals(target, ignoreCase = true) }
    }

    fun findBacklinks(context: Context, targetNote: NoteItem): List<NoteItem> {
        val targetTitle = targetNote.title.trim()
        if (targetTitle.isEmpty()) return emptyList()
        return loadNotes(context).filter { other ->
            other.id != targetNote.id &&
                other.outgoingWikiLinks().any { it.equals(targetTitle, ignoreCase = true) }
        }
    }

    fun getOrCreateTodayNote(context: Context): NoteItem {
        val dateIso = DateHelper.todayIso()
        val prettyDate = SimpleDateFormat("d MMMM", Locale("ru")).format(Date())
        val title = "$dateIso • $prettyDate"

        val existing = loadNotes(context).firstOrNull {
            it.title.startsWith(dateIso) || (it.tags.contains("день") && it.title.contains(prettyDate, ignoreCase = true))
        }
        if (existing != null) return existing

        val now = System.currentTimeMillis()
        val daily = NoteItem(
            id = UUID.randomUUID().toString(),
            title = title,
            markdown = "## Главный фокус\n- [ ] Самое важное дело на сегодня 📅 $dateIso\n\n## План и задачи\n- [ ]  📅 $dateIso\n\n## Мысли и итоги дня\n> Записывай сюда всё, что пришло в голову за день.",
            tags = mutableListOf("день"),
            colorTag = "cyan",
            createdAt = now,
            updatedAt = now,
            fileName = "$dateIso.md"
        )
        upsertNote(context, daily)
        return daily
    }

    fun upsertNote(context: Context, note: NoteItem) = synchronized(lock) {
        val all = loadAllRaw(context)
        val idx = all.indexOfFirst { it.id == note.id }
        if (idx >= 0) all[idx] = note else all.add(0, note)
        saveAllRaw(context, all)
    }

    fun duplicateNote(context: Context, source: NoteItem): NoteItem {
        val now = System.currentTimeMillis()
        val copy = NoteItem(
            id = UUID.randomUUID().toString(),
            title = "${source.title} (копия)",
            markdown = source.markdown,
            rawInput = source.rawInput,
            tags = source.tags.toMutableList(),
            colorTag = source.colorTag,
            createdAt = now,
            updatedAt = now
        )
        upsertNote(context, copy)
        return copy
    }

    fun moveToTrash(context: Context, id: String) = synchronized(lock) {
        val all = loadAllRaw(context)
        all.firstOrNull { it.id == id }?.let {
            it.deletedAt = System.currentTimeMillis()
            it.pinned = false
        }
        saveAllRaw(context, all)
    }

    fun restoreFromTrash(context: Context, id: String) = synchronized(lock) {
        val all = loadAllRaw(context)
        all.firstOrNull { it.id == id }?.let {
            it.deletedAt = 0L
            it.updatedAt = System.currentTimeMillis()
        }
        saveAllRaw(context, all)
    }

    fun loadTrash(context: Context): List<NoteItem> {
        return loadAllRaw(context).filter { it.isTrashed }.sortedByDescending { it.deletedAt }
    }

    fun deleteForever(context: Context, id: String) = synchronized(lock) {
        saveAllRaw(context, loadAllRaw(context).filter { it.id != id })
    }

    fun emptyTrash(context: Context) = synchronized(lock) {
        saveAllRaw(context, loadAllRaw(context).filter { !it.isTrashed })
    }

    // ---------- tasks & day planner ----------

    fun collectAllTasks(context: Context): List<TaskRef> {
        val out = mutableListOf<TaskRef>()
        for (note in loadNotes(context)) {
            note.markdown.lines().forEachIndexed { idx, rawLine ->
                val trimmed = rawLine.trim()
                val isOpen = trimmed.startsWith("- [ ] ")
                val isDone = trimmed.startsWith("- [x] ", ignoreCase = true)
                if (isOpen || isDone) {
                    val body = trimmed.substring(6)
                    val due = DateHelper.extractDueDate(body)
                    val clean = DateHelper.stripDueDate(body).replace("**", "").trim()
                    if (clean.isNotEmpty()) {
                        out.add(TaskRef(note.id, note.title, idx, clean, done = isDone, dueDate = due))
                    }
                }
            }
        }
        return out
    }

    fun toggleTaskLine(context: Context, noteId: String, lineIndex: Int): NoteItem? {
        return synchronized(lock) {
            val note = getNoteById(context, noteId) ?: return@synchronized null
            val lines = note.markdown.lines().toMutableList()
            if (lineIndex !in lines.indices) return@synchronized null

            val cur = lines[lineIndex]
            val trimmed = cur.trim()
            lines[lineIndex] = when {
                trimmed.startsWith("- [ ] ") -> cur.replaceFirst("- [ ] ", "- [x] ")
                trimmed.startsWith("- [x] ", ignoreCase = true) -> cur.replaceFirst(Regex("- \\[[xX]] "), "- [ ] ")
                else -> return@synchronized null
            }
            note.markdown = lines.joinToString("\n")
            note.updatedAt = System.currentTimeMillis()
            upsertNote(context, note)
            note
        }
    }

    fun rescheduleTask(context: Context, noteId: String, lineIndex: Int, newDueIso: String?): NoteItem? {
        return synchronized(lock) {
            val note = getNoteById(context, noteId) ?: return@synchronized null
            val lines = note.markdown.lines().toMutableList()
            if (lineIndex !in lines.indices) return@synchronized null
            lines[lineIndex] = DateHelper.applyDueDateToLine(lines[lineIndex], newDueIso)
            note.markdown = lines.joinToString("\n")
            note.updatedAt = System.currentTimeMillis()
            upsertNote(context, note)
            note
        }
    }

    fun rescheduleAllOverdueToToday(context: Context): Int {
        return synchronized(lock) {
            val today = DateHelper.todayIso()
            val all = loadAllRaw(context)
            var moved = 0
            for (note in all) {
                if (note.isTrashed) continue
                val lines = note.markdown.lines().toMutableList()
                var touched = false
                for (i in lines.indices) {
                    val trimmed = lines[i].trim()
                    if (trimmed.startsWith("- [ ] ")) {
                        val due = DateHelper.extractDueDate(trimmed)
                        if (due != null && DateHelper.bucketFor(due) == TaskBucket.OVERDUE) {
                            lines[i] = DateHelper.applyDueDateToLine(lines[i], today)
                            touched = true
                            moved++
                        }
                    }
                }
                if (touched) {
                    note.markdown = lines.joinToString("\n")
                    note.updatedAt = System.currentTimeMillis()
                }
            }
            if (moved > 0) saveAllRaw(context, all)
            moved
        }
    }

    fun addQuickTask(context: Context, taskText: String, dueDateIso: String?): NoteItem {
        return synchronized(lock) {
            val clean = taskText.trim()
            val line = if (dueDateIso.isNullOrBlank()) "- [ ] $clean" else "- [ ] $clean 📅 $dueDateIso"
            val existing = findNoteByTitle(context, PLANNER_NOTE_TITLE)
            val now = System.currentTimeMillis()
            val target = if (existing != null) {
                existing.markdown = if (existing.markdown.isBlank()) {
                    "## Задачи\n$line"
                } else {
                    "${existing.markdown.trimEnd()}\n$line"
                }
                existing.updatedAt = now
                existing
            } else {
                NoteItem(
                    id = UUID.randomUUID().toString(),
                    title = PLANNER_NOTE_TITLE,
                    markdown = "## Задачи\n$line",
                    tags = mutableListOf("дела"),
                    colorTag = "orange",
                    createdAt = now,
                    updatedAt = now,
                    fileName = "$PLANNER_NOTE_TITLE.md"
                )
            }
            upsertNote(context, target)
            target
        }
    }

    // ---------- AI chats ----------

    fun loadChats(context: Context): MutableList<ChatSession> {
        val raw = context.getSharedPreferences(PREFS_NOTES, Context.MODE_PRIVATE)
            .getString(KEY_CHATS, null) ?: return mutableListOf()
        val list = mutableListOf<ChatSession>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                runCatching { list.add(ChatSession.fromJson(arr.getJSONObject(i))) }
            }
        } catch (_: Exception) {
            return mutableListOf()
        }
        return list.sortedByDescending { it.updatedAt }.toMutableList()
    }

    fun saveChats(context: Context, chats: List<ChatSession>) {
        val arr = JSONArray()
        chats.take(40).forEach { arr.put(it.toJson()) }
        context.getSharedPreferences(PREFS_NOTES, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CHATS, arr.toString())
            .apply()
    }

    fun upsertChat(context: Context, chat: ChatSession) = synchronized(lock) {
        val all = loadChats(context)
        val idx = all.indexOfFirst { it.id == chat.id }
        if (idx >= 0) all[idx] = chat else all.add(0, chat)
        saveChats(context, all)
    }

    fun deleteChat(context: Context, chatId: String) = synchronized(lock) {
        saveChats(context, loadChats(context).filter { it.id != chatId })
    }

    fun saveChatAsNote(context: Context, chat: ChatSession): NoteItem {
        val now = System.currentTimeMillis()
        val note = NoteItem(
            id = UUID.randomUUID().toString(),
            title = chat.title.ifBlank { "Чат с ИИ" },
            markdown = chat.toMarkdownBody(),
            tags = mutableListOf("чат", "ии"),
            colorTag = "purple",
            createdAt = now,
            updatedAt = now
        )
        note.ensureFileName()
        upsertNote(context, note)
        return note
    }

    // ---------- exact vault snapshot / rollback (for AI Organizer undo) ----------

    fun exportNotesSnapshot(context: Context): String {
        val arr = JSONArray()
        loadAllRaw(context).forEach { arr.put(it.toJson()) }
        return arr.toString()
    }

    fun restoreNotesSnapshot(context: Context, snapshotJson: String) = synchronized(lock) {
        val list = mutableListOf<NoteItem>()
        val arr = JSONArray(snapshotJson)
        for (i in 0 until arr.length()) {
            runCatching { list.add(NoteItem.fromJson(arr.getJSONObject(i))) }
        }
        saveAllRaw(context, list)
    }

    // ---------- backup / import ----------

    fun exportBackupJson(context: Context): String {
        val notesArr = JSONArray()
        loadAllRaw(context).forEach { notesArr.put(it.toJson()) }
        val chatsArr = JSONArray()
        loadChats(context).forEach { chatsArr.put(it.toJson()) }
        return JSONObject().apply {
            put("app", "SmartNotes")
            put("version", 5)
            put("exportedAt", System.currentTimeMillis())
            put("notes", notesArr)
            put("chats", chatsArr)
        }.toString(2)
    }

    fun importBackupJson(context: Context, json: String): Int {
        return synchronized(lock) {
            val trimmed = json.trim()
            val rootObj = if (trimmed.startsWith("[")) null else JSONObject(trimmed)
            val arr = if (rootObj == null) JSONArray(trimmed) else rootObj.getJSONArray("notes")
            val all = loadAllRaw(context)
            var changed = 0
            for (i in 0 until arr.length()) {
                val incoming = runCatching { NoteItem.fromJson(arr.getJSONObject(i)) }.getOrNull() ?: continue
                val idx = all.indexOfFirst { it.id == incoming.id }
                if (idx < 0) {
                    all.add(incoming)
                    changed++
                } else if (incoming.updatedAt > all[idx].updatedAt) {
                    all[idx] = incoming
                    changed++
                }
            }
            saveAllRaw(context, all)

            val chatsArr = rootObj?.optJSONArray("chats")
            if (chatsArr != null) {
                val allChats = loadChats(context)
                for (i in 0 until chatsArr.length()) {
                    val c = runCatching { ChatSession.fromJson(chatsArr.getJSONObject(i)) }.getOrNull() ?: continue
                    val idx = allChats.indexOfFirst { it.id == c.id }
                    if (idx < 0) allChats.add(c)
                    else if (c.updatedAt > allChats[idx].updatedAt) allChats[idx] = c
                }
                saveChats(context, allChats)
            }
            changed
        }
    }

    fun parseMarkdownFile(fileName: String, content: String): Triple<String, MutableList<String>, String> {
        var body = content.replace("\r\n", "\n")
        val tags = mutableListOf<String>()
        if (body.startsWith("---\n")) {
            val end = body.indexOf("\n---", 4)
            if (end > 0) {
                val front = body.substring(4, end)
                var inTags = false
                for (line in front.lines()) {
                    val l = line.trim()
                    when {
                        l.startsWith("tags:") -> {
                            inTags = true
                            val inline = l.removePrefix("tags:").trim().trim('[', ']')
                            inline.split(',').map { it.trim().trim('"', '\'', '#') }
                                .filter { it.isNotEmpty() }.forEach { tags.add(it) }
                        }
                        inTags && l.startsWith("- ") -> tags.add(l.removePrefix("- ").trim().trim('"', '\'', '#'))
                        l.isNotEmpty() -> inTags = false
                    }
                }
                body = body.substring(end + 4).trimStart('\n', '-').trimStart()
            }
        }
        var title = fileName.removeSuffix(".md").removeSuffix(".markdown").removeSuffix(".txt").trim()
        val firstLine = body.lines().firstOrNull()?.trim().orEmpty()
        if (firstLine.startsWith("# ")) {
            title = firstLine.removePrefix("# ").trim()
            body = body.lines().drop(1).joinToString("\n").trim()
        }
        return Triple(title.ifBlank { "Импорт" }, tags.distinct().toMutableList(), body.trim())
    }

    fun importMarkdown(context: Context, fileName: String, content: String, lastModified: Long = System.currentTimeMillis()): NoteItem {
        val (title, tags, body) = parseMarkdownFile(fileName, content)
        val note = NoteItem(
            id = UUID.randomUUID().toString(),
            title = title,
            markdown = body,
            rawInput = "",
            tags = tags,
            createdAt = lastModified,
            updatedAt = lastModified,
            fileName = if (fileName.endsWith(".md", ignoreCase = true)) fileName else "",
            syncedLocal = true
        )
        upsertNote(context, note)
        return note
    }

    // ---------- create screen draft ----------

    fun saveDraft(context: Context, text: String) {
        context.getSharedPreferences(PREFS_NOTES, Context.MODE_PRIVATE)
            .edit().putString(KEY_DRAFT, text).apply()
    }

    fun loadDraft(context: Context): String =
        context.getSharedPreferences(PREFS_NOTES, Context.MODE_PRIVATE).getString(KEY_DRAFT, "") ?: ""

    fun clearDraft(context: Context) = saveDraft(context, "")

    // ---------- AI brief ----------

    fun loadAiBrief(context: Context): AiDailyBrief {
        val raw = context.getSharedPreferences(PREFS_NOTES, Context.MODE_PRIVATE)
            .getString(KEY_AI_BRIEF, null) ?: return AiDailyBrief()
        return try {
            val o = JSONObject(raw)
            val bullets = mutableListOf<String>()
            val bArr = o.optJSONArray("bullets")
            if (bArr != null) {
                for (i in 0 until bArr.length()) {
                    val s = bArr.optString(i, "").trim()
                    if (s.isNotEmpty()) bullets.add(s)
                }
            }
            AiDailyBrief(
                headline = o.optString("headline", ""),
                bullets = bullets,
                advice = o.optString("advice", ""),
                modelUsed = o.optString("modelUsed", ""),
                updatedAt = o.optLong("updatedAt", 0L)
            )
        } catch (_: Exception) {
            AiDailyBrief()
        }
    }

    fun saveAiBrief(context: Context, brief: AiDailyBrief) {
        val bArr = JSONArray()
        brief.bullets.forEach { bArr.put(it) }
        val o = JSONObject().apply {
            put("headline", brief.headline)
            put("bullets", bArr)
            put("advice", brief.advice)
            put("modelUsed", brief.modelUsed)
            put("updatedAt", brief.updatedAt)
        }
        context.getSharedPreferences(PREFS_NOTES, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AI_BRIEF, o.toString())
            .apply()
    }

    // ---------- settings ----------

    private fun readStringList(raw: String?): MutableList<String> {
        val out = mutableListOf<String>()
        if (raw.isNullOrBlank()) return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val id = arr.optString(i, "").trim()
                if (id.isNotEmpty()) out.add(id)
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun loadSettings(context: Context): AppSettings {
        val p = context.getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
        val cached = readStringList(p.getString("cachedModels", null))
        val custom = readStringList(p.getString("customModels", null))

        val profiles = mutableListOf<AiProfile>()
        val profilesRaw = p.getString("profiles", null)
        if (!profilesRaw.isNullOrBlank()) {
            try {
                val arr = JSONArray(profilesRaw)
                for (i in 0 until arr.length()) {
                    runCatching { profiles.add(AiProfile.fromJson(arr.getJSONObject(i))) }
                }
            } catch (_: Exception) {
            }
        }

        return AppSettings(
            apiProtocol = p.getString("apiProtocol", ApiProtocol.OPENAI.key) ?: ApiProtocol.OPENAI.key,
            apiBaseUrl = p.getString("apiBaseUrl", "https://api.anywai.ru/v1") ?: "https://api.anywai.ru/v1",
            apiKey = p.getString("apiKey", "") ?: "",
            selectedModel = p.getString("selectedModel", "deepseek-chat") ?: "deepseek-chat",
            cachedModels = cached,
            customModels = custom,
            profiles = profiles,
            activeProfileId = p.getString("activeProfileId", "") ?: "",
            uiTheme = p.getString("uiTheme", ThemeHelper.THEME_CREAM) ?: ThemeHelper.THEME_CREAM,
            notesGridMode = p.getBoolean("notesGridMode", true),
            accentColor = p.getString("accentColor", "orange") ?: "orange",
            autoRefreshAiWidget = p.getBoolean("autoRefreshAiWidget", false),
            githubEnabled = p.getBoolean("githubEnabled", false),
            githubToken = p.getString("githubToken", "") ?: "",
            githubRepo = p.getString("githubRepo", "") ?: "",
            githubFolder = p.getString("githubFolder", "Inbox") ?: "Inbox",
            localFolderUri = p.getString("localFolderUri", "") ?: "",
            sortMode = p.getString("sortMode", AppSettings.SORT_UPDATED) ?: AppSettings.SORT_UPDATED,
            updateRepo = p.getString("updateRepo", "") ?: "",
            dismissedUpdateTag = p.getString("dismissedUpdateTag", "") ?: ""
        )
    }

    fun saveSettings(context: Context, s: AppSettings) {
        val cachedArr = JSONArray()
        s.cachedModels.distinct().forEach { cachedArr.put(it) }
        val customArr = JSONArray()
        s.customModels.distinct().forEach { customArr.put(it) }
        val profArr = JSONArray()
        s.profiles.forEach { profArr.put(it.toJson()) }

        context.getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putString("apiProtocol", s.apiProtocol)
            .putString("apiBaseUrl", s.apiBaseUrl.trim())
            .putString("apiKey", s.apiKey.trim())
            .putString("selectedModel", s.selectedModel.trim().ifBlank { "deepseek-chat" })
            .putString("cachedModels", cachedArr.toString())
            .putString("customModels", customArr.toString())
            .putString("profiles", profArr.toString())
            .putString("activeProfileId", s.activeProfileId)
            .putString("uiTheme", s.uiTheme)
            .putBoolean("notesGridMode", s.notesGridMode)
            .putString("accentColor", s.accentColor)
            .putBoolean("autoRefreshAiWidget", s.autoRefreshAiWidget)
            .putBoolean("githubEnabled", s.githubEnabled)
            .putString("githubToken", s.githubToken.trim())
            .putString("githubRepo", s.githubRepo.trim())
            .putString("githubFolder", s.githubFolder.trim())
            .putString("localFolderUri", s.localFolderUri.trim())
            .putString("sortMode", s.sortMode)
            .putString("updateRepo", s.updateRepo.trim())
            .putString("dismissedUpdateTag", s.dismissedUpdateTag.trim())
            .apply()
    }
}
