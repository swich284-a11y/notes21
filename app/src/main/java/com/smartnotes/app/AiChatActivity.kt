package com.smartnotes.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.UUID
import java.util.concurrent.Executors

class AiChatActivity : AppCompatActivity() {

    private lateinit var session: ChatSession
    private lateinit var outerRoot: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var modelChip: TextView
    private lateinit var organizerChip: TextView
    private lateinit var newChatBtn: TextView
    private lateinit var focusBanner: TextView
    private lateinit var messagesScroll: ScrollView
    private lateinit var messagesContainer: LinearLayout
    private lateinit var undoBar: LinearLayout
    private lateinit var undoText: TextView
    private lateinit var undoAction: TextView
    private lateinit var inputBar: LinearLayout
    private lateinit var inputEt: EditText
    private lateinit var micBtn: FrameLayout
    private lateinit var sendBtn: FrameLayout

    private var organizerMode = true
    private var focusNoteId: String? = null
    private var busy = false

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideUndo = Runnable { undoBar.visibility = View.GONE }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull().orEmpty().trim()
            if (spoken.isNotEmpty()) {
                val cur = inputEt.text.toString()
                val updated = if (cur.isBlank()) spoken else "$cur $spoken"
                inputEt.setText(updated)
                inputEt.setSelection(updated.length)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        focusNoteId = intent.getStringExtra(EXTRA_FOCUS_NOTE_ID)
        val initialPrompt = intent.getStringExtra(EXTRA_INITIAL_PROMPT)

        val existing = NotesRepository.loadChats(this)
        session = if (!focusNoteId.isNullOrBlank() || !initialPrompt.isNullOrBlank()) {
            createFreshSession()
        } else {
            existing.firstOrNull() ?: createFreshSession()
        }

        val ui = buildUi()
        setContentView(ui)
        ThemeHelper.applySystemInsets(this, ui)
        ThemeHelper.autoRipples(ui)
        renderAll()

        if (!initialPrompt.isNullOrBlank()) {
            inputEt.setText(initialPrompt)
            inputEt.setSelection(initialPrompt.length)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::titleView.isInitialized) {
            // Перечитываем сессию — фоновый worker мог дописать ответ, пока экран был закрыт.
            val refreshed = NotesRepository.loadChats(this).firstOrNull { it.id == session.id }
            if (refreshed != null) session = refreshed
            renderAll()
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Int) = ThemeHelper.dp(this, v)
    private fun pal() = ThemeHelper.palette(this)

    private fun createFreshSession(): ChatSession {
        val settings = NotesRepository.loadSettings(this)
        val focusTitle = focusNoteId?.let { NotesRepository.getNoteById(this, it)?.title }
        return ChatSession(
            id = UUID.randomUUID().toString(),
            title = if (!focusTitle.isNullOrBlank()) "Разбор: $focusTitle" else "ИИ-организатор",
            messages = mutableListOf(),
            updatedAt = System.currentTimeMillis(),
            modelUsed = settings.selectedModel
        )
    }

    private fun buildUi(): LinearLayout {
        val p = pal()
        outerRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(14), dp(6))
        }
        outerRoot.addView(topBar)

        val subBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(8))
        }
        organizerChip = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                organizerMode = !organizerMode
                refreshHeader()
                Toast.makeText(
                    this@AiChatActivity,
                    if (organizerMode) "Режим организатора: ИИ видит и может править все заметки"
                    else "Обычный чат без доступа к базе заметок",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        subBar.addView(organizerChip)
        subBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        newChatBtn = TextView(this).apply {
            text = "+ Новый"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                focusNoteId = null
                session = createFreshSession()
                renderAll()
            }
        }
        subBar.addView(newChatBtn)
        outerRoot.addView(subBar)

        focusBanner = TextView(this).apply {
            visibility = View.GONE
            textSize = 12f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                bottomMargin = dp(6)
            }
            setOnClickListener {
                focusNoteId = null
                refreshHeader()
            }
        }
        outerRoot.addView(focusBanner)

        messagesScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        messagesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(16))
        }
        messagesScroll.addView(messagesContainer)
        outerRoot.addView(messagesScroll)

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
            textSize = 13.5f
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        undoAction = TextView(this).apply {
            text = "ОТКАТИТЬ"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }
        undoBar.addView(undoText)
        undoBar.addView(undoAction)
        outerRoot.addView(undoBar)

        inputBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        micBtn = ThemeHelper.vectorIconButton(
            context = this,
            resId = R.drawable.ic_mic,
            p = p,
            sizeDp = 44,
            iconSizeDp = 19,
            fillColor = p.card,
            strokeColor = p.border,
            iconTint = p.textMain,
            radiusDp = 22,
            onClick = { startVoiceInput() }
        ).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8) }
        inputBar.addView(micBtn)

        inputEt = EditText(this).apply {
            hint = "Команда базе или вопрос…"
            textSize = 15f
            maxLines = 5
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(15), dp(11), dp(15), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        sendBtn = FrameLayout(this).apply {
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) }
            addView(ThemeHelper.vectorIcon(this@AiChatActivity, R.drawable.ic_send, Color.WHITE, 20).apply {
                layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
            })
            setOnClickListener { sendCurrentMessage() }
        }
        inputBar.addView(inputEt)
        inputBar.addView(sendBtn)
        outerRoot.addView(inputBar)

        return outerRoot
    }

    private fun refreshHeader() {
        val settings = NotesRepository.loadSettings(this)
        val p = pal()
        ThemeHelper.applyRootBackground(outerRoot, p)
        ThemeHelper.updateSystemBarIcons(this, outerRoot, p)

        topBar.removeAllViews()
        topBar.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_back, p, 42, 20) { finish() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
        })
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = TextView(this).apply {
            text = session.title
            setTextColor(p.textMain)
            textSize = 17f
            maxLines = 1
            setTypeface(null, Typeface.BOLD)
            setOnClickListener { showChatsSheet() }
        }
        modelChip = TextView(this).apply {
            text = "${AppSettings.prettyModelName(settings.selectedModel)} · ${settings.protocolEnum().label} ▾"
            setTextColor(p.textSec)
            textSize = 12f
            maxLines = 1
            setPadding(0, dp(2), 0, 0)
            setOnClickListener { showQuickProviderPicker() }
        }
        titleCol.addView(titleView)
        titleCol.addView(modelChip)
        topBar.addView(titleCol)

        topBar.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_chat, p, 42, 19) { showChatsSheet() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
        })
        topBar.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_save, p, 42, 19) { saveWholeChatToObsidian() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        })

        newChatBtn.setTextColor(p.textSec)
        newChatBtn.background = ThemeHelper.pill(this, p.card, 14, p.border)

        inputEt.setTextColor(p.textMain)
        inputEt.setHintTextColor(p.textMuted)
        inputEt.background = ThemeHelper.pill(this, p.card, 22, p.border)
        sendBtn.background = ThemeHelper.gradientPill(this, p.accent, p.accent2, 22)
        micBtn.background = ThemeHelper.pill(this, p.card, 22, p.border)
        (micBtn.getChildAt(0) as? ImageView)?.setColorFilter(p.textMain)

        undoBar.background = ThemeHelper.pill(this, p.undoBg, 18)
        undoText.setTextColor(p.undoText)
        undoAction.setTextColor(p.accent2)

        if (organizerMode) {
            organizerChip.text = "⚡ Организатор базы: ВКЛ"
            organizerChip.setTextColor(p.accent)
            organizerChip.background = ThemeHelper.pill(this, p.accentSoftBg, 14, p.accent)
            inputEt.hint = "Перенести дела, заменить везде, спросить совет…"
        } else {
            organizerChip.text = "Обычный чат"
            organizerChip.setTextColor(p.textSec)
            organizerChip.background = ThemeHelper.pill(this, p.card, 14, p.border)
            inputEt.hint = "Напиши сообщение нейросети…"
        }

        val focused = focusNoteId?.let { NotesRepository.getNoteById(this, it) }
        if (focused != null && organizerMode) {
            focusBanner.text = "📎 В фокусе: «${focused.title}» (видит и всю базу) · ✕"
            focusBanner.setTextColor(p.textSec)
            focusBanner.background = ThemeHelper.pill(this, p.card, 12, p.border)
            focusBanner.visibility = View.VISIBLE
        } else {
            focusBanner.visibility = View.GONE
        }
    }

    private fun renderAll() {
        refreshHeader()
        messagesContainer.removeAllViews()
        val settings = NotesRepository.loadSettings(this)
        val p = pal()

        if (session.messages.isEmpty()) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(16), dp(22), dp(16), dp(20))
            }
            box.addView(FrameLayout(this).apply {
                background = ThemeHelper.gradientPill(this@AiChatActivity, p.accent, p.accent2, 28)
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
                addView(ThemeHelper.vectorIcon(this@AiChatActivity, R.drawable.ic_sparkles, Color.WHITE, 26).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
                })
            })
            box.addView(TextView(this).apply {
                text = "ИИ-организатор всех заметок"
                setTextColor(p.textMain)
                textSize = 19f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, dp(6))
            })
            box.addView(TextView(this).apply {
                text = "Проси его массово переносить даты, менять текст сразу во всех заметках, наводить порядок в тегах или просто советуйся, как лучше написать. Перед любым изменением он покажет план с кнопкой «Применить» и откатом."
                setTextColor(p.textSec)
                textSize = 13.5f
                gravity = Gravity.CENTER
            })

            val focused = focusNoteId?.let { NotesRepository.getNoteById(this, it) }
            val starters = if (focused != null) {
                listOf(
                    "Посмотри заметку «${focused.title}» и подскажи, как лучше её переписать и структурировать",
                    "Перенеси все задачи из заметки «${focused.title}» на завтра",
                    "Сравни «${focused.title}» с остальными заметками и добавь нужные [[ссылки]]"
                )
            } else {
                listOf(
                    "Перенеси все сегодняшние задачи на следующую неделю",
                    "Поменяй во всех заметках текст/дату: ",
                    "Наведи порядок в тегах у всех заметок и разложи их по темам",
                    "Посмотри мои дела на ближайшие дни и помоги расставить приоритеты"
                )
            }

            starters.forEach { prompt ->
                val isTemplate = prompt.endsWith(": ")
                box.addView(TextView(this).apply {
                    text = prompt
                    setTextColor(p.textMain)
                    textSize = 13.5f
                    background = ThemeHelper.pill(this@AiChatActivity, p.card, 18, p.border)
                    setPadding(dp(16), dp(12), dp(16), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(9) }
                    setOnClickListener {
                        inputEt.setText(prompt)
                        inputEt.setSelection(prompt.length)
                        if (!isTemplate) sendCurrentMessage() else inputEt.requestFocus()
                    }
                })
            }
            messagesContainer.addView(box)
            return
        }

        session.messages.forEachIndexed { msgIdx, msg ->
            if (msg.role == "user") {
                val wrap = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(10) }
                }
                wrap.addView(TextView(this).apply {
                    text = msg.text
                    setTextColor(Color.WHITE)
                    textSize = 15f
                    setTextIsSelectable(true)
                    background = ThemeHelper.gradientPill(this@AiChatActivity, p.accent, p.accent2, 22)
                    setPadding(dp(16), dp(11), dp(16), dp(11))
                    maxWidth = (resources.displayMetrics.widthPixels * 0.82f).toInt()
                })
                messagesContainer.addView(wrap)
            } else {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ThemeHelper.pill(this@AiChatActivity, p.card, 22, p.border)
                    elevation = if (p.isLight) dp(1).toFloat() else 0f
                    setPadding(dp(16), dp(13), dp(16), dp(11))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = dp(10)
                        bottomMargin = dp(12)
                    }
                }
                val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                MarkdownRenderer.renderInto(this, body, msg.text, p.accent, { _, _ -> }) { targetTitle ->
                    val found = NotesRepository.findNoteByTitle(this, targetTitle)
                    if (found != null) {
                        startActivity(Intent(this, NoteDetailActivity::class.java).putExtra(MainActivity.EXTRA_NOTE_ID, found.id))
                    } else {
                        Toast.makeText(this, "Заметка «$targetTitle» не найдена", Toast.LENGTH_SHORT).show()
                    }
                }
                card.addView(body)

                val actions = VaultAction.listFromJson(msg.actionsJson)
                if (actions.isNotEmpty()) {
                    val planBox = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        background = ThemeHelper.pill(
                            this@AiChatActivity,
                            if (msg.applied) p.successBg else p.accentSoftBg,
                            18,
                            if (msg.applied) p.success else p.accent
                        )
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(10) }
                    }
                    planBox.addView(TextView(this).apply {
                        text = if (msg.applied) "✓ ИЗМЕНЕНИЯ ПРИМЕНЕНЫ" else "ПЛАН ИЗМЕНЕНИЙ (${actions.size})"
                        setTextColor(if (msg.applied) p.success else p.accent)
                        textSize = 11.5f
                        setTypeface(null, Typeface.BOLD)
                        letterSpacing = 0.04f
                        setPadding(0, 0, 0, dp(6))
                    })

                    actions.forEach { act ->
                        planBox.addView(TextView(this).apply {
                            text = VaultOrganizer.previewActionLine(this@AiChatActivity, act)
                            setTextColor(p.textMain)
                            textSize = 13.5f
                            setPadding(0, dp(2), 0, dp(3))
                        })
                    }

                    if (msg.applied) {
                        if (msg.appliedSummary.isNotBlank()) {
                            planBox.addView(TextView(this).apply {
                                text = msg.appliedSummary
                                setTextColor(p.textSec)
                                textSize = 12f
                                setPadding(0, dp(4), 0, 0)
                            })
                        }
                    } else {
                        planBox.addView(TextView(this).apply {
                            text = "Применить к заметкам"
                            gravity = Gravity.CENTER
                            setTextColor(Color.WHITE)
                            textSize = 14f
                            setTypeface(null, Typeface.BOLD)
                            background = ThemeHelper.gradientPill(this@AiChatActivity, p.accent, p.accent2, 16)
                            setPadding(dp(12), dp(12), dp(12), dp(12))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(10) }
                            setOnClickListener { v ->
                                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                applyOrganizerActions(msgIdx, actions)
                            }
                        })
                    }
                    card.addView(planBox)
                }

                val actionsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(10), 0, 0)
                }
                fun miniAction(label: String, onClick: () -> Unit) = TextView(this).apply {
                    text = label
                    textSize = 11.5f
                    setTextColor(p.textSec)
                    setTypeface(null, Typeface.BOLD)
                    background = ThemeHelper.pill(this@AiChatActivity, p.cardAlt, 11)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(6) }
                    setOnClickListener { onClick() }
                }
                actionsRow.addView(miniAction("В заметку") { saveSingleMessageAsNote(msg.text) })
                actionsRow.addView(miniAction("Копия") {
                    ShareHelper.copyToClipboard(this, "Ответ ИИ", msg.text)
                })
                actionsRow.addView(miniAction("Поделиться") {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, msg.text)
                    }
                    startActivity(Intent.createChooser(intent, "Отправить ответ"))
                })
                card.addView(actionsRow)
                messagesContainer.addView(card)
            }
        }

        // «Думает…» показываем, если есть ожидающий ответа запрос (фоновый worker ещё работает).
        val hasPending = session.messages.any { it.pending }
        if (busy || hasPending) {
            messagesContainer.addView(TextView(this).apply {
                text = if (organizerMode) {
                    "⏳  ${AppSettings.prettyModelName(settings.selectedModel)} анализирует заметки…"
                } else {
                    "⏳  ${AppSettings.prettyModelName(settings.selectedModel)} печатает…"
                }
                setTextColor(p.warning)
                textSize = 13.5f
                setPadding(dp(6), dp(4), dp(6), dp(8))
            })
        }

        messagesScroll.post { messagesScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun applyOrganizerActions(messageIndex: Int, actions: List<VaultAction>) {
        val result = VaultOrganizer.applyActions(this, actions)
        val summary = if (result.details.isNotEmpty()) {
            result.details.joinToString(" · ")
        } else {
            "Изменений: ${result.changesCount}"
        }

        if (messageIndex in session.messages.indices) {
            session.messages[messageIndex].applied = true
            session.messages[messageIndex].appliedSummary = summary
            NotesRepository.upsertChat(this, session)
        }
        renderAll()

        val settings = NotesRepository.loadSettings(this)
        if (result.affectedNotes.isNotEmpty() && (settings.githubEnabled || settings.localFolderUri.isNotBlank())) {
            val snaps = result.affectedNotes.map { it.deepCopy() }
            val app = applicationContext
            executor.execute {
                for (n in snaps) {
                    val rep = SyncManager.syncNote(app, settings, n)
                    NotesRepository.getNoteById(app, n.id)?.let { fresh ->
                        fresh.syncedGitHub = rep.githubOk
                        fresh.syncedLocal = rep.localOk
                        NotesRepository.upsertNote(app, fresh)
                    }
                }
            }
        }

        undoText.text = if (result.changesCount > 0) {
            "Применено (${result.changesCount}): $summary"
        } else {
            "Совпадений не найдено (0 изменений)"
        }
        undoAction.visibility = if (result.changesCount > 0) View.VISIBLE else View.GONE
        undoAction.setOnClickListener {
            NotesRepository.restoreNotesSnapshot(this, result.backupSnapshotJson)
            WidgetUpdater.refreshAll(this)
            if (messageIndex in session.messages.indices) {
                session.messages[messageIndex].applied = false
                session.messages[messageIndex].appliedSummary = ""
                NotesRepository.upsertChat(this, session)
            }
            undoBar.visibility = View.GONE
            renderAll()
            Toast.makeText(this, "Все изменения отменены", Toast.LENGTH_SHORT).show()
        }
        undoBar.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideUndo)
        mainHandler.postDelayed(hideUndo, 12_000)
    }

    private fun sendCurrentMessage() {
        if (busy) return
        val text = inputEt.text.toString().trim()
        if (text.isEmpty()) return

        val settings = NotesRepository.loadSettings(this)
        if (!settings.hasApiKey()) {
            ThemeHelper.dialogBuilder(this)
                .setTitle("Нужен API-ключ")
                .setMessage("Укажи адрес API и ключ в настройках, чтобы пользоваться ИИ-организатором.")
                .setPositiveButton("Настройки") { _, _ ->
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
                .setNegativeButton("Отмена", null)
                .show()
            return
        }

        inputEt.setText("")
        inputEt.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

        if (session.messages.isEmpty()) {
            session.title = text.lines().firstOrNull()?.trim()?.take(36)?.ifBlank { "ИИ-организатор" } ?: "ИИ-организатор"
        }
        // Помечаем сообщение как ожидающее ответа — фоновый worker снимет флаг после ответа.
        val userMsg = ChatMessage("user", text, pending = true)
        session.messages.add(userMsg)
        session.modelUsed = settings.selectedModel
        session.updatedAt = System.currentTimeMillis()
        NotesRepository.upsertChat(this, session)

        busy = true
        sendBtn.alpha = 0.5f
        renderAll()

        // Запрос уходит в фоновый worker, а не в локальный executor — ответ придёт,
        // даже если пользователь закроет экран чата или всё приложение.
        val inputData = workDataOf(
            AiChatWorker.KEY_CHAT_ID to session.id,
            AiChatWorker.KEY_ORGANIZER to organizerMode,
            AiChatWorker.KEY_FOCUS_NOTE_ID to (focusNoteId ?: "")
        )
        val request = OneTimeWorkRequestBuilder<AiChatWorker>()
            .setInputData(inputData)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(this).enqueue(request)

        // Наблюдаем за завершением фонового запроса и обновляем UI, если экран ещё открыт.
        WorkManager.getInstance(this).getWorkInfoByIdLiveData(request.id)
            .observe(this) { info ->
                if (info != null && info.state.isFinished) {
                    if (!isFinishing && !isDestroyed) {
                        val fresh = NotesRepository.loadChats(this).firstOrNull { it.id == session.id }
                        if (fresh != null) session = fresh
                        busy = false
                        sendBtn.alpha = 1f
                        renderAll()
                    }
                }
            }
    }

    private fun saveWholeChatToObsidian() {
        if (session.messages.isEmpty()) {
            Toast.makeText(this, "Чат пока пустой", Toast.LENGTH_SHORT).show()
            return
        }
        val note = NotesRepository.saveChatAsNote(this, session)
        syncAndOpenNote(note)
    }

    private fun saveSingleMessageAsNote(content: String) {
        val now = System.currentTimeMillis()
        val firstLine = content.lines().firstOrNull { it.isNotBlank() }
            ?.replace(Regex("^[#>\\-*` ]+"), "")?.trim()?.take(44)?.ifBlank { "Ответ ИИ" } ?: "Ответ ИИ"
        val note = NoteItem(
            id = UUID.randomUUID().toString(),
            title = firstLine,
            markdown = content.trim(),
            tags = mutableListOf("ии", "чат"),
            colorTag = "purple",
            createdAt = now,
            updatedAt = now
        )
        note.ensureFileName()
        NotesRepository.upsertNote(this, note)
        syncAndOpenNote(note)
    }

    private fun syncAndOpenNote(note: NoteItem) {
        WidgetUpdater.refreshAll(this)
        val settings = NotesRepository.loadSettings(this)
        val app = applicationContext
        if (settings.githubEnabled || settings.localFolderUri.isNotBlank()) {
            val snap = note.deepCopy()
            executor.execute {
                val rep = SyncManager.syncNote(app, settings, snap)
                NotesRepository.getNoteById(app, snap.id)?.let { fresh ->
                    fresh.syncedGitHub = rep.githubOk
                    fresh.syncedLocal = rep.localOk
                    NotesRepository.upsertNote(app, fresh)
                }
            }
            Toast.makeText(this, "Сохранено в заметки и отправлено в Obsidian", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Сохранено в заметки (тег #чат)", Toast.LENGTH_SHORT).show()
        }
        startActivity(Intent(this, NoteDetailActivity::class.java).putExtra(MainActivity.EXTRA_NOTE_ID, note.id))
    }

    private fun showChatsSheet() {
        val chats = NotesRepository.loadChats(this)
        val sheet = ActionSheet(this, "Сохранённые диалоги (${chats.size})")
        sheet.item("➕", "Новый диалог с организатором") {
            focusNoteId = null
            session = createFreshSession()
            renderAll()
        }
        if (session.messages.isNotEmpty()) {
            sheet.item("💾", "Сохранить текущий диалог в Obsidian", "Создаст .md заметку с тегом #чат") {
                saveWholeChatToObsidian()
            }
            sheet.item("📄", "Отправить текущий диалог файлом .md") {
                val tmpNote = NoteItem(
                    id = session.id,
                    title = session.title,
                    markdown = session.toMarkdownBody(),
                    tags = mutableListOf("чат", "ии")
                )
                ShareHelper.shareAsMarkdownFile(this, tmpNote)
            }
        }
        chats.take(15).forEach { c ->
            val mark = if (c.id == session.id) "●" else "💬"
            sheet.item(mark, c.title, "${c.messages.size} сообщ. · ${NoteItem.relativeTime(c.updatedAt)}") {
                focusNoteId = null
                session = c
                renderAll()
            }
        }
        if (chats.any { it.id == session.id }) {
            sheet.item("🗑", "Удалить текущий диалог", danger = true) {
                NotesRepository.deleteChat(this, session.id)
                val remaining = NotesRepository.loadChats(this)
                session = remaining.firstOrNull() ?: createFreshSession()
                renderAll()
            }
        }
        sheet.show()
    }

    private fun showQuickProviderPicker() {
        val settings = NotesRepository.loadSettings(this)
        val sheet = ActionSheet(this, "Модель и API-профиль")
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
                    refreshHeader()
                    Toast.makeText(this, "Профиль: ${prof.name}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        sheet.item("⚙", "Настроить API и модели…") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        sheet.show()
    }

    private fun startVoiceInput() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Говори команду или вопрос…")
            }
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Голосовой ввод недоступен", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val EXTRA_FOCUS_NOTE_ID = "extra_focus_note_id"
        const val EXTRA_INITIAL_PROMPT = "extra_initial_prompt"
    }
}
