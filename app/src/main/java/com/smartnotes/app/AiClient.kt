package com.smartnotes.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class FormattedNoteResult(
    val title: String,
    val tags: MutableList<String>,
    val markdown: String
)

object AiClient {

    private fun ensureScheme(raw: String, fallback: String): String {
        var u = raw.trim().ifBlank { fallback }
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            u = "https://$u"
        }
        return u.trimEnd('/')
    }

    fun resolveChatEndpoint(settings: AppSettings): String {
        val protocol = settings.protocolEnum()
        val model = settings.selectedModel.trim().ifBlank { "deepseek-chat" }
        val base = ensureScheme(settings.apiBaseUrl, protocol.defaultUrl)
        return when (protocol) {
            ApiProtocol.OPENAI -> {
                when {
                    base.endsWith("/chat/completions") -> base
                    base.endsWith("/models") -> base.removeSuffix("/models") + "/chat/completions"
                    else -> {
                        val afterScheme = base.substringAfter("://")
                        if (!afterScheme.contains("/")) "$base/v1/chat/completions"
                        else "$base/chat/completions"
                    }
                }
            }
            ApiProtocol.GEMINI -> {
                if (base.contains(":generateContent")) base
                else {
                    val cleanBase = if (base.endsWith("/models")) base.removeSuffix("/models") else base
                    val encodedModel = URLEncoder.encode(model.removePrefix("models/"), "UTF-8")
                    "$cleanBase/models/$encodedModel:generateContent"
                }
            }
            ApiProtocol.ANTHROPIC -> {
                when {
                    base.endsWith("/messages") -> base
                    base.endsWith("/v1") -> "$base/messages"
                    else -> {
                        val afterScheme = base.substringAfter("://")
                        if (!afterScheme.contains("/")) "$base/v1/messages"
                        else "$base/messages"
                    }
                }
            }
        }
    }

    fun resolveModelsEndpoint(settings: AppSettings): String {
        val protocol = settings.protocolEnum()
        val base = ensureScheme(settings.apiBaseUrl, protocol.defaultUrl)
        return when (protocol) {
            ApiProtocol.OPENAI -> {
                when {
                    base.endsWith("/models") -> base
                    base.endsWith("/chat/completions") -> base.removeSuffix("/chat/completions") + "/models"
                    else -> {
                        val afterScheme = base.substringAfter("://")
                        if (!afterScheme.contains("/")) "$base/v1/models"
                        else "$base/models"
                    }
                }
            }
            ApiProtocol.GEMINI -> {
                val cleanBase = base.substringBefore("/models")
                "$cleanBase/models"
            }
            ApiProtocol.ANTHROPIC -> {
                when {
                    base.endsWith("/models") -> base
                    base.endsWith("/messages") -> base.removeSuffix("/messages") + "/models"
                    base.endsWith("/v1") -> "$base/models"
                    else -> "$base/v1/models"
                }
            }
        }
    }

    fun fetchAvailableModels(settings: AppSettings): List<String> {
        val protocol = settings.protocolEnum()
        val key = settings.apiKey.trim()
        val url = resolveModelsEndpoint(settings)
        val headers = authHeaders(protocol, key)
        val responseStr = httpRequest("GET", url, headers, null)
        val json = JSONObject(responseStr)
        val result = mutableListOf<String>()

        when (protocol) {
            ApiProtocol.GEMINI -> {
                val arr = json.optJSONArray("models")
                    ?: throw IllegalStateException("Сервер не вернул список models")
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").removePrefix("models/").trim()
                    if (name.isNotEmpty()) result.add(name)
                }
            }
            else -> {
                val arr = json.optJSONArray("data")
                    ?: json.optJSONArray("models")
                    ?: throw IllegalStateException("Сервер не вернул список моделей (можно вписать ID модели вручную)")
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").ifBlank { obj.optString("name", "") }.trim()
                    if (id.isNotEmpty()) result.add(id)
                }
            }
        }
        return result.distinct().sorted()
    }

    fun formatNote(
        settings: AppSettings,
        rawText: String,
        style: NoteStyle,
        existingTitles: List<String> = emptyList()
    ): FormattedNoteResult {
        val titlesHint = if (existingTitles.isNotEmpty()) {
            val sample = existingTitles.take(15).joinToString(", ")
            "Если текст логично связан с одной из существующих заметок пользователя ($sample), можешь упомянуть её ссылкой в формате [[Точное название]].\n"
        } else {
            ""
        }

        val systemPrompt = buildString {
            append("Ты умный редактор заметок в стиле Obsidian. Преврати черновой текст пользователя в красивую, чистую заметку на русском языке в формате Markdown.\n")
            append(DateHelper.aiDateContext()).append("\n")
            append("Режим оформления: ").append(style.instruction).append("\n")
            append(titlesHint)
            append("Правила: сохраняй все реальные факты, даты, числа и детали. Не выдумывай лишнего. Исправляй опечатки.\n")
            append("Если в тексте есть задачи с привязкой ко дню (сегодня, завтра, послезавтра, день недели или конкретная дата), ставь в конце строки чекбокса дату в формате 📅 YYYY-MM-DD (например: - [ ] Сдать пробник 📅 2026-12-16).\n")
            append("Используй базовый Markdown: подзаголовки ##, списки -, чекбоксы - [ ], таблицы | a | b |, жирный **текст**, цитаты >.\n")
            append("Верни СТРОГО валидный JSON без пояснений и лишнего текста вокруг:\n")
            append("{\"title\": \"Короткий заголовок до 6 слов\", \"tags\": [\"тег1\", \"тег2\"], \"markdown\": \"Тело заметки без главного #\"}")
        }

        val content = chatCompletion(settings, systemPrompt, listOf("user" to rawText))
        val obj = extractJsonObject(content)

        val title = obj.optString("title", "").trim().ifBlank {
            rawText.lines().firstOrNull()?.trim()?.take(42)?.ifBlank { "Заметка" } ?: "Заметка"
        }
        val tags = parseTagsArray(obj.optJSONArray("tags"))
        val markdown = obj.optString("markdown", "").trim().ifBlank { rawText.trim() }
        return FormattedNoteResult(title, tags, markdown)
    }

    fun fixGrammar(settings: AppSettings, note: NoteItem): String {
        val systemPrompt = buildString {
            append("Ты корректор русского языка для Markdown-заметок.\n")
            append("Исправь ТОЛЬКО орфографию, пунктуацию и явные опечатки. НЕ переписывай стиль, НЕ удаляй детали, НЕ меняй структуру заголовков, списков, таблиц, ссылок [[...]], дат 📅 YYYY-MM-DD и чекбоксов - [ ] / - [x].\n")
            append("Верни СТРОГО валидный JSON: {\"markdown\": \"Исправленный Markdown без главного заголовка #\"}")
        }
        val content = chatCompletion(settings, systemPrompt, listOf("user" to note.markdown))
        val obj = extractJsonObject(content)
        return obj.optString("markdown", "").trim().ifBlank { note.markdown }
    }

    fun suggestTitleAndTags(settings: AppSettings, note: NoteItem): FormattedNoteResult {
        val systemPrompt = buildString {
            append("Придумай точный короткий заголовок (до 6 слов) и 2-4 полезных тега на русском языке (в нижнем регистре, без # и пробелов) для заметки пользователя.\n")
            append("Верни СТРОГО валидный JSON: {\"title\": \"Короткий заголовок\", \"tags\": [\"тег1\", \"тег2\"]}")
        }
        val payload = "${note.title}\n\n${note.markdown.take(2500)}"
        val content = chatCompletion(settings, systemPrompt, listOf("user" to payload))
        val obj = extractJsonObject(content)
        val title = obj.optString("title", "").trim().ifBlank { note.title }
        val tags = parseTagsArray(obj.optJSONArray("tags"))
        return FormattedNoteResult(title, tags, note.markdown)
    }

    fun smartAppendToNote(settings: AppSettings, existing: NoteItem, addition: String): String {
        val systemPrompt = buildString {
            append("Ты редактор Markdown-заметки. Пользователь хочет аккуратно дописать новую мысль или задачу в уже готовую заметку.\n")
            append(DateHelper.aiDateContext()).append("\n")
            append("Встрой дополнение в подходящий раздел (или добавь новый подзаголовок ##, если тема новая), НЕ удаляя существующую информацию и уже отмеченные чекбоксы - [x]. Если в дополнении указан день, добавь 📅 YYYY-MM-DD.\n")
            append("Верни СТРОГО валидный JSON: {\"markdown\": \"Обновлённый полный Markdown заметки без главного заголовка #\"}")
        }
        val userPayload = buildString {
            append("ТЕКУЩАЯ ЗАМЕТКА «").append(existing.title).append("»:\n")
            append(existing.markdown).append("\n\n")
            append("ЧТО ДОБАВИТЬ:\n").append(addition)
        }
        val content = chatCompletion(settings, systemPrompt, listOf("user" to userPayload))
        val obj = extractJsonObject(content)
        return obj.optString("markdown", "").trim().ifBlank {
            "${existing.markdown.trim()}\n\n$addition"
        }
    }

    fun sendChat(
        settings: AppSettings,
        history: List<ChatMessage>,
        notesContext: String? = null
    ): String {
        val sys = buildString {
            append("Ты умный и лаконичный ассистент внутри приложения SmartNotes (Obsidian-совместимые заметки и планировщик).\n")
            append(DateHelper.aiDateContext()).append("\n")
            append("Отвечай по делу на русском языке, оформляй ответы чистым Markdown (подзаголовки ##, списки, таблицы, чекбоксы `- [ ] ... 📅 YYYY-MM-DD`, если речь о плане дел).")
            if (!notesContext.isNullOrBlank()) {
                append("\n\nКОНТЕКСТ ИЗ ЗАМЕТОК И ЗАДАЧ ПОЛЬЗОВАТЕЛЯ:\n").append(notesContext)
            }
        }
        val turns = history.takeLast(20).map { it.role to it.text }
        val raw = chatCompletion(settings, sys, turns)
        return stripThinking(raw)
    }

    fun sendOrganizerChat(
        settings: AppSettings,
        history: List<ChatMessage>,
        vaultSnapshot: String
    ): OrganizerResponse {
        val sys = buildString {
            append("Ты умный личный ассистент и ИИ-организатор всех заметок и задач пользователя в приложении SmartNotes (Obsidian-совместимое хранилище).\n")
            append("У тебя две роли:\n")
            append("1. Советник и редактор — помогай лучше сформулировать мысли, планировать день, разбирать темы и отвечай живым человеческим языком.\n")
            append("2. Организатор базы — когда пользователь просит что-то поменять во всех заметках, перенести задачи на другой день/неделю, навести порядок в тегах, создать, дописать, переписать или убрать в корзину заметки, ты подготавливаешь точный список действий в массиве actions.\n\n")
            append("ВАЖНО: верни СТРОГО валидный JSON без лишнего текста вокруг:\n")
            append("{\"reply\": \"Твой понятный ответ пользователю в Markdown\", \"actions\": [ ... ]}\n\n")
            append("Если пользователь просто спрашивает совета (например «как лучше написать» или обсуждает идею) и НЕ просит менять заметки прямо сейчас, верни \"actions\": [].\n\n")
            append("Доступные типы действий в массиве actions:\n")
            append("1) Массовая замена текста/дат во всех заметках (или в списке noteIds):\n")
            append("   {\"type\":\"replace_all\",\"find\":\"старый текст\",\"replace\":\"новый текст\",\"ignoreCase\":true,\"includeTitles\":true,\"noteIds\":[],\"summary\":\"Заменить «...» на «...»\"}\n")
            append("2) Массовый перенос сроков задач (формат 📅 YYYY-MM-DD):\n")
            append("   {\"type\":\"reschedule_tasks\",\"fromBucket\":\"today|overdue|today_and_overdue|tomorrow|after_tomorrow|this_week|later|no_date|all\",\"fromDate\":\"YYYY-MM-DD (опц.)\",\"toDate\":\"YYYY-MM-DD или none (опц.)\",\"shiftDays\":7,\"matchText\":\"фильтр по слову (опц.)\",\"onlyOpen\":true,\"noteIds\":[],\"summary\":\"Перенести задачи с сегодня на следующую неделю\"}\n")
            append("3) Изменить конкретную заметку (передавай только те поля, которые меняются; если меняешь markdown — передавай полный текст заметки без главного #):\n")
            append("   {\"type\":\"update_note\",\"noteId\":\"ID\",\"title\":\"...\",\"markdown\":\"...\",\"tags\":[\"тег\"],\"pinned\":true,\"colorTag\":\"pink|purple|cyan|orange|green|\",\"summary\":\"Что изменено\"}\n")
            append("4) Дописать в конец заметки:\n")
            append("   {\"type\":\"append_note\",\"noteId\":\"ID\",\"text\":\"Текст для добавления\",\"summary\":\"Дописать в «...»\"}\n")
            append("5) Создать новую заметку:\n")
            append("   {\"type\":\"create_note\",\"title\":\"Заголовок\",\"markdown\":\"Тело заметки\",\"tags\":[\"тег\"],\"colorTag\":\"purple\",\"pinned\":false,\"summary\":\"Создать «...»\"}\n")
            append("6) Массово добавить или убрать тег:\n")
            append("   {\"type\":\"tag_notes\",\"noteIds\":[],\"matchText\":\"слово (опц.)\",\"addTag\":\"учеба\",\"removeTag\":\"\",\"summary\":\"Добавить тег #учеба\"}\n")
            append("7) Убрать заметку в корзину:\n")
            append("   {\"type\":\"trash_note\",\"noteId\":\"ID\",\"summary\":\"Убрать «...» в корзину\"}\n\n")
            append("Правила:\n")
            append("- Для замен текста/дат по всей базе ВСЕГДА используй replace_all вместо перезаписи всех заметок через update_note.\n")
            append("- Для переноса дат задач ВСЕГДА используй reschedule_tasks (с точным YYYY-MM-DD или shiftDays).\n")
            append("- Используй только реальные noteId из снапшота ниже, никогда не выдумывай ID.\n\n")
            append(vaultSnapshot)
        }

        val turns = history.takeLast(16).map { it.role to it.text }
        val raw = chatCompletion(settings, sys, turns)
        val cleaned = stripThinking(raw)

        return try {
            val obj = extractJsonObject(cleaned)
            val reply = obj.optString("reply", "").trim().ifBlank { "Готово — проверь предложенные изменения ниже." }
            val actions = mutableListOf<VaultAction>()
            obj.optJSONArray("actions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { aObj ->
                        VaultAction.fromJson(aObj)?.let { actions.add(it) }
                    }
                }
            }
            OrganizerResponse(reply = reply, actions = actions)
        } catch (_: Exception) {
            OrganizerResponse(reply = cleaned, actions = emptyList())
        }
    }

    fun generateDailyBrief(settings: AppSettings, notes: List<NoteItem>, tasks: List<TaskRef>): AiDailyBrief {
        val openTasks = tasks.filter { !it.done }
            .sortedWith(compareBy<TaskRef> { it.bucket.ordinal }.thenBy { it.dueDate ?: "9999-99-99" })
            .take(25)
        val recentNotes = notes.take(8)

        if (openTasks.isEmpty() && recentNotes.isEmpty()) {
            return AiDailyBrief(
                headline = "Пока тихо — заметок и дел нет",
                bullets = listOf("Накидай пару мыслей в SmartNotes, и я соберу план дня"),
                advice = "Начни с одной главной задачи.",
                modelUsed = settings.selectedModel,
                updatedAt = System.currentTimeMillis()
            )
        }

        val contextBlock = buildString {
            append(DateHelper.aiDateContext()).append("\n\n")
            if (openTasks.isNotEmpty()) {
                append("НЕВЫПОЛНЕННЫЕ ДЕЛА:\n")
                openTasks.forEach { t ->
                    val duePart = t.dueDate?.let { " [срок: $it]" } ?: ""
                    append("- ").append(t.text).append(duePart).append(" (из «").append(t.noteTitle).append("»)\n")
                }
                append("\n")
            }
            if (recentNotes.isNotEmpty()) {
                append("ПОСЛЕДНИЕ ЗАМЕТКИ:\n")
                recentNotes.forEach { n ->
                    append("### ").append(n.title).append("\n")
                    append(n.markdown.take(300)).append("\n\n")
                }
            }
        }

        val systemPrompt = buildString {
            append("Ты личный ИИ-помощник на виджете рабочего стола телефона.\n")
            append("Проанализируй заметки и невыполненные дела пользователя (особенно просроченные и на сегодня) и собери максимально сжатую сводку дня на русском языке.\n")
            append("Верни СТРОГО валидный JSON без лишнего текста:\n")
            append("{\"headline\": \"Главный фокус дня в 4-8 слов\", \"bullets\": [\"Дело 1 (коротко)\", \"Дело 2 (коротко)\", \"Дело 3 (коротко)\"], \"advice\": \"Короткий живой совет до 10 слов\"}\n")
            append("В массиве bullets должно быть 2-4 самых важных пункта (до 45 символов каждый).")
        }

        val content = chatCompletion(settings, systemPrompt, listOf("user" to contextBlock))
        val obj = extractJsonObject(content)

        val headline = obj.optString("headline", "Фокус на сегодня").trim()
        val bullets = mutableListOf<String>()
        val bArr = obj.optJSONArray("bullets")
        if (bArr != null) {
            for (i in 0 until bArr.length()) {
                val item = bArr.optString(i, "").trim()
                if (item.isNotEmpty()) bullets.add(item)
            }
        }
        val advice = obj.optString("advice", "").trim()

        return AiDailyBrief(
            headline = headline.ifBlank { "План на сегодня" },
            bullets = bullets.take(4),
            advice = advice,
            modelUsed = settings.selectedModel,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun testConnection(settings: AppSettings): String {
        val reply = chatCompletion(
            settings,
            "Ответь коротко одной фразой на русском: что ты на связи.",
            listOf("user" to "Проверка связи")
        )
        val clean = stripThinking(reply).take(90)
        return "ОК (${settings.selectedModel}): $clean"
    }

    private fun parseTagsArray(tArr: JSONArray?): MutableList<String> {
        val tags = mutableListOf<String>()
        if (tArr != null) {
            for (i in 0 until tArr.length()) {
                val clean = tArr.optString(i, "")
                    .lowercase()
                    .removePrefix("#")
                    .replace(Regex("[^a-zа-яё0-9_-]"), "")
                if (clean.isNotEmpty() && !tags.contains(clean) && tags.size < 5) {
                    tags.add(clean)
                }
            }
        }
        return tags
    }

    private fun authHeaders(protocol: ApiProtocol, apiKey: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        when (protocol) {
            ApiProtocol.OPENAI -> {
                if (apiKey.isNotEmpty()) map["Authorization"] = "Bearer $apiKey"
                map["HTTP-Referer"] = "https://smartnotes.app"
                map["X-Title"] = "SmartNotes"
            }
            ApiProtocol.GEMINI -> {
                if (apiKey.isNotEmpty()) map["x-goog-api-key"] = apiKey
            }
            ApiProtocol.ANTHROPIC -> {
                if (apiKey.isNotEmpty()) map["x-api-key"] = apiKey
                map["anthropic-version"] = "2023-06-01"
            }
        }
        return map
    }

    private fun chatCompletion(
        settings: AppSettings,
        systemPrompt: String,
        turns: List<Pair<String, String>>
    ): String {
        val protocol = settings.protocolEnum()
        val key = settings.apiKey.trim()
        if (key.isEmpty() && !settings.hasApiKey()) {
            throw IllegalStateException("Вставь API-ключ в настройках")
        }

        val model = settings.selectedModel.trim().ifBlank { "deepseek-chat" }
        val url = resolveChatEndpoint(settings)
        val headers = authHeaders(protocol, key)

        return when (protocol) {
            ApiProtocol.OPENAI -> {
                val msgs = JSONArray().apply {
                    if (systemPrompt.isNotBlank()) {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                    }
                    turns.forEach { (role, text) ->
                        put(JSONObject().apply {
                            put("role", if (role == "assistant") "assistant" else "user")
                            put("content", text)
                        })
                    }
                }
                val body = JSONObject().apply {
                    put("model", model)
                    put("messages", msgs)
                }
                val rawResponse = httpRequest("POST", url, headers, body.toString())
                val json = JSONObject(rawResponse)
                val choices = json.optJSONArray("choices")
                    ?: throw IllegalStateException("Неожиданный ответ API: нет поля choices")
                val msg = choices.getJSONObject(0).getJSONObject("message")
                val content = msg.optString("content", "").trim()
                if (content.isEmpty()) throw IllegalStateException("Модель вернула пустой ответ")
                content
            }

            ApiProtocol.GEMINI -> {
                val contents = JSONArray()
                turns.forEach { (role, text) ->
                    contents.put(JSONObject().apply {
                        put("role", if (role == "assistant") "model" else "user")
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", text) })
                        })
                    })
                }
                val body = JSONObject().apply {
                    if (systemPrompt.isNotBlank()) {
                        put("systemInstruction", JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().apply { put("text", systemPrompt) })
                            })
                        })
                    }
                    put("contents", contents)
                }
                val rawResponse = httpRequest("POST", url, headers, body.toString())
                val json = JSONObject(rawResponse)
                val candidates = json.optJSONArray("candidates")
                    ?: throw IllegalStateException("Gemini не вернул поле candidates")
                val parts = candidates.getJSONObject(0).getJSONObject("content").optJSONArray("parts")
                    ?: throw IllegalStateException("Gemini вернул пустой ответ")
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    sb.append(parts.optJSONObject(i)?.optString("text", "").orEmpty())
                }
                val content = sb.toString().trim()
                if (content.isEmpty()) throw IllegalStateException("Gemini вернул пустой ответ")
                content
            }

            ApiProtocol.ANTHROPIC -> {
                val msgs = JSONArray()
                turns.forEach { (role, text) ->
                    msgs.put(JSONObject().apply {
                        put("role", if (role == "assistant") "assistant" else "user")
                        put("content", text)
                    })
                }
                val body = JSONObject().apply {
                    put("model", model)
                    put("max_tokens", 4096)
                    if (systemPrompt.isNotBlank()) put("system", systemPrompt)
                    put("messages", msgs)
                }
                val rawResponse = httpRequest("POST", url, headers, body.toString())
                val json = JSONObject(rawResponse)
                val blocks = json.optJSONArray("content")
                    ?: throw IllegalStateException("Anthropic не вернул поле content")
                val sb = StringBuilder()
                for (i in 0 until blocks.length()) {
                    val b = blocks.optJSONObject(i) ?: continue
                    if (b.optString("type") == "text") {
                        sb.append(b.optString("text", ""))
                    }
                }
                val content = sb.toString().trim()
                if (content.isEmpty()) throw IllegalStateException("Claude вернул пустой ответ")
                content
            }
        }
    }

    private fun httpRequest(
        method: String,
        urlStr: String,
        headers: Map<String, String>,
        jsonBody: String?
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 75_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "SmartNotes-Android/5.0")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        try {
            if (jsonBody != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonBody) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: ${extractError(text, code)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun extractError(raw: String, code: Int): String {
        return try {
            val o = JSONObject(raw)
            val errObj = o.optJSONObject("error")
            errObj?.optString("message")?.takeIf { it.isNotBlank() }
                ?: o.optString("message").takeIf { it.isNotBlank() }
                ?: raw.take(180)
        } catch (_: Exception) {
            raw.take(180).ifBlank { "Ошибка сервера ($code)" }
        }
    }

    private fun stripThinking(raw: String): String {
        return raw.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "").trim()
    }

    private fun extractJsonObject(raw: String): JSONObject {
        var cleaned = stripThinking(raw)
        if (cleaned.startsWith("```")) {
            cleaned = cleaned
                .replace(Regex("^```[a-zA-Z]*\\s*"), "")
                .replace(Regex("\\s*```$"), "")
                .trim()
        }
        val first = cleaned.indexOf('{')
        val last = cleaned.lastIndexOf('}')
        if (first >= 0 && last > first) {
            cleaned = cleaned.substring(first, last + 1)
        }
        return JSONObject(cleaned)
    }
}
