package com.smartnotes.app

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class ActionSheet(
    private val context: Context,
    private val title: String? = null
) {
    private data class Entry(
        val icon: String,
        val label: String,
        val subtitle: String?,
        val danger: Boolean,
        val onClick: () -> Unit
    )

    private val entries = mutableListOf<Entry>()

    fun item(
        icon: String,
        label: String,
        subtitle: String? = null,
        danger: Boolean = false,
        onClick: () -> Unit
    ): ActionSheet {
        entries.add(Entry(icon, label, subtitle, danger, onClick))
        return this
    }

    fun show() {
        val p = ThemeHelper.palette(context)
        val dp = { v: Int -> ThemeHelper.dp(context, v) }
        val dialog = Dialog(context).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCanceledOnTouchOutside(true)
        }

        val sheetBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(p.sheetBg)
            val r = dp(28).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setStroke(dp(1), p.border)
        }

        val baseBottom = dp(22)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBg
            setPadding(dp(14), dp(12), dp(14), baseBottom)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            v.setPadding(dp(14), dp(12), dp(14), baseBottom + bottom)
            insets
        }

        root.addView(View(context).apply {
            background = ThemeHelper.pill(context, p.border, 3)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        })

        if (!title.isNullOrBlank()) {
            root.addView(TextView(context).apply {
                text = title
                setTextColor(p.textSec)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                maxLines = 2
                setPadding(dp(12), dp(2), dp(12), dp(10))
            })
        }

        val listBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (entry in entries) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                background = ThemeHelper.pill(context, Color.TRANSPARENT, 16)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                isClickable = true
                setOnClickListener {
                    dialog.dismiss()
                    entry.onClick()
                }
            }

            row.addView(TextView(context).apply {
                text = entry.icon
                textSize = 17f
                gravity = Gravity.CENTER
                setTextColor(if (entry.danger) p.danger else p.textMain)
                background = ThemeHelper.pill(context, if (entry.danger) p.dangerBg else p.cardAlt, 12)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                    marginEnd = dp(12)
                }
            })

            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(context).apply {
                text = entry.label
                textSize = 15.5f
                setTextColor(if (entry.danger) p.danger else p.textMain)
                setTypeface(null, Typeface.BOLD)
            })
            if (!entry.subtitle.isNullOrBlank()) {
                col.addView(TextView(context).apply {
                    text = entry.subtitle
                    textSize = 12.5f
                    setTextColor(p.textMuted)
                    setPadding(0, dp(2), 0, 0)
                })
            }
            row.addView(col)
            listBox.addView(row)
        }

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(listBox)
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        ThemeHelper.applyRipples(root, p.ripple)
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    companion object {
        val DANGER = Color.parseColor("#E5534B")
    }
}
