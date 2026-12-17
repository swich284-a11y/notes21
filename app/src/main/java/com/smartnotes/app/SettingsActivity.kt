package com.smartnotes.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SettingsActivity : AppCompatActivity() {

    private lateinit var settings: AppSettings
    private lateinit var scroll: ScrollView
    private lateinit var backupCard: LinearLayout
    private lateinit var themeCardsRow: LinearLayout
    private lateinit var profilesRow: LinearLayout
    private lateinit var protocolRow: LinearLayout
    private lateinit var protocolHintView: TextView
    private lateinit var baseUrlEt: EditText
    private lateinit var resolvedUrlView: TextView
    private lateinit var apiKeyEt: EditText
    private lateinit var modelEt: EditText
    private lateinit var presetsRow: LinearLayout
    private lateinit var testResultView: TextView
    private lateinit var accentRow: LinearLayout
    private lateinit var autoBriefSwitch: SwitchCompat
    private lateinit var ghEnabledSwitch: SwitchCompat
    private lateinit var ghRepoEt: EditText
    private lateinit var ghTokenEt: EditText
    private lateinit var ghFolderEt: EditText
    private lateinit var localFolderStatus: TextView
    private lateinit var syncStatusView: TextView
    private lateinit var updateRepoEt: EditText
    private lateinit var updateStatusView: TextView
    private lateinit var backupStatusView: TextView
    private lateinit var saveBtn: Button

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val folderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                contentResolver.takePersistableUriPermission(uri, flags)
            } catch (_: Exception) {
            }
            settings.localFolderUri = uri.toString()
            NotesRepository.saveSettings(this, settings)
            updateLocalFolderStatus()
            Toast.makeText(this, "Папка Obsidian привязана", Toast.LENGTH_SHORT).show()
        }
    }

    private val saveBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                val json = NotesRepository.exportBackupJson(this)
                ShareHelper.writeToUri(this, uri, json)
                Toast.makeText(this, "Резервная копия сохранена", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка сохранения: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val restoreBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            executor.execute {
                try {
                    val json = ShareHelper.readFromUri(this, uri)
                    val count = NotesRepository.importBackupJson(this, json)
                    WidgetUpdater.refreshAll(this)
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        updateBackupStatus()
                        Toast.makeText(this, "Восстановлено заметок: $count", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        Toast.makeText(this, "Не удалось прочитать копию: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = NotesRepository.loadSettings(this)
        val ui = buildUi()
        setContentView(ui)
        ThemeHelper.applySystemInsets(this, ui)
        ThemeHelper.autoRipples(ui)
        renderThemeCards()
        renderProfiles()
        renderProtocols()
        renderPresets()
        renderAccentPicker()
        updateResolvedUrlPreview()
        updateLocalFolderStatus()
        updateBackupStatus()

        if (intent.getBooleanExtra(EXTRA_SCROLL_BACKUP, false)) {
            scroll.post { scroll.smoothScrollTo(0, backupCard.top) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::backupStatusView.isInitialized) updateBackupStatus()
    }

    override fun onDestroy() {
        executor.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Int) = ThemeHelper.dp(this, v)
    private fun pal() = ThemeHelper.paletteFor(settings.uiTheme, settings.accentColor)

    private fun card(p: ThemePalette): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ThemeHelper.pill(this@SettingsActivity, p.card, 22, p.border)
        elevation = if (p.isLight) dp(1).toFloat() else 0f
        setPadding(dp(16), dp(15), dp(16), dp(15))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) }
    }

    private fun styledInput(p: ThemePalette, hintText: String, value: String, password: Boolean = false): EditText = EditText(this).apply {
        hint = hintText
        setText(value)
        setTextColor(p.textMain)
        setHintTextColor(p.textMuted)
        textSize = 14f
        if (password) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        }
        background = ThemeHelper.pill(this@SettingsActivity, p.input, 14)
        setPadding(dp(13), dp(11), dp(13), dp(11))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
    }

    private fun actionBtn(p: ThemePalette, label: String, textColor: Int = p.textMain, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(textColor)
        textSize = 13.5f
        background = ThemeHelper.pill(this@SettingsActivity, p.cardAlt, 14)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(46)
        ).apply { topMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun buildUi(): LinearLayout {
        val p = pal()
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        ThemeHelper.applyRootBackground(outer, p)

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(16), dp(8))
        }
        topRow.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_back, p, 42, 20) { finish() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
        })
        topRow.addView(TextView(this).apply {
            text = "Настройки"
            setTextColor(p.textMain)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topRow.addView(TextView(this).apply {
            text = "v${UpdateManager.currentVersionName(this@SettingsActivity)}"
            setTextColor(p.textMuted)
            textSize = 12.5f
            background = ThemeHelper.pill(this@SettingsActivity, p.card, 10, p.border)
            setPadding(dp(9), dp(4), dp(9), dp(4))
        })
        outer.addView(topRow)

        scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }

        // 1. Visual Theme & Accent Card (right at the top!)
        val styleCard = card(p)
        styleCard.addView(TextView(this).apply {
            text = "Внешний вид"
            setTextColor(p.textMain)
            textSize = 16.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        })
        themeCardsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        styleCard.addView(themeCardsRow)

        styleCard.addView(TextView(this).apply {
            text = "Цвет акцента:"
            setTextColor(p.textSec)
            textSize = 12.5f
            setPadding(0, 0, 0, dp(8))
        })
        accentRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        styleCard.addView(accentRow)
        root.addView(styleCard)

        // 2. Universal AI API + Saved Profiles card
        val aiCard = card(p)
        aiCard.addView(TextView(this).apply {
            text = "Нейросети и любой API"
            setTextColor(p.textMain)
            textSize = 16.5f
            setTypeface(null, Typeface.BOLD)
        })
        aiCard.addView(TextView(this).apply {
            text = "Вставь любой OpenAI-совместимый URL, прямой ключ Gemini или Claude. Можно сохранить профили для быстрого переключения."
            setTextColor(p.textSec)
            textSize = 12.5f
            setPadding(0, dp(4), 0, dp(8))
        })

        val profScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        profilesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        profScroll.addView(profilesRow)
        aiCard.addView(profScroll)

        protocolRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        }
        aiCard.addView(protocolRow)

        protocolHintView = TextView(this).apply {
            setTextColor(p.textMuted)
            textSize = 11.5f
            setPadding(dp(2), dp(2), dp(2), dp(4))
        }
        aiCard.addView(protocolHintView)

        val previewWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateResolvedUrlPreview()
            }
            override fun afterTextChanged(s: Editable?) {}
        }

        baseUrlEt = styledInput(p, "Адрес API (полный URL или базовый)", settings.apiBaseUrl).apply {
            addTextChangedListener(previewWatcher)
        }
        resolvedUrlView = TextView(this).apply {
            setTextColor(p.textMuted)
            textSize = 11f
            setPadding(dp(4), dp(4), dp(4), 0)
        }
        apiKeyEt = styledInput(p, "API-ключ (sk-... / AIza...)", settings.apiKey, password = true)
        modelEt = styledInput(p, "ID модели (можно вписать вручную любую)", settings.selectedModel).apply {
            addTextChangedListener(previewWatcher)
        }
        aiCard.addView(baseUrlEt)
        aiCard.addView(resolvedUrlView)
        aiCard.addView(apiKeyEt)
        aiCard.addView(modelEt)

        aiCard.addView(TextView(this).apply {
            text = "Быстрый выбор модели (или впиши свою выше):"
            setTextColor(p.textSec)
            textSize = 12f
            setPadding(0, dp(10), 0, dp(6))
        })

        val presetScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        presetsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        presetScroll.addView(presetsRow)
        aiCard.addView(presetScroll)

        val aiBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        aiBtnRow.addView(Button(this).apply {
            text = "📡 Модели API"
            isAllCaps = false
            setTextColor(p.textMain)
            textSize = 13f
            background = ThemeHelper.pill(this@SettingsActivity, p.cardAlt, 14)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { loadLiveModelsFromApi() }
        })
        aiBtnRow.addView(Button(this).apply {
            text = "⚡ Тест API"
            isAllCaps = false
            setTextColor(p.textMain)
            textSize = 13f
            background = ThemeHelper.pill(this@SettingsActivity, p.cardAlt, 14)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f)
            setOnClickListener { runConnectionTest() }
        })
        aiCard.addView(aiBtnRow)

        testResultView = TextView(this).apply {
            setTextColor(p.success)
            textSize = 12.5f
            setPadding(0, dp(6), 0, 0)
        }
        aiCard.addView(testResultView)

        val autoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val autoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        autoCol.addView(TextView(this).apply {
            text = "Автообновление ИИ-виджета"
            setTextColor(p.textMain)
            textSize = 14f
        })
        autoCol.addView(TextView(this).apply {
            text = "Пересобирать ИИ-сводку дня после каждой новой заметки"
            setTextColor(p.textSec)
            textSize = 12f
        })
        autoBriefSwitch = SwitchCompat(this).apply { isChecked = settings.autoRefreshAiWidget }
        autoRow.addView(autoCol)
        autoRow.addView(autoBriefSwitch)
        aiCard.addView(autoRow)
        root.addView(aiCard)

        // 3. Obsidian & GitHub Two-Way Sync card
        val syncCard = card(p)
        val ghTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ghTop.addView(TextView(this).apply {
            text = "Синк с Obsidian и GitHub"
            setTextColor(p.textMain)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        ghEnabledSwitch = SwitchCompat(this).apply { isChecked = settings.githubEnabled }
        ghTop.addView(ghEnabledSwitch)
        syncCard.addView(ghTop)

        ghRepoEt = styledInput(p, "Репозиторий заметок (логин/notes)", settings.githubRepo)
        ghTokenEt = styledInput(p, "GitHub Token (Contents: Read & Write)", settings.githubToken, password = true)
        ghFolderEt = styledInput(p, "Папка в репо (Inbox)", settings.githubFolder)
        syncCard.addView(ghRepoEt)
        syncCard.addView(ghTokenEt)
        syncCard.addView(ghFolderEt)

        localFolderStatus = TextView(this).apply {
            setTextColor(p.textSec)
            textSize = 12f
            setPadding(0, dp(12), 0, dp(6))
        }
        syncCard.addView(localFolderStatus)

        val folderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        folderRow.addView(Button(this).apply {
            text = "📁 Выбрать папку Obsidian"
            isAllCaps = false
            setTextColor(p.textMain)
            textSize = 13f
            background = ThemeHelper.pill(this@SettingsActivity, p.cardAlt, 14)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { folderPicker.launch(null) }
        })
        folderRow.addView(Button(this).apply {
            text = "Сброс"
            isAllCaps = false
            setTextColor(p.danger)
            textSize = 13f
            background = ThemeHelper.pill(this@SettingsActivity, p.cardAlt, 14)
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(46))
            setOnClickListener {
                settings.localFolderUri = ""
                NotesRepository.saveSettings(this@SettingsActivity, settings)
                updateLocalFolderStatus()
            }
        })
        syncCard.addView(folderRow)

        val bulkRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        bulkRow.addView(Button(this).apply {
            text = "⬆ Выгрузить все"
            isAllCaps = false
            setTextColor(p.textMain)
            textSize = 13f
            background = ThemeHelper.pill(this@SettingsActivity, p.cardAlt, 14)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { runBulkPush() }
        })
        bulkRow.addView(Button(this).apply {
            text = "⬇ Из Obsidian"
            isAllCaps = false
            setTextColor(p.textMain)
            textSize = 13f
            background = ThemeHelper.pill(this@SettingsActivity, p.cardAlt, 14)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f)
            setOnClickListener { runPullFromObsidian() }
        })
        syncCard.addView(bulkRow)

        syncStatusView = TextView(this).apply {
            setTextColor(p.textSec)
            textSize = 12f
            setPadding(0, dp(6), 0, 0)
        }
        syncCard.addView(syncStatusView)
        root.addView(syncCard)

        // 4. In-App Updates (GitHub Releases) card
        val updCard = card(p)
        updCard.addView(TextView(this).apply {
            text = "Обновления (GitHub Releases)"
            setTextColor(p.textMain)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
        })
        updCard.addView(TextView(this).apply {
            text = "Укажи репозиторий сборки SmartNotes — при выходе новой версии на главном экране появится карточка обновления."
            setTextColor(p.textSec)
            textSize = 12f
            setPadding(0, dp(4), 0, dp(2))
        })
        updateRepoEt = styledInput(p, "Репозиторий (например: swich/smartnotes)", settings.updateRepo)
        updCard.addView(updateRepoEt)
        updCard.addView(actionBtn(p, "🚀 Проверить обновления сейчас") { checkUpdatesNow() })
        updateStatusView = TextView(this).apply {
            setTextColor(p.textSec)
            textSize = 12f
            setPadding(0, dp(6), 0, 0)
        }
        updCard.addView(updateStatusView)
        root.addView(updCard)

        // 5. Backup & Restore card
        backupCard = card(p)
        backupCard.addView(TextView(this).apply {
            text = "Резервная копия и данные"
            setTextColor(p.textMain)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
        })
        backupStatusView = TextView(this).apply {
            setTextColor(p.textSec)
            textSize = 12.5f
            setPadding(0, dp(4), 0, dp(4))
        }
        backupCard.addView(backupStatusView)

        backupCard.addView(actionBtn(p, "💾 Сохранить копию в файл (.json)") {
            val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            saveBackupLauncher.launch("SmartNotes-backup-$stamp.json")
        })
        backupCard.addView(actionBtn(p, "📤 Отправить копию (Telegram / Диск)") {
            ShareHelper.shareBackupJsonFile(this, NotesRepository.exportBackupJson(this))
        })
        backupCard.addView(actionBtn(p, "📥 Восстановить из копии (.json)") {
            restoreBackupLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        })
        backupCard.addView(actionBtn(p, "🗑 Открыть корзину") {
            startActivity(Intent(this, TrashActivity::class.java))
        })
        root.addView(backupCard)

        scroll.addView(root)
        outer.addView(scroll)

        val footer = LinearLayout(this).apply {
            setBackgroundColor(p.barBg)
            setPadding(dp(16), dp(10), dp(16), dp(12))
        }
        saveBtn = Button(this).apply {
            text = "Сохранить настройки"
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(52)
            )
            setOnClickListener {
                collectInputs()
                NotesRepository.saveSettings(this@SettingsActivity, settings)
                scheduleAiBriefAutoRefresh(this@SettingsActivity, settings)
                WidgetUpdater.refreshAll(this@SettingsActivity)
                Toast.makeText(this@SettingsActivity, "Сохранено", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        footer.addView(saveBtn)
        outer.addView(footer)

        return outer
    }

    private fun renderThemeCards() {
        themeCardsRow.removeAllViews()
        val activePal = pal()

        ThemeHelper.uiThemes.forEachIndexed { idx, (key, title, _) ->
            val preview = ThemeHelper.paletteFor(key, settings.accentColor)
            val selected = settings.uiTheme == key
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = ThemeHelper.gradientPill(
                    this@SettingsActivity,
                    preview.bgTop,
                    preview.bgBottom,
                    18,
                    if (selected) activePal.accent else preview.border,
                    if (selected) 2 else 1
                )
                setPadding(dp(8), dp(10), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < ThemeHelper.uiThemes.lastIndex) marginEnd = dp(8)
                }
                setOnClickListener {
                    if (settings.uiTheme == key) return@setOnClickListener
                    collectInputs()
                    settings.uiTheme = key
                    NotesRepository.saveSettings(this@SettingsActivity, settings)
                    recreate()
                }
            }
            // Mini UI preview swatch
            box.addView(View(this).apply {
                background = ThemeHelper.pill(
                    this@SettingsActivity,
                    if (preview.isLight) Color.parseColor("#FDF1CE") else preview.card,
                    8,
                    preview.border
                )
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(22)).apply {
                    bottomMargin = dp(6)
                }
            })
            box.addView(TextView(this).apply {
                text = title
                textSize = 11.5f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(preview.textMain)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            })
            themeCardsRow.addView(box)
        }
    }

    private fun renderProfiles() {
        profilesRow.removeAllViews()
        val p = pal()

        settings.profiles.forEach { profile ->
            val active = profile.id == settings.activeProfileId
            profilesRow.addView(TextView(this).apply {
                text = (if (active) "✓ " else "⚡ ") + profile.name
                textSize = 12.5f
                setTextColor(if (active) Color.WHITE else p.textSec)
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(
                    this@SettingsActivity,
                    if (active) p.accent else p.cardAlt,
                    13
                )
                setPadding(dp(12), dp(7), dp(12), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(7) }
                setOnClickListener {
                    settings.activeProfileId = profile.id
                    settings.apiProtocol = profile.protocol
                    settings.apiBaseUrl = profile.baseUrl
                    settings.apiKey = profile.apiKey
                    settings.selectedModel = profile.model
                    baseUrlEt.setText(profile.baseUrl)
                    apiKeyEt.setText(profile.apiKey)
                    modelEt.setText(profile.model)
                    NotesRepository.saveSettings(this@SettingsActivity, settings)
                    renderProfiles()
                    renderProtocols()
                    renderPresets()
                    updateResolvedUrlPreview()
                }
                setOnLongClickListener {
                    ThemeHelper.dialogBuilder(this@SettingsActivity)
                        .setTitle("Удалить профиль «${profile.name}»?")
                        .setPositiveButton("Удалить") { _, _ ->
                            settings.profiles.removeAll { it.id == profile.id }
                            if (settings.activeProfileId == profile.id) settings.activeProfileId = ""
                            NotesRepository.saveSettings(this@SettingsActivity, settings)
                            renderProfiles()
                        }
                        .setNegativeButton("Отмена", null)
                        .show()
                    true
                }
            })
        }

        profilesRow.addView(TextView(this).apply {
            text = "+ Сохранить профиль"
            textSize = 12.5f
            setTextColor(p.accent)
            setTypeface(null, Typeface.BOLD)
            background = ThemeHelper.pill(this@SettingsActivity, p.accentSoftBg, 13, p.accent)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { showSaveProfileDialog() }
        })
    }

    private fun showSaveProfileDialog() {
        collectInputs()
        val et = EditText(this).apply {
            hint = "Например: OpenRouter, Gemini, Новый шлюз"
        }
        ThemeHelper.dialogBuilder(this)
            .setTitle("Сохранить текущий API как профиль")
            .setView(ThemeHelper.dialogInput(this, et))
            .setPositiveButton("Сохранить") { _, _ ->
                val name = et.text.toString().trim().ifBlank { settings.protocolEnum().label }
                val profile = AiProfile(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    protocol = settings.apiProtocol,
                    baseUrl = settings.apiBaseUrl,
                    apiKey = settings.apiKey,
                    model = settings.selectedModel
                )
                settings.profiles.add(profile)
                settings.activeProfileId = profile.id
                NotesRepository.saveSettings(this, settings)
                renderProfiles()
                Toast.makeText(this, "Профиль «$name» сохранён", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun renderProtocols() {
        protocolRow.removeAllViews()
        val p = pal()
        val cur = settings.protocolEnum()
        protocolHintView.text = cur.hint

        ApiProtocol.entries.forEachIndexed { idx, proto ->
            val selected = proto == cur
            protocolRow.addView(TextView(this).apply {
                text = proto.label
                gravity = Gravity.CENTER
                textSize = 12f
                setTextColor(if (selected) Color.WHITE else p.textSec)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(
                    this@SettingsActivity,
                    if (selected) p.accent else p.cardAlt,
                    12
                )
                setPadding(dp(6), dp(9), dp(6), dp(9))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < ApiProtocol.entries.lastIndex) marginEnd = dp(6)
                }
                setOnClickListener {
                    settings.apiProtocol = proto.key
                    if (baseUrlEt.text.toString().isBlank() ||
                        ApiProtocol.entries.any { it.defaultUrl == baseUrlEt.text.toString().trim() }
                    ) {
                        baseUrlEt.setText(proto.defaultUrl)
                    }
                    renderProtocols()
                    updateResolvedUrlPreview()
                }
            })
        }
    }

    private fun updateResolvedUrlPreview() {
        if (!::resolvedUrlView.isInitialized || !::baseUrlEt.isInitialized || !::modelEt.isInitialized) return
        val tmp = settings.copy(
            apiBaseUrl = baseUrlEt.text.toString().trim(),
            selectedModel = modelEt.text.toString().trim().ifBlank { "model" }
        )
        resolvedUrlView.text = "Запрос пойдёт на: ${AiClient.resolveChatEndpoint(tmp)}"
    }

    private fun updateBackupStatus() {
        val activeCount = NotesRepository.loadNotes(this).size
        val trashCount = NotesRepository.loadTrash(this).size
        val chatsCount = NotesRepository.loadChats(this).size
        backupStatusView.text = "Заметок: $activeCount · чатов: $chatsCount · в корзине: $trashCount (ключи API в копию не попадают)."
    }

    private fun renderPresets() {
        presetsRow.removeAllViews()
        val p = pal()
        val cur = modelEt.text.toString().trim()

        val allChoices = linkedMapOf<String, String>()
        settings.customModels.forEach { allChoices[it] = it }
        AppSettings.defaultPresets.forEach { allChoices.putIfAbsent(it.id, it.shortName) }

        for ((id, label) in allChoices) {
            val selected = cur.equals(id, ignoreCase = true)
            presetsRow.addView(TextView(this).apply {
                text = label
                textSize = 12.5f
                setTextColor(if (selected) Color.WHITE else p.textSec)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                background = ThemeHelper.pill(
                    this@SettingsActivity,
                    if (selected) p.accent else p.cardAlt,
                    12
                )
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(7) }
                setOnClickListener {
                    modelEt.setText(id)
                    settings.selectedModel = id
                    renderPresets()
                    updateResolvedUrlPreview()
                }
            })
        }
    }

    private fun renderAccentPicker() {
        accentRow.removeAllViews()
        val p = pal()
        saveBtn.background = ThemeHelper.gradientPill(this, p.accent, p.accent2, 20)

        for ((key, _) in ThemeHelper.accentChoices) {
            val col = ThemeHelper.accentColor(key)
            val sel = settings.accentColor == key
            accentRow.addView(TextView(this).apply {
                text = if (sel) "✓" else ""
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                background = ThemeHelper.pill(
                    this@SettingsActivity,
                    col,
                    21,
                    if (sel) p.textMain else 0,
                    2
                )
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
                setOnClickListener {
                    settings.accentColor = key
                    renderThemeCards()
                    renderAccentPicker()
                    renderProfiles()
                    renderProtocols()
                    renderPresets()
                }
            })
        }
    }

    private fun collectInputs() {
        settings.apiBaseUrl = baseUrlEt.text.toString().trim().ifBlank { settings.protocolEnum().defaultUrl }
        settings.apiKey = apiKeyEt.text.toString().trim()
        val m = modelEt.text.toString().trim().ifBlank { "deepseek-chat" }
        settings.selectedModel = m
        if (AppSettings.defaultPresets.none { it.id.equals(m, ignoreCase = true) } && !settings.customModels.contains(m)) {
            settings.customModels.add(0, m)
            if (settings.customModels.size > 12) settings.customModels = settings.customModels.take(12).toMutableList()
        }
        settings.autoRefreshAiWidget = autoBriefSwitch.isChecked
        settings.githubEnabled = ghEnabledSwitch.isChecked
        settings.githubRepo = ghRepoEt.text.toString().trim()
        settings.githubToken = ghTokenEt.text.toString().trim()
        settings.githubFolder = ghFolderEt.text.toString().trim()
        settings.updateRepo = updateRepoEt.text.toString().trim()
    }

    private fun updateLocalFolderStatus() {
        localFolderStatus.text = if (settings.localFolderUri.isNotBlank()) {
            "Локальная папка Obsidian привязана — заметки и чаты пишутся туда .md-файлами."
        } else {
            "Локальная папка Obsidian не выбрана."
        }
    }

    private fun runBulkPush() {
        collectInputs()
        NotesRepository.saveSettings(this, settings)
        val p = pal()
        syncStatusView.setTextColor(p.warning)
        syncStatusView.text = "Выгружаю все заметки…"
        executor.execute {
            try {
                val rep = SyncManager.syncAllNotes(applicationContext, settings) { done, total ->
                    mainHandler.post {
                        if (!isFinishing && !isDestroyed) {
                            syncStatusView.text = "Выгружаю: $done из $total…"
                        }
                    }
                }
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (rep.failed == 0) {
                        syncStatusView.setTextColor(p.success)
                        syncStatusView.text = "Выгружено заметок: ${rep.synced} из ${rep.total}"
                    } else {
                        syncStatusView.setTextColor(p.warning)
                        syncStatusView.text = "Готово: ${rep.synced}, ошибок: ${rep.failed} (${rep.lastError})"
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    syncStatusView.setTextColor(p.danger)
                    syncStatusView.text = "Ошибка: ${e.message}"
                }
            }
        }
    }

    private fun runPullFromObsidian() {
        collectInputs()
        NotesRepository.saveSettings(this, settings)
        val p = pal()
        syncStatusView.setTextColor(p.warning)
        syncStatusView.text = "Сканирую папку Obsidian…"
        executor.execute {
            try {
                val rep = SyncManager.pullFromLocalFolder(applicationContext, settings.localFolderUri)
                WidgetUpdater.refreshAll(applicationContext)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    syncStatusView.setTextColor(p.success)
                    syncStatusView.text = "Импортировано новых: ${rep.imported}, обновлено: ${rep.updated}, без изменений: ${rep.skipped}"
                    updateBackupStatus()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    syncStatusView.setTextColor(p.danger)
                    syncStatusView.text = "Ошибка: ${e.message}"
                }
            }
        }
    }

    private fun checkUpdatesNow() {
        collectInputs()
        NotesRepository.saveSettings(this, settings)
        val p = pal()
        if (settings.updateRepo.isBlank()) {
            updateStatusView.setTextColor(p.danger)
            updateStatusView.text = "Сначала впиши репозиторий (логин/название)"
            return
        }
        updateStatusView.setTextColor(p.warning)
        updateStatusView.text = "Проверяю релизы в ${settings.updateRepo}…"
        val curVer = UpdateManager.currentVersionName(this)
        executor.execute {
            try {
                val rel = UpdateManager.checkLatestRelease(settings.updateRepo)
                val newer = UpdateManager.isNewerVersion(rel.tagName, curVer)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (newer) {
                        updateStatusView.setTextColor(p.success)
                        updateStatusView.text = "Найдена новая версия ${rel.tagName}!"
                        UpdateManager.showUpdateDialog(this, rel)
                    } else {
                        updateStatusView.setTextColor(p.success)
                        updateStatusView.text = "У тебя последняя версия (v$curVer, на GitHub ${rel.tagName})"
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    updateStatusView.setTextColor(p.danger)
                    updateStatusView.text = "Ошибка проверки: ${e.message}"
                }
            }
        }
    }

    private fun loadLiveModelsFromApi() {
        collectInputs()
        NotesRepository.saveSettings(this, settings)
        val p = pal()
        testResultView.setTextColor(p.warning)
        testResultView.text = "Загружаю список моделей с ${AiClient.resolveModelsEndpoint(settings)}…"

        executor.execute {
            try {
                val models = AiClient.fetchAvailableModels(settings)
                settings.cachedModels = models.toMutableList()
                NotesRepository.saveSettings(this, settings)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    testResultView.setTextColor(p.success)
                    testResultView.text = "Загружено моделей: ${models.size}"
                    showFetchedModelsDialog(models)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    testResultView.setTextColor(p.danger)
                    testResultView.text = "Не удалось загрузить модели: ${e.message}"
                }
            }
        }
    }

    private fun showFetchedModelsDialog(models: List<String>) {
        if (models.isEmpty()) {
            Toast.makeText(this, "Список моделей пуст", Toast.LENGTH_SHORT).show()
            return
        }
        val items = models.toTypedArray()
        ThemeHelper.dialogBuilder(this)
            .setTitle("Модели API (${models.size})")
            .setItems(items) { _, which ->
                val chosen = items[which]
                modelEt.setText(chosen)
                settings.selectedModel = chosen
                NotesRepository.saveSettings(this, settings)
                renderPresets()
                updateResolvedUrlPreview()
                Toast.makeText(this, "Выбрана: $chosen", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun runConnectionTest() {
        collectInputs()
        NotesRepository.saveSettings(this, settings)
        val p = pal()
        testResultView.setTextColor(p.warning)
        testResultView.text = "Проверяю ${settings.selectedModel} (${settings.protocolEnum().label})…"

        executor.execute {
            try {
                val msg = AiClient.testConnection(settings)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    testResultView.setTextColor(p.success)
                    testResultView.text = msg
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    testResultView.setTextColor(p.danger)
                    testResultView.text = "Ошибка: ${e.message}"
                }
            }
        }
    }

    private fun scheduleAiBriefAutoRefresh(context: Context, s: AppSettings) {
        val wm = WorkManager.getInstance(context)
        if (s.autoRefreshAiWidget && s.hasApiKey()) {
            val request = PeriodicWorkRequestBuilder<AiBriefWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            wm.enqueueUniquePeriodicWork(
                "ai_brief_auto_refresh",
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            wm.cancelUniqueWork("ai_brief_auto_refresh")
        }
    }

    companion object {
        const val EXTRA_SCROLL_BACKUP = "extra_scroll_backup"
    }
}
