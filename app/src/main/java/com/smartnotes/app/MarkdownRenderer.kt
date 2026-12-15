package com.smartnotes.app

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView

object MarkdownRenderer {

    private val NUMBERED_RE = Regex("^(\\d+\\.)\\s+(.*)$")
    private val TABLE_SEP_RE = Regex("^\\|?[\\s:\\-]+(\\|[\\s:\\-]+)+\\|?$")

    fun renderInto(
        context: Context,
        container: LinearLayout,
        markdown: String,
        accentColor: Int,
        onToggleCheckbox: (lineIndex: Int, newChecked: Boolean) -> Unit,
        onWikiLinkClick: (targetTitle: String) -> Unit
    ) {
        container.removeAllViews()
        fun dp(v: Int) = ThemeHelper.dp(context, v)

        fun applyInteractiveLinks(tv: TextView, text: SpannableStringBuilder) {
            tv.text = text
            if (text.getSpans(0, text.length, ClickableSpan::class.java).isNotEmpty()) {
                tv.movementMethod = LinkMovementMethod.getInstance()
                tv.highlightColor = Color.TRANSPARENT
            }
        }

        val lines = markdown.lines()
        var idx = 0
        while (idx < lines.size) {
            val rawLine = lines[idx]
            val trimmed = rawLine.trim()

            // Markdown table block detection
            if (isTableRow(trimmed) && idx + 1 < lines.size && isTableRow(lines[idx + 1].trim())) {
                val block = mutableListOf<String>()
                while (idx < lines.size && isTableRow(lines[idx].trim())) {
                    block.add(lines[idx].trim())
                    idx++
                }
                renderTable(context, container, block, accentColor, onWikiLinkClick)
                continue
            }

            if (trimmed.isEmpty()) {
                container.addView(TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(7)
                    )
                })
                idx++
                continue
            }

            val lineIndex = idx
            val numberedMatch = NUMBERED_RE.find(trimmed)

            when {
                trimmed.startsWith("### ") -> {
                    val tv = TextView(context).apply {
                        setTextColor(accentColor)
                        textSize = 15.5f
                        setTypeface(null, Typeface.BOLD)
                        setPadding(0, dp(10), 0, dp(4))
                    }
                    applyInteractiveLinks(tv, parseInline(trimmed.removePrefix("### "), accentColor, onWikiLinkClick))
                    container.addView(tv)
                }

                trimmed.startsWith("## ") -> {
                    val tv = TextView(context).apply {
                        setTextColor(Color.WHITE)
                        textSize = 18.5f
                        setTypeface(null, Typeface.BOLD)
                        setPadding(0, dp(14), 0, dp(6))
                    }
                    applyInteractiveLinks(tv, parseInline(trimmed.removePrefix("## "), accentColor, onWikiLinkClick))
                    container.addView(tv)
                }

                trimmed.startsWith("# ") -> {
                    val tv = TextView(context).apply {
                        setTextColor(Color.WHITE)
                        textSize = 21f
                        setTypeface(null, Typeface.BOLD)
                        setPadding(0, dp(14), 0, dp(6))
                    }
                    applyInteractiveLinks(tv, parseInline(trimmed.removePrefix("# "), accentColor, onWikiLinkClick))
                    container.addView(tv)
                }

                trimmed.startsWith("- [ ] ") || trimmed.startsWith("- [x] ", ignoreCase = true) -> {
                    val isChecked = trimmed.startsWith("- [x] ", ignoreCase = true)
                    val rawBody = trimmed.substring(6)
                    val dueIso = DateHelper.extractDueDate(rawBody)
                    val cleanBody = DateHelper.stripDueDate(rawBody)

                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(48)
                        background = ThemeHelper.pill(context, ThemeHelper.BG_CARD, 14, ThemeHelper.BORDER_SUBTLE)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(7) }
                        setOnClickListener { v ->
                            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onToggleCheckbox(lineIndex, !isChecked)
                        }
                    }

                    val box = TextView(context).apply {
                        text = if (isChecked) "✓" else ""
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        textSize = 13.5f
                        setTypeface(null, Typeface.BOLD)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(7).toFloat()
                            if (isChecked) {
                                setColor(accentColor)
                            } else {
                                setColor(Color.TRANSPARENT)
                                setStroke(dp(2), Color.parseColor("#63636E"))
                            }
                        }
                        layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                            marginEnd = dp(12)
                        }
                    }

                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(context).apply {
                        text = parseInline(cleanBody, accentColor, null)
                        textSize = 15.5f
                        setTextColor(if (isChecked) ThemeHelper.TEXT_MUTED else ThemeHelper.TEXT_MAIN)
                        if (isChecked) {
                            paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                        }
                    })
                    val badgeLabel = DateHelper.formatDueBadge(dueIso)
                    if (badgeLabel != null) {
                        val (bgCol, txtCol) = if (isChecked) {
                            ThemeHelper.BG_CARD_ALT to ThemeHelper.TEXT_MUTED
                        } else {
                            ThemeHelper.dueBadgeColors(dueIso, accentColor)
                        }
                        col.addView(TextView(context).apply {
                            text = "📅 $badgeLabel"
                            textSize = 11.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(txtCol)
                            background = ThemeHelper.pill(context, bgCol, 8)
                            setPadding(dp(8), dp(2), dp(8), dp(2))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(4) }
                        })
                    }

                    row.addView(box)
                    row.addView(col)
                    container.addView(row)
                }

                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(dp(4), dp(3), 0, dp(3))
                    }
                    row.addView(TextView(context).apply {
                        text = "•"
                        setTextColor(accentColor)
                        textSize = 16f
                        setPadding(0, 0, dp(8), 0)
                    })
                    val tv = TextView(context).apply {
                        setTextColor(ThemeHelper.TEXT_MAIN)
                        textSize = 15.5f
                        setLineSpacing(dp(3).toFloat(), 1f)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    applyInteractiveLinks(tv, parseInline(trimmed.substring(2), accentColor, onWikiLinkClick))
                    row.addView(tv)
                    container.addView(row)
                }

                numberedMatch != null -> {
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(dp(4), dp(3), 0, dp(3))
                    }
                    row.addView(TextView(context).apply {
                        text = numberedMatch.groupValues[1]
                        setTextColor(accentColor)
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setPadding(0, 0, dp(8), 0)
                    })
                    val tv = TextView(context).apply {
                        setTextColor(ThemeHelper.TEXT_MAIN)
                        textSize = 15.5f
                        setLineSpacing(dp(3).toFloat(), 1f)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    applyInteractiveLinks(tv, parseInline(numberedMatch.groupValues[2], accentColor, onWikiLinkClick))
                    row.addView(tv)
                    container.addView(row)
                }

                trimmed.startsWith("> ") -> {
                    val quote = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        background = ThemeHelper.pill(context, ThemeHelper.BG_CARD, 12)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            topMargin = dp(4)
                            bottomMargin = dp(4)
                        }
                    }
                    quote.addView(TextView(context).apply {
                        background = ThemeHelper.pill(context, accentColor, 2)
                        layoutParams = LinearLayout.LayoutParams(dp(3), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                            marginEnd = dp(10)
                        }
                    })
                    val tv = TextView(context).apply {
                        setTextColor(ThemeHelper.TEXT_SEC)
                        textSize = 14.5f
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    applyInteractiveLinks(tv, parseInline(trimmed.removePrefix("> "), accentColor, onWikiLinkClick))
                    quote.addView(tv)
                    container.addView(quote)
                }

                trimmed == "---" || trimmed == "***" -> {
                    container.addView(TextView(context).apply {
                        setBackgroundColor(ThemeHelper.BORDER_SUBTLE)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(1)
                        ).apply {
                            topMargin = dp(10)
                            bottomMargin = dp(10)
                        }
                    })
                }

                else -> {
                    val tv = TextView(context).apply {
                        setTextColor(ThemeHelper.TEXT_MAIN)
                        textSize = 15.5f
                        setLineSpacing(dp(3).toFloat(), 1f)
                        setPadding(0, dp(3), 0, dp(3))
                    }
                    applyInteractiveLinks(tv, parseInline(trimmed, accentColor, onWikiLinkClick))
                    container.addView(tv)
                }
            }
            idx++
        }
    }

    private fun isTableRow(line: String): Boolean {
        return line.startsWith("|") && line.endsWith("|") && line.count { it == '|' } >= 2
    }

    private fun splitTableCells(line: String): List<String> {
        return line.removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
    }

    private fun renderTable(
        context: Context,
        container: LinearLayout,
        block: List<String>,
        accentColor: Int,
        onWikiLinkClick: (String) -> Unit
    ) {
        fun dp(v: Int) = ThemeHelper.dp(context, v)
        val rows = block.filterNot { TABLE_SEP_RE.matches(it) }.map { splitTableCells(it) }
        if (rows.isEmpty()) return

        val colCount = rows.maxOf { it.size }.coerceAtLeast(1)
        val wrapper = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            background = ThemeHelper.pill(context, ThemeHelper.BG_CARD, 14, ThemeHelper.BORDER_SUBTLE)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(8)
            }
        }

        val table = TableLayout(context)
        rows.forEachIndexed { rIdx, cells ->
            val isHeader = rIdx == 0
            val tr = TableRow(context).apply {
                val bgColor = when {
                    isHeader -> Color.parseColor("#23232D")
                    rIdx % 2 == 0 -> Color.parseColor("#1A1A21")
                    else -> ThemeHelper.BG_CARD
                }
                setBackgroundColor(bgColor)
            }
            for (c in 0 until colCount) {
                val raw = cells.getOrElse(c) { "" }
                val parsed = parseInline(raw, accentColor, onWikiLinkClick)
                val cellTv = TextView(context).apply {
                    text = parsed
                    setTextColor(if (isHeader) Color.WHITE else ThemeHelper.TEXT_MAIN)
                    textSize = 13.5f
                    if (isHeader) setTypeface(null, Typeface.BOLD)
                    maxWidth = dp(220)
                    setPadding(dp(12), dp(9), dp(12), dp(9))
                }
                if (parsed.getSpans(0, parsed.length, ClickableSpan::class.java).isNotEmpty()) {
                    cellTv.movementMethod = LinkMovementMethod.getInstance()
                    cellTv.highlightColor = Color.TRANSPARENT
                }
                tr.addView(cellTv)
            }
            table.addView(tr)
            if (rIdx < rows.lastIndex) {
                table.addView(View(context).apply {
                    setBackgroundColor(ThemeHelper.BORDER_SUBTLE)
                    layoutParams = TableLayout.LayoutParams(TableLayout.LayoutParams.MATCH_PARENT, dp(1))
                })
            }
        }
        wrapper.addView(table)
        container.addView(wrapper)
    }

    fun parseInline(
        input: String,
        accentColor: Int,
        onWikiLinkClick: ((String) -> Unit)?
    ): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        var i = 0
        val n = input.length
        while (i < n) {
            if (i + 1 < n && input[i] == '[' && input[i + 1] == '[') {
                val end = input.indexOf("]]", i + 2)
                if (end > i + 2) {
                    val inner = input.substring(i + 2, end)
                    val target = inner.substringBefore("|").trim()
                    val label = inner.substringAfter("|", target).trim()
                    val start = sb.length
                    sb.append(label)
                    if (onWikiLinkClick != null && target.isNotEmpty()) {
                        sb.setSpan(object : ClickableSpan() {
                            override fun onClick(widget: View) {
                                onWikiLinkClick(target)
                            }
                            override fun updateDrawState(ds: TextPaint) {
                                ds.color = accentColor
                                ds.isUnderlineText = true
                                ds.isFakeBoldText = true
                            }
                        }, start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    } else {
                        sb.setSpan(ForegroundColorSpan(accentColor), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    i = end + 2
                    continue
                }
            }
            if (i + 1 < n && input[i] == '*' && input[i + 1] == '*') {
                val end = input.indexOf("**", i + 2)
                if (end > i + 2) {
                    val start = sb.length
                    sb.append(input.substring(i + 2, end))
                    sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(Color.WHITE), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 2
                    continue
                }
            }
            if (i + 1 < n && input[i] == '~' && input[i + 1] == '~') {
                val end = input.indexOf("~~", i + 2)
                if (end > i + 2) {
                    val start = sb.length
                    sb.append(input.substring(i + 2, end))
                    sb.setSpan(StrikethroughSpan(), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(ThemeHelper.TEXT_MUTED), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 2
                    continue
                }
            }
            if (input[i] == '`') {
                val end = input.indexOf('`', i + 1)
                if (end > i + 1) {
                    val start = sb.length
                    sb.append(" ").append(input.substring(i + 1, end)).append(" ")
                    sb.setSpan(TypefaceSpan("monospace"), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(BackgroundColorSpan(Color.parseColor("#282832")), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(Color.parseColor("#FF9F0A")), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 1
                    continue
                }
            }
            if (input[i] == '*') {
                val end = input.indexOf('*', i + 1)
                if (end > i + 1) {
                    val start = sb.length
                    sb.append(input.substring(i + 1, end))
                    sb.setSpan(StyleSpan(Typeface.ITALIC), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 1
                    continue
                }
            }
            sb.append(input[i])
            i++
        }
        return sb
    }
}
