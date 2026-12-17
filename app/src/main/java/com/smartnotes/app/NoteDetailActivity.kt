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
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class NoteDetailActivity : AppCompatActivity() {

    private lateinit var note: NoteItem
    private lateinit var outerRoot: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var titleCard: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var metaView: TextView
    private lateinit var tagsRow: LinearLayout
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
    private fun pal() = ThemeHelper.palette(this)

    private fun buildUi(): LinearLayout {
        outerRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(14), dp(8))
        }
        outerRoot.addView(topBar)

        trashBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(14), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                bottomMargin = dp(8)
            }
        }
        outerRoot.addView(trashBanner)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val contentRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(28))
        }

        titleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        titleView = TextView(this).apply {
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextIsSelectable(true)
            setOnClickListener { openEditor() }
        }
        titleCard.addView(titleView)

        metaView = TextView(this).apply {
            textSize = 12.5f
            setPadding(0, dp(6), 0, dp(8))
        }
        titleCard.addView(metaView)

        tagsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        titleCard.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tagsRow)
        })
        contentRoot.addView(titleCard)

        progressBar = TextView(this).apply {
            visibility = View.GONE
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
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
        outerRoot.addView(scroll)

        undoBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(16), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                bottomMargin = dp(6)
            }
        }
        undoText = TextView(this).apply {
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        undoAction = TextView(this).apply {
            text = "ОТМЕНИТЬ"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }
        undoBar.addView(undoText)
        undoBar.addView(undoAction)
        outerRoot.addView(undoBar)

        actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(12))
        }
        outerRoot.addView(actionBar)
        return outerRoot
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
        val p = pal()
        ThemeHelper.applyRootBackground(outerRoot, p)
        ThemeHelper.updateSystemBarIcons(this, outerRoot, p)

        // Rebuild themed top bar with crisp vector icons
        topBar.removeAllViews()
        topBar.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_back, p, 42, 20) { finish() })
        topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        topBar.addView(ThemeHelper.vectorIconButton(
            context = this,
            resId = R.drawable.ic_pin,
            p = p,
            sizeDp = 42,
            iconSizeDp = 19,
            fillColor = if (note.pinned) p.accentSoftBg else p.card,
            strokeColor = if (note.pinned) p.accent else p.border,
            iconTint = if (note.pinned) p.accent else p.textMuted,
            onClick = { togglePin() }
        ).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8) })
        topBar.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_share, p, 42, 19) { showShareMenu() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
        })
        topBar.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_more, p, 42, 19) { showMoreMenu() })

        // Trash banner
        trashBanner.removeAllViews()
        trashBanner.visibility = if (note.isTrashed) View.VISIBLE else View.GONE
        if (note.isTrashed) {
            trashBanner.background = ThemeHelper.pill(this, p.dangerBg, 16, p.danger)
            trashBanner.addView(TextView(this).apply {
                text = "Заметка в корзине"
                setTextColor(p.textMain)
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            trashBanner.addView(TextView(this).apply {
                text = "ВОССТАНОВИТЬ"
                setTextColor(p.accent)
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener {
                    NotesRepository.restoreFromTrash(this@NoteDetailActivity, note.id)
                    WidgetUpdater.refreshAll(this@NoteDetailActivity)
                    onResume()
                }
            })
        }

        // Hero title card with soft pastel/glass surface matching note's colorTag!
        val (cardFill, cardStroke) = ThemeHelper.noteCardSurface(p, note.colorTag)
        titleCard.background = ThemeHelper.pill(this, cardFill, 26, cardStroke)
        titleCard.elevation = if (p.isLight) dp(1).toFloat() else 0f
        titleView.setTextColor(p.textMain)
        titleView.text = note.title

        val (done, total) = note.taskCounts()
        metaView.setTextColor(p.textSec)
        metaView.text = buildString {
            append("Изменено ").append(note.relativeUpdated())
            append(" · ").append(note.wordCount()).append(" сл.")
            if (total > 0) append(" · ✓ $done/$total")
            if (note.syncedGitHub) append(" · ☁ GitHub")
            if (note.syncedLocal) append(" · 📁 Obsidian")
        }

        tagsRow.removeAllViews()
        note.tags.forEach { tag ->
            tagsRow.addView(TextView(this).apply {
                text = "#$tag"
                setTextColor(p.accent)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(this@NoteDetailActivity, p.accentSoftBg, 11)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
            })
        }

        progressBar.setTextColor(p.warning)
        progressBar.background = ThemeHelper.pill(this, p.card, 14, p.border)

        undoBar.background = ThemeHelper.pill(this, p.undoBg, 18)
        undoText.setTextColor(p.undoText)
        undoAction.setTextColor(p.accent2)

        if (note.markdown.isBlank()) {
            bodyContainer.removeAllViews()
            bodyContainer.addView(TextView(this).apply {
                text = "Пустая заметка. Нажми «Править» или «Дописать»."
                setTextColor(p.textMuted)
                textSize = 14.5f
                setPadding(dp(4), dp(12), dp(4), dp(12))
                setOnClickListener { openEditor() }
            })
        } else {
            MarkdownRenderer.renderInto(
                context = this,
                container = bodyContainer,
                markdown = note.markdown,
                accentColor = p.accent,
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

        renderBacklinks(p)
        renderBottomBar(p)
    }

    private fun renderBottomBar(p: ThemePalette) {
        actionBar.removeAllViews()
        actionBar.visibility = if (note.isTrashed) View.GONE else View.VISIBLE
        if (note.isTrashed) return

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ThemeHelper.pill(this@NoteDetailActivity, p.dockBg, 26, p.border)
            elevation = dp(4).toFloat()
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(60))
        }

        fun barBtn(iconRes: Int, label: String, primary: Boolean, onClick: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = if (primary) ThemeHelper.gradientPill(this@NoteDetailActivity, p.accent, p.accent2, 20) else null
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            addView(ThemeHelper.vectorIcon(this@NoteDetailActivity, iconRes, if (primary) Color.WHITE else p.textMain, 19))
            addView(TextView(this@NoteDetailActivity).apply {
                text = label
                textSize = 11f
                setTypeface(null, if (primary) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                setTextColor(if (primary) Color.WHITE else p.textSec)
                setPadding(0, dp(2), 0, 0)
            })
            setOnClickListener { onClick() }
        }

        pill.addView(barBtn(R.drawable.ic_edit, "Править", false) { openEditor() })
        pill.addView(barBtn(R.drawable.ic_plus, "Дописать", false) { showQuickAppendDialog() })
        pill.addView(barBtn(R.drawable.ic_sparkles, "ИИ", true) { reformatWithAi() })
        pill.addView(barBtn(R.drawable.ic_share, "Экспорт", false) { showShareMenu() })
        actionBar.addView(pill)
    }

    private fun renderBacklinks(p: ThemePalette) {
        backlinksContainer.removeAllViews()
        val backlinks = NotesRepository.findBacklinks(this, note)
        if (backlinks.isEmpty()) return

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@NoteDetailActivity, p.card, 20, p.border)
            setPadding(dp(16), dp(13), dp(16), dp(10))
        }
        box.addView(TextView(this).apply {
            text = "УПОМИНАЕТСЯ В ЗАМЕТКАХ (${backlinks.size})"
            setTextColor(p.textMuted)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.05f
            setPadding(0, 0, 0, dp(4))
        })
        for (src in backlinks) {
            box.addView(TextView(this).apply {
                text = "→ ${src.title}"
                setTextColor(p.accent)
                textSize = 14.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(9), 0, dp(9))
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

        ThemeHelper.dialogBuilder(this)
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
        val builder = ThemeHelper.dialogBuilder(this)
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
                Toast.makeText(this, "Синхронизация не настроена (Настройки)", Toast.LENGTH_LONG).show()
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
            ThemeHelper.dialogBuilder(this)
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
                    ThemeHelper.dialogBuilder(this)
                        .setTitle("Ошибка ИИ")
                        .setMessage(e.message ?: "Неизвестная ошибка")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }

    private fun showAiPreview(prop: AiProposal) {
        val p = pal()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        content.addView(TextView(this).apply {
            text = prop.title
            setTextColor(p.textMain)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
        })
        if (prop.tags.isNotEmpty()) {
            content.addView(TextView(this).apply {
                text = prop.tags.joinToString("  ") { "#$it" }
                setTextColor(p.accent)
                textSize = 12.5f
                setPadding(0, dp(4), 0, dp(8))
            })
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        MarkdownRenderer.renderInto(this, body, prop.markdown, p.accent, { _, _ -> }, { })
        content.addView(body)

        val scroll = ScrollView(this).apply {
            addView(content)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.55f).toInt()
            )
        }
        ThemeHelper.dialogBuilder(this)
            .setTitle("Предпросмотр · ${prop.label}")
            .setView(scroll)
            .setPositiveButton("✓ Применить") { _, _ -> applyProposal(prop) }
            .setNeutralButton("Как новую") { _, _ -> saveProposalAsNew(prop) }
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
            .item("🎨", "Пастельный цвет карточки") { pickColor() }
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
            "" to "Базовый",
            "orange" to "Тёплый песок",
            "green" to "Шалфей",
            "pink" to "Персик",
            "purple" to "Лаванда",
            "cyan" to "Утреннее небо"
        )
        val sheet = ActionSheet(this, "Цвет карточки")
        for ((key, _) in ThemeHelper.cardColorMarkers) {
            val dot = when (key) {
                "orange" -> "🟡"
                "green" -> "🟢"
                "pink" -> "🟠"
                "purple" -> "🟣"
                "cyan" -> "🔵"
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
        ThemeHelper.dialogBuilder(this)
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
