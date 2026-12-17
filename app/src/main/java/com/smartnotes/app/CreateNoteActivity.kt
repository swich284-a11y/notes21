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
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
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
    private lateinit var voiceBtn: FrameLayout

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
                statusView.setTextColor(pal().textSec)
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
    private fun pal() = ThemeHelper.palette(this)

    private fun buildUi(): LinearLayout {
        val p = pal()
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        ThemeHelper.applyRootBackground(outer, p)

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(14), dp(8))
        }
        topRow.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_back, p, 42, 20) { finish() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
        })
        topRow.addView(TextView(this).apply {
            text = "Новая запись"
            setTextColor(p.textMain)
            textSize = 19.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        draftClearBtn = TextView(this).apply {
            text = "Очистить"
            textSize = 12.5f
            setTextColor(p.textSec)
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
            setTextColor(p.textMain)
            background = ThemeHelper.pill(this@CreateNoteActivity, p.card, 14, p.border)
            setPadding(dp(11), dp(7), dp(11), dp(7))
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
            hint = "Пиши как попало — поток мыслей, дела на завтра, конспект…\n\nИИ сам сделает заголовок, проставит даты, свяжет с другими заметками через [[ссылки]] и покажет результат перед сохранением."
            setTextColor(p.textMain)
            setHintTextColor(p.textMuted)
            textSize = 16f
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = false
            setHorizontallyScrolling(false)
            setLineSpacing(dp(4).toFloat(), 1f)
            background = ThemeHelper.pill(this@CreateNoteActivity, p.card, 24, p.border)
            setPadding(dp(18), dp(18), dp(18), dp(18))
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
            setPadding(dp(6), dp(6), dp(6), 0)
        }
        statusView = TextView(this).apply {
            setTextColor(p.warning)
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        statsView = TextView(this).apply {
            setTextColor(p.textMuted)
            textSize = 11.5f
        }
        metaRow.addView(statusView)
        metaRow.addView(statsView)
        inner.addView(metaRow)
        outer.addView(inner)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(14))
        }
        voiceBtn = ThemeHelper.vectorIconButton(
            context = this,
            resId = R.drawable.ic_mic,
            p = p,
            sizeDp = 54,
            iconSizeDp = 21,
            fillColor = p.dockBg,
            strokeColor = p.border,
            iconTint = p.textMain,
            radiusDp = 27,
            onClick = { startVoiceInput() }
        ).apply {
            contentDescription = "Голосовой ввод"
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
        }
        submitBtn = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            elevation = dp(3).toFloat()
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
        val p = pal()

        modelChip.text = "${AppSettings.prettyModelName(settings.selectedModel)} ▾"
        submitBtn.background = ThemeHelper.gradientPill(this, p.accent, p.accent2, 27)
        submitBtn.text = if (selectedStyle == NoteStyle.RAW || !settings.hasApiKey()) {
            "Сохранить заметку"
        } else {
            "Оформить через ИИ"
        }

        stylesRow.removeAllViews()
        for (st in NoteStyle.entries) {
            val active = selectedStyle == st
            stylesRow.addView(TextView(this).apply {
                text = "${st.emoji} ${st.title}"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(if (active) p.onAccent else p.textSec)
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(
                    this@CreateNoteActivity,
                    if (active) p.accent else p.card,
                    18,
                    if (active) 0 else p.border
                )
                setPadding(dp(14), 0, dp(14), 0)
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

        ThemeHelper.dialogBuilder(this)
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
        val p = pal()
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
        statusView.setTextColor(p.warning)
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
                    statusView.setTextColor(p.danger)
                    statusView.text = "Ошибка: ${e.message}"
                }
            }
        }
    }

    private fun showAiPreviewBeforeSave(res: FormattedNoteResult, rawText: String) {
        val p = pal()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        content.addView(TextView(this).apply {
            text = res.title
            setTextColor(p.textMain)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
        })
        if (res.tags.isNotEmpty()) {
            content.addView(TextView(this).apply {
                text = res.tags.joinToString("  ") { "#$it" }
                setTextColor(p.accent)
                textSize = 12.5f
                setPadding(0, dp(4), 0, dp(8))
            })
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        MarkdownRenderer.renderInto(this, body, res.markdown, p.accent, { _, _ -> }, { })
        content.addView(body)

        val scroll = ScrollView(this).apply {
            addView(content)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.55f).toInt()
            )
        }

        ThemeHelper.dialogBuilder(this)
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
        val p = pal()
        isProcessing = true
        submitBtn.alpha = 0.55f
        statusView.setTextColor(p.textSec)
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
                    statusView.setTextColor(p.danger)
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
