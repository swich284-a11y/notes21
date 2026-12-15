package com.smartnotes.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class NoteDetailActivity : AppCompatActivity() {

    private lateinit var note: NoteItem
    private lateinit var titleView: TextView
    private lateinit var metaView: TextView
    private lateinit var tagsRow: LinearLayout
    private lateinit var pinBtn: TextView
    private lateinit var bodyContainer: LinearLayout
    private lateinit var backlinksContainer: LinearLayout
    private lateinit var trashBanner: LinearLayout
    private lateinit var actionBar: LinearLayout
    private lateinit var progressBar: TextView
    private lateinit var undoBar: LinearLayout
    private lateinit var undoText: TextView
    private lateinit var undoAction: TextView

    private var beforeAi: NoteItem? = null
    private var aiBusy = false

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideUndo = Runnable { undoBar.visibility = View.GONE }

    private val saveFileLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) {
            try {
                ShareHelper.writeToUri(this, uri, note.toObsidianMarkdown())
                Toast.makeText(this, "Файл сохранён", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(MainActivity.EXTRA_NOTE_ID)
        val loaded = id?.let { NotesRepository.getNoteById(this, it) }
        if (loaded == null) {
            finish()
            return
        }
        note = loaded
        val ui = buildUi()
        setContentView(ui)
        ThemeHelper.applySystemInsets(this, ui)
        ThemeHelper.autoRipples(ui)
        renderNote()
    }

    override fun onResume() {
        super.onResume()
        if (!::note.isInitialized) return
        val refreshed = NotesRepository.getNoteById(this, note.id)
        if (refreshed != null) {
            note = refreshed
            renderNote()
        } else {
            finish()
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Int) = ThemeHelper.dp(this, v)
    private fun accent() = ThemeHelper.accentColor(NotesRepository.loadSettings(this).accentColor)

    private fun buildUi(): LinearLayout {
        val accent = accent()

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ThemeHelper.BG_ROOT)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(10), dp(6))
        }
        topBar.addView(TextView(this).apply {
            text = "←"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = "Назад"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { finish() }
        })
        topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })

        pinBtn = ThemeHelper.iconButton(this, "📌") { togglePin() }
        topBar.addView(pinBtn)
        topBar.addView(ThemeHelper.iconButton(this, "📤") { showShareMenu() }.apply {
            contentDescription = "Отправить"
        })
        topBar.addView(ThemeHelper.iconButton(this, "⋮") { showMoreMenu() }.apply {
            contentDescription = "Ещё"
            textSize = 22f
        })
        outer.addView(topBar)

        trashBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = ThemeHelper.pill(this@NoteDetailActivity, Color.parseColor("#2E1517"), 14, ActionSheet.DANGER)
            setPadding(dp(14), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                bottomMargin = dp(6)
            }
        }
        trashBanner.addView(TextView(this).apply {
            text = "Заметка в корзине"
            setTextColor(ThemeHelper.TEXT_MAIN)
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        trashBanner.addView(TextView(this).apply {
            text = "ВОССТАНОВИТЬ"
            setTextColor(accent)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener {
                NotesRepository.restoreFromTrash(this@NoteDetailActivity, note.id)
                WidgetUpdater.refreshAll(this@NoteDetailActivity)
                onResume()
            }
        })
        outer.addView(trashBanner)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val contentRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(32))
        }

        titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 25f
            setTypeface(null, Typeface.BOLD)
            setTextIsSelectable(true)
            setOnClickListener { openEditor() }
        }
        contentRoot.addView(titleView)

        metaView = TextView(this).apply {
            setTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 12.5f
            setPadding(0, dp(6), 0, dp(8))
        }
        contentRoot.addView(metaView)

        tagsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        contentRoot.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tagsRow)
        })

        progressBar = TextView(this).apply {
            visibility = View.GONE
            setTextColor(ThemeHelper.WARNING)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            background = ThemeHelper.pill(this@NoteDetailActivity, ThemeHelper.BG_CARD, 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        contentRoot.addView(progressBar)

        bodyContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentRoot.addView(bodyContainer)

        backlinksContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(20), 0, 0)
        }
        contentRoot.addView(backlinksContainer)

        scroll.addView(contentRoot)
        outer.addView(scroll)

        undoBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = ThemeHelper.pill(this@NoteDetailActivity, Color.parseColor("#2C2C34"), 14)
            setPadding(dp(16), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(12)
                marginEnd = dp(12)
                bottomMargin = dp(6)
            }
        }
        undoText = TextView(this).apply {
            setTextColor(ThemeHelper.TEXT_MAIN)
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        undoAction = TextView(this).apply {
            text = "ОТМЕНИТЬ"
            setTextColor(accent)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        undoBar.addView(undoText)
        undoBar.addView(undoAction)
        outer.addView(undoBar)

        actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ThemeHelper.BG_BAR)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        fun barBtn(icon: String, label: String, bgColor: Int, onClick: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = ThemeHelper.pill(this@NoteDetailActivity, bgColor, 14)
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
            addView(TextView(this@NoteDetailActivity).apply {
                text = icon
                textSize = 17f
                gravity = Gravity.CENTER
            })
            addView(TextView(this@NoteDetailActivity).apply {
                text = label
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
            })
            setOnClickListener { onClick() }
        }

        actionBar.addView(barBtn("✏️", "Править", ThemeHelper.BG_CARD_ALT) { openEditor() })
        actionBar.addView(barBtn("➕", "Дописать", ThemeHelper.BG_CARD_ALT) { showQuickAppendDialog() })
        actionBar.addView(barBtn("✨", "ИИ", accent) { reformatWithAi() })
        actionBar.addView(barBtn("📤", "Отправить", ThemeHelper.BG_CARD_ALT) { showShareMenu() })

        outer.addView(actionBar)
        return outer
    }

    private fun openEditor() {
        if (note.isTrashed) return
        startActivity(Intent(this, EditNoteActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_NOTE_ID, note.id)
        })
    }

    private fun togglePin() {
        if (note.isTrashed) return
        note.pinned = !note.pinned
        NotesRepository.upsertNote(this, note)
        renderNote()
        Toast.makeText(this, if (note.pinned) "Закреплено сверху" else "Откреплено", Toast.LENGTH_SHORT).show()
    }

    private fun renderNote() {
        val settings = NotesRepository.loadSettings(this)
        val accent = ThemeHelper.accentColor(settings.accentColor)

        pinBtn.alpha = if (note.pinned) 1f else 0.45f
        pinBtn.contentDescription = if (note.pinned) "Открепить" else "Закрепить"
        pinBtn.background = ThemeHelper.pill(
            this,
            if (note.pinned) ThemeHelper.accentTintBg(settings.accentColor) else ThemeHelper.BG_CARD,
            14,
            if (note.pinned) accent else ThemeHelper.BORDER_SUBTLE
        )

        trashBanner.visibility = if (note.isTrashed) View.VISIBLE else View.GONE
        actionBar.visibility = if (note.isTrashed) View.GONE else View.VISIBLE

        titleView.text = note.title
        val (done, total) = note.taskCounts()
        metaView.text = buildString {
            append("Изменено ").append(note.relativeUpdated())
            append("  ·  ").append(note.wordCount()).append(" сл.")
            if (total > 0) append("  ·  ✓ $done/$total")
            if (note.syncedGitHub) append("  ·  ☁ GitHub")
            if (note.syncedLocal) append("  ·  📁 Obsidian")
        }

        tagsRow.removeAllViews()
        note.tags.forEach { tag ->
            tagsRow.addView(TextView(this).apply {
                text = "#$tag"
                setTextColor(accent)
                textSize = 12.5f
                background = ThemeHelper.pill(this@NoteDetailActivity, ThemeHelper.BG_CARD, 10)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
            })
        }

        if (note.markdown.isBlank()) {
            bodyContainer.removeAllViews()
            bodyContainer.addView(TextView(this).apply {
                text = "Пустая заметка. Нажми ✏️ Править или ➕ Дописать."
                setTextColor(ThemeHelper.TEXT_MUTED)
                textSize = 14.5f
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { openEditor() }
            })
        } else {
            MarkdownRenderer.renderInto(
                context = this,
                container = bodyContainer,
                markdown = note.markdown,
                accentColor = accent,
                onToggleCheckbox = { lineIdx, newChecked ->
                    if (!note.isTrashed) {
                        val lines = note.markdown.lines().toMutableList()
                        if (lineIdx in lines.indices) {
                            val cur = lines[lineIdx]
                            lines[lineIdx] = if (newChecked) {
                                cur.replaceFirst("- [ ] ", "- [x] ")
                            } else {
                                cur.replaceFirst(Regex("- \\[[xX]] "), "- [ ] ")
                            }
                            note.markdown = lines.joinToString("\n")
                            note.updatedAt = System.currentTimeMillis()
                            NotesRepository.upsertNote(this, note)
                            WidgetUpdater.refreshAll(this)
                            renderNote()
                            backgroundSync()
                        }
                    }
                },
                onWikiLinkClick = { targetTitle -> openOrCreateWikiTarget(targetTitle) }
            )
        }

        renderBacklinks(accent)
    }

    private fun renderBacklinks(accent: Int) {
        backlinksContainer.removeAllViews()
        val backlinks = NotesRepository.findBacklinks(this, note)
        if (backlinks.isEmpty()) return

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@NoteDetailActivity, ThemeHelper.BG_CARD, 16, ThemeHelper.BORDER_SUBTLE)
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        box.addView(TextView(this).apply {
            text = "🔗 Упоминается в заметках (${backlinks.size})"
            setTextColor(ThemeHelper.TEXT_SEC)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        })
        for (src in backlinks) {
            box.addView(TextView(this).apply {
                text = "→ ${src.title}"
                setTextColor(accent)
                textSize = 14.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    startActivity(Intent(this@NoteDetailActivity, NoteDetailActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_NOTE_ID, src.id)
                    })
                }
            })
        }
        backlinksContainer.addView(box)
    }

    private fun openOrCreateWikiTarget(targetTitle: String) {
        val existing = NotesRepository.findNoteByTitle(this, targetTitle)
        if (existing != null) {
            startActivity(Intent(this, NoteDetailActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_NOTE_ID, existing.id)
            })
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Создать «$targetTitle»?")
            .setMessage("Такой заметки ещё нет. Создать её и связать с текущей?")
            .setPositiveButton("Создать") { _, _ ->
                val now = System.currentTimeMillis()
                val created = NoteItem(
                    id = UUID.randomUUID().toString(),
                    title = targetTitle,
                    markdown = "Связано с [[${note.title}]].\n\n",
                    createdAt = now,
                    updatedAt = now
                )
                NotesRepository.upsertNote(this, created)
                WidgetUpdater.refreshAll(this)
                startActivity(Intent(this, EditNoteActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_NOTE_ID, created.id)
                })
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showQuickAppendDialog() {
        val hasKey = NotesRepository.loadSettings(this).hasApiKey()
        val et = EditText(this).apply {
            hint = "Докинь мысль, задачу или факт…\nНачни с «- [ ]», чтобы добавить задачу"
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
        }
        val builder = AlertDialog.Builder(this)
            .setTitle("Дописать в заметку")
            .setView(ThemeHelper.dialogInput(this, et))
            .setPositiveButton("В конец") { _, _ ->
                val addition = et.text.toString().trim()
                if (addition.isNotEmpty()) appendRaw(addition)
            }
            .setNegativeButton("Отмена", null)
        if (hasKey) {
            builder.setNeutralButton("✨ Встроить ИИ") { _, _ ->
                val addition = et.text.toString().trim()
                if (addition.isNotEmpty()) smartAppend(addition)
            }
        }
        val dlg = builder.create()
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dlg.show()
        et.requestFocus()
    }

    private fun smartAppend(addition: String) {
        val settings = NotesRepository.loadSettings(this)
        runAi("ИИ встраивает текст…") {
            val merged = AiClient.smartAppendToNote(settings, note, addition)
            AiProposal(note.title, merged, note.tags, "Дописано через ИИ")
        }
    }

    private fun appendRaw(addition: String) {
        note.markdown = if (note.markdown.isBlank()) addition else "${note.markdown.trimEnd()}\n\n$addition"
        note.updatedAt = System.currentTimeMillis()
        NotesRepository.upsertNote(this, note)
        WidgetUpdater.refreshAll(this)
        renderNote()
        backgroundSync()
        Toast.makeText(this, "Дописано", Toast.LENGTH_SHORT).show()
    }

    private fun backgroundSync(showResult: Boolean = false) {
        val settings = NotesRepository.loadSettings(this)
        if (!settings.githubEnabled && settings.localFolderUri.isBlank()) {
            if (showResult) {
                Toast.makeText(this, "Синхронизация не настроена (⚙ Настройки)", Toast.LENGTH_LONG).show()
            }
            return
        }
        val snapshot = note.deepCopy()
        executor.execute {
            val report = SyncManager.syncNote(applicationContext, settings, snapshot)
            NotesRepository.getNoteById(applicationContext, snapshot.id)?.let { fresh ->
                fresh.syncedGitHub = report.githubOk
                fresh.syncedLocal = report.localOk
                if (fresh.fileName.isBlank()) fresh.fileName = snapshot.fileName
                NotesRepository.upsertNote(applicationContext, fresh)
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                NotesRepository.getNoteById(this, note.id)?.let {
                    note = it
                    renderNote()
                }
                if (showResult) {
                    Toast.makeText(
                        this,
                        report.error?.let { "Синк: $it" } ?: "Синхронизировано",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private data class AiProposal(
        val title: String,
        val markdown: String,
        val tags: List<String>,
        val label: String
    )

    private fun reformatWithAi() {
        val settings = NotesRepository.loadSettings(this)
        if (!settings.hasApiKey()) {
            AlertDialog.Builder(this)
                .setTitle("Нужен API-ключ")
                .setMessage("Чтобы ИИ оформлял заметки, вставь свой API-ключ в настройках.")
                .setPositiveButton("Открыть настройки") { _, _ ->
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
                .setNegativeButton("Позже", null)
                .show()
            return
        }
        val model = AppSettings.prettyModelName(settings.selectedModel)
        val sheet = ActionSheet(this, "ИИ · $model — результат покажу перед применением")
        sheet.item("🤖", "Обсудить с ИИ-организатором", "Спросить, как лучше написать, или поправить вместе с другими заметками") {
            startActivity(Intent(this, AiChatActivity::class.java).apply {
                putExtra(AiChatActivity.EXTRA_FOCUS_NOTE_ID, note.id)
            })
        }
        listOf(NoteStyle.CLEAN, NoteStyle.TASKS, NoteStyle.STUDY, NoteStyle.SUMMARY).forEach { style ->
            sheet.item(style.emoji, style.title, style.hint) { runFormat(style) }
        }
        sheet.item("🔤", "Исправить ошибки", "Только орфография и пунктуация") {
            runAi("Исправляю ошибки…") {
                val res = AiClient.fixGrammar(settings, note)
                AiProposal(note.title, res, note.tags, "Ошибки исправлены")
            }
        }
        sheet.item("🏷", "Придумать заголовок и теги") {
            runAi("Подбираю заголовок…") {
                val res = AiClient.suggestTitleAndTags(settings, note)
                AiProposal(res.title, note.markdown, res.tags.ifEmpty { note.tags }, "Заголовок и теги обновлены")
            }
        }
        sheet.show()
    }

    private fun runFormat(style: NoteStyle) {
        val settings = NotesRepository.loadSettings(this)
        val source = note.rawInput.ifBlank { "${note.title}\n\n${note.markdown}" }
        val titles = NotesRepository.loadNotes(this).filter { it.id != note.id }.map { it.title }
        runAi("${AppSettings.prettyModelName(settings.selectedModel)} оформляет…") {
            val res = AiClient.formatNote(settings, source, style, titles)
            AiProposal(res.title, res.markdown, res.tags.ifEmpty { note.tags }, "${style.emoji} ${style.title}")
        }
    }

    private fun runAi(progressText: String, job: () -> AiProposal) {
        if (aiBusy) return
        aiBusy = true
        progressBar.text = "⏳  $progressText"
        progressBar.visibility = View.VISIBLE
        executor.execute {
            try {
                val proposal = job()
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    aiBusy = false
                    progressBar.visibility = View.GONE
                    showAiPreview(proposal)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    aiBusy = false
                    progressBar.visibility = View.GONE
                    AlertDialog.Builder(this)
                        .setTitle("Ошибка ИИ")
                        .setMessage(e.message ?: "Неизвестная ошибка")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }

    private fun showAiPreview(p: AiProposal) {
        val accent = accent()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(6), dp(20), dp(6))
        }
        content.addView(TextView(this).apply {
            text = p.title
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
        })
        if (p.tags.isNotEmpty()) {
            content.addView(TextView(this).apply {
                text = p.tags.joinToString("  ") { "#$it" }
                setTextColor(accent)
                textSize = 12.5f
                setPadding(0, dp(4), 0, dp(8))
            })
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        MarkdownRenderer.renderInto(this, body, p.markdown, accent, { _, _ -> }, { })
        content.addView(body)

        val scroll = ScrollView(this).apply {
            addView(content)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.55f).toInt()
            )
        }
        AlertDialog.Builder(this)
            .setTitle("Предпросмотр · ${p.label}")
            .setView(scroll)
            .setPositiveButton("✓ Применить") { _, _ -> applyProposal(p) }
            .setNeutralButton("Как новую") { _, _ -> saveProposalAsNew(p) }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun applyProposal(p: AiProposal) {
        beforeAi = note.deepCopy()
        note.title = p.title
        note.markdown = p.markdown
        note.tags = p.tags.toMutableList()
        note.updatedAt = System.currentTimeMillis()
        NotesRepository.upsertNote(this, note)
        WidgetUpdater.refreshAll(this)
        renderNote()
        backgroundSync()
        showUndo("Применено: ${p.label}") {
            beforeAi?.let {
                it.updatedAt = System.currentTimeMillis()
                note = it
                NotesRepository.upsertNote(this, note)
                WidgetUpdater.refreshAll(this)
                renderNote()
                backgroundSync()
                beforeAi = null
                Toast.makeText(this, "Возвращена прежняя версия", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveProposalAsNew(p: AiProposal) {
        val now = System.currentTimeMillis()
        val created = NoteItem(
            id = UUID.randomUUID().toString(),
            title = p.title,
            markdown = p.markdown,
            rawInput = note.rawInput,
            tags = p.tags.toMutableList(),
            colorTag = note.colorTag,
            createdAt = now,
            updatedAt = now
        )
        NotesRepository.upsertNote(this, created)
        WidgetUpdater.refreshAll(this)
        startActivity(Intent(this, NoteDetailActivity::class.java).putExtra(MainActivity.EXTRA_NOTE_ID, created.id))
    }

    private fun showUndo(message: String, onUndo: () -> Unit) {
        undoText.text = message
        undoAction.setOnClickListener {
            undoBar.visibility = View.GONE
            onUndo()
        }
        undoBar.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideUndo)
        mainHandler.postDelayed(hideUndo, 8000)
    }

    private fun showShareMenu() {
        ActionSheet(this, "Отправить или сохранить")
            .item("💬", "Отправить текстом", "Telegram, WhatsApp, почта — без разметки") {
                ShareHelper.shareAsText(this, note)
            }
            .item("📄", "Отправить файлом .md", "Для Obsidian, Диска, вложения в письмо") {
                ShareHelper.shareAsMarkdownFile(this, note)
            }
            .item("💾", "Сохранить в файл…", "Выбрать папку: Загрузки, Диск, Obsidian") {
                saveFileLauncher.launch(ShareHelper.safeFileName(note.title) + ".md")
            }
            .item("📋", "Скопировать текст") {
                ShareHelper.copyToClipboard(this, note.title, note.toShareText())
            }
            .item("#", "Скопировать Markdown", "С разметкой, для вставки в Obsidian") {
                ShareHelper.copyToClipboard(this, note.title, "# ${note.title}\n\n${note.markdown}")
            }
            .item("☁", "Синхронизировать сейчас", "GitHub / папка Obsidian") { backgroundSync(showResult = true) }
            .show()
    }

    private fun showMoreMenu() {
        if (note.isTrashed) {
            ActionSheet(this, note.title)
                .item("♻️", "Восстановить") {
                    NotesRepository.restoreFromTrash(this, note.id)
                    WidgetUpdater.refreshAll(this)
                    onResume()
                }
                .item("✕", "Удалить навсегда", danger = true) {
                    NotesRepository.deleteForever(this, note.id)
                    finish()
                }
                .show()
            return
        }
        ActionSheet(this, note.title)
            .item(if (note.pinned) "📍" else "📌", if (note.pinned) "Открепить" else "Закрепить сверху") { togglePin() }
            .item("🎨", "Цветная метка") { pickColor() }
            .item("⧉", "Дублировать") {
                val copy = NotesRepository.duplicateNote(this, note)
                startActivity(Intent(this, NoteDetailActivity::class.java).putExtra(MainActivity.EXTRA_NOTE_ID, copy.id))
            }
            .item("✓", "Отметить все дела выполненными") { setAllTasks(true) }
            .item("○", "Снять все отметки") { setAllTasks(false) }
            .item("ℹ", "Информация") { showInfo() }
            .item("🗑", "В корзину", "Можно восстановить ${NotesRepository.TRASH_KEEP_DAYS} дней", danger = true) {
                NotesRepository.moveToTrash(this, note.id)
                WidgetUpdater.refreshAll(this)
                Toast.makeText(this, "Перемещено в корзину", Toast.LENGTH_SHORT).show()
                finish()
            }
            .show()
    }

    private fun pickColor() {
        val names = mapOf(
            "" to "Без метки",
            "pink" to "Розовая",
            "purple" to "Фиолетовая",
            "cyan" to "Голубая",
            "orange" to "Оранжевая",
            "green" to "Зелёная"
        )
        val sheet = ActionSheet(this, "Цветная метка")
        for ((key, _) in ThemeHelper.cardColorMarkers) {
            val dot = when (key) {
                "pink" -> "🔴"
                "purple" -> "🟣"
                "cyan" -> "🔵"
                "orange" -> "🟠"
                "green" -> "🟢"
                else -> "⚪"
            }
            sheet.item(dot, (if (note.colorTag == key) "✓ " else "") + (names[key] ?: "")) {
                note.colorTag = key
                NotesRepository.upsertNote(this, note)
                renderNote()
            }
        }
        sheet.show()
    }

    private fun setAllTasks(done: Boolean) {
        val before = note.markdown
        note.markdown = note.markdown.lines().joinToString("\n") { line ->
            if (done) line.replaceFirst("- [ ] ", "- [x] ")
            else line.replaceFirst(Regex("- \\[[xX]] "), "- [ ] ")
        }
        if (before == note.markdown) {
            Toast.makeText(this, "Нечего менять", Toast.LENGTH_SHORT).show()
            return
        }
        note.updatedAt = System.currentTimeMillis()
        NotesRepository.upsertNote(this, note)
        WidgetUpdater.refreshAll(this)
        renderNote()
        showUndo(if (done) "Все дела отмечены" else "Отметки сняты") {
            note.markdown = before
            note.updatedAt = System.currentTimeMillis()
            NotesRepository.upsertNote(this, note)
            WidgetUpdater.refreshAll(this)
            renderNote()
        }
    }

    private fun showInfo() {
        val chars = note.markdown.length
        val (done, total) = note.taskCounts()
        val readMin = (note.wordCount() / 200).coerceAtLeast(1)
        AlertDialog.Builder(this)
            .setTitle("Информация")
            .setMessage(buildString {
                append("Создана: ").append(SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("ru")).format(Date(note.createdAt))).append("\n")
                append("Изменена: ").append(note.relativeUpdated()).append("\n\n")
                append("Слов: ").append(note.wordCount()).append("\n")
                append("Символов: ").append(chars).append("\n")
                append("Чтение: ~").append(readMin).append(" мин\n")
                if (total > 0) append("Дела: ").append(done).append(" из ").append(total).append("\n")
                append("Ссылок [[…]]: ").append(note.outgoingWikiLinks().size).append("\n")
                if (note.fileName.isNotBlank()) append("\nФайл: ").append(note.fileName)
            })
            .setPositiveButton("OK", null)
            .show()
    }
}
