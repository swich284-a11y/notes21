package com.smartnotes.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class VaultAction(
    val type: String, // replace_all, reschedule_tasks, update_note, append_note, create_note, tag_notes, trash_note
    val summary: String = "",
    val noteId: String = "",
    val noteTitle: String = "",
    val noteIds: List<String> = emptyList(),
    val title: String? = null,
    val markdown: String? = null,
    val text: String? = null,
    val tags: List<String>? = null,
    val pinned: Boolean? = null,
    val colorTag: String? = null,
    val find: String = "",
    val replace: String = "",
    val ignoreCase: Boolean = true,
    val includeTitles: Boolean = true,
    val fromBucket: String = "",
    val fromDate: String = "",
    val toDate: String? = null,
    val shiftDays: Int? = null,
    val matchText: String = "",
    val onlyOpen: Boolean = true,
    val addTag: String = "",
    val removeTag: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        if (summary.isNotBlank()) put("summary", summary)
        if (noteId.isNotBlank()) put("noteId", noteId)
        if (noteTitle.isNotBlank()) put("noteTitle", noteTitle)
        if (noteIds.isNotEmpty()) {
            val arr = JSONArray()
            noteIds.forEach { arr.put(it) }
            put("noteIds", arr)
        }
        if (title != null) put("title", title)
        if (markdown != null) put("markdown", markdown)
        if (text != null) put("text", text)
        if (tags != null) {
            val arr = JSONArray()
            tags.forEach { arr.put(it) }
            put("tags", arr)
        }
        if (pinned != null) put("pinned", pinned)
        if (colorTag != null) put("colorTag", colorTag)
        if (find.isNotBlank()) put("find", find)
        if (replace.isNotEmpty() || type == "replace_all") put("replace", replace)
        put("ignoreCase", ignoreCase)
        put("includeTitles", includeTitles)
        if (fromBucket.isNotBlank()) put("fromBucket", fromBucket)
        if (fromDate.isNotBlank()) put("fromDate", fromDate)
        if (toDate != null) put("toDate", toDate)
        if (shiftDays != null) put("shiftDays", shiftDays)
        if (matchText.isNotBlank()) put("matchText", matchText)
        put("onlyOpen", onlyOpen)
        if (addTag.isNotBlank()) put("addTag", addTag)
        if (removeTag.isNotBlank()) put("removeTag", removeTag)
    }

    companion object {
        fun fromJson(o: JSONObject): VaultAction? {
            val type = o.optString("type", "").trim().lowercase()
            if (type.isEmpty()) return null

            val noteIds = mutableListOf<String>()
            o.optJSONArray("noteIds")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i, "").trim()
                    if (id.isNotEmpty()) noteIds.add(id)
                }
            }

            val tags: List<String>? = if (o.has("tags") && !o.isNull("tags")) {
                val arr = o.optJSONArray("tags")
                val list = mutableListOf<String>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val clean = arr.optString(i, "")
                            .lowercase()
                            .removePrefix("#")
                            .replace(Regex("[^a-zа-яё0-9_-]"), "")
                        if (clean.isNotEmpty() && !list.contains(clean)) list.add(clean)
                    }
                }
                list
            } else null

            val pinned: Boolean? = if (o.has("pinned") && !o.isNull("pinned")) o.optBoolean("pinned") else null
            val shiftDays: Int? = if (o.has("shiftDays") && !o.isNull("shiftDays")) o.optInt("shiftDays") else null
            val title: String? = if (o.has("title") && !o.isNull("title")) o.optString("title", "") else null
            val markdown: String? = if (o.has("markdown") && !o.isNull("markdown")) o.optString("markdown", "") else null
            val text: String? = if (o.has("text") && !o.isNull("text")) o.optString("text", "") else null
            val colorTag: String? = if (o.has("colorTag") && !o.isNull("colorTag")) o.optString("colorTag", "") else null
            val toDate: String? = if (o.has("toDate") && !o.isNull("toDate")) o.optString("toDate", "") else null

            return VaultAction(
                type = type,
                summary = o.optString("summary", "").trim(),
                noteId = o.optString("noteId", "").trim(),
                noteTitle = o.optString("noteTitle", "").trim(),
                noteIds = noteIds,
                title = title,
                markdown = markdown,
                text = text,
                tags = tags,
                pinned = pinned,
                colorTag = colorTag,
                find = o.optString("find", ""),
                replace = o.optString("replace", ""),
                ignoreCase = o.optBoolean("ignoreCase", true),
                includeTitles = o.optBoolean("includeTitles", true),
                fromBucket = o.optString("fromBucket", "").trim().lowercase(),
                fromDate = o.optString("fromDate", "").trim(),
                toDate = toDate,
                shiftDays = shiftDays,
                matchText = o.optString("matchText", "").trim(),
                onlyOpen = o.optBoolean("onlyOpen", true),
                addTag = o.optString("addTag", "").trim().lowercase().removePrefix("#"),
                removeTag = o.optString("removeTag", "").trim().lowercase().removePrefix("#")
            )
        }

        fun listToJson(actions: List<VaultAction>): String {
            if (actions.isEmpty()) return ""
            val arr = JSONArray()
            actions.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun listFromJson(raw: String): List<VaultAction> {
            if (raw.isBlank()) return emptyList()
            val out = mutableListOf<VaultAction>()
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { obj ->
                        fromJson(obj)?.let { out.add(it) }
                    }
                }
            } catch (_: Exception) {
            }
            return out
        }
    }
}

data class OrganizerResponse(
    val reply: String,
    val actions: List<VaultAction>
)

data class ApplyActionsResult(
    val affectedNotes: List<NoteItem>,
    val changesCount: Int,
    val details: List<String>,
    val backupSnapshotJson: String
)

object VaultOrganizer {

    fun buildVaultSnapshot(context: Context, focusNoteId: String? = null): String {
        val allNotes = NotesRepository.loadNotes(context)
        val openTasks = NotesRepository.collectAllTasks(context).filter { !it.done }
            .sortedWith(compareBy<TaskRef> { it.bucket.ordinal }.thenBy { it.dueDate ?: "9999-99-99" })

        val orderedNotes = if (!focusNoteId.isNullOrBlank()) {
            allNotes.sortedByDescending { it.id == focusNoteId }
        } else {
            allNotes
        }

        val sb = StringBuilder()
        sb.append(DateHelper.aiDateContext()).append("\n")
        sb.append("Всего активных заметок: ").append(allNotes.size)
            .append(", открытых задач: ").append(openTasks.size).append("\n")
        if (!focusNoteId.isNullOrBlank()) {
            allNotes.firstOrNull { it.id == focusNoteId }?.let { fn ->
                sb.append("Сейчас пользователь пришёл из заметки: «").append(fn.title)
                    .append("» (id=\"").append(fn.id).append("\").\n")
            }
        }
        sb.append("\n")

        if (openTasks.isNotEmpty()) {
            sb.append("=== ОТКРЫТЫЕ ЗАДАЧИ ===\n")
            openTasks.take(50).forEach { t ->
                val d = t.dueDate ?: "без даты"
                sb.append("- [noteId=").append(t.noteId)
                    .append(" | ").append(t.noteTitle)
                    .append(" | срок: ").append(d)
                    .append(" (").append(t.bucket.title).append(")] ")
                    .append(t.text).append("\n")
            }
            sb.append("\n")
        }

        sb.append("=== ЗАМЕТКИ ПОЛЬЗОВАТЕЛЯ ===\n")
        var budget = 22_000
        for (n in orderedNotes.take(45)) {
            val header = buildString {
                append("--- NOTE id=\"").append(n.id)
                append("\" title=\"").append(n.title.replace("\"", "'")).append("\"")
                if (n.tags.isNotEmpty()) append(" tags=").append(n.tags.joinToString(","))
                if (n.pinned) append(" pinned=true")
                if (n.colorTag.isNotBlank()) append(" color=").append(n.colorTag)
                append(" ---\n")
            }
            val bodyLimit = if (n.id == focusNoteId) 4000 else if (orderedNotes.size <= 12) 1800 else 750
            val snippet = if (n.markdown.length > bodyLimit) {
                n.markdown.take(bodyLimit) + "\n…[обрезано, всего ${n.markdown.length} симв.]"
            } else {
                n.markdown
            }
            val block = "$header$snippet\n\n"
            if (budget - block.length < 0 && sb.length > 2000) {
                sb.append(header)
            } else {
                sb.append(block)
                budget -= block.length
            }
        }
        return sb.toString().trim()
    }

    fun previewActionLine(context: Context, action: VaultAction): String {
        val notes = NotesRepository.loadNotes(context)
        val icon = iconFor(action.type)
        val custom = action.summary.takeIf { it.isNotBlank() }

        return when (action.type) {
            "replace_all" -> {
                val targets = filterTargetNotes(notes, action.noteIds)
                val hits = targets.count { n ->
                    val inBody = action.find.isNotEmpty() && n.markdown.contains(action.find, ignoreCase = action.ignoreCase)
                    val inTitle = action.includeTitles && action.find.isNotEmpty() && n.title.contains(action.find, ignoreCase = action.ignoreCase)
                    inBody || inTitle
                }
                val base = custom ?: "Заменить «${action.find}» → «${action.replace}»"
                "$icon $base (затронет заметок: $hits)"
            }
            "reschedule_tasks" -> {
                val targets = filterTargetNotes(notes, action.noteIds)
                var count = 0
                for (n in targets) {
                    for (line in n.markdown.lines()) {
                        if (matchesTaskFilter(line, action)) count++
                    }
                }
                val base = custom ?: buildRescheduleLabel(action)
                "$icon $base (задач: $count)"
            }
            "update_note" -> {
                val target = resolveSingleNote(notes, action)
                val name = target?.title ?: action.noteTitle.ifBlank { "заметка" }
                val base = custom ?: "Обновить заметку «$name»"
                "$icon $base"
            }
            "append_note" -> {
                val target = resolveSingleNote(notes, action)
                val name = target?.title ?: action.noteTitle.ifBlank { "заметка" }
                val base = custom ?: "Дописать в «$name»"
                "$icon $base"
            }
            "create_note" -> {
                val base = custom ?: "Создать заметку «${action.title.orEmpty().ifBlank { "Новая заметка" }}»"
                "$icon $base"
            }
            "tag_notes" -> {
                val targets = filterTagTargets(notes, action)
                val base = custom ?: buildString {
                    if (action.addTag.isNotBlank()) append("Добавить #${action.addTag}")
                    if (action.removeTag.isNotBlank()) {
                        if (isNotEmpty()) append(", ")
                        append("убрать #${action.removeTag}")
                    }
                }.ifBlank { "Обновить теги" }
                "$icon $base (заметок: ${targets.size})"
            }
            "trash_note" -> {
                val target = resolveSingleNote(notes, action)
                val name = target?.title ?: action.noteTitle.ifBlank { "заметка" }
                val base = custom ?: "Переместить «$name» в корзину"
                "$icon $base"
            }
            else -> "$icon ${custom ?: action.type}"
        }
    }

    fun applyActions(context: Context, actions: List<VaultAction>): ApplyActionsResult {
        val backupSnapshot = NotesRepository.exportNotesSnapshot(context)
        val affectedById = linkedMapOf<String, NoteItem>()
        val details = mutableListOf<String>()
        var totalChanges = 0

        for (action in actions) {
            val notes = NotesRepository.loadNotes(context)
            val now = System.currentTimeMillis()

            when (action.type) {
                "replace_all" -> {
                    if (action.find.isEmpty()) continue
                    val targets = filterTargetNotes(notes, action.noteIds)
                    val regex = Regex(
                        Regex.escape(action.find),
                        if (action.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                    )
                    var count = 0
                    for (n in targets) {
                        val newBody = regex.replace(n.markdown, Regex.escapeReplacement(action.replace))
                        val newTitle = if (action.includeTitles) {
                            regex.replace(n.title, Regex.escapeReplacement(action.replace))
                        } else n.title
                        if (newBody != n.markdown || newTitle != n.title) {
                            n.markdown = newBody
                            n.title = newTitle.ifBlank { n.title }
                            n.updatedAt = now
                            NotesRepository.upsertNote(context, n)
                            affectedById[n.id] = n
                            count++
                        }
                    }
                    totalChanges += count
                    details.add("Замена «${action.find}» → «${action.replace}»: обновлено заметок $count")
                }

                "reschedule_tasks" -> {
                    val targets = filterTargetNotes(notes, action.noteIds)
                    var movedTasks = 0
                    for (n in targets) {
                        val lines = n.markdown.lines().toMutableList()
                        var touched = false
                        for (i in lines.indices) {
                            val line = lines[i]
                            if (matchesTaskFilter(line, action)) {
                                val currentDue = DateHelper.extractDueDate(line)
                                val nextDue = computeTargetDueDate(currentDue, action)
                                val updatedLine = DateHelper.applyDueDateToLine(line, nextDue)
                                if (updatedLine != line) {
                                    lines[i] = updatedLine
                                    touched = true
                                    movedTasks++
                                }
                            }
                        }
                        if (touched) {
                            n.markdown = lines.joinToString("\n")
                            n.updatedAt = now
                            NotesRepository.upsertNote(context, n)
                            affectedById[n.id] = n
                        }
                    }
                    totalChanges += movedTasks
                    details.add("${action.summary.ifBlank { buildRescheduleLabel(action) }}: перенесено задач $movedTasks")
                }

                "update_note" -> {
                    val target = resolveSingleNote(notes, action) ?: continue
                    var changed = false
                    if (!action.title.isNullOrBlank() && action.title != target.title) {
                        target.title = action.title.trim()
                        changed = true
                    }
                    if (action.markdown != null && action.markdown != target.markdown) {
                        target.markdown = action.markdown.trimEnd()
                        changed = true
                    }
                    if (action.tags != null) {
                        target.tags = action.tags.toMutableList()
                        changed = true
                    }
                    if (action.pinned != null && action.pinned != target.pinned) {
                        target.pinned = action.pinned
                        changed = true
                    }
                    if (action.colorTag != null && action.colorTag != target.colorTag) {
                        target.colorTag = action.colorTag
                        changed = true
                    }
                    if (changed) {
                        target.updatedAt = now
                        NotesRepository.upsertNote(context, target)
                        affectedById[target.id] = target
                        totalChanges++
                        details.add("Обновлена заметка «${target.title}»")
                    }
                }

                "append_note" -> {
                    val target = resolveSingleNote(notes, action) ?: continue
                    val addText = (action.text ?: action.markdown).orEmpty().trim()
                    if (addText.isEmpty()) continue
                    target.markdown = if (target.markdown.isBlank()) addText else "${target.markdown.trimEnd()}\n\n$addText"
                    target.updatedAt = now
                    NotesRepository.upsertNote(context, target)
                    affectedById[target.id] = target
                    totalChanges++
                    details.add("Дописано в «${target.title}»")
                }

                "create_note" -> {
                    val newTitle = action.title?.trim()?.ifBlank { null } ?: "Новая заметка"
                    val newBody = (action.markdown ?: action.text).orEmpty().trim()
                    val created = NoteItem(
                        id = UUID.randomUUID().toString(),
                        title = newTitle,
                        markdown = newBody,
                        tags = (action.tags ?: emptyList()).toMutableList(),
                        pinned = action.pinned ?: false,
                        colorTag = action.colorTag ?: "",
                        createdAt = now,
                        updatedAt = now
                    )
                    created.ensureFileName()
                    NotesRepository.upsertNote(context, created)
                    affectedById[created.id] = created
                    totalChanges++
                    details.add("Создана заметка «${created.title}»")
                }

                "tag_notes" -> {
                    val targets = filterTagTargets(notes, action)
                    var count = 0
                    for (n in targets) {
                        var touched = false
                        if (action.addTag.isNotBlank() && !n.tags.contains(action.addTag)) {
                            n.tags.add(action.addTag)
                            touched = true
                        }
                        if (action.removeTag.isNotBlank() && n.tags.remove(action.removeTag)) {
                            touched = true
                        }
                        if (touched) {
                            n.updatedAt = now
                            NotesRepository.upsertNote(context, n)
                            affectedById[n.id] = n
                            count++
                        }
                    }
                    totalChanges += count
                    details.add("Обновлены теги у заметок: $count")
                }

                "trash_note" -> {
                    val target = resolveSingleNote(notes, action) ?: continue
                    NotesRepository.moveToTrash(context, target.id)
                    totalChanges++
                    details.add("Перемещена в корзину «${target.title}»")
                }
            }
        }

        WidgetUpdater.refreshAll(context)
        return ApplyActionsResult(
            affectedNotes = affectedById.values.toList(),
            changesCount = totalChanges,
            details = details,
            backupSnapshotJson = backupSnapshot
        )
    }

    private fun iconFor(type: String): String = when (type) {
        "replace_all" -> "🔁"
        "reschedule_tasks" -> "📅"
        "update_note" -> "✏️"
        "append_note" -> "➕"
        "create_note" -> "🆕"
        "tag_notes" -> "🏷"
        "trash_note" -> "🗑"
        else -> "⚡"
    }

    private fun buildRescheduleLabel(action: VaultAction): String {
        val fromPart = when {
            action.fromDate.isNotBlank() -> "с ${DateHelper.formatDueBadge(action.fromDate) ?: action.fromDate}"
            action.fromBucket == "today" -> "с сегодня"
            action.fromBucket == "overdue" -> "просроченные"
            action.fromBucket == "tomorrow" -> "с завтра"
            action.fromBucket == "after_tomorrow" -> "с послезавтра"
            action.fromBucket == "this_week" -> "на этой неделе"
            action.fromBucket == "no_date" -> "без даты"
            else -> "задачи"
        }
        val toPart = when {
            action.shiftDays != null -> "сдвинуть на ${if (action.shiftDays > 0) "+${action.shiftDays}" else "${action.shiftDays}"} дн."
            action.toDate != null && (action.toDate.isBlank() || action.toDate.equals("none", true)) -> "убрать дату"
            !action.toDate.isNullOrBlank() -> "на ${DateHelper.formatDueBadge(action.toDate) ?: action.toDate}"
            else -> "изменить дату"
        }
        return "Перенести $fromPart → $toPart"
    }

    private fun filterTargetNotes(notes: List<NoteItem>, noteIds: List<String>): List<NoteItem> {
        if (noteIds.isEmpty()) return notes
        val idSet = noteIds.toSet()
        return notes.filter { it.id in idSet || it.title in idSet }
    }

    private fun filterTagTargets(notes: List<NoteItem>, action: VaultAction): List<NoteItem> {
        val byId = filterTargetNotes(notes, action.noteIds)
        if (action.matchText.isBlank()) return byId
        val q = action.matchText.lowercase()
        return byId.filter {
            it.title.lowercase().contains(q) ||
                it.markdown.lowercase().contains(q) ||
                it.tags.any { t -> t.lowercase().contains(q) }
        }
    }

    private fun resolveSingleNote(notes: List<NoteItem>, action: VaultAction): NoteItem? {
        if (action.noteId.isNotBlank()) {
            notes.firstOrNull { it.id == action.noteId }?.let { return it }
        }
        if (action.noteTitle.isNotBlank()) {
            notes.firstOrNull { it.title.equals(action.noteTitle, ignoreCase = true) }?.let { return it }
        }
        if (!action.title.isNullOrBlank()) {
            notes.firstOrNull { it.title.equals(action.title.trim(), ignoreCase = true) }?.let { return it }
        }
        return null
    }

    private fun matchesTaskFilter(line: String, action: VaultAction): Boolean {
        val trimmed = line.trim()
        val isOpen = trimmed.startsWith("- [ ] ")
        val isDone = trimmed.startsWith("- [x] ", ignoreCase = true)
        if (!isOpen && !isDone) return false
        if (action.onlyOpen && !isOpen) return false

        val due = DateHelper.extractDueDate(trimmed)
        if (action.fromDate.isNotBlank() && due != action.fromDate) return false

        if (action.fromBucket.isNotBlank() && action.fromBucket != "all") {
            val bucket = DateHelper.bucketFor(due)
            val ok = when (action.fromBucket) {
                "overdue" -> bucket == TaskBucket.OVERDUE
                "today" -> bucket == TaskBucket.TODAY
                "today_and_overdue" -> bucket == TaskBucket.TODAY || bucket == TaskBucket.OVERDUE
                "tomorrow" -> bucket == TaskBucket.TOMORROW
                "after_tomorrow" -> bucket == TaskBucket.AFTER_TOMORROW
                "this_week" -> bucket == TaskBucket.THIS_WEEK
                "later" -> bucket == TaskBucket.LATER
                "no_date" -> bucket == TaskBucket.NO_DATE
                else -> true
            }
            if (!ok) return false
        }

        if (action.matchText.isNotBlank()) {
            val clean = DateHelper.stripDueDate(trimmed.substring(6))
            if (!clean.contains(action.matchText, ignoreCase = true)) return false
        }
        return true
    }

    private fun computeTargetDueDate(currentDue: String?, action: VaultAction): String? {
        if (action.shiftDays != null) {
            val base = currentDue ?: DateHelper.todayIso()
            return DateHelper.shiftIso(base, action.shiftDays) ?: DateHelper.offsetIso(action.shiftDays)
        }
        val td = action.toDate
        if (td != null) {
            if (td.isBlank() || td.equals("none", true) || td.equals("null", true)) return null
            if (DateHelper.parseIso(td) != null) return td
        }
        return currentDue
    }
}
