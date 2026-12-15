package com.smartnotes.app

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

object ThemeHelper {
    val BG_ROOT = Color.parseColor("#09090B")
    val BG_BAR = Color.parseColor("#111115")
    val BG_CARD = Color.parseColor("#16161A")
    val BG_CARD_ALT = Color.parseColor("#1F1F26")
    val BG_INPUT = Color.parseColor("#24242C")
    val BORDER_SUBTLE = Color.parseColor("#2A2A34")
    val TEXT_MAIN = Color.parseColor("#F5F5F7")
    val TEXT_SEC = Color.parseColor("#9898A6")
    val TEXT_MUTED = Color.parseColor("#63636E")
    val SUCCESS = Color.parseColor("#30D158")
    val WARNING = Color.parseColor("#FF9F0A")
    val DANGER = Color.parseColor("#FF453A")

    private val RIPPLE = Color.parseColor("#33FFFFFF")

    val accentChoices = listOf(
        "pink" to "Неон-розовый",
        "purple" to "Obsidian-фиолетовый",
        "cyan" to "Голубой",
        "orange" to "Янтарный",
        "green" to "Изумрудный"
    )

    val cardColorMarkers = listOf(
        "" to 0,
        "pink" to Color.parseColor("#FF2D55"),
        "purple" to Color.parseColor("#A855F7"),
        "cyan" to Color.parseColor("#32ADE6"),
        "orange" to Color.parseColor("#FF9F0A"),
        "green" to Color.parseColor("#30D158")
    )

    fun accentColor(key: String): Int = when (key) {
        "cyan" -> Color.parseColor("#32ADE6")
        "purple" -> Color.parseColor("#A855F7")
        "orange" -> Color.parseColor("#FF9F0A")
        "green" -> Color.parseColor("#30D158")
        else -> Color.parseColor("#FF2D55")
    }

    fun accentSecondary(key: String): Int = when (key) {
        "cyan" -> Color.parseColor("#0A84FF")
        "purple" -> Color.parseColor("#6366F1")
        "orange" -> Color.parseColor("#FF5E3A")
        "green" -> Color.parseColor("#10B981")
        else -> Color.parseColor("#AF52DE")
    }

    fun accentTintBg(key: String): Int = when (key) {
        "cyan" -> Color.parseColor("#132833")
        "purple" -> Color.parseColor("#241733")
        "orange" -> Color.parseColor("#302212")
        "green" -> Color.parseColor("#142B1C")
        else -> Color.parseColor("#2E151C")
    }

    fun cardMarkerColor(key: String): Int {
        return cardColorMarkers.firstOrNull { it.first == key }?.second ?: 0
    }

    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    fun applySystemInsets(activity: Activity, root: View) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        @Suppress("DEPRECATION")
        activity.window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        activity.window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(activity.window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val baseL = root.paddingLeft
        val baseT = root.paddingTop
        val baseR = root.paddingRight
        val baseB = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(
                baseL + bars.left,
                baseT + bars.top,
                baseR + bars.right,
                baseB + maxOf(bars.bottom, ime.bottom)
            )
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
    }

    fun applyRipples(view: View) {
        if (view.isClickable && view.foreground == null && view !is EditText) {
            val bg = view.background
            val mask: Drawable = ((bg as? GradientDrawable)?.constantState?.newDrawable()?.mutate() as? GradientDrawable)?.apply {
                setColor(Color.WHITE)
            } ?: GradientDrawable().apply {
                cornerRadius = dp(view.context, 12).toFloat()
                setColor(Color.WHITE)
            }
            view.foreground = RippleDrawable(ColorStateList.valueOf(RIPPLE), null, mask)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) applyRipples(view.getChildAt(i))
        }
    }

    fun autoRipples(root: View) {
        root.viewTreeObserver.addOnGlobalLayoutListener { applyRipples(root) }
    }

    fun iconButton(context: Context, icon: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = icon
        textSize = 18.5f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = pill(context, BG_CARD, 14, BORDER_SUBTLE)
        layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)).apply {
            marginStart = dp(context, 7)
        }
        setOnClickListener { onClick() }
    }

    fun dialogInput(context: Context, et: EditText): View = FrameLayout(context).apply {
        setPadding(dp(context, 20), dp(context, 8), dp(context, 20), 0)
        et.setTextColor(TEXT_MAIN)
        et.setHintTextColor(TEXT_MUTED)
        addView(et)
    }

    fun pill(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 16,
        strokeColor: Int = 0,
        strokeDp: Int = 1
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fillColor)
            if (strokeColor != 0) {
                setStroke(dp(context, strokeDp), strokeColor)
            }
        }
    }

    fun gradientPill(
        context: Context,
        startColor: Int,
        endColor: Int,
        radiusDp: Int = 18,
        strokeColor: Int = 0,
        strokeDp: Int = 1
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(startColor, endColor)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            if (strokeColor != 0) {
                setStroke(dp(context, strokeDp), strokeColor)
            }
        }
    }

    fun dueBadgeColors(dueIso: String?, accentColor: Int): Pair<Int, Int> {
        return when (DateHelper.bucketFor(dueIso)) {
            TaskBucket.OVERDUE -> Color.parseColor("#35171A") to DANGER
            TaskBucket.TODAY -> Color.parseColor("#2A1B3D") to accentColor
            TaskBucket.TOMORROW -> Color.parseColor("#302312") to WARNING
            TaskBucket.AFTER_TOMORROW -> Color.parseColor("#182834") to Color.parseColor("#32ADE6")
            else -> BG_CARD_ALT to TEXT_SEC
        }
    }
}
