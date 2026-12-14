package com.ghaniram.zoya

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ghaniram.zoya.ui.theme.LocalAnuColors
import java.io.ByteArrayInputStream

private data class AnuWebUiCallbacks(
    val isAdBlockEnabled: () -> Boolean,
    val onProgress: (Int) -> Unit,
    val onPageStarted: (WebView?, String?) -> Unit,
    val onPageFinished: (WebView?, String?) -> Unit,
    val onReceivedTitle: (WebView?, String?) -> Unit
)

private object AnuPersistentBrowserHost {
    var contextWrapper: MutableContextWrapper? = null
    var cachedWebView: WebView? = null
    var defaultUserAgent: String = ""
    var lastLoadedNavSeq: Long = -1L
    var appliedDesktopMode: Boolean? = null
    var callbacks: AnuWebUiCallbacks? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun obtainOrCreate(
        activityContext: Context,
        desktopMode: Boolean,
        initialUrl: String,
        initialNavSeq: Long
    ): WebView {
        val existing = cachedWebView
        if (existing != null) {
            contextWrapper?.baseContext = activityContext
            (existing.parent as? ViewGroup)?.removeView(existing)
            existing.onResume()
            return existing
        }

        val appCtx = activityContext.applicationContext
        val wrapper = MutableContextWrapper(activityContext)
        contextWrapper = wrapper

        val webView = WebView(wrapper).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            defaultUserAgent = settings.userAgentString.replace("; wv", "")
            settings.userAgentString = if (desktopMode) {
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            } else {
                defaultUserAgent
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    callbacks?.onProgress?.invoke(newProgress)
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    callbacks?.onReceivedTitle?.invoke(view, title)
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val reqUrl = request?.url?.toString().orEmpty()
                    if (callbacks?.isAdBlockEnabled?.invoke() == true && AnuBrowserBridge.isTrackerUrl(reqUrl)) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("http://") || url.startsWith("https://")) return false
                    runCatching {
                        val hostCtx = contextWrapper ?: appCtx
                        hostCtx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    callbacks?.onPageStarted?.invoke(view, url)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    callbacks?.onPageFinished?.invoke(view, url)
                }
            }

            appliedDesktopMode = desktopMode
            lastLoadedNavSeq = initialNavSeq
            loadUrl(initialUrl)
        }

        cachedWebView = webView
        return webView
    }

    fun applyDesktopMode(wv: WebView, desktopMode: Boolean) {
        if (defaultUserAgent.isBlank()) {
            defaultUserAgent = wv.settings.userAgentString.replace("; wv", "")
        }
        wv.settings.userAgentString = if (desktopMode) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        } else {
            defaultUserAgent
        }
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
    }

    fun detach(appContext: Context) {
        val wv = cachedWebView
        if (wv != null) {
            (wv.parent as? ViewGroup)?.removeView(wv)
            runCatching { wv.onPause() }
        }
        contextWrapper?.baseContext = appContext
        callbacks = null
    }
}

/**
 * Full-featured in-app browser for Anu with Multi-Tab, Bookmarks, History,
 * Find-in-Page, Reader Mode, Desktop Site, Ad/Tracker Blocking, Share, and Ask Anu integration.
 * Preserves live WebView DOM, scroll position, and session state across close/reopen without refreshing.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AnuBuiltInBrowserDialog(
    assistantName: String,
    onAskAboutPage: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val store = remember { AnuSettingsStore.getInstance(context) }
    val settingsVersion by store.stateVersion.collectAsState()
    val browserState by AnuBrowserBridge.state.collectAsState()

    val existingUrl = AnuPersistentBrowserHost.cachedWebView?.url?.takeIf { it.isNotBlank() && it != "about:blank" }
    var addressText by remember(browserState.currentUrl) { mutableStateOf(existingUrl ?: browserState.currentUrl) }
    var askInput by remember { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(AnuPersistentBrowserHost.cachedWebView?.canGoBack() == true) }
    var canGoForward by remember { mutableStateOf(AnuPersistentBrowserHost.cachedWebView?.canGoForward() == true) }
    var pageProgress by remember { mutableIntStateOf(if (AnuPersistentBrowserHost.cachedWebView != null) 100 else 0) }
    var webViewRef by remember { mutableStateOf(AnuPersistentBrowserHost.cachedWebView) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var readerMode by remember { mutableStateOf(false) }
    var readerFontSize by remember { mutableFloatStateOf(15f) }
    var showTabsDialog by remember { mutableStateOf(false) }
    var showLibrarySheet by remember { mutableStateOf<String?>(null) } // "bookmarks" or "history"

    val desktopMode = remember(settingsVersion) { store.browserDesktopMode }
    val adBlockOn = remember(settingsVersion) { store.browserAdBlockEnabled }
    val isBookmarked = remember(browserState.currentUrl, settingsVersion) {
        AnuBrowserBridge.isBookmarked(context, browserState.currentUrl)
    }

    SideEffect {
        AnuPersistentBrowserHost.callbacks = AnuWebUiCallbacks(
            isAdBlockEnabled = { store.browserAdBlockEnabled },
            onProgress = { newProgress -> pageProgress = newProgress },
            onReceivedTitle = { view, title ->
                AnuBrowserBridge.updateFromWebView(view?.url, title)
            },
            onPageStarted = { view, url ->
                AnuBrowserBridge.setLoading(true)
                if (!url.isNullOrBlank()) addressText = url
                canGoBack = view?.canGoBack() == true
                canGoForward = view?.canGoForward() == true
                AnuBrowserBridge.updateFromWebView(url, view?.title)
            },
            onPageFinished = { view, url ->
                AnuBrowserBridge.setLoading(false)
                canGoBack = view?.canGoBack() == true
                canGoForward = view?.canGoForward() == true
                if (!url.isNullOrBlank()) addressText = url
                val titleNow = view?.title
                if (!url.isNullOrBlank()) {
                    AnuBrowserBridge.recordHistory(context.applicationContext, titleNow.orEmpty(), url)
                }
                view?.evaluateJavascript(
                    "(function(){try{return (document.body&&document.body.innerText?document.body.innerText:'').replace(/\\s+\\n/g,'\\n').slice(0,12000);}catch(e){return '';}})();"
                ) { raw ->
                    val decoded = decodeJsString(raw)
                    AnuBrowserBridge.updateFromWebView(url, titleNow, decoded)
                }
            }
        )
    }

    LaunchedEffect(browserState.navigationSeq, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (AnuPersistentBrowserHost.lastLoadedNavSeq != browserState.navigationSeq) {
            AnuPersistentBrowserHost.lastLoadedNavSeq = browserState.navigationSeq
            val target = browserState.requestedUrl
            if (target.isNotBlank() && wv.url != target) {
                wv.loadUrl(target)
            }
        }
    }

    LaunchedEffect(desktopMode, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (AnuPersistentBrowserHost.appliedDesktopMode != desktopMode) {
            val hadPreviousMode = AnuPersistentBrowserHost.appliedDesktopMode != null
            AnuPersistentBrowserHost.appliedDesktopMode = desktopMode
            AnuPersistentBrowserHost.applyDesktopMode(wv, desktopMode)
            if (hadPreviousMode) {
                wv.reload()
            }
        }
    }

    BackHandler(enabled = true) {
        when {
            showTabsDialog -> showTabsDialog = false
            showLibrarySheet != null -> showLibrarySheet = null
            showFindBar -> {
                showFindBar = false
                findQuery = ""
                webViewRef?.clearMatches()
            }
            readerMode -> readerMode = false
            webViewRef?.canGoBack() == true -> webViewRef?.goBack()
            else -> onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            color = colors.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Toolbar
                Surface(
                    color = colors.cardBackground,
                    border = BorderStroke(1.dp, colors.cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                enabled = canGoBack || readerMode || showFindBar,
                                onClick = {
                                    when {
                                        showFindBar -> {
                                            showFindBar = false
                                            findQuery = ""
                                            webViewRef?.clearMatches()
                                        }
                                        readerMode -> readerMode = false
                                        webViewRef?.canGoBack() == true -> webViewRef?.goBack()
                                    }
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    "Back",
                                    tint = if (canGoBack || readerMode || showFindBar) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                enabled = canGoForward && !readerMode,
                                onClick = { webViewRef?.goForward() },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    "Forward",
                                    tint = if (canGoForward && !readerMode) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = colors.inputBackground,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (browserState.currentUrl.startsWith("https")) Icons.Outlined.Lock else Icons.Filled.Search,
                                        contentDescription = null,
                                        tint = colors.accentPrimary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    BasicTextField(
                                        value = addressText,
                                        onValueChange = { addressText = it },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 12.5.sp, color = colors.textPrimary),
                                        cursorBrush = SolidColor(colors.accentPrimary),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                        keyboardActions = KeyboardActions(onGo = {
                                            readerMode = false
                                            val url = AnuBrowserBridge.navigateCurrentTab(addressText)
                                            addressText = url
                                            webViewRef?.loadUrl(url)
                                        }),
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { webViewRef?.reload() },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Filled.Refresh, "Reload", tint = colors.textSecondary, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }

                            Spacer(Modifier.width(4.dp))

                            // Tab counter pill
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.chipBackground,
                                border = BorderStroke(1.5.dp, colors.accentPrimary.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .size(26.dp)
                                    .clickable { showTabsDialog = true }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${browserState.tabs.size}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.accentPrimary
                                    )
                                }
                            }

                            // More Options Menu
                            Box {
                                IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.MoreVert, "Browser options", tint = colors.textPrimary, modifier = Modifier.size(19.dp))
                                }
                                DropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false },
                                    modifier = Modifier.background(colors.cardBackground)
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(if (isBookmarked) "Remove Bookmark" else "Bookmark Page", color = colors.textPrimary) },
                                        leadingIcon = { Icon(if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, null, tint = colors.accentPrimary) },
                                        onClick = {
                                            showMoreMenu = false
                                            val added = AnuBrowserBridge.toggleBookmark(context, browserState.title, browserState.currentUrl)
                                            Toast.makeText(context, if (added) "Bookmark saved" else "Bookmark removed", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Bookmarks", color = colors.textPrimary) },
                                        leadingIcon = { Icon(Icons.Outlined.Bookmarks, null, tint = colors.accentPrimary) },
                                        onClick = { showMoreMenu = false; showLibrarySheet = "bookmarks" }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("History", color = colors.textPrimary) },
                                        leadingIcon = { Icon(Icons.Outlined.History, null, tint = colors.accentPrimary) },
                                        onClick = { showMoreMenu = false; showLibrarySheet = "history" }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Find in Page", color = colors.textPrimary) },
                                        leadingIcon = { Icon(Icons.Filled.FindInPage, null, tint = colors.accentPrimary) },
                                        onClick = { showMoreMenu = false; showFindBar = !showFindBar }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (readerMode) "Exit Reader Mode" else "Reader Mode", color = colors.textPrimary) },
                                        leadingIcon = { Icon(Icons.Outlined.ChromeReaderMode, null, tint = colors.accentPrimary) },
                                        onClick = { showMoreMenu = false; readerMode = !readerMode }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (desktopMode) "Desktop Site: ON" else "Desktop Site: OFF", color = colors.textPrimary) },
                                        leadingIcon = { Icon(Icons.Outlined.DesktopWindows, null, tint = if (desktopMode) colors.accentPrimary else colors.textSecondary) },
                                        onClick = { showMoreMenu = false; store.browserDesktopMode = !desktopMode }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (adBlockOn) "Ad Blocker: ON" else "Ad Blocker: OFF", color = colors.textPrimary) },
                                        leadingIcon = { Icon(Icons.Outlined.Shield, null, tint = if (adBlockOn) Color(0xFF10B981) else colors.textSecondary) },
                                        onClick = {
                                            showMoreMenu = false
                                            store.browserAdBlockEnabled = !adBlockOn
                                            webViewRef?.reload()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share URL", color = colors.textPrimary) },
                                        leadingIcon = { Icon(Icons.Outlined.Share, null, tint = colors.textPrimary) },
                                        onClick = {
                                            showMoreMenu = false
                                            runCatching {
                                                context.startActivity(
                                                    Intent.createChooser(
                                                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, browserState.currentUrl),
                                                        "Share Link"
                                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                )
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Open in External Browser", color = colors.textPrimary) },
                                        leadingIcon = { Icon(Icons.Filled.OpenInBrowser, null, tint = colors.textSecondary) },
                                        onClick = {
                                            showMoreMenu = false
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(browserState.currentUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Close Browser", color = Color(0xFFEF4444), fontWeight = FontWeight.SemiBold) },
                                        leadingIcon = { Icon(Icons.Filled.Close, null, tint = Color(0xFFEF4444)) },
                                        onClick = { showMoreMenu = false; onClose() }
                                    )
                                }
                            }
                        }

                        if (showFindBar) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.inputBackground,
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                                        if (findQuery.isEmpty()) Text("Find on page...", fontSize = 12.sp, color = colors.textSecondary)
                                        BasicTextField(
                                            value = findQuery,
                                            onValueChange = {
                                                findQuery = it
                                                webViewRef?.findAllAsync(it)
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(fontSize = 12.sp, color = colors.textPrimary),
                                            cursorBrush = SolidColor(colors.accentPrimary),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                                IconButton(onClick = { webViewRef?.findNext(false) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.KeyboardArrowUp, "Prev", tint = colors.textPrimary)
                                }
                                IconButton(onClick = { webViewRef?.findNext(true) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.KeyboardArrowDown, "Next", tint = colors.textPrimary)
                                }
                                IconButton(
                                    onClick = {
                                        showFindBar = false
                                        findQuery = ""
                                        webViewRef?.clearMatches()
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Filled.Close, "Close find", tint = colors.textSecondary)
                                }
                            }
                        }

                        if (browserState.isLoading || pageProgress in 1..99) {
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { (pageProgress.coerceIn(5, 100)) / 100f },
                                modifier = Modifier.fillMaxWidth().height(2.dp),
                                color = colors.accentPrimary,
                                trackColor = colors.cardBorder
                            )
                        }
                    }
                }

                // WebView OR Clean Reader View
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            AnuPersistentBrowserHost.obtainOrCreate(
                                activityContext = ctx,
                                desktopMode = desktopMode,
                                initialUrl = browserState.requestedUrl,
                                initialNavSeq = browserState.navigationSeq
                            ).also { wv ->
                                webViewRef = wv
                                wv.url?.takeIf { it.isNotBlank() && it != "about:blank" }?.let { liveUrl ->
                                    addressText = liveUrl
                                }
                                canGoBack = wv.canGoBack()
                                canGoForward = wv.canGoForward()
                            }
                        }
                    )

                    if (readerMode) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = colors.background
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Reader View", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.accentPrimary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = { readerFontSize = (readerFontSize - 1.5f).coerceAtLeast(11f) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("A-") }
                                        OutlinedButton(onClick = { readerFontSize = (readerFontSize + 1.5f).coerceAtMost(24f) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("A+") }
                                    }
                                }
                                Text(
                                    text = browserState.title.ifBlank { browserState.currentUrl },
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                HorizontalDivider(color = colors.cardBorder)
                                Text(
                                    text = browserState.pageText.ifBlank { "No readable article text extracted on this page yet." },
                                    fontSize = readerFontSize.sp,
                                    lineHeight = (readerFontSize * 1.5f).sp,
                                    color = colors.textPrimary
                                )
                            }
                        }
                    }
                }

                // Bottom Ask Anu Bar
                Surface(
                    color = colors.cardBackground,
                    border = BorderStroke(1.dp, colors.cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.accentPrimary.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.35f)),
                                modifier = Modifier.clickable {
                                    onAskAboutPage("Read the current page (${browserState.currentUrl}) and summarize key details.")
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, null, tint = colors.accentPrimary, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Read & Summarize", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.accentPrimary)
                                }
                            }
                            if (browserState.title.isNotBlank()) {
                                Text(
                                    text = browserState.title,
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.chipBackground,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(onClick = onClose)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Close browser",
                                        tint = colors.textPrimary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Close",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = colors.inputBackground,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (askInput.isEmpty()) {
                                        Text(
                                            "Ask $assistantName about this page...",
                                            fontSize = 12.5.sp,
                                            color = colors.textSecondary
                                        )
                                    }
                                    BasicTextField(
                                        value = askInput,
                                        onValueChange = { askInput = it },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 13.sp, color = colors.textPrimary),
                                        cursorBrush = SolidColor(colors.accentPrimary),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(onSend = {
                                            if (askInput.isNotBlank()) {
                                                val q = askInput.trim()
                                                askInput = ""
                                                onAskAboutPage(q)
                                            }
                                        }),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentPrimary)
                                    .clickable {
                                        val q = askInput.trim().ifBlank {
                                            "Summarize this page (${browserState.currentUrl})."
                                        }
                                        askInput = ""
                                        onAskAboutPage(q)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Send, "Ask $assistantName", tint = Color.White, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTabsDialog) {
        AlertDialog(
            onDismissRequest = { showTabsDialog = false },
            title = { Text("Browser Tabs (${browserState.tabs.size})", fontWeight = FontWeight.Bold, color = colors.textPrimary) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(browserState.tabs, key = { it.id }) { tab ->
                        val active = tab.id == browserState.activeTabId
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) colors.accentPrimary.copy(alpha = 0.14f) else colors.inputBackground,
                            border = BorderStroke(1.dp, if (active) colors.accentPrimary else colors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    AnuBrowserBridge.switchTab(tab.id)
                                    showTabsDialog = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tab.title.ifBlank { "New Tab" }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(tab.url, fontSize = 11.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(
                                    onClick = { AnuBrowserBridge.closeTab(tab.id) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Filled.Close, "Close tab", tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        AnuBrowserBridge.openNewTab()
                        showTabsDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                ) {
                    Text("+ New Tab", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTabsDialog = false }) { Text("Done", color = colors.textSecondary) }
            },
            containerColor = colors.cardBackground
        )
    }

    if (showLibrarySheet != null) {
        val isBookmarks = showLibrarySheet == "bookmarks"
        val bookmarks = remember(settingsVersion, showLibrarySheet) { AnuBrowserBridge.getBookmarks(context) }
        val history = remember(settingsVersion, showLibrarySheet) { AnuBrowserBridge.getHistory(context) }
        AlertDialog(
            onDismissRequest = { showLibrarySheet = null },
            title = { Text(if (isBookmarks) "Bookmarks" else "History", fontWeight = FontWeight.Bold, color = colors.textPrimary) },
            text = {
                val empty = if (isBookmarks) bookmarks.isEmpty() else history.isEmpty()
                if (empty) {
                    Text(if (isBookmarks) "No bookmarks saved yet." else "Browsing history is empty.", color = colors.textSecondary, fontSize = 13.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isBookmarks) {
                            items(bookmarks) { bm ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.inputBackground,
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            AnuBrowserBridge.navigateCurrentTab(bm.url)
                                            showLibrarySheet = null
                                        }
                                ) {
                                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(bm.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(bm.url, fontSize = 11.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        IconButton(onClick = { AnuBrowserBridge.toggleBookmark(context, bm.title, bm.url) }, modifier = Modifier.size(26.dp)) {
                                            Icon(Icons.Outlined.Delete, null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        } else {
                            items(history) { item ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.inputBackground,
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            AnuBrowserBridge.navigateCurrentTab(item.url)
                                            showLibrarySheet = null
                                        }
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(item.url, fontSize = 11.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (!isBookmarks && history.isNotEmpty()) {
                    TextButton(onClick = {
                        AnuBrowserBridge.clearHistory(context)
                        Toast.makeText(context, "History cleared", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Clear History", color = Color(0xFFEF4444))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showLibrarySheet = null }) { Text("Close", color = colors.textSecondary) }
            },
            containerColor = colors.cardBackground
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            AnuPersistentBrowserHost.detach(context.applicationContext)
            webViewRef = null
        }
    }
}

private fun decodeJsString(raw: String?): String {
    if (raw.isNullOrBlank() || raw == "null") return ""
    return runCatching {
        org.json.JSONArray("[$raw]").optString(0, "")
    }.getOrDefault(raw.trim('"'))
}
