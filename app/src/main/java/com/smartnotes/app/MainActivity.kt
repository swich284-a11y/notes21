package com.smartnotes.app

import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var modelChip: TextView
    private lateinit var countView: TextView
    private lateinit var updateBannerBox: LinearLayout
    private lateinit var apiBannerBox: LinearLayout
    private lateinit var aiBriefBox: LinearLayout
    private lateinit var modeTabsRow: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var searchClear: TextView
    private lateinit var tagsScroll: HorizontalScrollView
    private lateinit var tagsRow: LinearLayout
    private lateinit var listHeaderRow: LinearLayout
    private lateinit var contentContainer: LinearLayout
    private lateinit var newNoteBtn: TextView
    private lateinit var undoBar: LinearLayout
    private lateinit var undoText: TextView
    private lateinit var undoAction: TextView
    private lateinit var scroll: ScrollView

    private var activeTab = 0 // 0 = Заметки, 1 = Дела по дням
    private var selectedTag: String? = null
    private var searchQuery: String = ""
    private var briefLoading = false
    private var showDoneTasks = true
    private var briefCollapsed = false
    private var quickTaskDueIso: String? = DateHelper.todayIso()
    private var quickTaskDraftText: String = ""
    private var availableUpdate: ReleaseInfo? = null
    private var updateCheckedOnce = false

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideUndo = Runnable { undoBar.visibility = View.GONE }

    private val importMdPicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) importMarkdownFiles(uris) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            activeTab = it.getInt("tab", 0)
            selectedTag = it.getString("tag")
            briefCollapsed = it.getBoolean("briefCollapsed", false)
        }
        val ui = buildUi()
        setContentView(ui)
        ThemeHelper.applySystemInsets(this, ui)
        ThemeHelper.autoRipples(ui)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    searchQuery.isNotEmpty() -> searchInput.setText("")
                    selectedTag != null -> {
                        selectedTag = null
                        renderAll()
                    }
                    activeTab != 0 -> {
                        activeTab = 0
                        renderAll()
                    }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
        handleIncomingIntent(intent)
        checkUpdateSilentlyIfConfigured()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", activeTab)
        outState.putString("tag", selectedTag)
        outState.putBoolean("briefCollapsed", briefCollapsed)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        renderAll()
    }

    override fun onDestroy() {
        executor.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Int) = ThemeHelper.dp(this, v)
    private fun accent() = ThemeHelper.accentColor(NotesRepository.loadSettings(this).accentColor)

    private fun checkUpdateSilentlyIfConfigured() {
        if (updateCheckedOnce) return
        val settings = NotesRepository.loadSettings(this)
        if (settings.updateRepo.isBlank()) return
        updateCheckedOnce = true
        val currentVer = UpdateManager.currentVersionName(this)
        executor.execute {
            runCatching {
                val rel = UpdateManager.checkLatestRelease(settings.updateRepo)
                if (UpdateManager.isNewerVersion(rel.tagName, currentVer) &&
                    rel.tagName != settings.dismissedUpdateTag
                ) {
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        availableUpdate = rel
                        renderUpdateBanner(NotesRepository.loadSettings(this))
                    }
                }
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        val shortcut = intent.getStringExtra(EXTRA_SHORTCUT)
        if (intent.getBooleanExtra(EXTRA_OPEN_DAILY, false) || shortcut == "daily") {
            intent.removeExtra(EXTRA_OPEN_DAILY)
            intent.removeExtra(EXTRA_SHORTCUT)
            openTodayDailyNote()
            return
        }
        when (shortcut) {
            "chat" -> {
                intent.removeExtra(EXTRA_SHORTCUT)
                startActivity(Intent(this, AiChatActivity::class.java))
                return
            }
            "tasks" -> {
                activeTab = 1
                intent.removeExtra(EXTRA_SHORTCUT)
            }
            "search" -> {
                intent.removeExtra(EXTRA_SHORTCUT)
                searchInput.post { focusSearch() }
            }
        }
        val viewUri = if (intent.action == Intent.ACTION_VIEW) intent.data else null
        if (viewUri != null) {
            intent.data = null
            importMarkdownFiles(listOf(viewUri), openSingle = true)
        }
    }

    private fun openTodayDailyNote() {
        val daily = NotesRepository.getOrCreateTodayNote(this)
        WidgetUpdater.refreshAll(this)
        openNote(daily.id)
    }

    private fun openNote(id: String) {
        startActivity(Intent(this, NoteDetailActivity::class.java).apply {
            putExtra(EXTRA_NOTE_ID, id)
        })
    }

    private fun focusSearch() {
        scroll.smoothScrollTo(0, 0)
        searchInput.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun buildUi(): LinearLayout {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ThemeHelper.BG_ROOT)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(10))
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        titleRow.addView(TextView(this).apply {
            text = "SmartNotes"
            setTextColor(Color.WHITE)
            textSize = 25f
            setTypeface(null, Typeface.BOLD)
        })
        countView = TextView(this).apply {
            setTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 13f
            setPadding(dp(7), 0, 0, dp(3))
        }
        titleRow.addView(countView)
        titleCol.addView(titleRow)

        modelChip = TextView(this).apply {
            textSize = 12f
            setTextColor(ThemeHelper.TEXT_SEC)
            maxLines = 1
            setPadding(0, dp(3), dp(6), dp(3))
            setOnClickListener { showQuickModelPicker() }
        }
        titleCol.addView(modelChip)

        header.addView(titleCol)
        header.addView(ThemeHelper.iconButton(this, "🤖") {
            startActivity(Intent(this, AiChatActivity::class.java))
        }.apply { contentDescription = "ИИ-организатор" })
        header.addView(ThemeHelper.iconButton(this, "📅") { openTodayDailyNote() }.apply {
            contentDescription = "Заметка дня"
        })
        header.addView(ThemeHelper.iconButton(this, "⋮") { showMainMenu() }.apply {
            contentDescription = "Меню"
            textSize = 21f
        })
        outer.addView(header)

        scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(24))
        }

        updateBannerBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(updateBannerBox)

        val searchBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        searchInput = EditText(this).apply {
            hint = "🔍  Поиск по заметкам, делам и тегам"
            setTextColor(Color.WHITE)
            setHintTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 15f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD, 16, ThemeHelper.BORDER_SUBTLE)
            setPadding(dp(16), dp(13), dp(48), dp(13))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString().orEmpty().trim()
                    if (!::contentContainer.isInitialized) return
                    searchClear.visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
                    renderAiBriefCard(NotesRepository.loadSettings(this@MainActivity), accent())
                    renderContentList()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
            setOnEditorActionListener { v, _, _ ->
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                true
            }
        }
        searchBox.addView(searchInput, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        searchClear = TextView(this).apply {
            text = "✕"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(ThemeHelper.TEXT_SEC)
            visibility = View.GONE
            contentDescription = "Очистить поиск"
            setOnClickListener { searchInput.setText("") }
        }
        searchBox.addView(searchClear, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.END or Gravity.CENTER_VERTICAL))
        root.addView(searchBox)

        apiBannerBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(apiBannerBox)

        aiBriefBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(aiBriefBox)

        modeTabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD, 16)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        root.addView(modeTabsRow)

        tagsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        tagsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tagsScroll.addView(tagsRow)
        root.addView(tagsScroll)

        listHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, 0, dp(6))
        }
        root.addView(listHeaderRow)

        contentContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(contentContainer)

        scroll.addView(root)
        outer.addView(scroll)

        undoBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = ThemeHelper.pill(this@MainActivity, Color.parseColor("#2C2C34"), 14)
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
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        undoAction = TextView(this).apply {
            text = "ОТМЕНИТЬ"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        undoBar.addView(undoText)
        undoBar.addView(undoAction)
        outer.addView(undoBar)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ThemeHelper.BG_BAR)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        bottomBar.addView(TextView(this).apply {
            text = "🎤"
            textSize = 21f
            gravity = Gravity.CENTER
            contentDescription = "Голосовая заметка"
            background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD_ALT, 18, ThemeHelper.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginEnd = dp(10) }
            setOnClickListener {
                startActivity(Intent(this@MainActivity, CreateNoteActivity::class.java).apply {
                    putExtra(CreateNoteActivity.EXTRA_AUTO_VOICE, true)
                })
            }
        })
        newNoteBtn = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, dp(54), 1f)
            setOnClickListener {
                startActivity(Intent(this@MainActivity, CreateNoteActivity::class.java).apply {
                    if (activeTab == 1) putExtra(CreateNoteActivity.EXTRA_DEFAULT_STYLE, NoteStyle.TASKS.name)
                })
            }
        }
        bottomBar.addView(newNoteBtn)
        outer.addView(bottomBar)

        return outer
    }

    private fun renderAll() {
        val settings = NotesRepository.loadSettings(this)
        val accent = ThemeHelper.accentColor(settings.accentColor)
        val accent2 = ThemeHelper.accentSecondary(settings.accentColor)

        val activeProfName = settings.profiles.firstOrNull { it.id == settings.activeProfileId }?.name
        val modelLabel = AppSettings.prettyModelName(settings.selectedModel)
        modelChip.text = if (!activeProfName.isNullOrBlank()) {
            "⚡ $activeProfName · $modelLabel ▾"
        } else {
            "🤖 $modelLabel ▾"
        }
        newNoteBtn.background = ThemeHelper.gradientPill(this, accent, accent2, 18)
        newNoteBtn.text = if (activeTab == 1) "✅  Задачи через ИИ" else "✨  Новая заметка"
        undoAction.setTextColor(accent)
        countView.text = NotesRepository.loadNotes(this).size.let { if (it > 0) "$it" else "" }

        renderUpdateBanner(settings)
        renderApiBanner(settings, accent)
        renderAiBriefCard(settings, accent)
        renderModeTabs(accent)
        renderTags(accent)
        renderContentList()
    }

    private fun renderUpdateBanner(settings: AppSettings) {
        updateBannerBox.removeAllViews()
        val rel = availableUpdate ?: return
        val accent = ThemeHelper.accentColor(settings.accentColor)
        val accent2 = ThemeHelper.accentSecondary(settings.accentColor)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ThemeHelper.gradientPill(this@MainActivity, accent, accent2, 18)
            setPadding(dp(14), dp(11), dp(10), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            setOnClickListener { UpdateManager.showUpdateDialog(this@MainActivity, rel) }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply {
            text = "🚀  Доступно обновление ${rel.tagName}"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "Нажми, чтобы посмотреть изменения и обновиться"
            setTextColor(Color.parseColor("#E8FFFFFF"))
            textSize = 12f
        })
        card.addView(col)
        card.addView(TextView(this).apply {
            text = "✕"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener {
                availableUpdate = null
                settings.dismissedUpdateTag = rel.tagName
                NotesRepository.saveSettings(this@MainActivity, settings)
                renderUpdateBanner(settings)
            }
        })
        updateBannerBox.addView(card)
    }

    private fun renderApiBanner(settings: AppSettings, accent: Int) {
        apiBannerBox.removeAllViews()
        if (settings.hasApiKey()) return

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@MainActivity, ThemeHelper.accentTintBg(settings.accentColor), 18, accent)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        box.addView(TextView(this).apply {
            text = "🔑  Подключи любой API-ключ нейросети"
            setTextColor(Color.WHITE)
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = "Поддерживаются OpenAI-совместимые шлюзы, Gemini Native и Claude Native. Можно сохранить несколько профилей."
            setTextColor(Color.parseColor("#D4D4DC"))
            textSize = 12.5f
            setPadding(0, dp(3), 0, 0)
        })
        apiBannerBox.addView(box)
    }

    private fun renderAiBriefCard(settings: AppSettings, accent: Int) {
        aiBriefBox.removeAllViews()
        if (searchQuery.isNotEmpty() || activeTab == 1) return
        val brief = NotesRepository.loadAiBrief(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD, 20, ThemeHelper.BORDER_SUBTLE)
            setPadding(dp(15), dp(10), dp(10), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setOnClickListener {
                briefCollapsed = !briefCollapsed
                renderAiBriefCard(settings, accent)
            }
        }
        topRow.addView(TextView(this).apply {
            text = when {
                briefLoading -> "✨ ИИ СОБИРАЕТ ПЛАН..."
                else -> "✨ ИИ-СВОДКА ДНЯ" + (brief.formattedTime().let { if (it.isNotEmpty()) "  ·  $it" else "" })
            }
            setTextColor(accent)
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topRow.addView(TextView(this).apply {
            text = if (briefLoading) "…" else "↻"
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER
            contentDescription = "Обновить сводку"
            background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD_ALT, 12)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(36)).apply { marginEnd = dp(6) }
            setOnClickListener { refreshAiBriefNow() }
        })
        topRow.addView(TextView(this).apply {
            text = if (briefCollapsed) "▾" else "▴"
            setTextColor(ThemeHelper.TEXT_SEC)
            textSize = 15f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(36))
        })
        card.addView(topRow)

        if (!briefCollapsed) {
            if (brief.headline.isBlank()) {
                card.addView(TextView(this).apply {
                    text = "Нейросеть сама вытащит главные дела из заметок и выведет план на виджет рабочего стола. Нажми ↻."
                    setTextColor(ThemeHelper.TEXT_SEC)
                    textSize = 13f
                    setPadding(0, dp(4), dp(6), 0)
                })
            } else {
                card.addView(TextView(this).apply {
                    text = brief.headline
                    setTextColor(Color.WHITE)
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(4), dp(6), dp(4))
                })
                for (b in brief.bullets) {
                    card.addView(TextView(this).apply {
                        text = "•  $b"
                        setTextColor(Color.parseColor("#D8D8E0"))
                        textSize = 14f
                        setPadding(0, dp(2), dp(6), dp(2))
                    })
                }
                if (brief.advice.isNotBlank()) {
                    card.addView(TextView(this).apply {
                        text = "→ ${brief.advice}"
                        setTextColor(ThemeHelper.TEXT_SEC)
                        textSize = 12.5f
                        setPadding(0, dp(6), dp(6), 0)
                    })
                }
            }
        }
        aiBriefBox.addView(card)
    }

    private fun refreshAiBriefNow() {
        if (briefLoading) return
        val settings = NotesRepository.loadSettings(this)
        if (!settings.hasApiKey()) {
            Toast.makeText(this, "Сначала вставь API-ключ в настройках (⋮ → Настройки)", Toast.LENGTH_LONG).show()
            return
        }
        briefLoading = true
        briefCollapsed = false
        renderAiBriefCard(settings, ThemeHelper.accentColor(settings.accentColor))

        executor.execute {
            try {
                val notes = NotesRepository.loadNotes(this)
                val tasks = NotesRepository.collectAllTasks(this)
                val brief = AiClient.generateDailyBrief(settings, notes, tasks)
                NotesRepository.saveAiBrief(this, brief)
                WidgetUpdater.refreshAll(this)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    briefLoading = false
                    renderAll()
                    Toast.makeText(this, "ИИ-сводка и виджет обновлены", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    briefLoading = false
                    renderAll()
                    Toast.makeText(this, "Ошибка ИИ: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun renderModeTabs(accent: Int) {
        modeTabsRow.removeAllViews()
        val openTasks = NotesRepository.collectAllTasks(this).filter { !it.done }
        val todayOrOverdue = openTasks.count { it.bucket == TaskBucket.TODAY || it.bucket == TaskBucket.OVERDUE }
        val tasksTabTitle = when {
            todayOrOverdue > 0 -> "✅  План · $todayOrOverdue сегод."
            openTasks.isNotEmpty() -> "✅  План · ${openTasks.size}"
            else -> "✅  План дня"
        }
        val tabs = listOf("📝  Заметки", tasksTabTitle)

        tabs.forEachIndexed { idx, label ->
            val selected = activeTab == idx
            modeTabsRow.addView(TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 13.5f
                setTextColor(if (selected) Color.WHITE else ThemeHelper.TEXT_SEC)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                background = if (selected) ThemeHelper.pill(this@MainActivity, accent, 12) else null
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
                setOnClickListener {
                    if (activeTab == idx) return@setOnClickListener
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    activeTab = idx
                    renderAll()
                }
            })
        }
    }

    private fun renderTags(accent: Int) {
        tagsRow.removeAllViews()
        if (activeTab == 1) {
            tagsScroll.visibility = View.GONE
            return
        }
        val notes = NotesRepository.loadNotes(this)
        val tagCounts = notes.flatMap { it.tags }.groupingBy { it }.eachCount()
        if (tagCounts.isEmpty()) {
            tagsScroll.visibility = View.GONE
            return
        }
        tagsScroll.visibility = View.VISIBLE
        if (selectedTag != null && selectedTag !in tagCounts) selectedTag = null

        fun addChip(label: String, value: String?) {
            val active = selectedTag == value
            tagsRow.addView(TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(if (active) Color.WHITE else ThemeHelper.TEXT_SEC)
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(this@MainActivity, if (active) accent else ThemeHelper.BG_CARD, 14)
                isClickable = true
                setPadding(dp(14), 0, dp(14), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                    .apply { marginEnd = dp(8) }
                setOnClickListener {
                    selectedTag = if (selectedTag == value) null else value
                    renderTags(accent)
                    renderContentList()
                }
            })
        }

        addChip("Все", null)
        tagCounts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .forEach { addChip("#${it.key}  ${it.value}", it.key) }
    }

    private fun renderContentList() {
        contentContainer.removeAllViews()
        listHeaderRow.removeAllViews()
        val accent = accent()
        if (activeTab == 1) renderTasksTab(accent) else renderNotesTab(accent)
    }

    private fun listHeader(label: String, actionLabel: String?, onAction: (() -> Unit)?) {
        listHeaderRow.addView(TextView(this).apply {
            text = label
            setTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (actionLabel != null && onAction != null) {
            listHeaderRow.addView(TextView(this).apply {
                text = actionLabel
                setTextColor(ThemeHelper.TEXT_SEC)
                textSize = 12.5f
                setPadding(dp(10), dp(8), dp(4), dp(8))
                setOnClickListener { onAction() }
            })
        }
    }

    private fun emptyState(icon: String, title: String, sub: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(36), dp(20), dp(36))
        }
        box.addView(TextView(this).apply { text = icon; textSize = 40f; gravity = Gravity.CENTER })
        box.addView(TextView(this).apply {
            text = title
            setTextColor(ThemeHelper.TEXT_MAIN)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(4))
        })
        box.addView(TextView(this).apply {
            text = sub
            setTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 13.5f
            gravity = Gravity.CENTER
        })
        contentContainer.addView(box)
    }

    private fun renderNotesTab(accent: Int) {
        val settings = NotesRepository.loadSettings(this)
        val q = searchQuery.lowercase()
        val filtered = NotesRepository.loadNotes(this).filter { n ->
            val tagOk = selectedTag == null || n.tags.contains(selectedTag)
            val qOk = q.isEmpty() ||
                n.title.lowercase().contains(q) ||
                n.markdown.lowercase().contains(q) ||
                n.tags.any { it.lowercase().contains(q) }
            tagOk && qOk
        }
        val notes = NotesRepository.sortNotes(filtered, settings.sortMode)

        val sortLabel = AppSettings.sortLabels.firstOrNull { it.first == settings.sortMode }?.second ?: ""
        listHeader(
            if (q.isNotEmpty()) "НАЙДЕНО: ${notes.size}" else "ЗАМЕТКИ · ${notes.size}",
            "⇅ $sortLabel"
        ) { showSortPicker() }

        if (notes.isEmpty()) {
            if (q.isNotEmpty() || selectedTag != null) {
                emptyState("🔍", "Ничего не найдено", "Попробуй другое слово или сбрось фильтр по тегу")
            } else {
                emptyState("📝", "Пока нет заметок", "Нажми «Новая заметка» или 🎤 и надиктуй мысль")
            }
            return
        }

        for (note in notes) contentContainer.addView(buildNoteCard(note, accent, q))
    }

    private fun buildNoteCard(note: NoteItem, accent: Int, q: String): View {
        val markerColor = ThemeHelper.cardMarkerColor(note.colorTag)
        val cardRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ThemeHelper.pill(
                this@MainActivity,
                ThemeHelper.BG_CARD,
                18,
                if (note.pinned) accent else ThemeHelper.BORDER_SUBTLE
            )
            setPadding(dp(12), dp(13), dp(15), dp(13))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            setOnClickListener { openNote(note.id) }
            setOnLongClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showNoteActions(note)
                true
            }
        }

        if (markerColor != 0) {
            cardRow.addView(View(this).apply {
                background = ThemeHelper.pill(this@MainActivity, markerColor, 3)
                layoutParams = LinearLayout.LayoutParams(dp(4), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                    marginEnd = dp(11)
                }
            })
        } else {
            cardRow.setPadding(dp(15), dp(13), dp(15), dp(13))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = (if (note.pinned) "📌 " else "") + note.title
            setTextColor(Color.WHITE)
            textSize = 16.5f
            maxLines = 2
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        val (done, total) = note.taskCounts()
        if (total > 0) {
            titleRow.addView(TextView(this).apply {
                text = if (done == total) "✓ $done/$total" else "$done/$total"
                setTextColor(if (done == total) ThemeHelper.SUCCESS else accent)
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD_ALT, 8)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            })
        }
        card.addView(titleRow)

        val previewFull = note.markdown
            .replace(Regex("^#+\\s*", RegexOption.MULTILINE), "")
            .replace("**", "")
            .replace("~~", "")
            .replace("- [ ] ", "○ ")
            .replace(Regex("- \\[[xX]] "), "✓ ")
            .replace("[[", "")
            .replace("]]", "")
            .replace(Regex("\n+"), "  ")
            .trim()

        val preview = if (q.isNotEmpty()) {
            val pos = previewFull.lowercase().indexOf(q)
            if (pos > 40) "…" + previewFull.substring(pos - 30).take(140) else previewFull.take(140)
        } else previewFull.take(140)

        if (preview.isNotEmpty()) {
            card.addView(TextView(this).apply {
                text = preview
                setTextColor(ThemeHelper.TEXT_SEC)
                textSize = 13.5f
                maxLines = 2
                setLineSpacing(dp(1).toFloat(), 1f)
                setPadding(0, dp(5), 0, dp(8))
            })
        }

        if (total > 0) {
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD_ALT, 2)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3)).apply {
                    bottomMargin = dp(8)
                }
            }
            bar.addView(View(this).apply {
                background = ThemeHelper.pill(this@MainActivity, if (done == total) ThemeHelper.SUCCESS else accent, 2)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, done.toFloat())
            })
            bar.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (total - done).toFloat())
            })
            card.addView(bar)
        }

        val linksCount = note.outgoingWikiLinks().size
        val meta = buildString {
            append(note.relativeUpdated())
            if (note.tags.isNotEmpty()) {
                append("  ·  ")
                append(note.tags.take(3).joinToString(" ") { "#$it" })
            }
            if (linksCount > 0) append("  ·  🔗$linksCount")
            if (note.syncedGitHub) append("  ·  ☁")
            if (note.syncedLocal) append("  ·  📁")
        }
        card.addView(TextView(this).apply {
            text = meta
            setTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 11.5f
            maxLines = 1
        })

        cardRow.addView(card)
        return cardRow
    }

    private fun showNoteActions(note: NoteItem) {
        ActionSheet(this, note.title)
            .item(if (note.pinned) "📍" else "📌", if (note.pinned) "Открепить" else "Закрепить сверху") {
                note.pinned = !note.pinned
                NotesRepository.upsertNote(this, note)
                renderAll()
            }
            .item("✏️", "Редактировать") {
                startActivity(Intent(this, EditNoteActivity::class.java).putExtra(EXTRA_NOTE_ID, note.id))
            }
            .item("📤", "Отправить текстом", "Telegram, WhatsApp, почта…") { ShareHelper.shareAsText(this, note) }
            .item("📄", "Отправить файлом .md", "Для Obsidian, Диска, вложений") { ShareHelper.shareAsMarkdownFile(this, note) }
            .item("📋", "Скопировать текст") {
                ShareHelper.copyToClipboard(this, note.title, note.toShareText())
            }
            .item("⧉", "Дублировать") {
                NotesRepository.duplicateNote(this, note)
                renderAll()
                Toast.makeText(this, "Копия создана", Toast.LENGTH_SHORT).show()
            }
            .item("🗑", "В корзину", danger = true) { trashWithUndo(note) }
            .show()
    }

    private fun trashWithUndo(note: NoteItem) {
        val wasPinned = note.pinned
        NotesRepository.moveToTrash(this, note.id)
        WidgetUpdater.refreshAll(this)
        renderAll()
        undoText.text = "«${note.title}» в корзине"
        undoAction.setOnClickListener {
            NotesRepository.restoreFromTrash(this, note.id)
            if (wasPinned) {
                NotesRepository.getNoteById(this, note.id)?.let {
                    it.pinned = true
                    NotesRepository.upsertNote(this, it)
                }
            }
            WidgetUpdater.refreshAll(this)
            undoBar.visibility = View.GONE
            renderAll()
        }
        undoBar.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideUndo)
        mainHandler.postDelayed(hideUndo, 5000)
    }

    // ===================== DAY-BY-DAY PLANNER TAB =====================

    private fun renderTasksTab(accent: Int) {
        val settings = NotesRepository.loadSettings(this)
        val accent2 = ThemeHelper.accentSecondary(settings.accentColor)
        val q = searchQuery.lowercase()
        val all = NotesRepository.collectAllTasks(this).filter {
            q.isEmpty() || it.text.lowercase().contains(q) || it.noteTitle.lowercase().contains(q)
        }
        val open = all.filter { !it.done }
        val doneList = all.filter { it.done }

        val todayTasks = all.filter { it.bucket == TaskBucket.TODAY }
        val todayDone = todayTasks.count { it.done }
        val todayOpen = todayTasks.count { !it.done }
        val overdueOpen = open.count { it.bucket == TaskBucket.OVERDUE }
        val tomorrowOpen = open.count { it.bucket == TaskBucket.TOMORROW }

        // 1. Today Summary Hero Card
        if (q.isEmpty()) {
            val hero = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ThemeHelper.gradientPill(
                    this@MainActivity,
                    ThemeHelper.accentTintBg(settings.accentColor),
                    Color.parseColor("#16161F"),
                    20,
                    ThemeHelper.BORDER_SUBTLE
                )
                setPadding(dp(16), dp(14), dp(16), dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }
            val topLine = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topLine.addView(TextView(this).apply {
                text = "☀️  Сегодня, ${DateHelper.todayPrettyShort()}"
                setTextColor(Color.WHITE)
                textSize = 16.5f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val rightMetric = if (todayTasks.isNotEmpty()) "$todayDone / ${todayTasks.size}" else "0 дел"
            topLine.addView(TextView(this).apply {
                text = rightMetric
                setTextColor(if (todayTasks.isNotEmpty() && todayOpen == 0) ThemeHelper.SUCCESS else accent)
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD, 10)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            })
            hero.addView(topLine)

            val subInfo = buildString {
                if (overdueOpen > 0) append("🔥 Просрочено: $overdueOpen  ·  ")
                append("На завтра: $tomorrowOpen")
                val afterTom = open.count { it.bucket == TaskBucket.AFTER_TOMORROW }
                if (afterTom > 0) append("  ·  Послезавтра: $afterTom")
            }
            val subRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(8))
            }
            subRow.addView(TextView(this).apply {
                text = subInfo
                setTextColor(ThemeHelper.TEXT_SEC)
                textSize = 12.5f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            subRow.addView(TextView(this).apply {
                text = "⚡ ИИ-план"
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD, 10, accent)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, AiChatActivity::class.java))
                }
            })
            hero.addView(subRow)

            if (todayTasks.isNotEmpty()) {
                val bar = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD, 4)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
                }
                bar.addView(View(this).apply {
                    background = ThemeHelper.gradientPill(
                        this@MainActivity,
                        if (todayOpen == 0) ThemeHelper.SUCCESS else accent,
                        if (todayOpen == 0) ThemeHelper.SUCCESS else accent2,
                        4
                    )
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, todayDone.toFloat())
                })
                bar.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, todayOpen.toFloat())
                })
                hero.addView(bar)
            }
            contentContainer.addView(hero)

            // 2. Inline Quick-Add Task Card with Day Chips
            contentContainer.addView(buildQuickAddTaskCard(accent))
        }

        listHeader(
            "В РАБОТЕ: ${open.size}  ·  ГОТОВО: ${doneList.size}",
            if (doneList.isEmpty()) null else if (showDoneTasks) "Скрыть готовые" else "Показать готовые"
        ) {
            showDoneTasks = !showDoneTasks
            renderContentList()
        }

        if (all.isEmpty()) {
            if (q.isNotEmpty()) emptyState("🔍", "Дел не найдено", "Попробуй другое слово")
            else emptyState("✅", "План пуст", "Добавь задачу строкой выше или надиктуй дела нейросети — она сама проставит даты")
            return
        }

        // Group open tasks by day bucket in chronological order
        val bucketOrder = listOf(
            TaskBucket.OVERDUE,
            TaskBucket.TODAY,
            TaskBucket.TOMORROW,
            TaskBucket.AFTER_TOMORROW,
            TaskBucket.THIS_WEEK,
            TaskBucket.LATER,
            TaskBucket.NO_DATE
        )

        for (bucket in bucketOrder) {
            val items = open.filter { it.bucket == bucket }
                .sortedBy { it.dueDate ?: "9999-99-99" }
            if (items.isEmpty()) continue

            val headerRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(12), dp(2), dp(6))
            }
            headerRow.addView(TextView(this).apply {
                text = "${DateHelper.sectionHeader(bucket)}  (${items.size})"
                setTextColor(if (bucket == TaskBucket.OVERDUE) ThemeHelper.DANGER else if (bucket == TaskBucket.TODAY) accent else ThemeHelper.TEXT_SEC)
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (bucket == TaskBucket.OVERDUE) {
                headerRow.addView(TextView(this).apply {
                    text = "Перенести на сегодня"
                    setTextColor(Color.WHITE)
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    background = ThemeHelper.pill(this@MainActivity, Color.parseColor("#35171A"), 10, ThemeHelper.DANGER)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    setOnClickListener {
                        val moved = NotesRepository.rescheduleAllOverdueToToday(this@MainActivity)
                        WidgetUpdater.refreshAll(this@MainActivity)
                        renderAll()
                        Toast.makeText(this@MainActivity, "Перенесено на сегодня: $moved", Toast.LENGTH_SHORT).show()
                    }
                })
            }
            contentContainer.addView(headerRow)

            for (task in items) {
                contentContainer.addView(buildTaskRow(task, accent))
            }
        }

        if (showDoneTasks && doneList.isNotEmpty()) {
            contentContainer.addView(TextView(this).apply {
                text = "✓  ВЫПОЛНЕНО (${doneList.size})"
                setTextColor(ThemeHelper.TEXT_MUTED)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(4), dp(16), dp(4), dp(6))
            })
            for (task in doneList) contentContainer.addView(buildTaskRow(task, accent))
        }
    }

    private fun buildQuickAddTaskCard(accent: Int): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_CARD, 18, ThemeHelper.BORDER_SUBTLE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val taskEt = EditText(this).apply {
            hint = "Быстро добавить задачу…"
            if (quickTaskDraftText.isNotEmpty()) {
                setText(quickTaskDraftText)
                setSelection(quickTaskDraftText.length)
            }
            setTextColor(Color.WHITE)
            setHintTextColor(ThemeHelper.TEXT_MUTED)
            textSize = 14.5f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = ThemeHelper.pill(this@MainActivity, ThemeHelper.BG_INPUT, 12)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    quickTaskDraftText = s?.toString().orEmpty()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        fun submitQuick() {
            val txt = taskEt.text.toString().trim()
            if (txt.isEmpty()) return
            val note = NotesRepository.addQuickTask(this, txt, quickTaskDueIso)
            WidgetUpdater.refreshAll(this)
            quickTaskDraftText = ""
            taskEt.setText("")
            val settings = NotesRepository.loadSettings(this)
            if (settings.githubEnabled || settings.localFolderUri.isNotBlank()) {
                val snap = note.deepCopy()
                val app = applicationContext
                executor.execute { SyncManager.syncNote(app, settings, snap) }
            }
            renderAll()
        }
        taskEt.setOnEditorActionListener { _, _, _ -> submitQuick(); true }

        val addBtn = TextView(this).apply {
            text = "+"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = ThemeHelper.pill(this@MainActivity, accent, 12)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(8) }
            setOnClickListener { submitQuick() }
        }
        inputRow.addView(taskEt)
        inputRow.addView(addBtn)
        card.addView(inputRow)

        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val today = DateHelper.todayIso()
        val tomorrow = DateHelper.offsetIso(1)
        val afterTom = DateHelper.offsetIso(2)

        fun dayChip(label: String, selected: Boolean, onClick: () -> Unit) {
            chips.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(if (selected) Color.WHITE else ThemeHelper.TEXT_SEC)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(this@MainActivity, if (selected) accent else ThemeHelper.BG_CARD_ALT, 10)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener { onClick() }
            })
        }

        val isCustomDate = quickTaskDueIso != null &&
            quickTaskDueIso != today &&
            quickTaskDueIso != tomorrow &&
            quickTaskDueIso != afterTom

        dayChip("Сегодня", quickTaskDueIso == today) { quickTaskDueIso = today; renderContentList() }
        dayChip("Завтра", quickTaskDueIso == tomorrow) { quickTaskDueIso = tomorrow; renderContentList() }
        dayChip("Послезавтра", quickTaskDueIso == afterTom) { quickTaskDueIso = afterTom; renderContentList() }
        dayChip(
            if (isCustomDate) "📅 ${DateHelper.formatDueBadge(quickTaskDueIso)}" else "📅 Дата…",
            isCustomDate
        ) {
            pickCalendarDate(quickTaskDueIso) { picked ->
                quickTaskDueIso = picked
                renderContentList()
            }
        }
        dayChip("Без даты", quickTaskDueIso == null) { quickTaskDueIso = null; renderContentList() }

        chipScroll.addView(chips)
        card.addView(chipScroll)
        return card
    }

    private fun buildTaskRow(task: TaskRef, accent: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            background = ThemeHelper.pill(
                this@MainActivity,
                ThemeHelper.BG_CARD,
                15,
                if (!task.done && task.bucket == TaskBucket.OVERDUE) Color.parseColor("#55FF453A") else ThemeHelper.BORDER_SUBTLE
            )
            setPadding(dp(14), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                NotesRepository.toggleTaskLine(this@MainActivity, task.noteId, task.lineIndex)
                WidgetUpdater.refreshAll(this@MainActivity)
                renderAll()
            }
            setOnLongClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showTaskActions(task)
                true
            }
        }

        row.addView(TextView(this).apply {
            text = if (task.done) "✓" else ""
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            background = if (task.done) {
                ThemeHelper.pill(this@MainActivity, accent, 8)
            } else {
                ThemeHelper.pill(
                    this@MainActivity,
                    Color.TRANSPARENT,
                    8,
                    if (task.bucket == TaskBucket.OVERDUE) ThemeHelper.DANGER else ThemeHelper.TEXT_MUTED,
                    2
                )
            }
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) }
        })

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply {
            text = task.text
            textSize = 15f
            setTextColor(if (task.done) ThemeHelper.TEXT_MUTED else Color.WHITE)
            if (task.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        })
        col.addView(TextView(this).apply {
            text = task.noteTitle
            textSize = 11.5f
            maxLines = 1
            setTextColor(ThemeHelper.TEXT_MUTED)
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(col)

        val badgeText = DateHelper.formatDueBadge(task.dueDate) ?: "📅"
        val (badgeBg, badgeTxt) = if (task.done || task.dueDate == null) {
            ThemeHelper.BG_CARD_ALT to ThemeHelper.TEXT_MUTED
        } else {
            ThemeHelper.dueBadgeColors(task.dueDate, accent)
        }
        row.addView(TextView(this).apply {
            text = badgeText
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(badgeTxt)
            background = ThemeHelper.pill(this@MainActivity, badgeBg, 9)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
            setOnClickListener { showTaskActions(task) }
        })
        return row
    }

    private fun showTaskActions(task: TaskRef) {
        fun moveTo(newIso: String?, toastLabel: String) {
            NotesRepository.rescheduleTask(this, task.noteId, task.lineIndex, newIso)
            WidgetUpdater.refreshAll(this)
            renderAll()
            Toast.makeText(this, toastLabel, Toast.LENGTH_SHORT).show()
        }
        ActionSheet(this, task.text)
            .item("☀️", "На сегодня") { moveTo(DateHelper.todayIso(), "Перенесено на сегодня") }
            .item("🌤", "На завтра") { moveTo(DateHelper.offsetIso(1), "Перенесено на завтра") }
            .item("📆", "На послезавтра") { moveTo(DateHelper.offsetIso(2), "Перенесено на послезавтра") }
            .item("🗓", "Через неделю") { moveTo(DateHelper.offsetIso(7), "Перенесено на неделю вперёд") }
            .item("📅", "Выбрать дату в календаре…") {
                pickCalendarDate(task.dueDate) { picked -> moveTo(picked, "Дата: ${DateHelper.formatDueBadge(picked)}") }
            }
            .item("✕", "Убрать дату") { moveTo(null, "Дата убрана") }
            .item("📝", "Открыть заметку «${task.noteTitle}»") { openNote(task.noteId) }
            .show()
    }

    private fun pickCalendarDate(initialIso: String?, onPicked: (String) -> Unit) {
        val cal = initialIso?.let { DateHelper.parseIso(it) } ?: Calendar.getInstance()
        DatePickerDialog(
            this,
            { _, year, month, day ->
                onPicked(DateHelper.formatIso(year, month, day))
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    // ===================== MENUS & MODEL PICKER =====================

    private fun showMainMenu() {
        val trashCount = NotesRepository.loadTrash(this).size
        ActionSheet(this)
            .item("🤖", "ИИ-организатор и чат", "Массовые правки, перенос дат, советы и выгрузка в Obsidian") {
                startActivity(Intent(this, AiChatActivity::class.java))
            }
            .item("🔍", "Поиск") { focusSearch() }
            .item("⇅", "Сортировка заметок") { showSortPicker() }
            .item(
                "🗑",
                "Корзина",
                if (trashCount > 0) "$trashCount заметок · хранятся ${NotesRepository.TRASH_KEEP_DAYS} дней" else "Пусто"
            ) {
                startActivity(Intent(this, TrashActivity::class.java))
            }
            .item("📥", "Импорт .md файлов", "Из Obsidian, Загрузок, Диска") {
                importMdPicker.launch(arrayOf("text/markdown", "text/plain", "text/x-markdown", "application/octet-stream"))
            }
            .item("📤", "Отправить все заметки текстом") {
                val notes = NotesRepository.loadNotes(this)
                if (notes.isEmpty()) Toast.makeText(this, "Нет заметок", Toast.LENGTH_SHORT).show()
                else ShareHelper.shareManyAsText(this, notes)
            }
            .item("💾", "Резервная копия и восстановление") {
                startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_SCROLL_BACKUP, true))
            }
            .item("⚙", "Настройки", "Любой API, Obsidian-синк, обновления") {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .show()
    }

    private fun showSortPicker() {
        val settings = NotesRepository.loadSettings(this)
        val sheet = ActionSheet(this, "Сортировка (закреплённые всегда сверху)")
        for ((key, label) in AppSettings.sortLabels) {
            sheet.item(if (settings.sortMode == key) "●" else "○", label) {
                settings.sortMode = key
                NotesRepository.saveSettings(this, settings)
                renderContentList()
            }
        }
        sheet.show()
    }

    private fun importMarkdownFiles(uris: List<Uri>, openSingle: Boolean = false) {
        executor.execute {
            var ok = 0
            var lastId: String? = null
            var err: String? = null
            for (uri in uris) {
                try {
                    val name = ShareHelper.displayName(this, uri)
                    val text = ShareHelper.readFromUri(this, uri)
                    if (name.endsWith(".json", true) && text.contains("\"notes\"")) {
                        ok += NotesRepository.importBackupJson(this, text)
                    } else {
                        lastId = NotesRepository.importMarkdown(this, name, text).id
                        ok++
                    }
                } catch (e: Exception) {
                    err = e.message
                }
            }
            WidgetUpdater.refreshAll(this)
            val idToOpen = lastId
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                renderAll()
                val msg = if (err != null && ok == 0) "Не удалось импортировать: $err" else "Импортировано: $ok"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                if (openSingle && uris.size == 1 && idToOpen != null) openNote(idToOpen)
            }
        }
    }

    private fun showQuickModelPicker() {
        val settings = NotesRepository.loadSettings(this)
        val sheet = ActionSheet(this, "Профиль API и модель")

        if (settings.profiles.isNotEmpty()) {
            settings.profiles.forEach { p ->
                val active = p.id == settings.activeProfileId
                sheet.item(
                    if (active) "✓" else "⚡",
                    p.name,
                    "${p.model} · ${ApiProtocol.fromKey(p.protocol).label}"
                ) {
                    settings.activeProfileId = p.id
                    settings.apiProtocol = p.protocol
                    settings.apiBaseUrl = p.baseUrl
                    settings.apiKey = p.apiKey
                    settings.selectedModel = p.model
                    NotesRepository.saveSettings(this, settings)
                    WidgetUpdater.refreshAll(this)
                    renderAll()
                    Toast.makeText(this, "Профиль: ${p.name}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        sheet.item("🤖", "Сменить модель в текущем API", settings.selectedModel) {
            showModelListDialog()
        }
        sheet.item("⚙", "Настроить API и профили…") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        sheet.show()
    }

    private fun showModelListDialog() {
        val settings = NotesRepository.loadSettings(this)
        val modelIds = linkedSetOf<String>()
        modelIds.add(settings.selectedModel)
        settings.customModels.forEach { modelIds.add(it) }
        AppSettings.defaultPresets.forEach { modelIds.add(it.id) }
        settings.cachedModels.forEach { modelIds.add(it) }

        val list = modelIds.toList()
        val display = list.map { id ->
            val mark = if (id == settings.selectedModel) "✓ " else "   "
            val nice = AppSettings.prettyModelName(id)
            if (nice != id) "$mark$nice ($id)" else "$mark$id"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Выбор модели")
            .setItems(display) { _, which ->
                settings.selectedModel = list[which]
                NotesRepository.saveSettings(this, settings)
                WidgetUpdater.refreshAll(this)
                renderAll()
                Toast.makeText(this, "Выбрана: ${AppSettings.prettyModelName(settings.selectedModel)}", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Настройки…") { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    companion object {
        const val EXTRA_NOTE_ID = "extra_note_id"
        const val EXTRA_OPEN_DAILY = "extra_open_daily"
        const val EXTRA_SHORTCUT = "extra_shortcut"
    }
}
