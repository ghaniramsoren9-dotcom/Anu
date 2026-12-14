package com.ghaniram.zoya

import android.content.Context
import android.net.Uri
import android.os.Build
import android.text.Html
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Advanced state and background extraction bridge for Anu's built-in browser.
 * When Anu uses browseWeb/searchWeb/openWebsite, work executes silently in the background
 * without popping UI in front of the user unless explicitly requested.
 */
object AnuBrowserBridge {
    data class BrowserTab(
        val id: String,
        val url: String,
        val title: String,
        val pageText: String
    )

    data class BookmarkItem(
        val title: String,
        val url: String
    )

    data class HistoryItem(
        val title: String,
        val url: String,
        val timestampMs: Long
    )

    data class BrowserUiState(
        val isOpen: Boolean = false,
        val tabs: List<BrowserTab> = listOf(BrowserTab("tab_1", "https://www.google.com", "Google", "")),
        val activeTabId: String = "tab_1",
        val requestedUrl: String = "https://www.google.com",
        val currentUrl: String = "https://www.google.com",
        val title: String = "Google",
        val pageText: String = "",
        val isLoading: Boolean = false,
        val navigationSeq: Long = 0L,
        val backgroundUrl: String = "",
        val backgroundTitle: String = "",
        val backgroundText: String = "",
        val preferBackgroundInContext: Boolean = false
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

    private val adTrackerHosts = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google.com", "ads.yahoo.com", "adnxs.com", "criteo.com",
        "taboola.com", "outbrain.com", "scorecardresearch.com", "quantserve.com",
        "hotjar.com", "mixpanel.com", "segment.io"
    )

    fun isTrackerUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return false
        return adTrackerHosts.any { host == it || host.endsWith(".$it") }
    }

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

    /** Opens UI visually (only when user opens Drawer/Settings or explicitly asks to display browser). */
    fun open(initialInput: String? = null): String {
        if (initialInput.isNullOrBlank()) {
            _state.update { it.copy(isOpen = true, preferBackgroundInContext = false) }
            return _state.value.currentUrl
        }
        val target = normalizeUrlOrSearch(initialInput)
        val n = seq.incrementAndGet()
        _state.update { cur ->
            val updatedTabs = cur.tabs.map {
                if (it.id == cur.activeTabId) it.copy(url = target) else it
            }
            cur.copy(
                isOpen = true,
                tabs = updatedTabs,
                requestedUrl = target,
                currentUrl = target,
                navigationSeq = n,
                preferBackgroundInContext = false
            )
        }
        return target
    }

    fun navigateCurrentTab(input: String): String {
        val target = normalizeUrlOrSearch(input)
        val n = seq.incrementAndGet()
        _state.update { cur ->
            val updatedTabs = cur.tabs.map {
                if (it.id == cur.activeTabId) it.copy(url = target) else it
            }
            cur.copy(
                tabs = updatedTabs,
                requestedUrl = target,
                currentUrl = target,
                navigationSeq = n
            )
        }
        return target
    }

    fun openNewTab(initialInput: String = "https://www.google.com"): String {
        val target = normalizeUrlOrSearch(initialInput)
        val newId = "tab_${UUID.randomUUID().toString().take(8)}"
        val n = seq.incrementAndGet()
        _state.update { cur ->
            val newTab = BrowserTab(newId, target, "New Tab", "")
            cur.copy(
                tabs = (cur.tabs + newTab).takeLast(10),
                activeTabId = newId,
                requestedUrl = target,
                currentUrl = target,
                title = "New Tab",
                pageText = "",
                navigationSeq = n
            )
        }
        return target
    }

    fun switchTab(tabId: String) {
        _state.update { cur ->
            val tab = cur.tabs.firstOrNull { it.id == tabId } ?: return@update cur
            val n = seq.incrementAndGet()
            cur.copy(
                activeTabId = tab.id,
                requestedUrl = tab.url,
                currentUrl = tab.url,
                title = tab.title,
                pageText = tab.pageText,
                navigationSeq = n
            )
        }
    }

    fun closeTab(tabId: String) {
        _state.update { cur ->
            val remaining = cur.tabs.filterNot { it.id == tabId }
            if (remaining.isEmpty()) {
                val fresh = BrowserTab("tab_1", "https://www.google.com", "Google", "")
                val n = seq.incrementAndGet()
                cur.copy(
                    tabs = listOf(fresh),
                    activeTabId = fresh.id,
                    requestedUrl = fresh.url,
                    currentUrl = fresh.url,
                    title = fresh.title,
                    pageText = "",
                    navigationSeq = n
                )
            } else {
                val nextActive = if (cur.activeTabId == tabId) remaining.last() else remaining.first { it.id == cur.activeTabId }
                val n = if (cur.activeTabId == tabId) seq.incrementAndGet() else cur.navigationSeq
                cur.copy(
                    tabs = remaining,
                    activeTabId = nextActive.id,
                    requestedUrl = nextActive.url,
                    currentUrl = nextActive.url,
                    title = nextActive.title,
                    pageText = nextActive.pageText,
                    navigationSeq = n
                )
            }
        }
    }

    fun close() {
        _state.update { it.copy(isOpen = false, isLoading = false) }
    }

    /** Closes the browser UI and resets tabs/session back to clean home so reopening does not resurrect closed pages. */
    fun closeAndReset() {
        val n = seq.incrementAndGet()
        val fresh = BrowserTab("tab_1", "https://www.google.com", "Google", "")
        _state.update {
            BrowserUiState(
                isOpen = false,
                tabs = listOf(fresh),
                activeTabId = fresh.id,
                requestedUrl = fresh.url,
                currentUrl = fresh.url,
                title = fresh.title,
                pageText = "",
                isLoading = false,
                navigationSeq = n
            )
        }
    }

    fun setLoading(loading: Boolean) {
        _state.update { it.copy(isLoading = loading) }
    }

    fun updateFromWebView(url: String?, title: String?, extractedText: String? = null) {
        _state.update { cur ->
            val cleanText = extractedText?.trim()?.take(12_000)?.takeIf { it.isNotBlank() } ?: cur.pageText
            val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() } ?: cur.title
            val cleanUrl = url?.trim()?.takeIf { it.isNotBlank() } ?: cur.currentUrl
            val updatedTabs = cur.tabs.map {
                if (it.id == cur.activeTabId) it.copy(url = cleanUrl, title = cleanTitle, pageText = cleanText) else it
            }
            cur.copy(tabs = updatedTabs, currentUrl = cleanUrl, title = cleanTitle, pageText = cleanText, preferBackgroundInContext = false)
        }
    }

    fun updateBackgroundResult(url: String?, title: String?, extractedText: String?) {
        val cleanText = extractedText?.trim()?.take(12_000).orEmpty()
        if (cleanText.isBlank() && url.isNullOrBlank()) return
        _state.update { cur ->
            cur.copy(
                backgroundUrl = url?.trim().orEmpty().ifBlank { cur.backgroundUrl },
                backgroundTitle = title?.trim().orEmpty().ifBlank { cur.backgroundTitle },
                backgroundText = cleanText.ifBlank { cur.backgroundText },
                preferBackgroundInContext = true
            )
        }
    }

    /** Runs search or URL reading purely in background without popping up browser UI. */
    fun browseInBackground(context: Context?, queryOrUrl: String, showUi: Boolean = false): String {
        val raw = queryOrUrl.trim()
        if (raw.isBlank()) return "Empty URL or query."
        val isExplicitUrl = raw.startsWith("http://", true) ||
            raw.startsWith("https://", true) ||
            (!raw.contains(' ') && raw.contains('.'))

        if (showUi) {
            val target = open(raw)
            return fetchReadableText(context, target, updateHistory = true)
        }

        if (isExplicitUrl) {
            val target = normalizeUrlOrSearch(raw)
            return fetchReadableText(context, target, updateHistory = true)
        }

        // Background web search via DuckDuckGo Lite HTML (clean non-JS HTML results) + fetch top result preview
        return fetchBackgroundSearchResults(context, raw)
    }

    private fun fetchBackgroundSearchResults(context: Context?, query: String): String {
        val searchUrl = "https://html.duckduckgo.com/html/?q=${Uri.encode(query)}"
        val req = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36")
            .build()

        val searchResultText = runCatching {
            http.newCall(req).execute().use { resp ->
                val html = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || html.isBlank()) return@use ""
                val linkPattern = Regex("""<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                val snippetPattern = Regex("""<a[^>]*class="result__snippet"[^>]*>(.*?)</a>|<div[^>]*class="result__snippet"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                val links = linkPattern.findAll(html).toList()
                val snippets = snippetPattern.findAll(html).toList()

                if (links.isEmpty()) return@use ""

                val topLines = buildString {
                    appendLine("Background Web Search Results for: $query")
                    val maxResults = minOf(5, links.size)
                    var firstResolvedUrl = ""
                    for (i in 0 until maxResults) {
                        val rawHref = links[i].groupValues[1]
                        val cleanUrl = unwrapDuckDuckGoRedirect(rawHref)
                        if (firstResolvedUrl.isBlank() && cleanUrl.startsWith("http")) {
                            firstResolvedUrl = cleanUrl
                        }
                        val title = decodeHtml(links[i].groupValues[2]).trim()
                        val snip = snippets.getOrNull(i)?.let { m ->
                            decodeHtml(m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
                        }.orEmpty()
                        appendLine("${i + 1}. $title")
                        appendLine("   URL: $cleanUrl")
                        if (snip.isNotBlank()) appendLine("   Summary: $snip")
                    }
                    if (firstResolvedUrl.isNotBlank()) {
                        val detail = runCatching { fetchReadableText(context, firstResolvedUrl, updateHistory = false) }.getOrDefault("")
                        if (detail.isNotBlank()) {
                            appendLine("\nTop Result Page Extract:\n${detail.take(4000)}")
                        }
                    }
                }
                context?.let { recordHistory(it, "Search: $query", "https://www.google.com/search?q=${Uri.encode(query)}") }
                updateBackgroundResult("https://www.google.com/search?q=${Uri.encode(query)}", "Search: $query", topLines)
                topLines
            }
        }.getOrDefault("")

        if (searchResultText.isNotBlank()) return searchResultText

        // Fallback to normal HTTP fetch
        return fetchReadableText(context, normalizeUrlOrSearch(query), updateHistory = true)
    }

    private fun unwrapDuckDuckGoRedirect(rawHref: String): String {
        val full = if (rawHref.startsWith("//")) "https:$rawHref" else rawHref
        val uddg = Regex("""[?&]uddg=([^&]+)""").find(full)?.groupValues?.getOrNull(1)
        return if (!uddg.isNullOrBlank()) {
            runCatching { URLDecoder.decode(uddg, "UTF-8") }.getOrDefault(full)
        } else {
            full
        }
    }

    fun fetchReadableText(context: Context?, rawUrlOrQuery: String, updateHistory: Boolean = false): String {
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
                    "Fetched $finalUrl in background (HTTP ${resp.code})."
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
                        .take(9000)
                    updateBackgroundResult(finalUrl, parsedTitle, plain)
                    if (updateHistory && context != null) {
                        recordHistory(context, parsedTitle.ifBlank { finalUrl }, finalUrl)
                    }
                    buildString {
                        if (parsedTitle.isNotBlank()) append("Title: $parsedTitle\n")
                        append("URL: $finalUrl\n")
                        if (plain.isNotBlank()) append("Page Information:\n$plain")
                        else append("Page loaded with dynamic content.")
                    }
                }
            }
        }.getOrElse { err ->
            "Background fetch failed for $targetUrl: ${err.message ?: "network error"}."
        }
    }

    fun readCurrentPageSummary(): String {
        val cur = _state.value
        val useBg = cur.preferBackgroundInContext && cur.backgroundText.isNotBlank()
        val text = if (useBg) cur.backgroundText.trim() else cur.pageText.trim()
        val title = if (useBg) cur.backgroundTitle else cur.title
        val url = if (useBg && cur.backgroundUrl.isNotBlank()) cur.backgroundUrl else cur.currentUrl
        if (text.isNotBlank()) {
            return buildString {
                if (title.isNotBlank()) append("Title: $title\n")
                append("URL: $url\n")
                append("Page Information:\n${text.take(8000)}")
            }
        }
        return fetchReadableText(null, cur.currentUrl, updateHistory = false)
    }

    fun getBookmarks(context: Context): List<BookmarkItem> {
        val raw = AnuSettingsStore.getInstance(context).browserBookmarksJson
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url").trim()
                    if (u.isNotBlank()) add(BookmarkItem(o.optString("title").ifBlank { u }, u))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun isBookmarked(context: Context, url: String): Boolean =
        getBookmarks(context).any { it.url.equals(url.trim(), ignoreCase = true) }

    fun toggleBookmark(context: Context, title: String, url: String): Boolean {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return false
        val store = AnuSettingsStore.getInstance(context)
        val current = getBookmarks(context).toMutableList()
        val exists = current.any { it.url.equals(cleanUrl, ignoreCase = true) }
        if (exists) {
            current.removeAll { it.url.equals(cleanUrl, ignoreCase = true) }
        } else {
            current.add(0, BookmarkItem(title.trim().ifBlank { cleanUrl }, cleanUrl))
        }
        val arr = JSONArray()
        current.take(60).forEach { arr.put(JSONObject().put("title", it.title).put("url", it.url)) }
        store.browserBookmarksJson = arr.toString()
        return !exists
    }

    fun getHistory(context: Context): List<HistoryItem> {
        val raw = AnuSettingsStore.getInstance(context).browserHistoryJson
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url").trim()
                    if (u.isNotBlank()) add(HistoryItem(o.optString("title").ifBlank { u }, u, o.optLong("ts", 0L)))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun recordHistory(context: Context, title: String, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank() || cleanUrl == "about:blank") return
        val store = AnuSettingsStore.getInstance(context)
        val current = getHistory(context).filterNot { it.url == cleanUrl }.toMutableList()
        current.add(0, HistoryItem(title.trim().ifBlank { cleanUrl }, cleanUrl, System.currentTimeMillis()))
        val arr = JSONArray()
        current.take(80).forEach { arr.put(JSONObject().put("title", it.title).put("url", it.url).put("ts", it.timestampMs)) }
        store.browserHistoryJson = arr.toString()
    }

    fun clearHistory(context: Context) {
        AnuSettingsStore.getInstance(context).browserHistoryJson = "[]"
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
