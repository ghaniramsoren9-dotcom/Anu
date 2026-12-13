package com.ghaniram.zoya

import android.net.Uri
import android.os.Build
import android.text.Html
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Shared state and live page-text extractor bridging the in-app built-in WebView browser
 * with Gemini Live voice and silent text chat so Anu can see and answer from browser content.
 */
object AnuBrowserBridge {
    data class BrowserUiState(
        val isOpen: Boolean = false,
        val requestedUrl: String = "https://www.google.com",
        val currentUrl: String = "https://www.google.com",
        val title: String = "",
        val pageText: String = "",
        val isLoading: Boolean = false,
        val navigationSeq: Long = 0L
    )

    private val seq = AtomicLong(0L)
    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun normalizeUrlOrSearch(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return "https://www.google.com"
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val looksLikeDomain = !trimmed.contains(' ') && trimmed.contains('.')
        return if (looksLikeDomain) "https://$trimmed"
        else "https://www.google.com/search?q=${Uri.encode(trimmed)}"
    }

    fun open(initialInput: String? = null): String {
        val target = if (!initialInput.isNullOrBlank()) normalizeUrlOrSearch(initialInput) else _state.value.currentUrl
        val n = seq.incrementAndGet()
        _state.update {
            it.copy(
                isOpen = true,
                requestedUrl = target,
                currentUrl = target,
                navigationSeq = n
            )
        }
        return target
    }

    fun close() {
        _state.update { it.copy(isOpen = false) }
    }

    fun setLoading(loading: Boolean) {
        _state.update { it.copy(isLoading = loading) }
    }

    fun updateFromWebView(url: String?, title: String?, extractedText: String? = null) {
        _state.update { cur ->
            val cleanText = extractedText?.trim()?.take(10_000)?.takeIf { it.isNotBlank() } ?: cur.pageText
            val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() } ?: cur.title
            val cleanUrl = url?.trim()?.takeIf { it.isNotBlank() } ?: cur.currentUrl
            cur.copy(currentUrl = cleanUrl, title = cleanTitle, pageText = cleanText)
        }
    }

    fun fetchReadableText(rawUrlOrQuery: String): String {
        val targetUrl = normalizeUrlOrSearch(rawUrlOrQuery)
        val req = Request.Builder()
            .url(targetUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        return runCatching {
            http.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val html = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || html.isBlank()) {
                    "Opened $finalUrl in built-in browser (HTTP ${resp.code}). Ask after page loads if dynamic content is needed."
                } else {
                    val parsedTitle = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        .find(html)?.groupValues?.getOrNull(1)
                        ?.let { decodeHtml(it).trim() }
                        .orEmpty()
                    val strippedHtml = html
                        .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                        .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                        .replace(Regex("(?is)<noscript[^>]*>.*?</noscript>"), " ")
                        .replace(Regex("(?is)<svg[^>]*>.*?</svg>"), " ")
                    val plain = decodeHtml(strippedHtml)
                        .lines()
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                        .take(8000)
                    updateFromWebView(finalUrl, parsedTitle, plain)
                    buildString {
                        append("Built-in Browser loaded page.\n")
                        if (parsedTitle.isNotBlank()) append("Title: $parsedTitle\n")
                        append("URL: $finalUrl\n")
                        if (plain.isNotBlank()) append("Extracted Page Information:\n$plain")
                        else append("Page opened visually in WebView (dynamic JS content).")
                    }
                }
            }
        }.getOrElse { err ->
            "Opened $targetUrl in built-in browser. Network text preview unavailable (${err.message ?: "error"}); WebView will load interactively."
        }
    }

    fun readCurrentPageSummary(): String {
        val cur = _state.value
        val text = cur.pageText.trim()
        if (text.isNotBlank()) {
            return buildString {
                if (cur.title.isNotBlank()) append("Title: ${cur.title}\n")
                append("URL: ${cur.currentUrl}\n")
                append("Page Information:\n${text.take(8000)}")
            }
        }
        return fetchReadableText(cur.currentUrl)
    }

    @Suppress("DEPRECATION")
    private fun decodeHtml(input: String): String = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Html.fromHtml(input, Html.FROM_HTML_MODE_LEGACY).toString()
        } else {
            Html.fromHtml(input).toString()
        }
    }.getOrDefault(input.replace(Regex("<[^>]+>"), " "))
}
