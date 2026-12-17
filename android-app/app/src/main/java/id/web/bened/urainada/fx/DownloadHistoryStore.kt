package id.web.bened.urainada.fx

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object DownloadHistoryStore {

    private const val PREFS_NAME = "urainada_download_history_v1"
    private const val KEY_RECORDS = "records_json"
    private const val MAX_RECORDS = 100
    const val DEFAULT_LOCATION = "Download/UraiNada"
    const val LOCATION_AUTO = "Auto"
    const val LOCATION_DOWNLOAD_ROOT = "Download"

    fun sanitizeLocation(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.equals(LOCATION_AUTO, ignoreCase = true)) return LOCATION_AUTO
        if (trimmed.equals(LOCATION_DOWNLOAD_ROOT, ignoreCase = true)) return LOCATION_DOWNLOAD_ROOT
        val sub = trimmed.removePrefix("Download/").removePrefix("Download").trim('/')
            .replace(Regex("[\\\\:*?\"<>|\\r\\n\\t]+"), "")
            .replace("..", "")
            .trim()
        return if (sub.isEmpty()) DEFAULT_LOCATION else "Download/$sub"
    }

    fun displayLocationLabel(raw: String?): String {
        val clean = sanitizeLocation(raw)
        return when (clean) {
            LOCATION_AUTO -> "Otomatis (Music & Movies)"
            LOCATION_DOWNLOAD_ROOT -> "Download (Utama)"
            else -> clean
        }
    }

    fun openDownloadFolder(context: Context, locationRaw: String? = null) {
        val rawTrim = locationRaw?.trim().orEmpty()
            .replace(Regex("[\\\\:*?\"<>|\\r\\n\\t]+"), "")
            .replace("..", "")
            .trim('/')
        val relPath = when {
            rawTrim.startsWith("Music/", ignoreCase = true) || rawTrim.equals("Music", ignoreCase = true) -> rawTrim
            rawTrim.startsWith("Movies/", ignoreCase = true) || rawTrim.equals("Movies", ignoreCase = true) -> rawTrim
            else -> {
                val cleanLoc = sanitizeLocation(locationRaw ?: FxRepository.getState().downloadLocation)
                if (cleanLoc == LOCATION_AUTO) "Music/UraiNada" else cleanLoc
            }
        }

        // 1. Try opening the exact directory directly in Android Files (DocumentsUI)
        val docUri = Uri.parse(
            "content://com.android.externalstorage.documents/document/primary%3A${Uri.encode(relPath)}"
        )
        val directIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val openedDirect = runCatching {
            context.startActivity(directIntent)
            true
        }.getOrDefault(false)
        if (openedDirect) return

        // 2. Reliable universal fallback: system Downloads manager (works on XOS, MIUI, OneUI, Pixel)
        val openedDownloads = runCatching {
            context.startActivity(
                Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            true
        }.getOrDefault(false)
        if (openedDownloads) return

        // 3. Final fallback: File browser tree or helpful path toast
        val openedTree = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            true
        }.getOrDefault(false)
        if (!openedTree) {
            Toast.makeText(context, "Lokasi file: Penyimpanan Internal/$relPath", Toast.LENGTH_LONG).show()
        }
    }

    @Synchronized
    fun getAll(context: Context): List<DownloadRecord> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RECORDS, null) ?: return emptyList()

        val result = ArrayList<DownloadRecord>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result.add(
                    DownloadRecord(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        sourceUrl = obj.optString("sourceUrl"),
                        fileName = obj.optString("fileName"),
                        formatBadge = obj.optString("formatBadge"),
                        fxSummary = obj.optString("fxSummary"),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        savedPathLabel = obj.optString("savedPathLabel", DEFAULT_LOCATION),
                        contentUri = obj.optString("contentUri"),
                        mimeType = obj.optString("mimeType", "application/octet-stream"),
                        timestampMs = obj.optLong("timestampMs", 0L)
                    )
                )
            }
        }
        return result
    }

    @Synchronized
    fun addRecord(context: Context, record: DownloadRecord) {
        val current = getAll(context).toMutableList()
        current.removeAll { it.id == record.id }
        current.add(0, record)
        val trimmed = if (current.size > MAX_RECORDS) current.subList(0, MAX_RECORDS) else current
        saveList(context, trimmed)
    }

    @Synchronized
    fun removeRecord(context: Context, id: String, deleteUnderlyingFile: Boolean) {
        val current = getAll(context).toMutableList()
        val target = current.firstOrNull { it.id == id }
        if (deleteUnderlyingFile && target != null && target.contentUri.isNotBlank()) {
            runCatching {
                val uri = Uri.parse(target.contentUri)
                if (uri.scheme == "content") {
                    context.contentResolver.delete(uri, null, null)
                }
            }
        }
        current.removeAll { it.id == id }
        saveList(context, current)
    }

    @Synchronized
    fun clearHistory(context: Context) {
        saveList(context, emptyList())
    }

    private fun saveList(context: Context, list: List<DownloadRecord>) {
        val arr = JSONArray()
        for (r in list) {
            val obj = JSONObject().apply {
                put("id", r.id)
                put("title", r.title)
                put("sourceUrl", r.sourceUrl)
                put("fileName", r.fileName)
                put("formatBadge", r.formatBadge)
                put("fxSummary", r.fxSummary)
                put("sizeBytes", r.sizeBytes)
                put("savedPathLabel", r.savedPathLabel)
                put("contentUri", r.contentUri)
                put("mimeType", r.mimeType)
                put("timestampMs", r.timestampMs)
            }
            arr.put(obj)
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECORDS, arr.toString())
            .apply()
    }

    /**
     * Saves the rendered/downloaded local file into the user-configured public folder
     * (Download/UraiNada, Download, Download/<Custom>, or Auto -> Music/UraiNada & Movies/UraiNada).
     * 100% Scoped-Storage safe on Android 10-15 and FileProvider-safe on Android 9.
     */
    fun exportToPublicDownloads(
        context: Context,
        sourceFile: File,
        desiredFileName: String,
        mimeType: String
    ): Pair<String, String> {
        val appCtx = context.applicationContext
        val prefLoc = sanitizeLocation(FxRepository.getState().downloadLocation)
        val isAudio = mimeType.startsWith("audio/", ignoreCase = true)
        val isVideo = mimeType.startsWith("video/", ignoreCase = true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appCtx.contentResolver
            val (collectionUri, relPath, label) = when {
                prefLoc == LOCATION_AUTO && isAudio -> Triple(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_MUSIC}/UraiNada",
                    "Music/UraiNada"
                )
                prefLoc == LOCATION_AUTO && isVideo -> Triple(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_MOVIES}/UraiNada",
                    "Movies/UraiNada"
                )
                prefLoc == LOCATION_DOWNLOAD_ROOT -> Triple(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    Environment.DIRECTORY_DOWNLOADS,
                    "Download"
                )
                else -> {
                    val sub = prefLoc.removePrefix("Download/").ifBlank { "UraiNada" }
                    Triple(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        "${Environment.DIRECTORY_DOWNLOADS}/$sub",
                        "Download/$sub"
                    )
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, desiredFileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collectionUri, values)
                ?: throw IllegalStateException("Gagal membuat file di $label")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, 64 * 1024)
                    }
                } ?: throw IllegalStateException("Gagal menulis stream file unduhan")

                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                return Pair(uri.toString(), label)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val legacyTarget = when {
                prefLoc == LOCATION_AUTO && isAudio -> Triple(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    "UraiNada",
                    "Music/UraiNada"
                )
                prefLoc == LOCATION_AUTO && isVideo -> Triple(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "UraiNada",
                    "Movies/UraiNada"
                )
                prefLoc == LOCATION_DOWNLOAD_ROOT -> Triple(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "",
                    "Download"
                )
                else -> {
                    val s = prefLoc.removePrefix("Download/").ifBlank { "UraiNada" }
                    Triple(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        s,
                        "Download/$s"
                    )
                }
            }
            val (baseDir, sub, label) = legacyTarget
            val targetDir = if (sub.isEmpty()) baseDir else File(baseDir, sub)
            if (!targetDir.exists()) targetDir.mkdirs()

            var destFile = File(targetDir, desiredFileName)
            if (destFile.exists()) {
                val dot = desiredFileName.lastIndexOf('.')
                val base = if (dot > 0) desiredFileName.substring(0, dot) else desiredFileName
                val ext = if (dot > 0) desiredFileName.substring(dot) else ""
                var idx = 1
                while (destFile.exists()) {
                    destFile = File(targetDir, "${base}_$idx$ext")
                    idx++
                }
            }
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { out ->
                    input.copyTo(out, 64 * 1024)
                }
            }
            MediaScannerConnection.scanFile(
                appCtx,
                arrayOf(destFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            val uri = FileProvider.getUriForFile(
                appCtx,
                "${appCtx.packageName}.fileprovider",
                destFile
            )
            return Pair(uri.toString(), label)
        }
    }
}
