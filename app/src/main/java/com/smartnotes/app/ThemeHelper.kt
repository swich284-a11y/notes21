package com.smartnotes.app

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

data class ThemePalette(
    val themeKey: String,
    val isLight: Boolean,
    val bgTop: Int,
    val bgMid: Int,
    val bgBottom: Int,
    val card: Int,
    val cardAlt: Int,
    val input: Int,
    val dockBg: Int,
    val barBg: Int,
    val border: Int,
    val textMain: Int,
    val textSec: Int,
    val textMuted: Int,
    val accent: Int,
    val accent2: Int,
    val accentSoftBg: Int,
    val onAccent: Int,
    val sheetBg: Int,
    val undoBg: Int,
    val undoText: Int,
    val danger: Int,
    val dangerBg: Int,
    val success: Int,
    val successBg: Int,
    val warning: Int,
    val ripple: Int,
    val codeBg: Int,
    val codeText: Int
)

object ThemeHelper {
    const val THEME_CREAM = "cream"
    const val THEME_GLASS = "glass"
    const val THEME_OBSIDIAN = "obsidian"

    // Legacy static constants preserved for widgets & fallback references
    val BG_ROOT = Color.parseColor("#161312")
    val BG_BAR = Color.parseColor("#141110")
    val BG_CARD = Color.parseColor("#231E1C")
    val BG_CARD_ALT = Color.parseColor("#2E2825")
    val BG_INPUT = Color.parseColor("#2A2422")
    val BORDER_SUBTLE = Color.parseColor("#33FFFFFF")
    val TEXT_MAIN = Color.parseColor("#F7F3EE")
    val TEXT_SEC = Color.parseColor("#C4B9B0")
    val TEXT_MUTED = Color.parseColor("#8C8078")
    val SUCCESS = Color.parseColor("#34C759")
    val WARNING = Color.parseColor("#E89A3C")
    val DANGER = Color.parseColor("#E5534B")

    val uiThemes = listOf(
        Triple(THEME_CREAM, "Тёплый крем", "Пастельный светлый"),
        Triple(THEME_GLASS, "Тёплое стекло", "Атмосферный тёмный"),
        Triple(THEME_OBSIDIAN, "Obsidian", "Строгий графит")
    )

    val accentChoices = listOf(
        "orange" to "Тёплый янтарь",
        "purple" to "Лаванда",
        "pink" to "Коралл",
        "green" to "Шалфей",
        "cyan" to "Небо"
    )

    val cardColorMarkers = listOf(
        "" to 0,
        "orange" to Color.parseColor("#E8B95A"),
        "green" to Color.parseColor("#78B884"),
        "pink" to Color.parseColor("#E89282"),
        "purple" to Color.parseColor("#A78BFA"),
        "cyan" to Color.parseColor("#6AB0D8")
    )

    fun accentColor(key: String): Int = when (key) {
        "cyan" -> Color.parseColor("#2E8BC0")
        "purple" -> Color.parseColor("#8B63E6")
        "orange" -> Color.parseColor("#D47837")
        "green" -> Color.parseColor("#3E9B67")
        else -> Color.parseColor("#DF586F")
    }

    fun accentSecondary(key: String): Int = when (key) {
        "cyan" -> Color.parseColor("#54A8D8")
        "purple" -> Color.parseColor("#B07CF2")
        "orange" -> Color.parseColor("#E8A458")
        "green" -> Color.parseColor("#65B883")
        else -> Color.parseColor("#EE8472")
    }

    fun accentTintBg(key: String): Int = when (key) {
        "cyan" -> Color.parseColor("#182A36")
        "purple" -> Color.parseColor("#271D38")
        "orange" -> Color.parseColor("#332316")
        "green" -> Color.parseColor("#182E22")
        else -> Color.parseColor("#331B20")
    }

    fun cardMarkerColor(key: String): Int {
        return cardColorMarkers.firstOrNull { it.first == key }?.second ?: 0
    }

    fun noteCardSurface(p: ThemePalette, colorTag: String): Pair<Int, Int> {
        if (p.isLight) {
            return when (colorTag) {
                "orange" -> Color.parseColor("#FDF1CE") to Color.parseColor("#EFE0B2")
                "green" -> Color.parseColor("#E6F2E4") to Color.parseColor("#D2E5CF")
                "pink" -> Color.parseColor("#FCE8E2") to Color.parseColor("#EED4CC")
                "purple" -> Color.parseColor("#F0E9FB") to Color.parseColor("#DFD4F2")
                "cyan" -> Color.parseColor("#E3F0F8") to Color.parseColor("#CDE1EE")
                else -> p.card to p.border
            }
        }
        return if (p.themeKey == THEME_GLASS) {
            when (colorTag) {
                "orange" -> Color.parseColor("#382B20") to Color.parseColor("#55E8B95A")
                "green" -> Color.parseColor("#1F2F26") to Color.parseColor("#4D78B884")
                "pink" -> Color.parseColor("#382324") to Color.parseColor("#4DE89282")
                "purple" -> Color.parseColor("#2B2238") to Color.parseColor("#4DA78BFA")
                "cyan" -> Color.parseColor("#1D2C36") to Color.parseColor("#4D6AB0D8")
                else -> p.card to p.border
            }
        } else {
            when (colorTag) {
                "orange" -> Color.parseColor("#241D15") to Color.parseColor("#44E8B95A")
                "green" -> Color.parseColor("#15231B") to Color.parseColor("#4478B884")
                "pink" -> Color.parseColor("#26171B") to Color.parseColor("#44E89282")
                "purple" -> Color.parseColor("#1E182B") to Color.parseColor("#44A78BFA")
                "cyan" -> Color.parseColor("#15212B") to Color.parseColor("#446AB0D8")
                else -> p.card to p.border
            }
        }
    }

    fun palette(context: Context): ThemePalette {
        val s = NotesRepository.loadSettings(context)
        return paletteFor(s.uiTheme, s.accentColor)
    }

    fun paletteFor(themeKey: String, accentKey: String): ThemePalette {
        val acc = accentColor(accentKey)
        val acc2 = accentSecondary(accentKey)
        return when (themeKey) {
            THEME_GLASS -> ThemePalette(
                themeKey = THEME_GLASS,
                isLight = false,
                bgTop = Color.parseColor("#2D231E"),
                bgMid = Color.parseColor("#1B1615"),
                bgBottom = Color.parseColor("#121010"),
                card = Color.parseColor("#26201E"),
                cardAlt = Color.parseColor("#332B28"),
                input = Color.parseColor("#2E2724"),
                dockBg = Color.parseColor("#F0241E1C"),
                barBg = Color.parseColor("#171312"),
                border = Color.parseColor("#2EFFFFFF"),
                textMain = Color.parseColor("#FAF6F1"),
                textSec = Color.parseColor("#C7BCB3"),
                textMuted = Color.parseColor("#91857C"),
                accent = acc,
                accent2 = acc2,
                accentSoftBg = accentTintBg(accentKey),
                onAccent = Color.WHITE,
                sheetBg = Color.parseColor("#211C1A"),
                undoBg = Color.parseColor("#352E2A"),
                undoText = Color.parseColor("#FAF6F1"),
                danger = Color.parseColor("#FF6B63"),
                dangerBg = Color.parseColor("#3A1E1E"),
                success = Color.parseColor("#4AD67D"),
                successBg = Color.parseColor("#1B3124"),
                warning = Color.parseColor("#F2A94B"),
                ripple = Color.parseColor("#2EFFFFFF"),
                codeBg = Color.parseColor("#362E2B"),
                codeText = Color.parseColor("#F5B76E")
            )

            THEME_OBSIDIAN -> ThemePalette(
                themeKey = THEME_OBSIDIAN,
                isLight = false,
                bgTop = Color.parseColor("#0C0C10"),
                bgMid = Color.parseColor("#0A0A0D"),
                bgBottom = Color.parseColor("#08080A"),
                card = Color.parseColor("#16161C"),
                cardAlt = Color.parseColor("#202029"),
                input = Color.parseColor("#1E1E26"),
                dockBg = Color.parseColor("#F217171D"),
                barBg = Color.parseColor("#101014"),
                border = Color.parseColor("#292935"),
                textMain = Color.parseColor("#F5F5F7"),
                textSec = Color.parseColor("#9B9BA8"),
                textMuted = Color.parseColor("#656572"),
                accent = acc,
                accent2 = acc2,
                accentSoftBg = accentTintBg(accentKey),
                onAccent = Color.WHITE,
                sheetBg = Color.parseColor("#18181F"),
                undoBg = Color.parseColor("#2B2B35"),
                undoText = Color.parseColor("#F5F5F7"),
                danger = Color.parseColor("#FF5C54"),
                dangerBg = Color.parseColor("#33181A"),
                success = Color.parseColor("#34D36A"),
                successBg = Color.parseColor("#142B1D"),
                warning = Color.parseColor("#FFA633"),
                ripple = Color.parseColor("#2EFFFFFF"),
                codeBg = Color.parseColor("#272733"),
                codeText = Color.parseColor("#FFAD47")
            )

            else -> {
                val lightSoftBg = when (accentKey) {
                    "cyan" -> Color.parseColor("#E3F1FA")
                    "purple" -> Color.parseColor("#EFE8FC")
                    "orange" -> Color.parseColor("#FBF0DC")
                    "green" -> Color.parseColor("#E4F3E7")
                    else -> Color.parseColor("#FCEAE7")
                }
                ThemePalette(
                    themeKey = THEME_CREAM,
                    isLight = true,
                    bgTop = Color.parseColor("#FAF6EE"),
                    bgMid = Color.parseColor("#F6F0E6"),
                    bgBottom = Color.parseColor("#F1E9DC"),
                    card = Color.parseColor("#FFFDF9"),
                    cardAlt = Color.parseColor("#F1EAE0"),
                    input = Color.parseColor("#EFE8DD"),
                    dockBg = Color.parseColor("#F7FFFDF9"),
                    barBg = Color.parseColor("#F7F2E9"),
                    border = Color.parseColor("#E7DEC9"),
                    textMain = Color.parseColor("#1F1B16"),
                    textSec = Color.parseColor("#6E655A"),
                    textMuted = Color.parseColor("#9C9184"),
                    accent = acc,
                    accent2 = acc2,
                    accentSoftBg = lightSoftBg,
                    onAccent = Color.WHITE,
                    sheetBg = Color.parseColor("#FFFDF9"),
                    undoBg = Color.parseColor("#26211C"),
                    undoText = Color.parseColor("#FAF6EE"),
                    danger = Color.parseColor("#D1433C"),
                    dangerBg = Color.parseColor("#FCEAE8"),
                    success = Color.parseColor("#2B8A52"),
                    successBg = Color.parseColor("#E4F3E8"),
                    warning = Color.parseColor("#C77B1E"),
                    ripple = Color.parseColor("#1A000000"),
                    codeBg = Color.parseColor("#EFE7DA"),
                    codeText = Color.parseColor("#9C521C")
                )
            }
        }
    }

    fun nextThemeKey(current: String): String = when (current) {
        THEME_CREAM -> THEME_GLASS
        THEME_GLASS -> THEME_OBSIDIAN
        else -> THEME_CREAM
    }

    fun themeDisplayName(key: String): String =
        uiThemes.firstOrNull { it.first == key }?.second ?: "Тёплый крем"

    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    fun applyRootBackground(view: View, p: ThemePalette) {
        view.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(p.bgTop, p.bgMid, p.bgBottom)
        )
    }

    fun applySystemInsets(activity: Activity, root: View, p: ThemePalette = palette(activity)) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        @Suppress("DEPRECATION")
        activity.window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        activity.window.navigationBarColor = Color.TRANSPARENT
        updateSystemBarIcons(activity, root, p)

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

    fun updateSystemBarIcons(activity: Activity, root: View, p: ThemePalette) {
        WindowInsetsControllerCompat(activity.window, root).apply {
            isAppearanceLightStatusBars = p.isLight
            isAppearanceLightNavigationBars = p.isLight
        }
    }

    fun dialogBuilder(context: Context): AlertDialog.Builder {
        val p = palette(context)
        val styleRes = if (p.isLight) R.style.Theme_SmartNotes_Dialog_Light else R.style.Theme_SmartNotes_Dialog_Dark
        return AlertDialog.Builder(ContextThemeWrapper(context, styleRes))
    }

    fun applyRipples(view: View, rippleColor: Int = Color.parseColor("#24FFFFFF")) {
        if (view.isClickable && view.foreground == null && view !is EditText) {
            val bg = view.background
            val mask: Drawable = ((bg as? GradientDrawable)?.constantState?.newDrawable()?.mutate() as? GradientDrawable)?.apply {
                setColor(Color.WHITE)
            } ?: GradientDrawable().apply {
                cornerRadius = dp(view.context, 14).toFloat()
                setColor(Color.WHITE)
            }
            view.foreground = RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) applyRipples(view.getChildAt(i), rippleColor)
        }
    }

    fun autoRipples(root: View) {
        root.viewTreeObserver.addOnGlobalLayoutListener {
            val p = palette(root.context)
            applyRipples(root, p.ripple)
        }
    }

    fun vectorIcon(
        context: Context,
        @DrawableRes resId: Int,
        tintColor: Int,
        sizeDp: Int = 20
    ): ImageView = ImageView(context).apply {
        setImageResource(resId)
        setColorFilter(tintColor)
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
    }

    fun vectorIconButton(
        context: Context,
        @DrawableRes resId: Int,
        p: ThemePalette,
        sizeDp: Int = 42,
        iconSizeDp: Int = 20,
        fillColor: Int = p.card,
        strokeColor: Int = p.border,
        iconTint: Int = p.textMain,
        radiusDp: Int = 21,
        onClick: () -> Unit
    ): FrameLayout = FrameLayout(context).apply {
        background = pill(context, fillColor, radiusDp, strokeColor)
        isClickable = true
        elevation = if (p.isLight) dp(context, 1).toFloat() else 0f
        layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
        addView(ImageView(context).apply {
            setImageResource(resId)
            setColorFilter(iconTint)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                dp(context, iconSizeDp),
                dp(context, iconSizeDp),
                Gravity.CENTER
            )
        })
        setOnClickListener { onClick() }
    }

    fun iconButton(context: Context, icon: String, onClick: () -> Unit): TextView {
        val p = palette(context)
        return TextView(context).apply {
            text = icon
            textSize = 18.5f
            gravity = Gravity.CENTER
            setTextColor(p.textMain)
            background = pill(context, p.card, 16, p.border)
            layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)).apply {
                marginStart = dp(context, 7)
            }
            setOnClickListener { onClick() }
        }
    }

    fun dialogInput(context: Context, et: EditText): View {
        val p = palette(context)
        return FrameLayout(context).apply {
            setPadding(dp(context, 20), dp(context, 8), dp(context, 20), 0)
            et.setTextColor(p.textMain)
            et.setHintTextColor(p.textMuted)
            addView(et)
        }
    }

    fun pill(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 18,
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
        radiusDp: Int = 22,
        strokeColor: Int = 0,
        strokeDp: Int = 1
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(startColor, endColor)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setStroke(if (strokeColor != 0) dp(context, strokeDp) else 0, strokeColor)
        }
    }

    fun dueBadgeColors(dueIso: String?, p: ThemePalette): Pair<Int, Int> {
        return when (DateHelper.bucketFor(dueIso)) {
            TaskBucket.OVERDUE -> p.dangerBg to p.danger
            TaskBucket.TODAY -> p.accentSoftBg to p.accent
            TaskBucket.TOMORROW -> (if (p.isLight) Color.parseColor("#FBF0DB") else Color.parseColor("#352715")) to p.warning
            TaskBucket.AFTER_TOMORROW -> (if (p.isLight) Color.parseColor("#E3F0F8") else Color.parseColor("#1A2C38")) to Color.parseColor("#2E8BC0")
            else -> p.cardAlt to p.textSec
        }
    }
}
