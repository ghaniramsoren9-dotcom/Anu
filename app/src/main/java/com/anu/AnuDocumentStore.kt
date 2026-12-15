package com.anu

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Persists uploaded originals outside the app's private preferences.
 *
 * When Anu has the existing MANAGE_EXTERNAL_STORAGE capability, files are saved
 * to the user-visible Documents/Anu folder. Without that capability we fall back
 * to the app's external Documents directory so uploads are still durable.
 */
object AnuDocumentStore {
    data class Record(
        val id: String,
        val name: String,
        val mimeType: String,
        val path: String,
        val size: Long,
        val timestampMillis: Long
    )

    private const val PREFS = "anu_documents"
    private const val KEY_RECORDS = "records"
    private const val MAX_FILE_BYTES = 250L * 1024L * 1024L

    @Synchronized
    fun persist(context: Context, uri: Uri): Result<Record> = runCatching {
        val resolver = context.contentResolver
        val name = displayName(context, uri)
        val mime = resolver.getType(uri).orEmpty().ifBlank { "application/octet-stream" }
        val size = runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
        if (size > MAX_FILE_BYTES) error("$name is larger than 250 MB.")

        val dir = if (android.os.Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "Anu")
        } else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir, "Anu")
        }
        if (!dir.exists() && !dir.mkdirs()) error("Could not create Anu document folder.")

        val safeName = sanitize(name)
        var target = File(dir, safeName)
        if (target.exists()) {
            target = File(dir, "${target.nameWithoutExtension}_${System.currentTimeMillis()}.${target.extension}")
        }

        resolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_FILE_BYTES) error("$name is larger than 250 MB.")
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
        } ?: error("Could not open document.")

        val record = Record(
            id = UUID.randomUUID().toString(),
            name = target.name,
            mimeType = mime,
            path = target.absolutePath,
            size = target.length(),
            timestampMillis = System.currentTimeMillis()
        )
        saveRecord(context, record)
        record
    }

    fun list(context: Context): List<Record> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val path = o.optString("path")
                    if (path.isBlank() || !File(path).exists()) continue
                    add(
                        Record(
                            id = o.optString("id"),
                            name = o.optString("name").ifBlank { File(path).name },
                            mimeType = o.optString("mimeType").ifBlank { "application/octet-stream" },
                            path = path,
                            size = o.optLong("size", File(path).length()),
                            timestampMillis = o.optLong("timestampMillis", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.timestampMillis }
        }.getOrDefault(emptyList())
    }

    fun delete(context: Context, record: Record) {
        runCatching { File(record.path).delete() }
        val remaining = list(context).filterNot { it.path == record.path }
        val array = JSONArray()
        remaining.forEach {
            array.put(JSONObject().apply {
                put("id", it.id)
                put("name", it.name)
                put("mimeType", it.mimeType)
                put("path", it.path)
                put("size", it.size)
                put("timestampMillis", it.timestampMillis)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECORDS, array.toString())
            .apply()
    }

    private fun saveRecord(context: Context, record: Record) {
        val records = list(context).filterNot { it.path == record.path }.toMutableList()
        records.add(0, record)
        val array = JSONArray()
        records.take(100).forEach {
            array.put(JSONObject().apply {
                put("id", it.id)
                put("name", it.name)
                put("mimeType", it.mimeType)
                put("path", it.path)
                put("size", it.size)
                put("timestampMillis", it.timestampMillis)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECORDS, array.toString())
            .apply()
    }

    private fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else uri.lastPathSegment.orEmpty()
        } ?: uri.lastPathSegment.orEmpty()
    }.getOrDefault("document")

    private fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim()
        return cleaned.ifBlank { "document_${System.currentTimeMillis()}" }.take(240)
    }
}
