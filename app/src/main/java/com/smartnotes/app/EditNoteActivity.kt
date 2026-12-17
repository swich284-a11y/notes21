package com.smartnotes.app

import android.app.DatePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class EditNoteActivity : AppCompatActivity() {

    private lateinit var note: NoteItem
    private lateinit var titleEt: EditText
    private lateinit var tagsEt: EditText
    private lateinit var bodyEt: EditText
    private lateinit var colorRow: LinearLayout
    private lateinit var statsView: TextView
    private lateinit var undoBtn: FrameLayout
    private lateinit var redoBtn: FrameLayout

    private var originalTitle = ""
    private var originalTags = ""
    private var originalBody = ""
    private var originalColor = ""

    private val undoStack = ArrayDeque<Pair<String, Int>>()
    private val redoStack = ArrayDeque<Pair<String, Int>>()
    private var lastSnapshot = ""
    private var applyingHistory = false
    private var autoListGuard = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val snapshotRunnable = Runnable { pushSnapshot() }

    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(MainActivity.EXTRA_NOTE_ID)
        val loaded = id?.let { NotesRepository.getNoteById(this, it) }
        if (loaded == null) {
            finish()
            return
        }
        note = loaded
        originalTitle = note.title
        originalTags = note.tags.joinToString(" ")
        originalBody = note.markdown
        originalColor = note.colorTag

        val ui = buildUi()
        setContentView(ui)
        ThemeHelper.applySystemInsets(this, ui)
        ThemeHelper.autoRipples(ui)
        renderColorRow()

        savedInstanceState?.let {
            titleEt.setText(it.getString("t", note.title))
            tagsEt.setText(it.getString("g", originalTags))
            bodyEt.setText(it.getString("b", note.markdown))
            note.colorTag = it.getString("c", note.colorTag) ?: note.colorTag
            renderColorRow()
        }
        lastSnapshot = bodyEt.text.toString()
        updateStats()
        updateHistoryButtons()

        if (note.markdown.isBlank() || note.markdown.endsWith("\n\n")) {
            bodyEt.requestFocus()
            bodyEt.setSelection(bodyEt.text.length)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (hasChanges()) confirmDiscard() else finish()
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("t", titleEt.text.toString())
        outState.putString("g", tagsEt.text.toString())
        outState.putString("b", bodyEt.text.toString())
        outState.putString("c", note.colorTag)
    }

    override fun onDestroy() {
        executor.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Int) = ThemeHelper.dp(this, v)
    private fun pal() = ThemeHelper.palette(this)

    private fun hasChanges(): Boolean =
        titleEt.text.toString() != originalTitle ||
            tagsEt.text.toString() != originalTags ||
            bodyEt.text.toString() != originalBody ||
            note.colorTag != originalColor

    private fun confirmDiscard() {
        ThemeHelper.dialogBuilder(this)
            .setTitle("Сохранить изменения?")
            .setPositiveButton("Сохранить") { _, _ -> saveAndExit() }
            .setNegativeButton("Не сохранять") { _, _ -> finish() }
            .setNeutralButton("Отмена", null)
            .show()
    }

    private fun buildUi(): LinearLayout {
        val p = pal()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        ThemeHelper.applyRootBackground(root, p)

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(14), dp(6))
        }
        top.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_close, p, 42, 19) {
            onBackPressedDispatcher.onBackPressed()
        }.apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8) })

        undoBtn = ThemeHelper.vectorIconButton(this, R.drawable.ic_undo, p, 40, 18) { undo() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(6)
        }
        redoBtn = ThemeHelper.vectorIconButton(this, R.drawable.ic_redo, p, 40, 18) { redo() }
        top.addView(undoBtn)
        top.addView(redoBtn)
        top.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        top.addView(TextView(this).apply {
            text = "Готово"
            setTextColor(Color.WHITE)
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = ThemeHelper.gradientPill(this@EditNoteActivity, p.accent, p.accent2, 18)
            setPadding(dp(20), 0, dp(20), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42))
            setOnClickListener { saveAndExit() }
        })
        root.addView(top)

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        titleEt = EditText(this).apply {
            hint = "Заголовок"
            setText(note.title)
            setTextColor(p.textMain)
            setHintTextColor(p.textMuted)
            textSize = 23f
            setTypeface(null, Typeface.BOLD)
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_NEXT
            setPadding(dp(4), dp(6), dp(4), dp(4))
        }
        inner.addView(titleEt)

        tagsEt = EditText(this).apply {
            hint = "#теги через пробел"
            setText(note.tags.joinToString(" "))
            setTextColor(p.accent)
            setHintTextColor(p.textMuted)
            textSize = 14f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = ThemeHelper.pill(this@EditNoteActivity, p.input, 14, p.border)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        inner.addView(tagsEt)

        colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, 0, dp(10))
        }
        inner.addView(colorRow)

        bodyEt = EditText(this).apply {
            hint = "Пиши здесь…\n\n## Заголовок\n- [ ] Задача 📅 ${DateHelper.todayIso()}\n[[Ссылка на заметку]]"
            setText(note.markdown)
            setTextColor(p.textMain)
            setHintTextColor(p.textMuted)
            textSize = 16f
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = false
            setHorizontallyScrolling(false)
            setLineSpacing(dp(4).toFloat(), 1f)
            background = ThemeHelper.pill(this@EditNoteActivity, p.card, 22, p.border)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addTextChangedListener(listWatcher)
        }
        inner.addView(bodyEt)

        statsView = TextView(this).apply {
            setTextColor(p.textMuted)
            textSize = 11.5f
            gravity = Gravity.END
            setPadding(dp(4), dp(5), dp(4), dp(4))
        }
        inner.addView(statsView)
        root.addView(inner)

        val barScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(p.barBg)
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        fun toolChip(label: String, desc: String, onClick: () -> Unit) {
            toolbar.addView(TextView(this).apply {
                text = label
                textSize = 14.5f
                gravity = Gravity.CENTER
                setTextColor(p.textMain)
                setTypeface(null, Typeface.BOLD)
                contentDescription = desc
                background = ThemeHelper.pill(this@EditNoteActivity, p.card, 13, p.border)
                minWidth = dp(46)
                setPadding(dp(12), 0, dp(12), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42))
                    .apply { marginEnd = dp(6) }
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            })
        }

        toolChip("☐", "Задача") { toggleLinePrefix("- [ ] ") }
        toolChip("📅", "Срок задачи") { showTaskDatePicker() }
        toolChip("H", "Заголовок") { cycleHeading() }
        toolChip("•", "Список") { toggleLinePrefix("- ") }
        toolChip("1.", "Нумерованный список") { toggleLinePrefix("1. ") }
        toolChip("⊞", "Таблица") { showTableInsertPicker() }
        toolChip("B", "Жирный") { wrapOrInsert("**", "**") }
        toolChip("I", "Курсив") { wrapOrInsert("*", "*") }
        toolChip("S̶", "Зачёркнутый") { wrapOrInsert("~~", "~~") }
        toolChip("❝", "Цитата") { toggleLinePrefix("> ") }
        toolChip("[[ ]]", "Ссылка на заметку") { showWikiLinkPicker() }
        toolChip("</>", "Код") { wrapOrInsert("`", "`") }
        toolChip("―", "Разделитель") { insertAtCursor("\n---\n") }
        toolChip("🕒", "Дата и время") {
            insertAtCursor(SimpleDateFormat("d MMMM, HH:mm", Locale("ru")).format(Date()))
        }

        barScroll.addView(toolbar)
        root.addView(barScroll)

        return root
    }

    private fun showTaskDatePicker() {
        fun setDateOnCurrentLine(iso: String?) {
            val text = bodyEt.text
            val ls = currentLineStart()
            val lineEnd = text.indexOf('\n', ls).let { if (it < 0) text.length else it }
            val line = text.substring(ls, lineEnd)
            val updated = DateHelper.applyDueDateToLine(line, iso)
            text.replace(ls, lineEnd, updated)
            bodyEt.setSelection((ls + updated.length).coerceAtMost(text.length))
        }
        ActionSheet(this, "Срок для текущей строки")
            .item("☀️", "Сегодня (${DateHelper.todayPrettyShort()})") { setDateOnCurrentLine(DateHelper.todayIso()) }
            .item("🌤", "Завтра") { setDateOnCurrentLine(DateHelper.offsetIso(1)) }
            .item("📆", "Послезавтра") { setDateOnCurrentLine(DateHelper.offsetIso(2)) }
            .item("📅", "Выбрать в календаре…") {
                val cal = Calendar.getInstance()
                val dlgTheme = if (pal().isLight) R.style.Theme_SmartNotes_Dialog_Light else R.style.Theme_SmartNotes_Dialog_Dark
                DatePickerDialog(
                    this,
                    dlgTheme,
                    { _, y, m, d -> setDateOnCurrentLine(DateHelper.formatIso(y, m, d)) },
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH),
                    cal.get(Calendar.DAY_OF_MONTH)
                ).show()
            }
            .item("✕", "Убрать дату со строки") { setDateOnCurrentLine(null) }
            .show()
    }

    private fun showTableInsertPicker() {
        ActionSheet(this, "Вставить таблицу Markdown")
            .item("⊞", "Таблица 2 × 3", "2 колонки, 3 строки") {
                insertAtCursor("\n| Колонка 1 | Колонка 2 |\n| --- | --- |\n|  |  |\n|  |  |\n")
            }
            .item("⊞", "Таблица 3 × 3", "3 колонки, 3 строки") {
                insertAtCursor("\n| Колонка 1 | Колонка 2 | Колонка 3 |\n| --- | --- | --- |\n|  |  |  |\n|  |  |  |\n")
            }
            .item("🗓", "Расписание / План", "День · Дело · Статус") {
                insertAtCursor("\n| День | Задача | Статус |\n| --- | --- | --- |\n| Пн |  |  |\n| Вт |  |  |\n| Ср |  |  |\n")
            }
            .show()
    }

    private val listWatcher = object : TextWatcher {
        private var newlineAt = -1

        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            newlineAt = if (!autoListGuard && !applyingHistory && count == 1 && before == 0 &&
                s != null && start < s.length && s[start] == '\n'
            ) start else -1
        }

        override fun afterTextChanged(s: Editable?) {
            if (s == null) return
            if (newlineAt >= 0) {
                val nl = newlineAt
                newlineAt = -1
                handleEnter(s, nl)
            }
            updateStats()
            if (!applyingHistory) {
                redoStack.clear()
                mainHandler.removeCallbacks(snapshotRunnable)
                mainHandler.postDelayed(snapshotRunnable, 600)
                updateHistoryButtons()
            }
        }
    }

    private fun handleEnter(s: Editable, nl: Int) {
        val lineStart = s.lastIndexOf('\n', nl - 1).let { if (it < 0) 0 else it + 1 }
        val prevLine = s.substring(lineStart, nl)
        val indent = prevLine.takeWhile { it == ' ' }
        val body = prevLine.substring(indent.length)

        val numbered = Regex("^(\\d+)\\. (.*)$").find(body)
        val prefix = when {
            body.startsWith("- [ ] ") || body.startsWith("- [x] ") || body.startsWith("- [X] ") -> "- [ ] "
            body.startsWith("- ") -> "- "
            body.startsWith("* ") -> "* "
            body.startsWith("> ") -> "> "
            numbered != null -> "${(numbered.groupValues[1].toLongOrNull() ?: 0L) + 1}. "
            else -> return
        }
        val content = when {
            body.startsWith("- [") -> body.drop(6)
            numbered != null -> numbered.groupValues[2]
            else -> body.drop(2)
        }

        autoListGuard = true
        if (content.isBlank()) {
            s.replace(lineStart, nl + 1, "")
        } else {
            s.insert(nl + 1, indent + prefix)
        }
        autoListGuard = false
    }

    private fun pushSnapshot() {
        val cur = bodyEt.text.toString()
        if (cur == lastSnapshot) return
        undoStack.addLast(lastSnapshot to bodyEt.selectionStart)
        if (undoStack.size > 100) undoStack.removeFirst()
        lastSnapshot = cur
        updateHistoryButtons()
    }

    private fun undo() {
        mainHandler.removeCallbacks(snapshotRunnable)
        pushSnapshot()
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(bodyEt.text.toString() to bodyEt.selectionStart)
        restore(prev)
    }

    private fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(bodyEt.text.toString() to bodyEt.selectionStart)
        restore(next)
    }

    private fun restore(state: Pair<String, Int>) {
        applyingHistory = true
        bodyEt.setText(state.first)
        bodyEt.setSelection(state.second.coerceIn(0, bodyEt.text.length))
        applyingHistory = false
        lastSnapshot = state.first
        updateHistoryButtons()
        updateStats()
    }

    private fun updateHistoryButtons() {
        if (!::undoBtn.isInitialized) return
        val canUndo = undoStack.isNotEmpty() || bodyEt.text.toString() != lastSnapshot
        undoBtn.alpha = if (canUndo) 1f else 0.35f
        redoBtn.alpha = if (redoStack.isNotEmpty()) 1f else 0.35f
    }

    private fun updateStats() {
        if (!::statsView.isInitialized) return
        val text = bodyEt.text.toString()
        val words = text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        val tasks = text.lines().count { it.trim().startsWith("- [") }
        statsView.text = buildString {
            append(words).append(" сл. · ").append(text.length).append(" симв.")
            if (tasks > 0) append(" · ").append(tasks).append(" дел")
        }
    }

    private fun renderColorRow() {
        val p = pal()
        colorRow.removeAllViews()
        for ((key, colorInt) in ThemeHelper.cardColorMarkers) {
            val selected = note.colorTag == key
            val fill = if (colorInt == 0) p.card else colorInt
            colorRow.addView(TextView(this).apply {
                text = if (colorInt == 0) "∅" else if (selected) "✓" else ""
                gravity = Gravity.CENTER
                textSize = 13f
                setTextColor(if (colorInt == 0) p.textMuted else Color.WHITE)
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(
                    this@EditNoteActivity,
                    fill,
                    16,
                    if (selected) p.textMain else p.border,
                    if (selected) 2 else 1
                )
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(10) }
                setOnClickListener {
                    note.colorTag = key
                    renderColorRow()
                }
            })
        }
    }

    private fun selection(): Pair<Int, Int> {
        val start = bodyEt.selectionStart.coerceAtLeast(0)
        val end = bodyEt.selectionEnd.coerceAtLeast(0)
        return minOf(start, end) to maxOf(start, end)
    }

    private fun insertAtCursor(snippet: String) {
        val (lo, hi) = selection()
        bodyEt.text.replace(lo, hi, snippet)
        bodyEt.setSelection((lo + snippet.length).coerceAtMost(bodyEt.text.length))
    }

    private fun wrapOrInsert(prefix: String, suffix: String) {
        val (lo, hi) = selection()
        val selected = bodyEt.text.substring(lo, hi)
        val replacement = "$prefix$selected$suffix"
        bodyEt.text.replace(lo, hi, replacement)
        val cursor = if (selected.isEmpty()) lo + prefix.length else lo + replacement.length
        bodyEt.setSelection(cursor.coerceAtMost(bodyEt.text.length))
    }

    private fun currentLineStart(): Int {
        val (lo, _) = selection()
        val text = bodyEt.text
        return text.lastIndexOf('\n', lo - 1).let { if (it < 0) 0 else it + 1 }.coerceAtMost(text.length)
    }

    private val linePrefixes = listOf("- [ ] ", "- [x] ", "- [X] ", "- ", "* ", "> ", "### ", "## ", "# ")

    private fun toggleLinePrefix(prefix: String) {
        val text = bodyEt.text
        val ls = currentLineStart()
        val lineEnd = text.indexOf('\n', ls).let { if (it < 0) text.length else it }
        val line = text.substring(ls, lineEnd)
        val existing = linePrefixes.firstOrNull { line.startsWith(it) }
            ?: Regex("^\\d+\\. ").find(line)?.value
        val cursor = bodyEt.selectionStart
        if (existing != null && (existing == prefix || (prefix == "1. " && existing.matches(Regex("\\d+\\. "))))) {
            text.replace(ls, ls + existing.length, "")
            bodyEt.setSelection((cursor - existing.length).coerceIn(ls, text.length))
        } else {
            val removeLen = existing?.length ?: 0
            text.replace(ls, ls + removeLen, prefix)
            bodyEt.setSelection((cursor - removeLen + prefix.length).coerceIn(ls, text.length))
        }
    }

    private fun cycleHeading() {
        val text = bodyEt.text
        val ls = currentLineStart()
        val line = text.substring(ls, text.indexOf('\n', ls).let { if (it < 0) text.length else it })
        when {
            line.startsWith("## ") -> toggleLinePrefix("### ")
            line.startsWith("### ") -> toggleLinePrefix("### ")
            else -> toggleLinePrefix("## ")
        }
    }

    private fun showWikiLinkPicker() {
        val otherTitles = NotesRepository.loadNotes(this)
            .filter { it.id != note.id }
            .map { it.title }
        if (otherTitles.isEmpty()) {
            insertAtCursor("[[]]")
            bodyEt.setSelection((bodyEt.selectionStart - 2).coerceAtLeast(0))
            return
        }
        val items = otherTitles.toTypedArray()
        ThemeHelper.dialogBuilder(this)
            .setTitle("Ссылка на заметку")
            .setItems(items) { _, which -> insertAtCursor("[[${items[which]}]]") }
            .setNeutralButton("Новая ссылка") { _, _ ->
                insertAtCursor("[[]]")
                bodyEt.setSelection((bodyEt.selectionStart - 2).coerceAtLeast(0))
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun saveAndExit() {
        note.title = titleEt.text.toString().trim().ifBlank {
            bodyEt.text.toString().lines().firstOrNull { it.isNotBlank() }
                ?.replace(Regex("^[#>\\-*\\[\\]x ]+"), "")?.trim()?.take(42)?.ifBlank { null }
                ?: "Без названия"
        }
        note.tags = tagsEt.text.toString()
            .split(Regex("[\\s,]+"))
            .map { it.trim().removePrefix("#").lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toMutableList()
        note.markdown = bodyEt.text.toString().trimEnd()
        if (hasChanges()) note.updatedAt = System.currentTimeMillis()
        NotesRepository.upsertNote(this, note)
        WidgetUpdater.refreshAll(this)

        val settings = NotesRepository.loadSettings(this)
        if (settings.githubEnabled || settings.localFolderUri.isNotBlank()) {
            val noteSnapshot = note.deepCopy()
            val app = applicationContext
            executor.execute {
                val report = SyncManager.syncNote(app, settings, noteSnapshot)
                NotesRepository.getNoteById(app, noteSnapshot.id)?.let { fresh ->
                    fresh.syncedGitHub = report.githubOk
                    fresh.syncedLocal = report.localOk
                    if (fresh.fileName.isBlank()) fresh.fileName = noteSnapshot.fileName
                    NotesRepository.upsertNote(app, fresh)
                }
            }
        }
        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
        finish()
    }
}
