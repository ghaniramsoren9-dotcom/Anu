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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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

    val savedBuild = remember(version) { store.latestRemoteBuild }
    val savedTag = remember(version) { store.latestRemoteTag }
    val savedNotes = remember(version) { store.latestChangelog }
    val savedUrl = remember(version) { store.latestApkUrl }

    val effectiveRelease = cachedRelease ?: if (savedTag.isNotBlank()) {
        AnuReleaseInfo(
            tagName = savedTag,
            buildNumber = savedBuild,
            title = "Anu Release $savedTag",
            changelog = savedNotes.ifBlank { "Latest improvements and fixes from GitHub." },
            apkDownloadUrl = savedUrl,
            apkSizeBytes = 0L,
            publishedAt = "",
            htmlUrl = "https://github.com/${AnuUpdateManager.resolvedRepo(store)}/releases/tag/$savedTag"
        )
    } else null

    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var progressText by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (cachedRelease == null) {
            checking = true
            AnuUpdateManager.checkForUpdates(context, force = true, notifySystem = false)
                .onFailure { statusMsg = "Could not check updates: ${it.message}" }
            checking = false
        }
    }

    Dialog(onDismissRequest = { if (!downloading) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.24f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.SystemUpdate, null, tint = colors.accentPrimary)
                        Column {
                            Text("App Update", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Text("Check latest release, features & install APK", fontSize = 11.sp, color = colors.textSecondary)
                        }
                    }
                    IconButton(onClick = onClose, enabled = !downloading) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                // Current vs Latest Status
                val isUpdateAvailable = effectiveRelease?.hasUpdate == true
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isUpdateAvailable) colors.accentPrimary.copy(alpha = 0.12f) else colors.inputBackground,
                    border = BorderStroke(1.dp, if (isUpdateAvailable) colors.accentPrimary else colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Installed: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.CI_BUILD_NUMBER})",
                            fontSize = 12.5.sp,
                            color = colors.textSecondary
                        )
                        if (checking) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text("Checking GitHub releases...", fontSize = 13.sp, color = colors.textPrimary)
                            }
                        } else if (effectiveRelease != null) {
                            Text(
                                text = if (isUpdateAvailable) "🚀 New Update Ready: ${effectiveRelease.tagName}" else "✅ You are up to date (${effectiveRelease.tagName})",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isUpdateAvailable) colors.accentPrimary else Color(0xFF10B981)
                            )
                            if (effectiveRelease.publishedAt.isNotBlank()) {
                                Text("Released: ${effectiveRelease.publishedAt}", fontSize = 11.sp, color = colors.textSecondary)
                            }
                        } else {
                            Text("Tap Check Now to look for new Anu app updates.", fontSize = 12.5.sp, color = colors.textSecondary)
                        }
                    }
                }

                // Changelog / What's New
                if (effectiveRelease != null && effectiveRelease.changelog.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("What's New / Features & Changes", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.accentPrimary)
                            Text(
                                text = effectiveRelease.changelog,
                                fontSize = 12.5.sp,
                                color = colors.textPrimary,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }

                if (downloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Downloading APK... $progressText", fontSize = 12.sp, color = colors.accentPrimary, fontWeight = FontWeight.Medium)
                    }
                }

                if (statusMsg.isNotBlank()) {
                    Text(statusMsg, fontSize = 12.sp, color = colors.textSecondary)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            checking = true
                            statusMsg = ""
                            scope.launch {
                                AnuUpdateManager.checkForUpdates(context, force = true, notifySystem = false)
                                    .onSuccess { rel ->
                                        statusMsg = if (rel.hasUpdate) "Found new build ${rel.tagName}!" else "Already on latest build."
                                    }
                                    .onFailure { statusMsg = "Check failed: ${it.message}" }
                                checking = false
                            }
                        },
                        enabled = !checking && !downloading,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Check Now", fontSize = 12.sp)
                    }

                    if (effectiveRelease != null && effectiveRelease.apkDownloadUrl.isNotBlank()) {
                        Button(
                            onClick = {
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
                            },
                            enabled = !downloading,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                            modifier = Modifier.weight(1.3f)
                        ) {
                            Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isUpdateAvailable) "Update Now" else "Reinstall APK", fontSize = 12.sp, color = Color.White)
                        }
                    }
                }
            }
        }
    }
}
