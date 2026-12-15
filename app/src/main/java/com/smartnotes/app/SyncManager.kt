package com.smartnotes.app

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class SyncReport(
    val githubOk: Boolean = false,
    val localOk: Boolean = false,
    val error: String? = null
)

data class BulkSyncReport(
    val total: Int,
    val synced: Int,
    val failed: Int,
    val lastError: String? = null
)

data class PullObsidianReport(
    val imported: Int,
    val updated: Int,
    val skipped: Int
)

object SyncManager {

    fun syncNote(context: Context, settings: AppSettings, note: NoteItem): SyncReport {
        var githubOk = note.syncedGitHub
        var localOk = note.syncedLocal
        val errors = mutableListOf<String>()

        note.ensureFileName()

        if (settings.githubEnabled && settings.githubToken.isNotBlank() && settings.githubRepo.isNotBlank()) {
            try {
                pushToGitHub(settings, note)
                githubOk = true
            } catch (e: Exception) {
                errors.add("GitHub: ${e.message}")
            }
        }

        if (settings.localFolderUri.isNotBlank()) {
            try {
                saveToLocalFolder(context, settings.localFolderUri, note)
                localOk = true
            } catch (e: Exception) {
                errors.add("Папка: ${e.message}")
            }
        }

        return SyncReport(
            githubOk = githubOk,
            localOk = localOk,
            error = if (errors.isEmpty()) null else errors.joinToString("; ")
        )
    }

    fun syncAllNotes(
        context: Context,
        settings: AppSettings,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): BulkSyncReport {
        val hasTarget = (settings.githubEnabled && settings.githubToken.isNotBlank() && settings.githubRepo.isNotBlank()) ||
            settings.localFolderUri.isNotBlank()
        if (!hasTarget) {
            throw IllegalStateException("Сначала привяжи папку Obsidian или настрой GitHub")
        }
        val notes = NotesRepository.loadNotes(context)
        var ok = 0
        var failed = 0
        var lastErr: String? = null

        notes.forEachIndexed { index, note ->
            val report = syncNote(context, settings, note)
            if (report.error == null) {
                ok++
            } else {
                failed++
                lastErr = report.error
            }
            note.syncedGitHub = report.githubOk
            note.syncedLocal = report.localOk
            NotesRepository.upsertNote(context, note)
            onProgress?.invoke(index + 1, notes.size)
        }
        return BulkSyncReport(notes.size, ok, failed, lastErr)
    }

    fun pullFromLocalFolder(context: Context, folderUriStr: String): PullObsidianReport {
        if (folderUriStr.isBlank()) throw IllegalStateException("Сначала выбери локальную папку Obsidian")
        val treeUri = Uri.parse(folderUriStr)
        val rootDir = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("Нет доступа к выбранной папке")

        var imported = 0
        var updated = 0
        var skipped = 0

        val mdFiles = mutableListOf<DocumentFile>()
        fun collectMd(dir: DocumentFile, depth: Int) {
            if (depth > 2) return
            for (child in dir.listFiles()) {
                val n = child.name ?: continue
                if (n.startsWith(".")) continue
                if (child.isDirectory) {
                    collectMd(child, depth + 1)
                } else if (child.isFile && n.endsWith(".md", ignoreCase = true)) {
                    mdFiles.add(child)
                }
            }
        }
        collectMd(rootDir, 0)

        for (doc in mdFiles) {
            val name = doc.name ?: continue
            val content = try {
                ShareHelper.readFromUri(context, doc.uri)
            } catch (_: Exception) {
                skipped++
                continue
            }
            val fileMod = doc.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
            val (parsedTitle, parsedTags, parsedBody) = NotesRepository.parseMarkdownFile(name, content)
            val existing = NotesRepository.findNoteByFileName(context, name)
                ?: NotesRepository.findNoteByTitle(context, parsedTitle)

            if (existing == null) {
                NotesRepository.importMarkdown(context, name, content, fileMod)
                imported++
            } else if (!existing.isTrashed && fileMod > existing.updatedAt + 2000L && parsedBody != existing.markdown.trim()) {
                existing.title = parsedTitle
                existing.markdown = parsedBody
                if (parsedTags.isNotEmpty()) existing.tags = parsedTags
                existing.updatedAt = fileMod
                existing.fileName = name
                existing.syncedLocal = true
                NotesRepository.upsertNote(context, existing)
                updated++
            } else {
                skipped++
            }
        }
        return PullObsidianReport(imported, updated, skipped)
    }

    private fun pushToGitHub(settings: AppSettings, note: NoteItem) {
        val folder = settings.githubFolder.trim().trim('/')
        val fullPath = if (folder.isNotEmpty()) "$folder/${note.ensureFileName()}" else note.ensureFileName()
        val encodedPath = fullPath.split("/").joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
        val apiUrl = "https://api.github.com/repos/${settings.githubRepo.trim()}/contents/$encodedPath"

        var existingSha = ""
        val getConn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer ${settings.githubToken.trim()}")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SmartNotes-Android")
        }
        try {
            if (getConn.responseCode == 200) {
                val txt = BufferedReader(InputStreamReader(getConn.inputStream, Charsets.UTF_8)).use { it.readText() }
                existingSha = JSONObject(txt).optString("sha", "")
            }
        } finally {
            getConn.disconnect()
        }

        val contentBase64 = Base64.encodeToString(
            note.toObsidianMarkdown().toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

        val payload = JSONObject().apply {
            put("message", "Note: ${note.title}")
            put("content", contentBase64)
            if (existingSha.isNotBlank()) put("sha", existingSha)
        }

        val putConn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            connectTimeout = 20_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer ${settings.githubToken.trim()}")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SmartNotes-Android")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        try {
            OutputStreamWriter(putConn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = putConn.responseCode
            if (code !in 200..299) {
                val errText = putConn.errorStream?.let {
                    BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
                }.orEmpty()
                throw IllegalStateException("HTTP $code ${errText.take(120)}")
            }
        } finally {
            putConn.disconnect()
        }
    }

    private fun saveToLocalFolder(context: Context, folderUriStr: String, note: NoteItem) {
        val treeUri = Uri.parse(folderUriStr)
        val rootDir = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("Нет доступа к папке")
        val fileName = note.ensureFileName()
        val existing = rootDir.findFile(fileName)
        val targetFile = existing ?: rootDir.createFile("text/markdown", fileName)
            ?: throw IllegalStateException("Не удалось создать $fileName")
        context.contentResolver.openOutputStream(targetFile.uri, "wt")?.use { out ->
            out.write(note.toObsidianMarkdown().toByteArray(Charsets.UTF_8))
        } ?: throw IllegalStateException("Не удалось записать файл")
    }
}
