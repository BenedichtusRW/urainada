package id.web.bened.urainada.fx

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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
    private const val PUBLIC_SUBFOLDER = "UraiNada"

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
                        savedPathLabel = obj.optString("savedPathLabel", "Download/UraiNada"),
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
     * Saves the rendered/downloaded local file into public Download/UraiNada storage.
     * Uses Scoped Storage MediaStore.Downloads on Android 10+ (zero runtime storage permission needed)
     * and standard public Downloads + FileProvider on Android 9.
     */
    fun exportToPublicDownloads(
        context: Context,
        sourceFile: File,
        desiredFileName: String,
        mimeType: String
    ): Pair<String, String> {
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appCtx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, desiredFileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_SUBFOLDER"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gagal membuat file di Download/$PUBLIC_SUBFOLDER")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, 64 * 1024)
                    }
                } ?: throw IllegalStateException("Gagal menulis stream file unduhan")

                val done = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                return Pair(uri.toString(), "Download/$PUBLIC_SUBFOLDER")
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, PUBLIC_SUBFOLDER)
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
            return Pair(uri.toString(), "Download/$PUBLIC_SUBFOLDER")
        }
    }
}
