package com.smartnotes.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val changelog: String,
    val apkUrl: String?,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

object UpdateManager {

    fun currentVersionName(context: Context): String {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "7.0"
        } catch (_: Exception) {
            "5.0"
        }
    }

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteTag)
        val localParts = parseVersionParts(currentVersion)
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        return clean.split(".").map { part ->
            part.filter { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    fun checkLatestRelease(repo: String): ReleaseInfo {
        val cleanRepo = repo.trim().removePrefix("https://github.com/").trim('/')
        if (!cleanRepo.contains("/")) {
            throw IllegalStateException("Укажи репозиторий в формате логин/название")
        }
        val url = "https://api.github.com/repos/$cleanRepo/releases/latest"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SmartNotes-Android/7.0")
        }
        val text = try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
            if (code == 404) throw IllegalStateException("В репозитории $cleanRepo пока нет опубликованных релизов")
            if (code !in 200..299) throw IllegalStateException("GitHub вернул HTTP $code")
            body
        } finally {
            conn.disconnect()
        }

        val json = JSONObject(text)
        val tag = json.optString("tag_name", "").trim()
        val name = json.optString("name", tag).ifBlank { tag }
        val body = json.optString("body", "").trim().ifBlank { "Исправления и улучшения стабильности." }
        val htmlUrl = json.optString("html_url", "https://github.com/$cleanRepo/releases")

        var apkUrl: String? = null
        var apkSize = 0L
        val assets = json.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val assetName = a.optString("name", "")
                if (assetName.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = a.optString("browser_download_url", "").ifBlank { null }
                    apkSize = a.optLong("size", 0L)
                    break
                }
            }
        }
        return ReleaseInfo(tag, name, body, apkUrl, apkSize, htmlUrl)
    }

    fun downloadApk(
        context: Context,
        apkUrl: String,
        onProgress: (percent: Int) -> Unit
    ): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val outFile = File(dir, "SmartNotes-update.apk")

        val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "SmartNotes-Android/7.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Не удалось скачать APK (HTTP $code)")
            val total = conn.contentLengthLong
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var read = input.read(buf)
                    while (read >= 0) {
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 100))
                        }
                        read = input.read(buf)
                    }
                }
            }
            onProgress(100)
            return outFile
        } finally {
            conn.disconnect()
        }
    }

    fun installApk(activity: Activity, apkFile: File) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                activity,
                "Разреши установку обновлений для SmartNotes, затем нажми «Установить» ещё раз",
                Toast.LENGTH_LONG
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            activity.startActivity(intent)
            return
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                activity,
                "Не удалось запустить установку: ${e.message}. Возможно, установлена версия с другой подписью — сделай бэкап (Настройки → Резервная копия), удали приложение и поставь заново.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun showUpdateDialog(activity: Activity, release: ReleaseInfo) {
        val p = ThemeHelper.palette(activity)
        val accent = p.accent
        val accent2 = p.accent2
        val dp = { v: Int -> ThemeHelper.dp(activity, v) }
        val currentVer = currentVersionName(activity)

        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCanceledOnTouchOutside(true)
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.pill(activity, p.sheetBg, 28, p.border)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }

        // Gradient Hero Header
        val hero = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeHelper.gradientPill(activity, accent, accent2, 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        hero.addView(TextView(activity).apply {
            text = "🚀  НОВАЯ ВЕРСИЯ"
            setTextColor(Color.parseColor("#E6FFFFFF"))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
        })
        hero.addView(TextView(activity).apply {
            text = release.title
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(3))
        })
        val sizeMb = if (release.apkSizeBytes > 0L) {
            " · %.1f МБ".format(release.apkSizeBytes / (1024.0 * 1024.0))
        } else ""
        hero.addView(TextView(activity).apply {
            text = "Установлена v$currentVer  →  Доступна ${release.tagName}$sizeMb"
            setTextColor(Color.parseColor("#F0FFFFFF"))
            textSize = 12.5f
        })
        root.addView(hero)

        root.addView(TextView(activity).apply {
            text = "Что нового:"
            setTextColor(p.textSec)
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(2), 0, 0, dp(6))
        })

        val notesContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        MarkdownRenderer.renderInto(activity, notesContainer, release.changelog, accent, { _, _ -> }, { })
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(notesContainer)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (activity.resources.displayMetrics.heightPixels * 0.34f).toInt()
            ).apply { bottomMargin = dp(12) }
        }
        root.addView(scroll)

        val progressRow = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 0, 0, dp(10))
        }
        val progressLabel = TextView(activity).apply {
            text = "Загрузка APK… 0%"
            setTextColor(p.textSec)
            textSize = 12.5f
            setPadding(0, 0, 0, dp(4))
        }
        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(p.cardAlt)
        }
        progressRow.addView(progressLabel)
        progressRow.addView(progressBar)
        root.addView(progressRow)

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val laterBtn = TextView(activity).apply {
            text = "Позже"
            gravity = Gravity.CENTER
            textSize = 14.5f
            setTextColor(p.textSec)
            background = ThemeHelper.pill(activity, p.cardAlt, 14)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 0.9f).apply { marginEnd = dp(8) }
            setOnClickListener { dialog.dismiss() }
        }

        val executor = Executors.newSingleThreadExecutor()
        val handler = Handler(Looper.getMainLooper())
        var downloading = false
        var downloadedFile: File? = null

        val updateBtn = TextView(activity).apply {
            text = if (release.apkUrl != null) "⬇  Обновить сейчас" else "🌐  Открыть на GitHub"
            gravity = Gravity.CENTER
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = ThemeHelper.pill(activity, accent, 14)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1.4f)
        }
        updateBtn.setOnClickListener {
            val ready = downloadedFile
            if (ready != null && ready.exists()) {
                installApk(activity, ready)
                return@setOnClickListener
            }
            val url = release.apkUrl
            if (url == null) {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)))
                dialog.dismiss()
                return@setOnClickListener
            }
            if (downloading) return@setOnClickListener
            downloading = true
            progressRow.visibility = View.VISIBLE
            updateBtn.text = "Скачиваю…"
            updateBtn.alpha = 0.65f
            executor.execute {
                try {
                    val file = downloadApk(activity.applicationContext, url) { pct ->
                        handler.post {
                            progressBar.progress = pct
                            progressLabel.text = "Загрузка APK… $pct%"
                        }
                    }
                    handler.post {
                        downloading = false
                        downloadedFile = file
                        updateBtn.alpha = 1f
                        updateBtn.text = "📦  Установить"
                        progressLabel.text = "Готово! Запускаю установку…"
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            installApk(activity, file)
                        }
                    }
                } catch (e: Exception) {
                    handler.post {
                        downloading = false
                        updateBtn.alpha = 1f
                        updateBtn.text = "↻  Повторить"
                        progressLabel.setTextColor(p.danger)
                        progressLabel.text = "Ошибка: ${e.message}"
                    }
                }
            }
        }

        dialog.setOnDismissListener { executor.shutdownNow() }
        btnRow.addView(laterBtn)
        btnRow.addView(updateBtn)
        root.addView(btnRow)

        ThemeHelper.applyRipples(root, p.ripple)
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((activity.resources.displayMetrics.widthPixels * 0.92f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
