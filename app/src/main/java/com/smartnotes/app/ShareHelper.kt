package com.smartnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ShareHelper {

    fun safeFileName(title: String): String {
        return title
            .replace(Regex("[\\\\/:*?\"<>|#\\[\\]^]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(55)
            .ifBlank { "Заметка" }
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
    }

    fun shareAsText(context: Context, note: NoteItem) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, note.title)
            putExtra(Intent.EXTRA_TEXT, note.toShareText())
        }
        context.startActivity(Intent.createChooser(intent, "Отправить заметку"))
    }

    fun shareManyAsText(context: Context, notes: List<NoteItem>) {
        val joined = notes.joinToString("\n\n━━━━━━━━━━━━━━\n\n") { it.toShareText() }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SmartNotes (${notes.size})")
            putExtra(Intent.EXTRA_TEXT, joined)
        }
        context.startActivity(Intent.createChooser(intent, "Отправить все заметки"))
    }

    fun shareAsMarkdownFile(context: Context, note: NoteItem) {
        shareTempFile(
            context = context,
            fileName = safeFileName(note.title) + ".md",
            content = note.toObsidianMarkdown(),
            mimeType = "text/markdown",
            chooserTitle = "Отправить файл .md"
        )
    }

    fun shareBackupJsonFile(context: Context, json: String) {
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        shareTempFile(
            context = context,
            fileName = "SmartNotes-backup-$stamp.json",
            content = json,
            mimeType = "application/json",
            chooserTitle = "Отправить резервную копию"
        )
    }

    private fun shareTempFile(
        context: Context,
        fileName: String,
        content: String,
        mimeType: String,
        chooserTitle: String
    ) {
        try {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            dir.listFiles()?.forEach { old ->
                if (System.currentTimeMillis() - old.lastModified() > 3600_000L) old.delete()
            }
            val file = File(dir, fileName)
            file.writeText(content, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                clipData = ClipData.newRawUri(fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, chooserTitle))
        } catch (e: Exception) {
            Toast.makeText(context, "Не удалось отправить файл: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun writeToUri(context: Context, uri: Uri, content: String) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        } ?: throw IllegalStateException("Не удалось открыть файл для записи")
    }

    fun readFromUri(context: Context, uri: Uri): String {
        return context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: throw IllegalStateException("Не удалось прочитать файл")
    }

    fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Импорт.md" } ?: "Импорт.md"
    }
}
