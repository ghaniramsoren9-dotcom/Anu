package com.ghaniram.zoya

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ghaniram.zoya.ui.theme.LocalAnuColors

/**
 * In-app built-in WebView browser for Anu.
 * Automatically extracts visible page content into AnuBrowserBridge so Anu can read and answer directly from browsed pages.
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
    val browserState by AnuBrowserBridge.state.collectAsState()

    var addressText by remember(browserState.currentUrl) { mutableStateOf(browserState.currentUrl) }
    var askInput by remember { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var pageProgress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(browserState.navigationSeq) {
        val target = browserState.requestedUrl
        val wv = webViewRef ?: return@LaunchedEffect
        if (wv.url != target) {
            wv.loadUrl(target)
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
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
                // Top Browser Toolbar
                Surface(
                    color = colors.cardBackground,
                    border = BorderStroke(1.dp, colors.cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Filled.Close, "Close browser", tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                enabled = canGoBack,
                                onClick = { webViewRef?.goBack() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    "Back",
                                    tint = if (canGoBack) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                enabled = canGoForward,
                                onClick = { webViewRef?.goForward() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    "Forward",
                                    tint = if (canGoForward) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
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
                                    Icon(Icons.Filled.Search, null, tint = colors.accentPrimary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    BasicTextField(
                                        value = addressText,
                                        onValueChange = { addressText = it },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 12.5.sp, color = colors.textPrimary),
                                        cursorBrush = SolidColor(colors.accentPrimary),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                        keyboardActions = KeyboardActions(onGo = {
                                            val url = AnuBrowserBridge.open(addressText)
                                            addressText = url
                                            webViewRef?.loadUrl(url)
                                        }),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { webViewRef?.reload() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Filled.Refresh, "Reload", tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(browserState.currentUrl))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Filled.OpenInBrowser, "Open external", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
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

                // WebView Content
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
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
                                settings.userAgentString = settings.userAgentString.replace("; wv", "")
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        pageProgress = newProgress
                                    }

                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                        AnuBrowserBridge.updateFromWebView(view?.url, title)
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                        val url = request?.url?.toString() ?: return false
                                        if (url.startsWith("http://") || url.startsWith("https://")) {
                                            return false
                                        }
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                        return true
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        AnuBrowserBridge.setLoading(true)
                                        if (!url.isNullOrBlank()) addressText = url
                                        canGoBack = view?.canGoBack() == true
                                        canGoForward = view?.canGoForward() == true
                                        AnuBrowserBridge.updateFromWebView(url, view?.title)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        AnuBrowserBridge.setLoading(false)
                                        canGoBack = view?.canGoBack() == true
                                        canGoForward = view?.canGoForward() == true
                                        if (!url.isNullOrBlank()) addressText = url
                                        val titleNow = view?.title
                                        view?.evaluateJavascript(
                                            "(function(){try{return (document.body&&document.body.innerText?document.body.innerText:'').replace(/\\s+\\n/g,'\\n').slice(0,10000);}catch(e){return '';}})();"
                                        ) { raw ->
                                            val decoded = decodeJsString(raw)
                                            AnuBrowserBridge.updateFromWebView(url, titleNow, decoded)
                                        }
                                    }
                                }
                                loadUrl(browserState.requestedUrl)
                                webViewRef = this
                            }
                        }
                    )
                }

                // Bottom "Ask Anu about this page" bar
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
                                    onAskAboutPage("Read the currently open page in the built-in browser (${browserState.currentUrl}) and summarize the key information.")
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, null, tint = colors.accentPrimary, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Read & Summarize", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.accentPrimary)
                                }
                            }
                            if (browserState.title.isNotBlank()) {
                                Text(
                                    text = browserState.title,
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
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
                                    .height(44.dp)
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
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentPrimary)
                                    .clickable {
                                        val q = askInput.trim().ifBlank {
                                            "Tell me about the current page open in the built-in browser (${browserState.currentUrl})."
                                        }
                                        askInput = ""
                                        onAskAboutPage(q)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Send, "Ask $assistantName", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { webViewRef?.destroy() }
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
