package com.ghaniram.zoya

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/** Reads chat attachments into a form Anu can actually process instead of only sending filenames. */
object AnuAttachmentProcessor {
    data class Payload(val uri: Uri, val name: String, val mimeType: String, val bytes: ByteArray? = null, val text: String? = null)
    private const val MAX_FILE_BYTES = 250L * 1024L * 1024L
    private const val MAX_TEXT_CHARS = 180_000
    private const val MAX_INLINE_BYTES = 18L * 1024L * 1024L

    fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else uri.lastPathSegment.orEmpty()
        } ?: uri.lastPathSegment.orEmpty()
    }.getOrDefault("attachment")

    fun read(context: Context, uri: Uri): Result<Payload> = runCatching {
        val name = displayName(context, uri)
        val mime = context.contentResolver.getType(uri).orEmpty().ifBlank { guessMime(name) }
        val size = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
        if (size > MAX_FILE_BYTES) error("$name is larger than 250 MB.")
        when {
            mime.startsWith("image/") -> Payload(uri, name, mime, bytes = imageAsJpeg(context, uri))
            mime.startsWith("video/") -> Payload(uri, name, mime, bytes = extractVideoFrame(context, uri))
            mime == "application/pdf" || name.endsWith(".pdf", true) -> Payload(uri, name, mime, text = readPdf(context, uri))
            name.endsWith(".docx", true) || name.endsWith(".pptx", true) || name.endsWith(".xlsx", true) -> Payload(uri, name, mime, text = readOffice(context, uri))
            mime.startsWith("text/") || mime == "application/json" || mime == "application/xml" || name.endsWith(".csv", true) || name.endsWith(".md", true) -> Payload(uri, name, mime, text = readText(context, uri))
            else -> Payload(uri, name, mime)
        }
    }

    private fun imageAsJpeg(context: Context, uri: Uri): ByteArray {
        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: error("Could not decode image.")
        val bytes = ByteArrayOutputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out); out.toByteArray() }
        bitmap.recycle()
        if (bytes.size > MAX_INLINE_BYTES) error("Image is too large to send to Gemini.")
        return bytes
    }

    private fun readText(context: Context, uri: Uri): String = buildString {
        context.contentResolver.openInputStream(uri)?.use { input -> BufferedReader(InputStreamReader(input, Charsets.UTF_8)).forEachLine { if (length < MAX_TEXT_CHARS) appendLine(it) } }
            ?: error("Could not open document.")
    }.take(MAX_TEXT_CHARS)

    private fun readOffice(context: Context, uri: Uri): String = buildString {
        context.contentResolver.openInputStream(uri)?.use { input -> ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && length < MAX_TEXT_CHARS) {
                val n = entry.name.lowercase()
                if (!entry.isDirectory && n.endsWith(".xml")) {
                    val raw = zip.readBytes().toString(Charsets.UTF_8)
                    val cleaned = raw.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
                    if (cleaned.isNotBlank()) appendLine(cleaned)
                }
                zip.closeEntry(); entry = zip.nextEntry
            }
        } } ?: error("Could not open Office document.")
    }.take(MAX_TEXT_CHARS)

    private fun readPdf(context: Context, uri: Uri): String {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
        context.contentResolver.openInputStream(uri)?.use { input ->
            val document = com.tom_roush.pdfbox.pdmodel.PDDocument.load(input)
            document.use { return com.tom_roush.pdfbox.text.PDFTextStripper().getText(it).take(MAX_TEXT_CHARS) }
        }
        error("Could not open PDF.")
    }

    private fun extractVideoFrame(context: Context, uri: Uri): ByteArray {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val bitmap = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: retriever.getFrameAtTime() ?: error("Could not read a frame from this video.")
            return ByteArrayOutputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out); bitmap.recycle(); out.toByteArray() }
        } finally { runCatching { retriever.release() } }
    }

    private fun guessMime(name: String): String = when {
        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".mp4", true) -> "video/mp4"
        name.endsWith(".mov", true) -> "video/quicktime"
        name.endsWith(".pdf", true) -> "application/pdf"
        name.endsWith(".docx", true) -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        name.endsWith(".pptx", true) -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        name.endsWith(".xlsx", true) -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        else -> "application/octet-stream"
    }
}
