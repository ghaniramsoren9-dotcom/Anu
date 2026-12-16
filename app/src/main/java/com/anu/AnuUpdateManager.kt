package com.anu

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.anu.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class AnuReleaseInfo(
    val tagName: String,
    val buildNumber: Int,
    val title: String,
    val changelog: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val publishedAt: String,
    val htmlUrl: String
) {
    val hasUpdate: Boolean get() = buildNumber > BuildConfig.CI_BUILD_NUMBER && apkDownloadUrl.isNotBlank()
}

/** Direct GitHub Releases updater + changelog notifications for Anu. */
object AnuUpdateManager {
    private const val CHANNEL_ID = "anu_updates"
    private const val UPDATE_NOTIF_ID = 7024

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _latestRelease = MutableStateFlow<AnuReleaseInfo?>(null)
    val latestRelease: StateFlow<AnuReleaseInfo?> = _latestRelease

    private val _releasesHistory = MutableStateFlow<List<AnuReleaseInfo>>(emptyList())
    val releasesHistory: StateFlow<List<AnuReleaseInfo>> = _releasesHistory

    fun resolvedRepo(store: AnuSettingsStore): String {
        val raw = store.githubDefaultRepo.trim()
        return if (raw.contains("/") && !raw.contains(" ")) raw else BuildConfig.GITHUB_REPO
    }

    suspend fun checkForUpdates(
        context: Context,
        force: Boolean = false,
        notifySystem: Boolean = true
    ): Result<AnuReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val store = AnuSettingsStore.getInstance(appCtx)
            val now = System.currentTimeMillis()
            if (!force && (now - store.lastUpdateCheckMs) < 90 * 60 * 1000L && _latestRelease.value != null) {
                return@runCatching _latestRelease.value!!
            }

            val repo = resolvedRepo(store)
            val token = store.githubToken.trim()
            val releasesUrl = "https://api.github.com/repos/$repo/releases?per_page=5"
            val reqBuilder = Request.Builder()
                .url(releasesUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Anu-Android/${BuildConfig.VERSION_NAME}")
            if (token.isNotBlank()) reqBuilder.header("Authorization", "Bearer $token")

            val parsed = client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("GitHub HTTP ${resp.code}")
                val arr = JSONArray(raw)
                val parsedList = buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        if (item.optBoolean("draft", false)) continue
                        add(parseReleaseJson(item))
                    }
                }
                _releasesHistory.value = parsedList
                val chosen = parsedList.firstOrNull { it.apkDownloadUrl.isNotBlank() }
                    ?: parsedList.firstOrNull()
                    ?: error("No app release found for $repo")
                chosen
            }

            store.lastUpdateCheckMs = now
            store.latestRemoteTag = parsed.tagName
            store.latestRemoteBuild = parsed.buildNumber
            store.latestChangelog = parsed.changelog
            store.latestApkUrl = parsed.apkDownloadUrl
            _latestRelease.value = parsed

            if (notifySystem && parsed.buildNumber > BuildConfig.CI_BUILD_NUMBER && store.lastNotifiedBuild < parsed.buildNumber) {
                store.lastNotifiedBuild = parsed.buildNumber
                postUpdateNotification(appCtx, parsed)
            }
            parsed
        }
    }

    private fun parseReleaseJson(obj: JSONObject): AnuReleaseInfo {
        val tag = obj.optString("tag_name").trim()
        val buildNum = Regex("(\\d+)").findAll(tag).lastOrNull()?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val title = obj.optString("name").ifBlank { tag }
        val rawBody = obj.optString("body").trim()
        val changelog = rawBody.ifBlank { "Bug fixes, speed improvements, and new AI capabilities." }
        val published = obj.optString("published_at").take(10)
        val htmlUrl = obj.optString("html_url")
        var apkUrl = ""
        var apkSize = 0L
        val assets = obj.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkUrl = a.optString("browser_download_url")
                apkSize = a.optLong("size", 0L)
                break
            }
        }
        return AnuReleaseInfo(
            tagName = tag,
            buildNumber = buildNum,
            title = title,
            changelog = changelog,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            publishedAt = published,
            htmlUrl = htmlUrl
        )
    }

    fun postUpdateNotification(context: Context, release: AnuReleaseInfo) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Anu App Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Push notifications for new Anu app releases, features & changelog"
            }
            mgr.createNotificationChannel(channel)
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("anu_action", "app_update")
        }
        val pi = PendingIntent.getActivity(
            context,
            UPDATE_NOTIF_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cleanNotes = release.changelog
            .replace("## What's New in ", "")
            .replace("`", "")
            .trim()

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Anu Update Available: ${release.tagName}")
            .setContentText("Tap to see new features & update directly from GitHub.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(cleanNotes.take(1200)))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(UPDATE_NOTIF_ID, notif) }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        release: AnuReleaseInfo,
        onProgress: (Float, String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = release.apkDownloadUrl.trim()
            if (url.isBlank()) error("No APK file found in release ${release.tagName}")

            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }
            val outFile = File(updatesDir, "anu-update-${release.buildNumber}.apk")

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Anu-Updater/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Download failed: HTTP ${resp.code}")
                val body = resp.body ?: error("Empty APK response")
                val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { inp ->
                    outFile.outputStream().use { out ->
                        while (true) {
                            val read = inp.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            val pct = if (total > 0) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                            val mbDone = String.format("%.1f", downloaded / (1024f * 1024f))
                            val mbTotal = if (total > 0) String.format("%.1f", total / (1024f * 1024f)) else "?"
                            withContext(Dispatchers.Main) {
                                onProgress(pct, "$mbDone / $mbTotal MB")
                            }
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                launchApkInstaller(context, outFile)
            }
            "Update downloaded (${outFile.name})"
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            Toast.makeText(context, "Allow 'Install unknown apps' for Anu, then tap Install again.", Toast.LENGTH_LONG).show()
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
    }

    data class StructuredHighlights(
        val improved: List<String>,
        val fixed: List<String>,
        val removed: List<String>
    ) {
        val totalCount: Int get() = improved.size + fixed.size + removed.size
    }

    /** Formats release notes cleanly into user-friendly Improved, Fixed & Removed bullets. */
    fun parseReleaseHighlights(rawChangelog: String): StructuredHighlights {
        val improved = mutableListOf<String>()
        val fixed = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var currentSection = ""

        val lines = rawChangelog.lines()
        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isBlank() || trimmed.startsWith("## ") || trimmed.startsWith("Commit:", true)) continue
            if (trimmed.startsWith("### ")) {
                val hdr = trimmed.removePrefix("### ").lowercase()
                currentSection = when {
                    hdr.contains("fix") -> "fixed"
                    hdr.contains("remove") -> "removed"
                    else -> "improved"
                }
                continue
            }
            val bullet = trimmed
                .removePrefix("- ")
                .removePrefix("• ")
                .replace(Regex("\\b[A-Za-z0-9_]+\\.(kt|kts|xml|yml|py)\\b"), "")
                .trim(' ', '-', ':')
            if (bullet.length < 4 || bullet.contains("YAML block", true) || bullet.contains("quadraticBezier", true)) continue

            val parts = if (currentSection.isBlank()) {
                bullet.split(Regex(";\\s+")).map { it.trim() }.filter { it.length > 4 }
            } else listOf(bullet)

            for (part in parts.ifEmpty { listOf(bullet) }) {
                val formatted = part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                val low = part.lowercase()
                when (currentSection) {
                    "fixed" -> if (formatted !in fixed) fixed.add(formatted)
                    "removed" -> if (formatted !in removed) removed.add(formatted)
                    "improved" -> if (formatted !in improved) improved.add(formatted)
                    else -> when {
                        low.contains("remove") || low.contains("without") || low.contains("hide") || low.contains("drop") ->
                            if (formatted !in removed) removed.add(formatted)
                        low.contains("fix") || low.contains("disconnect") || low.contains("mute") || low.contains("duplicate") || low.contains("prevent") ->
                            if (formatted !in fixed) fixed.add(formatted)
                        else -> if (formatted !in improved) improved.add(formatted)
                    }
                }
            }
        }
        return StructuredHighlights(
            improved = improved.take(6),
            fixed = fixed.take(6),
            removed = removed.take(6)
        )
    }
}

@Composable
fun AnuAppUpdateDialog(
    store: AnuSettingsStore,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val scope = rememberCoroutineScope()
    val cachedRelease by AnuUpdateManager.latestRelease.collectAsState()
    val version by store.stateVersion.collectAsState()

    val assistantName = store.rememberAssistantName()
    val savedBuild = remember(version) { store.latestRemoteBuild }
    val savedTag = remember(version) { store.latestRemoteTag }
    val savedNotes = remember(version) { store.latestChangelog }
    val savedUrl = remember(version) { store.latestApkUrl }

    val effectiveRelease = cachedRelease ?: if (savedTag.isNotBlank()) {
        AnuReleaseInfo(
            tagName = savedTag,
            buildNumber = savedBuild,
            title = "Anu $savedTag",
            changelog = savedNotes.ifBlank { "Latest improvements, bug fixes, and cleanups." },
            apkDownloadUrl = savedUrl,
            apkSizeBytes = 0L,
            publishedAt = "",
            htmlUrl = "https://github.com/${AnuUpdateManager.resolvedRepo(store)}/releases/tag/$savedTag"
        )
    } else null

    val highlights = remember(effectiveRelease?.changelog) {
        AnuUpdateManager.parseReleaseHighlights(effectiveRelease?.changelog.orEmpty())
    }

    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var progressText by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }
    var showHighlights by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (cachedRelease == null) {
            checking = true
            AnuUpdateManager.checkForUpdates(context, force = true, notifySystem = false)
                .onFailure { statusMsg = "Could not check updates: ${it.message}" }
            checking = false
        }
    }

    val isUpdateAvailable = effectiveRelease?.hasUpdate == true
    val glassCardColor = if (colors.isDark) colors.cardBackground.copy(alpha = 0.96f) else Color(0xFFFBFBFF)
    val statusGreen = Color(0xFF10B981)
    val accentHue = if (isUpdateAvailable) colors.accentPrimary else statusGreen

    Dialog(onDismissRequest = { if (!downloading) onClose() }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = glassCardColor,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.18f)),
            shadowElevation = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = onClose,
                    enabled = !downloading,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(32.dp)
                ) {
                    Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 22.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Option 1: 3D Violet-Mint Rocket + Sparkle Orb
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        Color(0xFF8B5CF6).copy(alpha = 0.28f),
                                        Color(0xFF2DD4BF).copy(alpha = 0.14f),
                                        Color.Transparent
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.55f)),
                            shadowElevation = 6.dp,
                            modifier = Modifier.size(54.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                Color(0xFFA855F7),
                                                Color(0xFF7C3AED),
                                                Color(0xFF34D399)
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.90f),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(start = 10.dp, top = 10.dp)
                                        .size(11.dp)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.RocketLaunch,
                                    contentDescription = "App Update",
                                    tint = Color.White,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                        }
                    }

                    // Minimal Version Headline
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isUpdateAvailable) "$assistantName ${effectiveRelease?.tagName.orEmpty()}" else "$assistantName v${BuildConfig.VERSION_NAME}",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )

                        // Status Pill Badge
                        Surface(
                            shape = CircleShape,
                            color = accentHue.copy(alpha = 0.13f),
                            border = BorderStroke(0.8.dp, accentHue.copy(alpha = 0.30f))
                        ) {
                            val badgeLabel = when {
                                checking -> "Checking updates..."
                                isUpdateAvailable -> "New update ready • Installed ${BuildConfig.CI_BUILD_NUMBER}"
                                else -> "Up to date (Build ${BuildConfig.CI_BUILD_NUMBER})"
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(accentHue)
                                )
                                Text(
                                    text = badgeLabel,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accentHue,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    // Expandable Minimal Highlights Pill ("N New Highlights ›")
                    if (highlights.totalCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.inputBackground,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { showHighlights = !showHighlights }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${highlights.totalCount} Update Highlights",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                    Icon(
                                        imageVector = if (showHighlights) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                                        contentDescription = "Toggle highlights",
                                        tint = colors.accentPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                AnimatedVisibility(visible = showHighlights) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.5f))
                                        if (highlights.improved.isNotEmpty()) {
                                            UpdateHighlightGroup(
                                                title = "Improved",
                                                color = Color(0xFF10B981),
                                                items = highlights.improved,
                                                textColor = colors.textPrimary
                                            )
                                        }
                                        if (highlights.fixed.isNotEmpty()) {
                                            UpdateHighlightGroup(
                                                title = "Fixed",
                                                color = colors.accentPrimary,
                                                items = highlights.fixed,
                                                textColor = colors.textPrimary
                                            )
                                        }
                                        if (highlights.removed.isNotEmpty()) {
                                            UpdateHighlightGroup(
                                                title = "Removed",
                                                color = Color(0xFFEF4444),
                                                items = highlights.removed,
                                                textColor = colors.textPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (downloading) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().clip(CircleShape)
                            )
                            Text("Downloading... $progressText", fontSize = 11.5.sp, color = colors.accentPrimary, fontWeight = FontWeight.Medium)
                        }
                    }

                    if (statusMsg.isNotBlank()) {
                        Text(
                            text = statusMsg,
                            fontSize = 11.5.sp,
                            color = colors.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    // Primary Sleek Pill Button (Single Clean CTA matching Option A)
                    Button(
                        onClick = {
                            if (isUpdateAvailable && effectiveRelease != null && effectiveRelease.apkDownloadUrl.isNotBlank()) {
                                downloading = true
                                statusMsg = ""
                                scope.launch {
                                    AnuUpdateManager.downloadAndInstallApk(context, effectiveRelease) { pct, lbl ->
                                        progress = pct
                                        progressText = lbl
                                    }.onSuccess { msg ->
                                        statusMsg = msg
                                    }.onFailure { err ->
                                        statusMsg = "Update error: ${err.message}"
                                    }
                                    downloading = false
                                }
                            } else {
                                checking = true
                                statusMsg = ""
                                scope.launch {
                                    AnuUpdateManager.checkForUpdates(context, force = true, notifySystem = false)
                                        .onSuccess { rel ->
                                            statusMsg = if (rel.hasUpdate) "Found new build ${rel.tagName}!" else "Everything is up to date."
                                        }
                                        .onFailure { statusMsg = "Check failed: ${it.message}" }
                                    checking = false
                                }
                            }
                        },
                        enabled = !checking && !downloading,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        if (checking) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text("Checking...", fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                        } else if (isUpdateAvailable) {
                            Text("Update Now", fontSize = 13.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                        } else {
                            Text("Check Update", fontSize = 13.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (isUpdateAvailable && !downloading && !checking) {
                        TextButton(
                            onClick = {
                                checking = true
                                scope.launch {
                                    AnuUpdateManager.checkForUpdates(context, force = true, notifySystem = false)
                                    checking = false
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Refresh status", fontSize = 11.5.sp, color = colors.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateHighlightGroup(
    title: String,
    color: Color,
    items: List<String>,
    textColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
        items.forEach { entry ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                Text("•", fontSize = 12.sp, color = color, fontWeight = FontWeight.Bold)
                Text(entry, fontSize = 11.5.sp, color = textColor, lineHeight = 16.sp)
            }
        }
    }
}
