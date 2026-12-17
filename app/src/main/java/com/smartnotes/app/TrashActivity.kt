package com.smartnotes.app

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class TrashActivity : AppCompatActivity() {

    private lateinit var outerRoot: LinearLayout
    private lateinit var listContainer: LinearLayout
    private lateinit var emptyBtn: TextView
    private lateinit var subtitleView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = buildUi()
        setContentView(ui)
        ThemeHelper.applySystemInsets(this, ui)
        ThemeHelper.autoRipples(ui)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun dp(v: Int) = ThemeHelper.dp(this, v)
    private fun pal() = ThemeHelper.palette(this)

    private fun buildUi(): LinearLayout {
        val p = pal()
        outerRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        ThemeHelper.applyRootBackground(outerRoot, p)

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(14), dp(8))
        }
        top.addView(ThemeHelper.vectorIconButton(this, R.drawable.ic_back, p, 42, 20) { finish() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
        })
        top.addView(TextView(this).apply {
            text = "Корзина"
            setTextColor(p.textMain)
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        emptyBtn = TextView(this).apply {
            text = "Очистить"
            setTextColor(p.danger)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(10), dp(6), dp(10))
            setOnClickListener { confirmEmptyTrash() }
        }
        top.addView(emptyBtn)
        outerRoot.addView(top)

        subtitleView = TextView(this).apply {
            setTextColor(p.textMuted)
            textSize = 12.5f
            setPadding(dp(18), 0, dp(18), dp(10))
        }
        outerRoot.addView(subtitleView)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }
        scroll.addView(listContainer)
        outerRoot.addView(scroll)
        return outerRoot
    }

    private fun render() {
        val p = pal()
        listContainer.removeAllViews()
        val trashed = NotesRepository.loadTrash(this)
        emptyBtn.visibility = if (trashed.isEmpty()) View.GONE else View.VISIBLE
        subtitleView.text = if (trashed.isEmpty()) {
            "Удалённые заметки хранятся здесь ${NotesRepository.TRASH_KEEP_DAYS} дней."
        } else {
            "Заметок в корзине: ${trashed.size} · удаляются навсегда через ${NotesRepository.TRASH_KEEP_DAYS} дней"
        }

        if (trashed.isEmpty()) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(64), dp(20), dp(40))
            }
            box.addView(FrameLayout(this).apply {
                background = ThemeHelper.pill(this@TrashActivity, p.cardAlt, 28)
                layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
                addView(ThemeHelper.vectorIcon(this@TrashActivity, R.drawable.ic_trash, p.textMuted, 26).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
                })
            })
            box.addView(TextView(this).apply {
                text = "Корзина пуста"
                setTextColor(p.textMain)
                textSize = 16.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(14), 0, dp(4))
            })
            box.addView(TextView(this).apply {
                text = "Здесь будут лежать удалённые заметки, если захочешь их вернуть"
                setTextColor(p.textMuted)
                textSize = 13.5f
                gravity = Gravity.CENTER
            })
            listContainer.addView(box)
            return
        }

        for (note in trashed) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ThemeHelper.pill(this@TrashActivity, p.card, 22, p.border)
                setPadding(dp(16), dp(14), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
                setOnClickListener {
                    startActivity(Intent(this@TrashActivity, NoteDetailActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_NOTE_ID, note.id)
                    })
                }
            }

            card.addView(TextView(this).apply {
                text = note.title
                setTextColor(p.textMain)
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
            })

            val preview = note.markdown.replace(Regex("\\s+"), " ").trim().take(100)
            if (preview.isNotEmpty()) {
                card.addView(TextView(this).apply {
                    text = preview
                    setTextColor(p.textSec)
                    textSize = 13f
                    maxLines = 2
                    setPadding(0, dp(4), 0, dp(6))
                })
            }

            val bottom = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, 0)
            }
            bottom.addView(TextView(this).apply {
                text = "Удалено ${NoteItem.relativeTime(note.deletedAt)}"
                setTextColor(p.textMuted)
                textSize = 11.5f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            bottom.addView(TextView(this).apply {
                text = "Восстановить"
                setTextColor(p.accent)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener {
                    NotesRepository.restoreFromTrash(this@TrashActivity, note.id)
                    WidgetUpdater.refreshAll(this@TrashActivity)
                    Toast.makeText(this@TrashActivity, "Восстановлено", Toast.LENGTH_SHORT).show()
                    render()
                }
            })
            bottom.addView(TextView(this).apply {
                text = "Удалить"
                setTextColor(p.danger)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(8), dp(6), dp(4), dp(6))
                setOnClickListener {
                    NotesRepository.deleteForever(this@TrashActivity, note.id)
                    render()
                }
            })
            card.addView(bottom)
            listContainer.addView(card)
        }
    }

    private fun confirmEmptyTrash() {
        ThemeHelper.dialogBuilder(this)
            .setTitle("Очистить корзину?")
            .setMessage("Все заметки в корзине будут удалены навсегда.")
            .setPositiveButton("Удалить всё") { _, _ ->
                NotesRepository.emptyTrash(this)
                render()
                Toast.makeText(this, "Корзина очищена", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
