package com.smartnotes.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.UUID
import java.util.concurrent.Executors

class CreateNoteActivity : AppCompatActivity() {

    private lateinit var rawInput: EditText
    private lateinit var stylesRow: LinearLayout
    private lateinit var modelChip: TextView
    private lateinit var draftClearBtn: TextView
    private lateinit var statsView: TextView
    private lateinit var statusView: TextView
    private lateinit var submitBtn: TextView
    private lateinit var voiceBtn: TextView

    private var selectedStyle = NoteStyle.CLEAN
    private var isProcessing = false
    private var savedSuccessfully = false

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull().orEmpty().trim()
            if (spoken.isNotEmpty()) {
                val cur = rawInput.text.toString()
                val updated = if (cur.isBlank()) spoken else "$cur\n$spoken"
                rawInput.setText(updated)
                rawInput.setSelection(updated.length)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        intent.getStringExtra(EXTRA_DEFAULT_STYLE)?.let { styleName ->
            runCatching { NoteStyle.valueOf(styleName) }.getOrNull()?.let {
                selectedStyle = it
            }
        }

        val ui = buildUi()
        setContentView(ui)
        ThemeHelper.applySystemInsets(this, ui)
        ThemeHelper.autoRipples(ui)
        refreshHeaderAndChips()

        val shared = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
        } else ""

        if (shared.isNotEmpty()) {
            rawInput.setText(shared)
            rawInput.setSelection(shared.length)
        } else {
            val draft = NotesRepository.loadDraft(this)
            if (draft.isNotBlank()) {
                rawInput.setText(draft)
                rawInput.setSelection(draft.length)
                statusView.setTextColor(ThemeHelper.TEXT_SEC)
                statusView.text = "Восстановлен черновик"
            }
        }
        updateStats()

        if (intent.getBooleanExtra(EXTRA_AUTO_VOICE, false)) {
            startVoiceInput()
        }
    }

    override fun onPause() {
        super.onPause()
        if (!savedSuccessfully && ::rawInput.isInitialized) {
            NotesRepository.saveDraft(this, rawInput.text.toString())
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Int) = ThemeHelper.dp(this, v)

    private fun buildUi(): LinearLayout {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ThemeHelper.BG_ROOT)
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(8), dp(14), dp(8))
        }
        topRow.addView(TextView(this).apply {
            text = "←"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = "Назад"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { finish() }
        })
        topRow.addView(TextView(this).apply {
            text = "Новая запись"
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        draftClearBtn = TextView(this).apply {
            text = "Очистить"
            textSize = 12.5f
            setTextColor(ThemeHelper.TEXT_SEC)
            visibility = View.GONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener {
                rawInput.setText("")
                NotesRepository.clearDraft(this@CreateNoteActivity)
                statusView.text = ""
            }
        }
        topRow.addView(draftClearBtn)

        modelChip = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            background = ThemeHelper.pill(this@CreateNoteActivity, ThemeHelper.BG_CARD_ALT, 12, ThemeHelper.BORDER_SUBTLE)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener { pickModel() }
        }
        topRow.addView(modelChip)
        outer.addView(topRow)

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val styleScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        stylesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        styleScroll.addView(stylesRow)
        inner.addView(styleScroll)

        rawInput = EditText(this).apply {
            hint = "Пиши как попало — поток мыслей, дела на завтра, конспект…\n\nИИ сам сделает заголовок, чекбоксы, свяжет с другими заметками через [[ссылки]] и покажет результат перед сохранением."
            setTextColor(Color.WHITE)
            setHintTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 16f
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = false
            setHorizontallyScrolling(false)
            setLineSpacing(dp(4).toFloat(), 1f)
            background = ThemeHelper.pill(this@CreateNoteActivity, ThemeHelper.BG_CARD, 18, ThemeHelper.BORDER_SUBTLE)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    updateStats()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        inner.addView(rawInput)

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), 0)
        }
        statusView = TextView(this).apply {
            setTextColor(ThemeHelper.WARNING)
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        statsView = TextView(this).apply {
            setTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 11.5f
        }
        metaRow.addView(statusView)
        metaRow.addView(statsView)
        inner.addView(metaRow)
        outer.addView(inner)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ThemeHelper.BG_BAR)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        voiceBtn = TextView(this).apply {
            text = "🎤"
            textSize = 21f
            gravity = Gravity.CENTER
            contentDescription = "Голосовой ввод"
            background = ThemeHelper.pill(this@CreateNoteActivity, ThemeHelper.BG_CARD_ALT, 16, ThemeHelper.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(54)).apply { marginEnd = dp(10) }
            setOnClickListener { startVoiceInput() }
        }
        submitBtn = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, dp(54), 1f)
            setOnClickListener { processAndSave() }
        }
        btnRow.addView(voiceBtn)
        btnRow.addView(submitBtn)
        outer.addView(btnRow)

        return outer
    }

    private fun updateStats() {
        val text = rawInput.text.toString()
        val words = text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        statsView.text = if (text.isBlank()) "" else "$words сл. · ${text.length} симв."
        draftClearBtn.visibility = if (text.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun refreshHeaderAndChips() {
        val settings = NotesRepository.loadSettings(this)
        val accent = ThemeHelper.accentColor(settings.accentColor)

        modelChip.text = "🤖 ${AppSettings.prettyModelName(settings.selectedModel)} ▾"
        submitBtn.background = ThemeHelper.pill(this, accent, 16)
        submitBtn.text = if (selectedStyle == NoteStyle.RAW || !settings.hasApiKey()) {
            "💾  Сохранить заметку"
        } else {
            "✨  Оформить через ИИ"
        }

        stylesRow.removeAllViews()
        for (st in NoteStyle.entries) {
            val active = selectedStyle == st
            stylesRow.addView(TextView(this).apply {
                text = "${st.emoji} ${st.title}"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(if (active) Color.WHITE else ThemeHelper.TEXT_SEC)
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(
                    this@CreateNoteActivity,
                    if (active) accent else ThemeHelper.BG_CARD,
                    12
                )
                setPadding(dp(13), 0, dp(13), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(38)
                ).apply { marginEnd = dp(8) }
                setOnClickListener { v ->
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    selectedStyle = st
                    refreshHeaderAndChips()
                }
            })
        }
    }

    private fun pickModel() {
        val settings = NotesRepository.loadSettings(this)
        val ids = linkedSetOf<String>()
        ids.add(settings.selectedModel)
        settings.customModels.forEach { ids.add(it) }
        AppSettings.defaultPresets.forEach { ids.add(it.id) }
        settings.cachedModels.forEach { ids.add(it) }
        val list = ids.toList()
        val labels = list.map { id ->
            val nice = AppSettings.prettyModelName(id)
            if (nice != id) "$nice ($id)" else id
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Какой нейросетью оформить?")
            .setItems(labels) { _, which ->
                settings.selectedModel = list[which]
                NotesRepository.saveSettings(this, settings)
                refreshHeaderAndChips()
            }
            .show()
    }

    private fun startVoiceInput() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Диктуй заметку…")
            }
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Голосовой ввод недоступен", Toast.LENGTH_SHORT).show()
        }
    }

    private fun processAndSave() {
        if (isProcessing) return
        val text = rawInput.text.toString().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, "Напиши хоть пару слов", Toast.LENGTH_SHORT).show()
            return
        }

        val settings = NotesRepository.loadSettings(this)
        val useAi = selectedStyle != NoteStyle.RAW && settings.hasApiKey()

        if (!useAi) {
            if (selectedStyle != NoteStyle.RAW && !settings.hasApiKey()) {
                Toast.makeText(this, "Нет API-ключа — сохраняю как есть", Toast.LENGTH_SHORT).show()
            }
            val first = text.lines().firstOrNull { it.isNotBlank() }?.trim()?.take(42)?.ifBlank { "Заметка" } ?: "Заметка"
            saveFinalNote(
                title = first,
                markdown = text,
                rawText = text,
                tags = mutableListOf("черновик")
            )
            return
        }

        isProcessing = true
        submitBtn.alpha = 0.55f
        voiceBtn.alpha = 0.55f
        statusView.setTextColor(ThemeHelper.WARNING)
        statusView.text = "⏳ ${AppSettings.prettyModelName(settings.selectedModel)} оформляет…"

        val styleSnapshot = selectedStyle
        val existingTitles = NotesRepository.loadNotes(this).map { it.title }
        executor.execute {
            try {
                val res = AiClient.formatNote(settings, text, styleSnapshot, existingTitles)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    isProcessing = false
                    submitBtn.alpha = 1f
                    voiceBtn.alpha = 1f
                    statusView.text = ""
                    showAiPreviewBeforeSave(res, text)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    isProcessing = false
                    submitBtn.alpha = 1f
                    voiceBtn.alpha = 1f
                    statusView.setTextColor(ThemeHelper.DANGER)
                    statusView.text = "Ошибка: ${e.message}"
                }
            }
        }
    }

    private fun showAiPreviewBeforeSave(res: FormattedNoteResult, rawText: String) {
        val accent = ThemeHelper.accentColor(NotesRepository.loadSettings(this).accentColor)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(6), dp(20), dp(6))
        }
        content.addView(TextView(this).apply {
            text = res.title
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
        })
        if (res.tags.isNotEmpty()) {
            content.addView(TextView(this).apply {
                text = res.tags.joinToString("  ") { "#$it" }
                setTextColor(accent)
                textSize = 12.5f
                setPadding(0, dp(4), 0, dp(8))
            })
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        MarkdownRenderer.renderInto(this, body, res.markdown, accent, { _, _ -> }, { })
        content.addView(body)

        val scroll = ScrollView(this).apply {
            addView(content)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.55f).toInt()
            )
        }

        AlertDialog.Builder(this)
            .setTitle("Готово · проверить перед сохранением")
            .setView(scroll)
            .setPositiveButton("✓ Применить и сохранить") { _, _ ->
                saveFinalNote(res.title, res.markdown, rawText, res.tags)
            }
            .setNeutralButton("Сохранить исходник") { _, _ ->
                val first = rawText.lines().firstOrNull { it.isNotBlank() }?.trim()?.take(42) ?: "Заметка"
                saveFinalNote(first, rawText, rawText, mutableListOf("черновик"))
            }
            .setNegativeButton("Назад к тексту", null)
            .show()
    }

    private fun saveFinalNote(
        title: String,
        markdown: String,
        rawText: String,
        tags: MutableList<String>
    ) {
        val settings = NotesRepository.loadSettings(this)
        isProcessing = true
        submitBtn.alpha = 0.55f
        statusView.setTextColor(ThemeHelper.TEXT_SEC)
        statusView.text = "Сохраняю…"

        executor.execute {
            try {
                val now = System.currentTimeMillis()
                val note = NoteItem(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    markdown = markdown,
                    rawInput = rawText,
                    tags = tags,
                    createdAt = now,
                    updatedAt = now
                )
                note.ensureFileName()
                val sync = SyncManager.syncNote(applicationContext, settings, note)
                note.syncedGitHub = sync.githubOk
                note.syncedLocal = sync.localOk
                NotesRepository.upsertNote(applicationContext, note)
                NotesRepository.clearDraft(applicationContext)

                if (settings.autoRefreshAiWidget && settings.hasApiKey()) {
                    runCatching {
                        val brief = AiClient.generateDailyBrief(
                            settings,
                            NotesRepository.loadNotes(applicationContext),
                            NotesRepository.collectAllTasks(applicationContext)
                        )
                        NotesRepository.saveAiBrief(applicationContext, brief)
                    }
                }
                WidgetUpdater.refreshAll(applicationContext)

                mainHandler.post {
                    savedSuccessfully = true
                    if (isFinishing || isDestroyed) return@post
                    if (sync.error != null) {
                        Toast.makeText(this, "Сохранено локально. Синк: ${sync.error}", Toast.LENGTH_LONG).show()
                    }
                    startActivity(Intent(this, NoteDetailActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_NOTE_ID, note.id)
                    })
                    finish()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    isProcessing = false
                    submitBtn.alpha = 1f
                    statusView.setTextColor(ThemeHelper.DANGER)
                    statusView.text = "Ошибка сохранения: ${e.message}"
                }
            }
        }
    }

    companion object {
        const val EXTRA_AUTO_VOICE = "extra_auto_voice"
        const val EXTRA_DEFAULT_STYLE = "extra_default_style"
    }
}
