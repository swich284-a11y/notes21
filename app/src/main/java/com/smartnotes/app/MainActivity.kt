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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var outerRoot: LinearLayout
    private lateinit var headerContainer: LinearLayout
    private lateinit var updateBannerBox: LinearLayout
    private lateinit var searchBoxContainer: FrameLayout
    private lateinit var searchInput: EditText
    private lateinit var searchIconView: ImageView
    private lateinit var searchClear: FrameLayout
    private lateinit var apiBannerBox: LinearLayout
    private lateinit var bentoContainer: LinearLayout
    private lateinit var aiBriefBox: LinearLayout
    private lateinit var tagsScroll: HorizontalScrollView
    private lateinit var tagsRow: LinearLayout
    private lateinit var listHeaderRow: LinearLayout
    private lateinit var contentContainer: LinearLayout
    private lateinit var undoBar: LinearLayout
    private lateinit var undoText: TextView
    private lateinit var undoAction: TextView
    private lateinit var dockContainer: LinearLayout
    private lateinit var scroll: ScrollView

    private var activeTab = 0 // 0 = Заметки, 1 = План дня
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
    private fun pal() = ThemeHelper.palette(this)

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
                        renderUpdateBanner(NotesRepository.loadSettings(this), pal())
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
        outerRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        headerContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(14), dp(8))
        }
        outerRoot.addView(headerContainer)

        scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(22))
        }

        updateBannerBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(updateBannerBox)

        // Pill search bar with crisp vector icon
        searchBoxContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        searchInput = EditText(this).apply {
            hint = "Поиск заметок, дел и тегов…"
            textSize = 15f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(44), dp(13), dp(46), dp(13))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString().orEmpty().trim()
                    if (!::contentContainer.isInitialized) return
                    searchClear.visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
                    val p = pal()
                    val s2 = NotesRepository.loadSettings(this@MainActivity)
                    renderBentoRow(s2, p)
                    renderAiBriefCard(s2, p)
                    renderContentList()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
            setOnEditorActionListener { v, _, _ ->
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                true
            }
        }
        searchBoxContainer.addView(searchInput, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        searchIconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        searchBoxContainer.addView(searchIconView, FrameLayout.LayoutParams(dp(19), dp(19), Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(15)
        })
        searchClear = FrameLayout(this).apply {
            visibility = View.GONE
            contentDescription = "Очистить поиск"
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_close)
                layoutParams = FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER)
            })
            setOnClickListener { searchInput.setText("") }
        }
        searchBoxContainer.addView(searchClear, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(4)
        })
        root.addView(searchBoxContainer)

        apiBannerBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(apiBannerBox)

        bentoContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(bentoContainer)

        aiBriefBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(aiBriefBox)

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
            setPadding(dp(4), dp(2), dp(2), dp(8))
        }
        root.addView(listHeaderRow)

        contentContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(contentContainer)

        scroll.addView(root)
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
                bottomMargin = dp(8)
            }
        }
        undoText = TextView(this).apply {
            textSize = 14f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        undoAction = TextView(this).apply {
            text = "ОТМЕНИТЬ"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }
        undoBar.addView(undoText)
        undoBar.addView(undoAction)
        outerRoot.addView(undoBar)

        // Floating pill navigation dock + mic + glowing FAB
        dockContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(12))
        }
        outerRoot.addView(dockContainer)

        return outerRoot
    }

    private fun renderAll() {
        val settings = NotesRepository.loadSettings(this)
        val p = ThemeHelper.paletteFor(settings.uiTheme, settings.accentColor)

        ThemeHelper.applyRootBackground(outerRoot, p)
        ThemeHelper.updateSystemBarIcons(this, outerRoot, p)

        // Style search bar
        searchInput.background = ThemeHelper.pill(this, p.input, 22, p.border)
        searchInput.setTextColor(p.textMain)
        searchInput.setHintTextColor(p.textMuted)
        searchIconView.setColorFilter(p.textMuted)
        (searchClear.getChildAt(0) as? ImageView)?.setColorFilter(p.textSec)

        // Style undo bar
        undoBar.background = ThemeHelper.pill(this, p.undoBg, 18)
        undoText.setTextColor(p.undoText)
        undoAction.setTextColor(p.accent2)

        renderHeader(settings, p)
        renderUpdateBanner(settings, p)
        renderApiBanner(settings, p)
        renderBentoRow(settings, p)
        renderAiBriefCard(settings, p)
        renderTags(p)
        renderContentList()
        renderFloatingDock(p)
    }

    private fun renderHeader(settings: AppSettings, p: ThemePalette) {
        headerContainer.removeAllViews()

        val todayEyebrow = SimpleDateFormat("EEEE, d MMMM", Locale("ru"))
            .format(Date())
            .replaceFirstChar { it.uppercase() }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = todayEyebrow
            setTextColor(p.textMuted)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.03f
        })

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(1), 0, 0)
        }
        titleRow.addView(TextView(this).apply {
            text = if (activeTab == 1) "Мой план" else "Мои заметки"
            setTextColor(p.textMain)
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
        })
        val noteCount = NotesRepository.loadNotes(this).size
        if (noteCount > 0 && activeTab == 0) {
            titleRow.addView(TextView(this).apply {
                text = "$noteCount"
                setTextColor(p.accent)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(this@MainActivity, p.accentSoftBg, 10)
                setPadding(dp(8), dp(2), dp(8), dp(2))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            })
        }
        titleCol.addView(titleRow)

        val activeProfName = settings.profiles.firstOrNull { it.id == settings.activeProfileId }?.name
        val modelLabel = AppSettings.prettyModelName(settings.selectedModel)
        titleCol.addView(TextView(this).apply {
            text = if (!activeProfName.isNullOrBlank()) "$activeProfName · $modelLabel ▾" else "$modelLabel ▾"
            setTextColor(p.textSec)
            textSize = 12f
            maxLines = 1
            setPadding(0, dp(2), dp(8), dp(2))
            setOnClickListener { showQuickModelPicker() }
        })
        headerContainer.addView(titleCol)

        // 1-tap theme switch button (Cream <-> Glass <-> Obsidian)
        headerContainer.addView(ThemeHelper.vectorIconButton(
            context = this,
            resId = R.drawable.ic_theme,
            p = p,
            sizeDp = 42,
            iconSizeDp = 19,
            onClick = {
                settings.uiTheme = ThemeHelper.nextThemeKey(settings.uiTheme)
                NotesRepository.saveSettings(this, settings)
                renderAll()
                Toast.makeText(this, "Тема: ${ThemeHelper.themeDisplayName(settings.uiTheme)}", Toast.LENGTH_SHORT).show()
            }
        ).apply {
            contentDescription = "Сменить тему"
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
        })

        // Daily note button
        headerContainer.addView(ThemeHelper.vectorIconButton(
            context = this,
            resId = R.drawable.ic_calendar,
            p = p,
            sizeDp = 42,
            iconSizeDp = 19,
            onClick = { openTodayDailyNote() }
        ).apply {
            contentDescription = "Заметка дня"
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        })

        // More menu button
        headerContainer.addView(ThemeHelper.vectorIconButton(
            context = this,
            resId = R.drawable.ic_more,
            p = p,
            sizeDp = 42,
            iconSizeDp = 19,
            onClick = { showMainMenu() }
        ).apply {
            contentDescription = "Меню"
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        })
    }

    private fun renderBentoRow(settings: AppSettings, p: ThemePalette) {
        bentoContainer.removeAllViews()
        if (searchQuery.isNotEmpty() || activeTab == 1) {
            bentoContainer.visibility = View.GONE
            return
        }
        bentoContainer.visibility = View.VISIBLE
        bentoContainer.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }

        val allTasks = NotesRepository.collectAllTasks(this)
        val openTasks = allTasks.filter { !it.done }
        val todayOpen = openTasks.count { it.bucket == TaskBucket.TODAY }
        val overdueOpen = openTasks.count { it.bucket == TaskBucket.OVERDUE }
        val tomorrowOpen = openTasks.count { it.bucket == TaskBucket.TOMORROW }

        // Left Bento Card: Today / Tasks summary (inspired by "TO-DO 12 Tasks" frosted glass card)
        val leftBg = if (p.isLight) Color.parseColor("#FDF1CE") else p.card
        val leftStroke = if (p.isLight) Color.parseColor("#EFE0B2") else p.border
        val leftCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@MainActivity, leftBg, 24, leftStroke)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            elevation = if (p.isLight) dp(1).toFloat() else 0f
            layoutParams = LinearLayout.LayoutParams(0, dp(112), 1f).apply { marginEnd = dp(6) }
            setOnClickListener {
                activeTab = 1
                renderAll()
            }
        }
        val leftTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        leftTop.addView(TextView(this).apply {
            text = "ДЕЛА"
            setTextColor(if (overdueOpen > 0) p.danger else p.textSec)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.06f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        leftTop.addView(ThemeHelper.vectorIcon(this, R.drawable.ic_tasks, if (overdueOpen > 0) p.danger else p.accent, 17))
        leftCard.addView(leftTop)

        val focusNum = if (todayOpen + overdueOpen > 0) todayOpen + overdueOpen else openTasks.size
        leftCard.addView(TextView(this).apply {
            text = "$focusNum"
            setTextColor(p.textMain)
            textSize = 30f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(4), 0, 0)
        })
        leftCard.addView(TextView(this).apply {
            text = when {
                overdueOpen > 0 -> "Просрочено: $overdueOpen"
                todayOpen > 0 -> "На сегодня · завтра $tomorrowOpen"
                openTasks.isNotEmpty() -> "Всего открыто"
                else -> "Всё выполнено"
            }
            setTextColor(p.textSec)
            textSize = 12f
            maxLines = 1
        })

        // Right Bento Card: AI Organizer (warm sunset gradient inspired by right mockup)
        val rightCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.gradientPill(this@MainActivity, p.accent, p.accent2, 24)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            elevation = dp(2).toFloat()
            layoutParams = LinearLayout.LayoutParams(0, dp(112), 1f).apply { marginStart = dp(6) }
            setOnClickListener {
                startActivity(Intent(this@MainActivity, AiChatActivity::class.java))
            }
        }
        val rightTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        rightTop.addView(TextView(this).apply {
            text = "ИИ-АССИСТЕНТ"
            setTextColor(Color.parseColor("#E6FFFFFF"))
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.05f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        rightTop.addView(ThemeHelper.vectorIcon(this, R.drawable.ic_sparkles, Color.WHITE, 18))
        rightCard.addView(rightTop)

        rightCard.addView(TextView(this).apply {
            text = "Организатор"
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(10), 0, dp(3))
        })
        rightCard.addView(TextView(this).apply {
            text = "Перенос дел и чат"
            setTextColor(Color.parseColor("#EBFFFFFF"))
            textSize = 12f
            maxLines = 1
        })

        bentoContainer.addView(leftCard)
        bentoContainer.addView(rightCard)
    }

    private fun renderFloatingDock(p: ThemePalette) {
        dockContainer.removeAllViews()

        // Main floating pill with 3 tabs: Заметки · План · ИИ
        val pillDock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ThemeHelper.pill(this@MainActivity, p.dockBg, 28, p.border)
            elevation = dp(4).toFloat()
            setPadding(dp(5), dp(5), dp(5), dp(5))
            layoutParams = LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginEnd = dp(10) }
        }

        fun dockItem(iconRes: Int, label: String, selected: Boolean, onClick: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                background = if (selected) ThemeHelper.pill(this@MainActivity, p.accentSoftBg, 22) else null
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                addView(ThemeHelper.vectorIcon(this@MainActivity, iconRes, if (selected) p.accent else p.textMuted, 19))
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = 12.5f
                    setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (selected) p.accent else p.textSec)
                    setPadding(dp(6), 0, 0, 0)
                    maxLines = 1
                })
                setOnClickListener { v ->
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            }
        }

        pillDock.addView(dockItem(R.drawable.ic_notes, "Заметки", activeTab == 0) {
            if (activeTab != 0) {
                activeTab = 0
                renderAll()
            }
        })
        pillDock.addView(dockItem(R.drawable.ic_tasks, "План", activeTab == 1) {
            if (activeTab != 1) {
                activeTab = 1
                renderAll()
            }
        })
        pillDock.addView(dockItem(R.drawable.ic_sparkles, "ИИ", false) {
            startActivity(Intent(this, AiChatActivity::class.java))
        })
        dockContainer.addView(pillDock)

        // Voice button
        dockContainer.addView(ThemeHelper.vectorIconButton(
            context = this,
            resId = R.drawable.ic_mic,
            p = p,
            sizeDp = 50,
            iconSizeDp = 20,
            fillColor = p.dockBg,
            strokeColor = p.border,
            iconTint = p.textMain,
            radiusDp = 25,
            onClick = {
                startActivity(Intent(this, CreateNoteActivity::class.java).apply {
                    putExtra(CreateNoteActivity.EXTRA_AUTO_VOICE, true)
                })
            }
        ).apply {
            contentDescription = "Голосовая заметка"
            elevation = dp(3).toFloat()
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
        })

        // Primary Floating '+' Button
        val fab = FrameLayout(this).apply {
            background = ThemeHelper.gradientPill(this@MainActivity, p.accent, p.accent2, 27)
            isClickable = true
            elevation = dp(5).toFloat()
            contentDescription = "Новая заметка"
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            addView(ThemeHelper.vectorIcon(this@MainActivity, R.drawable.ic_plus, Color.WHITE, 23).apply {
                layoutParams = FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER)
            })
            setOnClickListener {
                startActivity(Intent(this@MainActivity, CreateNoteActivity::class.java).apply {
                    if (activeTab == 1) putExtra(CreateNoteActivity.EXTRA_DEFAULT_STYLE, NoteStyle.TASKS.name)
                })
            }
        }
        dockContainer.addView(fab)
    }

    private fun renderUpdateBanner(settings: AppSettings, p: ThemePalette) {
        updateBannerBox.removeAllViews()
        val rel = availableUpdate ?: return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ThemeHelper.gradientPill(this@MainActivity, p.accent, p.accent2, 22)
            setPadding(dp(16), dp(12), dp(10), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { UpdateManager.showUpdateDialog(this@MainActivity, rel) }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply {
            text = "Доступно обновление ${rel.tagName}"
            setTextColor(Color.WHITE)
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "Нажми, чтобы посмотреть изменения и обновиться"
            setTextColor(Color.parseColor("#E8FFFFFF"))
            textSize = 12f
        })
        card.addView(col)
        card.addView(FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            addView(ThemeHelper.vectorIcon(this@MainActivity, R.drawable.ic_close, Color.WHITE, 16).apply {
                layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
            })
            setOnClickListener {
                availableUpdate = null
                settings.dismissedUpdateTag = rel.tagName
                NotesRepository.saveSettings(this@MainActivity, settings)
                renderUpdateBanner(settings, p)
            }
        })
        updateBannerBox.addView(card)
    }

    private fun renderApiBanner(settings: AppSettings, p: ThemePalette) {
        apiBannerBox.removeAllViews()
        if (settings.hasApiKey()) return

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@MainActivity, p.accentSoftBg, 22, p.accent)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        box.addView(TextView(this).apply {
            text = "Подключи свой API-ключ нейросети"
            setTextColor(p.textMain)
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = "Любой OpenAI-совместимый URL, Gemini или Claude — работает организатор базы, чат и автооформление."
            setTextColor(p.textSec)
            textSize = 12.5f
            setPadding(0, dp(3), 0, 0)
        })
        apiBannerBox.addView(box)
    }

    private fun renderAiBriefCard(settings: AppSettings, p: ThemePalette) {
        aiBriefBox.removeAllViews()
        if (searchQuery.isNotEmpty() || activeTab == 1) return
        val brief = NotesRepository.loadAiBrief(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@MainActivity, p.card, 24, p.border)
            elevation = if (p.isLight) dp(1).toFloat() else 0f
            setPadding(dp(16), dp(11), dp(12), dp(13))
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
                renderAiBriefCard(settings, p)
            }
        }
        topRow.addView(ThemeHelper.vectorIcon(this, R.drawable.ic_sparkles, p.accent, 16).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(7)
        })
        topRow.addView(TextView(this).apply {
            text = when {
                briefLoading -> "ИИ СОБИРАЕТ ПЛАН…"
                else -> "ФОКУС ДНЯ" + (brief.formattedTime().let { if (it.isNotEmpty()) " · $it" else "" })
            }
            setTextColor(p.accent)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.05f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topRow.addView(ThemeHelper.vectorIconButton(
            context = this,
            resId = R.drawable.ic_refresh,
            p = p,
            sizeDp = 34,
            iconSizeDp = 16,
            fillColor = p.cardAlt,
            strokeColor = 0,
            iconTint = p.textMain,
            radiusDp = 12,
            onClick = { refreshAiBriefNow() }
        ).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(4) })
        topRow.addView(TextView(this).apply {
            text = if (briefCollapsed) "▾" else "▴"
            setTextColor(p.textMuted)
            textSize = 15f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(34))
        })
        card.addView(topRow)

        if (!briefCollapsed) {
            if (brief.headline.isBlank()) {
                card.addView(TextView(this).apply {
                    text = "Нажми обновить — нейросеть вытащит главные дела из твоих заметок."
                    setTextColor(p.textSec)
                    textSize = 13f
                    setPadding(0, dp(6), dp(4), 0)
                })
            } else {
                card.addView(TextView(this).apply {
                    text = brief.headline
                    setTextColor(p.textMain)
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(6), dp(4), dp(4))
                })
                for (b in brief.bullets) {
                    card.addView(TextView(this).apply {
                        text = "•  $b"
                        setTextColor(p.textSec)
                        textSize = 13.5f
                        setPadding(0, dp(2), dp(4), dp(2))
                    })
                }
                if (brief.advice.isNotBlank()) {
                    card.addView(TextView(this).apply {
                        text = "→ ${brief.advice}"
                        setTextColor(p.textMuted)
                        textSize = 12.5f
                        setPadding(0, dp(6), dp(4), 0)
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
            Toast.makeText(this, "Сначала подключи API-ключ в настройках", Toast.LENGTH_LONG).show()
            return
        }
        briefLoading = true
        briefCollapsed = false
        renderAiBriefCard(settings, pal())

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
                    Toast.makeText(this, "Фокус дня и виджет обновлены", Toast.LENGTH_SHORT).show()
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

    private fun renderTags(p: ThemePalette) {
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
                setTextColor(if (active) p.onAccent else p.textSec)
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(
                    this@MainActivity,
                    if (active) p.accent else p.card,
                    18,
                    if (active) 0 else p.border
                )
                isClickable = true
                setPadding(dp(14), 0, dp(14), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                    .apply { marginEnd = dp(8) }
                setOnClickListener {
                    selectedTag = if (selectedTag == value) null else value
                    renderTags(p)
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
        val p = pal()
        if (activeTab == 1) renderTasksTab(p) else renderNotesTab(p)
    }

    private fun emptyState(p: ThemePalette, iconRes: Int, title: String, sub: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(42), dp(24), dp(42))
        }
        box.addView(FrameLayout(this).apply {
            background = ThemeHelper.pill(this@MainActivity, p.accentSoftBg, 28)
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
            addView(ThemeHelper.vectorIcon(this@MainActivity, iconRes, p.accent, 26).apply {
                layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
            })
        })
        box.addView(TextView(this).apply {
            text = title
            setTextColor(p.textMain)
            textSize = 16.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(5))
        })
        box.addView(TextView(this).apply {
            text = sub
            setTextColor(p.textMuted)
            textSize = 13.5f
            gravity = Gravity.CENTER
        })
        contentContainer.addView(box)
    }

    private fun renderNotesTab(p: ThemePalette) {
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
        listHeaderRow.addView(TextView(this).apply {
            text = if (q.isNotEmpty()) "НАЙДЕНО · ${notes.size}" else "НЕДАВНИЕ · ${notes.size}"
            setTextColor(p.textMuted)
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.05f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        listHeaderRow.addView(TextView(this).apply {
            text = "⇅ $sortLabel"
            setTextColor(p.textSec)
            textSize = 12.5f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { showSortPicker() }
        })
        listHeaderRow.addView(ThemeHelper.vectorIconButton(
            context = this,
            resId = if (settings.notesGridMode) R.drawable.ic_list else R.drawable.ic_grid,
            p = p,
            sizeDp = 34,
            iconSizeDp = 17,
            fillColor = p.card,
            strokeColor = p.border,
            iconTint = p.textSec,
            radiusDp = 11,
            onClick = {
                settings.notesGridMode = !settings.notesGridMode
                NotesRepository.saveSettings(this, settings)
                renderContentList()
            }
        ))

        if (notes.isEmpty()) {
            if (q.isNotEmpty() || selectedTag != null) {
                emptyState(p, R.drawable.ic_search, "Ничего не найдено", "Попробуй другое слово или сбрось фильтр по тегу")
            } else {
                emptyState(p, R.drawable.ic_notes, "Пока нет заметок", "Нажми «+» внизу или микрофон, чтобы записать мысль")
            }
            return
        }

        if (settings.notesGridMode && q.isEmpty()) {
            // Aesthetic 2-column staggered/masonry pastel & glass cards!
            val columns = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
            }
            val rightCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(6)
                }
            }
            notes.forEachIndexed { idx, note ->
                val card = buildNoteCard(note, p, q, compactGrid = true)
                if (idx % 2 == 0) leftCol.addView(card) else rightCol.addView(card)
            }
            columns.addView(leftCol)
            columns.addView(rightCol)
            contentContainer.addView(columns)
        } else {
            for (note in notes) {
                contentContainer.addView(buildNoteCard(note, p, q, compactGrid = false))
            }
        }
    }

    private fun buildNoteCard(note: NoteItem, p: ThemePalette, q: String, compactGrid: Boolean): View {
        val (fillColor, defaultStroke) = ThemeHelper.noteCardSurface(p, note.colorTag)
        val strokeColor = if (note.pinned) p.accent else defaultStroke

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@MainActivity, fillColor, 24, strokeColor, if (note.pinned) 2 else 1)
            elevation = if (p.isLight) dp(1).toFloat() else 0f
            setPadding(dp(16), dp(15), dp(16), dp(15))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { openNote(note.id) }
            setOnLongClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showNoteActions(note)
                true
            }
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (note.pinned) {
            titleRow.addView(ThemeHelper.vectorIcon(this, R.drawable.ic_pin, p.accent, 14).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(5)
            })
        }
        titleRow.addView(TextView(this).apply {
            text = note.title
            setTextColor(p.textMain)
            textSize = if (compactGrid) 15.5f else 17f
            maxLines = 2
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        val (done, total) = note.taskCounts()
        if (total > 0 && !compactGrid) {
            titleRow.addView(TextView(this).apply {
                text = if (done == total) "✓ $done/$total" else "$done/$total"
                setTextColor(if (done == total) p.success else p.accent)
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(this@MainActivity, if (done == total) p.successBg else p.accentSoftBg, 10)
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
            .replace(Regex("\n+"), if (compactGrid) "\n" else "  ")
            .trim()

        val preview = if (q.isNotEmpty()) {
            val pos = previewFull.lowercase().indexOf(q)
            if (pos > 40) "…" + previewFull.substring(pos - 30).take(140) else previewFull.take(140)
        } else previewFull.take(if (compactGrid) 115 else 155)

        if (preview.isNotEmpty()) {
            card.addView(TextView(this).apply {
                text = preview
                setTextColor(p.textSec)
                textSize = 13f
                maxLines = if (compactGrid) 4 else 2
                setLineSpacing(dp(2).toFloat(), 1f)
                setPadding(0, dp(6), 0, dp(10))
            })
        }

        if (total > 0) {
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = ThemeHelper.pill(this@MainActivity, p.cardAlt, 3)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)).apply {
                    bottomMargin = dp(8)
                }
            }
            bar.addView(View(this).apply {
                background = ThemeHelper.pill(this@MainActivity, if (done == total) p.success else p.accent, 3)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, done.toFloat())
            })
            bar.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (total - done).toFloat())
            })
            card.addView(bar)
        }

        val meta = buildString {
            append(note.relativeUpdated())
            if (note.tags.isNotEmpty()) {
                append(" · ")
                append(note.tags.take(if (compactGrid) 2 else 3).joinToString(" ") { "#$it" })
            }
            if (!compactGrid) {
                val linksCount = note.outgoingWikiLinks().size
                if (linksCount > 0) append(" · 🔗$linksCount")
                if (note.syncedGitHub) append(" · ☁")
                if (note.syncedLocal) append(" · 📁")
            }
        }
        card.addView(TextView(this).apply {
            text = meta
            setTextColor(p.textMuted)
            textSize = 11f
            maxLines = 1
        })

        return card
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

    private fun renderTasksTab(p: ThemePalette) {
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

        if (q.isEmpty()) {
            // Atmospheric Hero Card for Today
            val hero = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ThemeHelper.gradientPill(this@MainActivity, p.accent, p.accent2, 26)
                elevation = dp(3).toFloat()
                setPadding(dp(18), dp(16), dp(18), dp(16))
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
                text = "Сегодня, ${DateHelper.todayPrettyShort()}"
                setTextColor(Color.WHITE)
                textSize = 19f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val rightMetric = if (todayTasks.isNotEmpty()) "$todayDone / ${todayTasks.size}" else "0 дел"
            topLine.addView(TextView(this).apply {
                text = rightMetric
                setTextColor(Color.WHITE)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(this@MainActivity, Color.parseColor("#33FFFFFF"), 12)
                setPadding(dp(11), dp(4), dp(11), dp(4))
            })
            hero.addView(topLine)

            val subInfo = buildString {
                if (overdueOpen > 0) append("Просрочено: $overdueOpen · ")
                append("Завтра: $tomorrowOpen")
                val afterTom = open.count { it.bucket == TaskBucket.AFTER_TOMORROW }
                if (afterTom > 0) append(" · Послезавтра: $afterTom")
            }
            val subRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(10))
            }
            subRow.addView(TextView(this).apply {
                text = subInfo
                setTextColor(Color.parseColor("#E6FFFFFF"))
                textSize = 12.5f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            subRow.addView(TextView(this).apply {
                text = "ИИ-план →"
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(this@MainActivity, Color.parseColor("#2EFFFFFF"), 12)
                setPadding(dp(11), dp(5), dp(11), dp(5))
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, AiChatActivity::class.java))
                }
            })
            hero.addView(subRow)

            if (todayTasks.isNotEmpty()) {
                val bar = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    background = ThemeHelper.pill(this@MainActivity, Color.parseColor("#33FFFFFF"), 4)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
                }
                bar.addView(View(this).apply {
                    background = ThemeHelper.pill(this@MainActivity, Color.WHITE, 4)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, todayDone.toFloat())
                })
                bar.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, todayOpen.toFloat())
                })
                hero.addView(bar)
            }
            contentContainer.addView(hero)
            contentContainer.addView(buildQuickAddTaskCard(p))
        }

        listHeaderRow.addView(TextView(this).apply {
            text = "В РАБОТЕ: ${open.size} · ГОТОВО: ${doneList.size}"
            setTextColor(p.textMuted)
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.04f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (doneList.isNotEmpty()) {
            listHeaderRow.addView(TextView(this).apply {
                text = if (showDoneTasks) "Скрыть готовые" else "Показать готовые"
                setTextColor(p.textSec)
                textSize = 12.5f
                setPadding(dp(8), dp(6), dp(4), dp(6))
                setOnClickListener {
                    showDoneTasks = !showDoneTasks
                    renderContentList()
                }
            })
        }

        if (all.isEmpty()) {
            if (q.isNotEmpty()) emptyState(p, R.drawable.ic_search, "Дел не найдено", "Попробуй другое слово")
            else emptyState(p, R.drawable.ic_tasks, "План чист", "Добавь задачу выше или попроси ИИ-организатор составить расписание")
            return
        }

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
                setPadding(dp(4), dp(12), dp(2), dp(7))
            }
            headerRow.addView(TextView(this).apply {
                text = "${DateHelper.sectionHeader(bucket)}  (${items.size})"
                setTextColor(if (bucket == TaskBucket.OVERDUE) p.danger else if (bucket == TaskBucket.TODAY) p.accent else p.textSec)
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (bucket == TaskBucket.OVERDUE) {
                headerRow.addView(TextView(this).apply {
                    text = "Перенести на сегодня"
                    setTextColor(p.danger)
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    background = ThemeHelper.pill(this@MainActivity, p.dangerBg, 11, p.danger)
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
                contentContainer.addView(buildTaskRow(task, p))
            }
        }

        if (showDoneTasks && doneList.isNotEmpty()) {
            contentContainer.addView(TextView(this).apply {
                text = "ВЫПОЛНЕНО (${doneList.size})"
                setTextColor(p.textMuted)
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                letterSpacing = 0.05f
                setPadding(dp(4), dp(16), dp(4), dp(7))
            })
            for (task in doneList) contentContainer.addView(buildTaskRow(task, p))
        }
    }

    private fun buildQuickAddTaskCard(p: ThemePalette): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(this@MainActivity, p.card, 22, p.border)
            elevation = if (p.isLight) dp(1).toFloat() else 0f
            setPadding(dp(12), dp(11), dp(12), dp(11))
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
            setTextColor(p.textMain)
            setHintTextColor(p.textMuted)
            textSize = 14.5f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = ThemeHelper.pill(this@MainActivity, p.input, 14)
            setPadding(dp(13), dp(10), dp(13), dp(10))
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

        val addBtn = FrameLayout(this).apply {
            background = ThemeHelper.pill(this@MainActivity, p.accent, 14)
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(8) }
            addView(ThemeHelper.vectorIcon(this@MainActivity, R.drawable.ic_plus, Color.WHITE, 20).apply {
                layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
            })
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
            ).apply { topMargin = dp(9) }
        }
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val today = DateHelper.todayIso()
        val tomorrow = DateHelper.offsetIso(1)
        val afterTom = DateHelper.offsetIso(2)

        fun dayChip(label: String, selected: Boolean, onClick: () -> Unit) {
            chips.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(if (selected) p.onAccent else p.textSec)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(this@MainActivity, if (selected) p.accent else p.cardAlt, 12)
                setPadding(dp(11), dp(6), dp(11), dp(6))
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
            if (isCustomDate) DateHelper.formatDueBadge(quickTaskDueIso) ?: "Дата" else "Календарь…",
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

    private fun buildTaskRow(task: TaskRef, p: ThemePalette): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
            background = ThemeHelper.pill(
                this@MainActivity,
                p.card,
                18,
                if (!task.done && task.bucket == TaskBucket.OVERDUE) p.danger else p.border
            )
            elevation = if (p.isLight) dp(1).toFloat() else 0f
            setPadding(dp(14), dp(11), dp(12), dp(11))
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
            setTextColor(p.onAccent)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            background = if (task.done) {
                ThemeHelper.pill(this@MainActivity, p.accent, 9)
            } else {
                ThemeHelper.pill(
                    this@MainActivity,
                    Color.TRANSPARENT,
                    9,
                    if (task.bucket == TaskBucket.OVERDUE) p.danger else p.textMuted,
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
            setTextColor(if (task.done) p.textMuted else p.textMain)
            if (task.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        })
        col.addView(TextView(this).apply {
            text = task.noteTitle
            textSize = 11.5f
            maxLines = 1
            setTextColor(p.textMuted)
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(col)

        val badgeText = DateHelper.formatDueBadge(task.dueDate) ?: "Дата"
        val (badgeBg, badgeTxt) = if (task.done || task.dueDate == null) {
            p.cardAlt to p.textMuted
        } else {
            ThemeHelper.dueBadgeColors(task.dueDate, p)
        }
        row.addView(TextView(this).apply {
            text = badgeText
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(badgeTxt)
            background = ThemeHelper.pill(this@MainActivity, badgeBg, 10)
            setPadding(dp(9), dp(5), dp(9), dp(5))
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
        val dlgTheme = if (pal().isLight) R.style.Theme_SmartNotes_Dialog_Light else R.style.Theme_SmartNotes_Dialog_Dark
        DatePickerDialog(
            this,
            dlgTheme,
            { _, year, month, day ->
                onPicked(DateHelper.formatIso(year, month, day))
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun showMainMenu() {
        val trashCount = NotesRepository.loadTrash(this).size
        val curThemeName = ThemeHelper.themeDisplayName(NotesRepository.loadSettings(this).uiTheme)
        ActionSheet(this)
            .item("✨", "ИИ-организатор и чат", "Массовые правки, перенос дат, советы и выгрузка в Obsidian") {
                startActivity(Intent(this, AiChatActivity::class.java))
            }
            .item("🎨", "Тема оформления", "Сейчас: $curThemeName") { showThemePicker() }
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

    private fun showThemePicker() {
        val settings = NotesRepository.loadSettings(this)
        val sheet = ActionSheet(this, "Оформление приложения")
        ThemeHelper.uiThemes.forEach { (key, title, desc) ->
            sheet.item(if (settings.uiTheme == key) "●" else "○", title, desc) {
                settings.uiTheme = key
                NotesRepository.saveSettings(this, settings)
                renderAll()
            }
        }
        sheet.show()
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
            settings.profiles.forEach { prof ->
                val active = prof.id == settings.activeProfileId
                sheet.item(
                    if (active) "✓" else "⚡",
                    prof.name,
                    "${prof.model} · ${ApiProtocol.fromKey(prof.protocol).label}"
                ) {
                    settings.activeProfileId = prof.id
                    settings.apiProtocol = prof.protocol
                    settings.apiBaseUrl = prof.baseUrl
                    settings.apiKey = prof.apiKey
                    settings.selectedModel = prof.model
                    NotesRepository.saveSettings(this, settings)
                    WidgetUpdater.refreshAll(this)
                    renderAll()
                    Toast.makeText(this, "Профиль: ${prof.name}", Toast.LENGTH_SHORT).show()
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

        ThemeHelper.dialogBuilder(this)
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
