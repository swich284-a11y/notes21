package com.smartnotes.app

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ModelPreset(
    val id: String,
    val shortName: String,
    val family: String
)

enum class ApiProtocol(
    val key: String,
    val label: String,
    val defaultUrl: String,
    val hint: String
) {
    OPENAI(
        "openai",
        "OpenAI-совм.",
        "https://api.openai.com/v1",
        "OpenRouter, DeepSeek, Anywai, VseGPT, Groq, Ollama и любые прокси"
    ),
    GEMINI(
        "gemini",
        "Gemini Native",
        "https://generativelanguage.googleapis.com/v1beta",
        "Прямой ключ Google AI Studio (AIza…) или Gemini-прокси"
    ),
    ANTHROPIC(
        "anthropic",
        "Claude Native",
        "https://api.anthropic.com/v1/messages",
        "Прямой ключ Anthropic (sk-ant-…) или Claude-прокси"
    );

    companion object {
        fun fromKey(key: String?): ApiProtocol =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: OPENAI
    }
}

data class AiProfile(
    val id: String,
    var name: String,
    var protocol: String = ApiProtocol.OPENAI.key,
    var baseUrl: String = "",
    var apiKey: String = "",
    var model: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("protocol", protocol)
        put("baseUrl", baseUrl)
        put("apiKey", apiKey)
        put("model", model)
    }

    companion object {
        fun fromJson(o: JSONObject): AiProfile = AiProfile(
            id = o.optString("id", ""),
            name = o.optString("name", "Профиль"),
            protocol = o.optString("protocol", ApiProtocol.OPENAI.key),
            baseUrl = o.optString("baseUrl", ""),
            apiKey = o.optString("apiKey", ""),
            model = o.optString("model", "")
        )
    }
}

enum class NoteStyle(
    val title: String,
    val emoji: String,
    val instruction: String,
    val hint: String = ""
) {
    CLEAN(
        "Красивая заметка",
        "✨",
        "Преврати текст в чистую, эстетичную заметку с логичными подзаголовками ##, списками и выделением главного жирным. Если упоминаются дела или поручения, обязательно оформи их как чекбоксы - [ ] в блоке ## Дела, добавляя дату 📅 YYYY-MM-DD, если она названа.",
        "Подзаголовки, списки и чекбоксы с датами"
    ),
    TASKS(
        "План дел",
        "✅",
        "Извлеки из текста все дела, цели и напоминания в чёткий список чекбоксов - [ ]. Если упомянут день (сегодня, завтра, послезавтра, день недели или дата), ОБЯЗАТЕЛЬНО ставь в конце строки дату в формате 📅 YYYY-MM-DD.",
        "Вытащить все задачи и проставить даты"
    ),
    STUDY(
        "Конспект",
        "📚",
        "Оформи как структурированный учебный конспект: определения, тезисы списком, ключевые формулы и даты жирным, при необходимости таблицу Markdown, и в конце блок ## Главное запомнить.",
        "Термины, тезисы и блок «Запомнить»"
    ),
    SUMMARY(
        "Кратко (тезисы)",
        "⚡",
        "Сожми текст в 3-6 максимально ёмких и полезных буллитов без воды, выделяя ключевые слова жирным.",
        "Сжать текст до 3–6 главных мыслей"
    ),
    RAW(
        "Без ИИ",
        "📝",
        "",
        "Сохранить текст как есть"
    )
}

data class NoteItem(
    val id: String,
    var title: String,
    var markdown: String,
    var rawInput: String = "",
    var tags: MutableList<String> = mutableListOf(),
    var pinned: Boolean = false,
    var colorTag: String = "",
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    var fileName: String = "",
    var syncedGitHub: Boolean = false,
    var syncedLocal: Boolean = false,
    var deletedAt: Long = 0L
) {
    val isTrashed: Boolean get() = deletedAt > 0L

    fun deepCopy(): NoteItem = copy(tags = tags.toMutableList())

    fun formattedDate(): String {
        return SimpleDateFormat("dd.MM • HH:mm", Locale.getDefault()).format(Date(createdAt))
    }

    fun relativeUpdated(): String = relativeTime(updatedAt)

    fun toShareText(): String {
        val body = markdown.lines().joinToString("\n") { line ->
            val t = line.trimStart()
            when {
                t.startsWith("- [ ] ") -> "☐ " + t.substring(6)
                t.startsWith("- [x] ", ignoreCase = true) -> "☑ " + t.substring(6)
                t.startsWith("### ") -> t.removePrefix("### ").uppercase()
                t.startsWith("## ") -> "\n" + t.removePrefix("## ").uppercase()
                t.startsWith("# ") -> t.removePrefix("# ").uppercase()
                t.startsWith("- ") || t.startsWith("* ") -> "• " + t.substring(2)
                else -> line
            }
        }
            .replace("**", "")
            .replace("~~", "")
            .replace(Regex("\\[\\[([^\\]|]+)\\|([^\\]]+)]]"), "$2")
            .replace("[[", "")
            .replace("]]", "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        val tagLine = if (tags.isNotEmpty()) "\n\n" + tags.joinToString(" ") { "#$it" } else ""
        return "$title\n\n$body$tagLine"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        val tArr = JSONArray()
        tags.forEach { tArr.put(it) }
        put("id", id)
        put("title", title)
        put("markdown", markdown)
        put("rawInput", rawInput)
        put("tags", tArr)
        put("pinned", pinned)
        put("colorTag", colorTag)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("fileName", fileName)
        put("syncedGitHub", syncedGitHub)
        put("syncedLocal", syncedLocal)
        put("deletedAt", deletedAt)
    }

    fun taskCounts(): Pair<Int, Int> {
        var done = 0
        var total = 0
        for (line in markdown.lines()) {
            val t = line.trim()
            if (t.startsWith("- [ ] ")) {
                total++
            } else if (t.startsWith("- [x] ", ignoreCase = true)) {
                total++
                done++
            }
        }
        return done to total
    }

    fun outgoingWikiLinks(): List<String> {
        val regex = Regex("\\[\\[([^\\]|]+)(?:\\|[^\\]]+)?\\]\\]")
        return regex.findAll(markdown)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
    }

    fun wordCount(): Int {
        return markdown.trim()
            .split(Regex("\\s+"))
            .count { it.isNotBlank() }
    }

    fun toObsidianMarkdown(): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(createdAt))
        val sb = StringBuilder()
        sb.append("---\n")
        sb.append("created: ").append(dateStr).append("\n")
        if (tags.isNotEmpty()) {
            sb.append("tags:\n")
            for (t in tags) sb.append("  - ").append(t).append("\n")
        }
        sb.append("source: SmartNotes\n")
        sb.append("---\n\n")
        sb.append("# ").append(title).append("\n\n")
        sb.append(markdown.trim()).append("\n")
        return sb.toString()
    }

    fun ensureFileName(): String {
        if (fileName.isNotBlank()) return fileName
        val datePrefix = SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.getDefault()).format(Date(createdAt))
        val safeTitle = title
            .replace(Regex("[\\\\/:*?\"<>|#\\[\\]^]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(55)
            .ifBlank { "Заметка" }
        fileName = "$datePrefix $safeTitle.md"
        return fileName
    }

    companion object {
        fun fromJson(o: JSONObject): NoteItem {
            val tags = mutableListOf<String>()
            val tArr = o.optJSONArray("tags")
            if (tArr != null) {
                for (j in 0 until tArr.length()) {
                    val t = tArr.optString(j, "").trim()
                    if (t.isNotEmpty()) tags.add(t)
                }
            }
            val now = System.currentTimeMillis()
            return NoteItem(
                id = o.getString("id"),
                title = o.optString("title", "Без названия"),
                markdown = o.optString("markdown", ""),
                rawInput = o.optString("rawInput", ""),
                tags = tags,
                pinned = o.optBoolean("pinned", false),
                colorTag = o.optString("colorTag", ""),
                createdAt = o.optLong("createdAt", now),
                updatedAt = o.optLong("updatedAt", now),
                fileName = o.optString("fileName", ""),
                syncedGitHub = o.optBoolean("syncedGitHub", false),
                syncedLocal = o.optBoolean("syncedLocal", false),
                deletedAt = o.optLong("deletedAt", 0L)
            )
        }

        fun relativeTime(ts: Long): String {
            val diff = System.currentTimeMillis() - ts
            val min = diff / 60_000L
            return when {
                min < 1 -> "только что"
                min < 60 -> "$min мин назад"
                min < 60 * 24 && isSameDay(ts, System.currentTimeMillis()) ->
                    SimpleDateFormat("сегодня, HH:mm", Locale.getDefault()).format(Date(ts))
                isSameDay(ts, System.currentTimeMillis() - 86_400_000L) ->
                    SimpleDateFormat("вчера, HH:mm", Locale.getDefault()).format(Date(ts))
                else -> SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(ts))
            }
        }

        private fun isSameDay(a: Long, b: Long): Boolean {
            val f = SimpleDateFormat("yyyyMMdd", Locale.US)
            return f.format(Date(a)) == f.format(Date(b))
        }
    }
}

data class TaskRef(
    val noteId: String,
    val noteTitle: String,
    val lineIndex: Int,
    val text: String,
    val done: Boolean,
    val dueDate: String? = null
) {
    val bucket: TaskBucket get() = DateHelper.bucketFor(dueDate)
}

data class ChatMessage(
    val role: String, // "user" or "assistant"
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    var actionsJson: String = "",
    var applied: Boolean = false,
    var appliedSummary: String = "",
    var pending: Boolean = false // true, пока фоновый worker ещё не вернул ответ
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("role", role)
        put("text", text)
        put("timestamp", timestamp)
        if (actionsJson.isNotBlank()) put("actionsJson", actionsJson)
        if (applied) put("applied", true)
        if (appliedSummary.isNotBlank()) put("appliedSummary", appliedSummary)
        if (pending) put("pending", true)
    }

    companion object {
        fun fromJson(o: JSONObject): ChatMessage = ChatMessage(
            role = o.optString("role", "user"),
            text = o.optString("text", ""),
            timestamp = o.optLong("timestamp", System.currentTimeMillis()),
            actionsJson = o.optString("actionsJson", ""),
            applied = o.optBoolean("applied", false),
            appliedSummary = o.optString("appliedSummary", ""),
            pending = o.optBoolean("pending", false)
        )
    }
}

data class ChatSession(
    val id: String,
    var title: String,
    val messages: MutableList<ChatMessage> = mutableListOf(),
    var updatedAt: Long = System.currentTimeMillis(),
    var modelUsed: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        val arr = JSONArray()
        messages.forEach { arr.put(it.toJson()) }
        put("id", id)
        put("title", title)
        put("messages", arr)
        put("updatedAt", updatedAt)
        put("modelUsed", modelUsed)
    }

    fun toMarkdownBody(): String = buildString {
        if (modelUsed.isNotBlank()) {
            append("> Модель: **").append(modelUsed).append("**\n\n")
        }
        messages.forEach { msg ->
            if (msg.role == "user") {
                append("## 👤 Я\n").append(msg.text.trim()).append("\n\n")
            } else {
                append("## 🤖 ИИ\n").append(msg.text.trim()).append("\n\n")
            }
        }
    }.trim()

    companion object {
        fun fromJson(o: JSONObject): ChatSession {
            val msgs = mutableListOf<ChatMessage>()
            val arr = o.optJSONArray("messages")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    runCatching { msgs.add(ChatMessage.fromJson(arr.getJSONObject(i))) }
                }
            }
            return ChatSession(
                id = o.getString("id"),
                title = o.optString("title", "Новый чат"),
                messages = msgs,
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                modelUsed = o.optString("modelUsed", "")
            )
        }
    }
}

data class AiDailyBrief(
    val headline: String = "",
    val bullets: List<String> = emptyList(),
    val advice: String = "",
    val modelUsed: String = "",
    val updatedAt: Long = 0L
) {
    fun formattedTime(): String {
        if (updatedAt <= 0L) return ""
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(updatedAt))
    }
}

data class AppSettings(
    var apiProtocol: String = ApiProtocol.OPENAI.key,
    var apiBaseUrl: String = "https://api.anywai.ru/v1",
    var apiKey: String = "",
    var selectedModel: String = "deepseek-chat",
    var cachedModels: MutableList<String> = mutableListOf(),
    var customModels: MutableList<String> = mutableListOf(),
    var profiles: MutableList<AiProfile> = mutableListOf(),
    var activeProfileId: String = "",
    var uiTheme: String = ThemeHelper.THEME_CREAM,
    var notesGridMode: Boolean = true,
    var accentColor: String = "orange",
    var autoRefreshAiWidget: Boolean = false,
    var githubEnabled: Boolean = false,
    var githubToken: String = "",
    var githubRepo: String = "",
    var githubFolder: String = "Inbox",
    var localFolderUri: String = "",
    var sortMode: String = SORT_UPDATED,
    var updateRepo: String = "",
    var dismissedUpdateTag: String = ""
) {
    fun hasApiKey(): Boolean = apiKey.isNotBlank() || apiBaseUrl.contains("localhost") || apiBaseUrl.contains("127.0.0.1") || apiBaseUrl.contains("192.168.")

    fun protocolEnum(): ApiProtocol = ApiProtocol.fromKey(apiProtocol)

    companion object {
        const val SORT_UPDATED = "updated"
        const val SORT_CREATED = "created"
        const val SORT_TITLE = "title"

        val sortLabels = listOf(
            SORT_UPDATED to "По изменению",
            SORT_CREATED to "По созданию",
            SORT_TITLE to "По названию (А-Я)"
        )

        val defaultPresets = listOf(
            ModelPreset("deepseek-chat", "DeepSeek V3", "DeepSeek"),
            ModelPreset("deepseek-reasoner", "DeepSeek R1", "DeepSeek"),
            ModelPreset("claude-sonnet-4-5", "Claude Sonnet 4.5", "Claude"),
            ModelPreset("gpt-4o", "GPT-4o", "OpenAI"),
            ModelPreset("gpt-4o-mini", "GPT-4o Mini", "OpenAI"),
            ModelPreset("gpt-4.1", "GPT-4.1", "OpenAI"),
            ModelPreset("gemini-2.5-flash", "Gemini 2.5 Flash", "Google"),
            ModelPreset("gemini-2.5-pro", "Gemini 2.5 Pro", "Google")
        )

        fun prettyModelName(modelId: String): String {
            defaultPresets.firstOrNull { it.id.equals(modelId, ignoreCase = true) }?.let {
                return it.shortName
            }
            return modelId.substringAfterLast("/").take(26)
        }
    }
}
