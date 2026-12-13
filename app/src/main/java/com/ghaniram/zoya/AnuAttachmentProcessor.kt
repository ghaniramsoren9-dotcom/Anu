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

/** Reads all types of chat & document attachments (documents, code, Office/ODF/EPUB, PDFs, media, binaries) into Anu context. */
object AnuAttachmentProcessor {
    data class Payload(val uri: Uri, val name: String, val mimeType: String, val bytes: ByteArray? = null, val text: String? = null)
    private const val MAX_FILE_BYTES = 250L * 1024L * 1024L
    private const val MAX_TEXT_CHARS = 180_000
    private const val MAX_INLINE_BYTES = 18L * 1024L * 1024L

    private val textExtensions = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "jsonl", "xml", "html", "htm", "xhtml",
        "css", "scss", "js", "jsx", "ts", "tsx", "kt", "kts", "java", "py", "rb", "go", "rs",
        "c", "cpp", "cc", "h", "hpp", "cs", "php", "sh", "bash", "zsh", "bat", "ps1", "sql",
        "yaml", "yml", "toml", "ini", "cfg", "conf", "env", "properties", "gradle", "log",
        "srt", "vtt", "ass", "tex", "rtf", "svg", "plist", "gitignore"
    )

    private val zipDocExtensions = setOf("docx", "pptx", "xlsx", "odt", "ods", "odp", "epub")
    private val audioExtensions = setOf("mp3", "wav", "m4a", "aac", "ogg", "flac", "opus", "amr")

    fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else uri.lastPathSegment.orEmpty()
        } ?: uri.lastPathSegment.orEmpty()
    }.getOrDefault("attachment")

    fun read(context: Context, uri: Uri): Result<Payload> = runCatching {
        val name = displayName(context, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty().ifBlank { guessMime(name) }
        val size = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
        if (size > MAX_FILE_BYTES) error("$name is larger than 250 MB.")

        when {
            mime.startsWith("image/") && ext != "svg" -> Payload(uri, name, mime, bytes = imageAsJpeg(context, uri))
            mime.startsWith("audio/") || ext in audioExtensions -> {
                val raw = readRawBytesBounded(context, uri, MAX_INLINE_BYTES)
                if (raw != null) Payload(uri, name, mime.ifBlank { guessMime(name) }, bytes = raw)
                else Payload(uri, name, mime, text = "Audio file $name (${formatSize(size)}) attached; too large (>18 MB) for inline transcription.")
            }
            mime.startsWith("video/") -> {
                val frame = runCatching { extractVideoFrame(context, uri) }.getOrNull()
                if (frame != null) Payload(uri, name, "image/jpeg", bytes = frame)
                else Payload(uri, name, mime, text = "Video file $name (${formatSize(size)}, $mime) uploaded.")
            }
            mime == "application/pdf" || ext == "pdf" -> {
                val pdfText = runCatching { readPdf(context, uri).trim() }.getOrDefault("")
                if (pdfText.isNotBlank()) {
                    Payload(uri, name, "application/pdf", text = pdfText)
                } else {
                    val rawPdf = readRawBytesBounded(context, uri, MAX_INLINE_BYTES)
                    if (rawPdf != null) Payload(uri, name, "application/pdf", bytes = rawPdf)
                    else Payload(uri, name, "application/pdf", text = "PDF file $name (${formatSize(size)}) uploaded (scanned/binary PDF over 18 MB).")
                }
            }
            ext in zipDocExtensions -> {
                val officeText = runCatching { readOfficeOrEpub(context, uri) }.getOrDefault("")
                Payload(
                    uri, name, mime,
                    text = officeText.ifBlank { "Document $name ($mime, ${formatSize(size)}) uploaded." }
                )
            }
            mime.startsWith("text/") ||
                mime == "application/json" ||
                mime == "application/xml" ||
                mime == "application/javascript" ||
                ext in textExtensions ||
                looksLikePlainText(context, uri) -> {
                Payload(uri, name, mime.ifBlank { "text/plain" }, text = readText(context, uri))
            }
            else -> {
                val extractedStrings = extractReadableStringsFromBinary(context, uri, name, mime, size)
                Payload(uri, name, mime.ifBlank { "application/octet-stream" }, text = extractedStrings)
            }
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
        context.contentResolver.openInputStream(uri)?.use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).forEachLine {
                if (length < MAX_TEXT_CHARS) appendLine(it)
            }
        } ?: error("Could not open document.")
    }.take(MAX_TEXT_CHARS)

    private fun readOfficeOrEpub(context: Context, uri: Uri): String = buildString {
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null && length < MAX_TEXT_CHARS) {
                    val n = entry.name.lowercase()
                    if (!entry.isDirectory && (n.endsWith(".xml") || n.endsWith(".html") || n.endsWith(".xhtml") || n.endsWith(".txt"))) {
                        val raw = zip.readBytes().toString(Charsets.UTF_8)
                        val cleaned = raw.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
                        if (cleaned.isNotBlank()) appendLine(cleaned)
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: error("Could not open compressed document.")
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

    private fun readRawBytesBounded(context: Context, uri: Uri, maxBytes: Long): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(16384)
            val out = ByteArrayOutputStream()
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) return@use null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun looksLikePlainText(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val sample = ByteArray(4096)
            val n = input.read(sample)
            if (n <= 0) return@use false
            var printable = 0
            for (i in 0 until n) {
                val b = sample[i].toInt() and 0xFF
                if (b == 0) return@use false
                if (b >= 32 || b == 9 || b == 10 || b == 13 || b >= 128) printable++
            }
            printable.toFloat() / n >= 0.85f
        } ?: false
    }.getOrDefault(false)

    private fun extractReadableStringsFromBinary(
        context: Context,
        uri: Uri,
        name: String,
        mime: String,
        size: Long
    ): String {
        val extracted = runCatching {
            val bytes = readRawBytesBounded(context, uri, 2L * 1024L * 1024L) ?: ByteArray(0)
            val sb = StringBuilder()
            val token = StringBuilder()
            for (byte in bytes) {
                val ch = (byte.toInt() and 0xFF)
                if (ch in 32..126 || ch == 10 || ch == 13) {
                    token.append(ch.toChar())
                } else {
                    if (token.length >= 6) {
                        sb.append(token.toString().trim()).append('\n')
                        if (sb.length >= MAX_TEXT_CHARS) break
                    }
                    token.clear()
                }
            }
            if (token.length >= 6 && sb.length < MAX_TEXT_CHARS) sb.append(token.toString().trim())
            sb.toString().trim()
        }.getOrDefault("")

        return buildString {
            appendLine("File uploaded: $name ($mime, ${formatSize(size)})")
            if (extracted.isNotBlank()) {
                appendLine("Extracted readable text:")
                append(extracted.take(40_000))
            } else {
                append("Binary file uploaded and stored locally.")
            }
        }
    }

    private fun formatSize(size: Long): String = when {
        size < 0 -> "unknown size"
        size < 1024 -> "$size B"
        size < 1024 * 1024 -> "${size / 1024} KB"
        else -> "${"%.1f".format(size / (1024.0 * 1024.0))} MB"
    }

    private fun guessMime(name: String): String = when {
        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".mp3", true) -> "audio/mpeg"
        name.endsWith(".wav", true) -> "audio/wav"
        name.endsWith(".m4a", true) -> "audio/mp4"
        name.endsWith(".ogg", true) -> "audio/ogg"
        name.endsWith(".mp4", true) -> "video/mp4"
        name.endsWith(".mov", true) -> "video/quicktime"
        name.endsWith(".pdf", true) -> "application/pdf"
        name.endsWith(".docx", true) -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        name.endsWith(".pptx", true) -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        name.endsWith(".xlsx", true) -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        name.endsWith(".odt", true) -> "application/vnd.oasis.opendocument.text"
        name.endsWith(".ods", true) -> "application/vnd.oasis.opendocument.spreadsheet"
        name.endsWith(".odp", true) -> "application/vnd.oasis.opendocument.presentation"
        name.endsWith(".epub", true) -> "application/epub+zip"
        name.endsWith(".json", true) -> "application/json"
        name.endsWith(".xml", true) -> "application/xml"
        else -> "application/octet-stream"
    }
}
