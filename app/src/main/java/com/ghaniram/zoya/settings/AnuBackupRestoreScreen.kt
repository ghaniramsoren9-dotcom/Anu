package com.ghaniram.zoya.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ghaniram.zoya.AnuBackupCodec
import com.ghaniram.zoya.AnuSettingsStore
import com.ghaniram.zoya.ZoyaUiState
import com.ghaniram.zoya.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backup & Restore Screen using portable compressed binary `.anu` backup files.
 */
@Composable
fun AnuBackupRestoreScreen(
    store: AnuSettingsStore,
    state: ZoyaUiState,
    listState: LazyListState = rememberLazyListState(),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val scope = rememberCoroutineScope()
    val assistantName = store.rememberAssistantName()

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var isWorking by remember { mutableStateOf(false) }
    var liveCounts by remember {
        mutableStateOf(
            AnuBackupCodec.BackupCounts(
                memories = state.memories.size,
                messages = state.chatMessages.size,
                tasks = state.tasks.size
            )
        )
    }

    LaunchedEffect(state.memories.size, state.chatMessages.size, state.tasks.size) {
        liveCounts = AnuBackupCodec.currentCounts()
    }

    val saveAnuBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isWorking = true
                runCatching {
                    val bytes = AnuBackupCodec.encodeBackupBytes(context, store)
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(bytes)
                            out.flush()
                        } ?: error("Unable to open destination file.")
                    }
                    bytes.size
                }.onSuccess { byteCount ->
                    statusIsError = false
                    statusMessage = "Encrypted .anu backup saved (${byteCount} bytes)."
                    Toast.makeText(context, ".anu backup saved!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    statusIsError = true
                    statusMessage = "Save failed: ${err.message ?: "unknown error"}"
                }
                isWorking = false
            }
        }
    }

    val restoreAnuFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isWorking = true
                val rawResult = runCatching {
                    val rawBytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("Could not open selected backup file.")
                    }
                    AnuBackupCodec.restoreFromBytes(context, store, rawBytes).getOrThrow()
                }
                rawResult.onSuccess { summary ->
                    liveCounts = AnuBackupCodec.currentCounts()
                    statusIsError = false
                    statusMessage = "Restored from file: ${summary.memoriesImported} memories, ${summary.messagesImported} chats, ${summary.tasksImported} tasks" +
                        if (summary.settingsRestored) ", and settings." else "."
                    Toast.makeText(context, "Backup restored successfully!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    statusIsError = true
                    statusMessage = "Restore failed: ${err.message ?: "Invalid backup file"}"
                }
                isWorking = false
            }
        }
    }

    val contactsCount = store.getSosContacts().size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        SettingsTopBar(
            title = "Backup & Restore",
            onBack = onBack
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 104.dp)
        ) {
            item {
                SettingsCardContainer {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.CloudQueue, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("What gets saved inside .anu file", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }
                    Text("Everything $assistantName knows about you in one compact binary file", fontSize = 11.5.sp, color = colors.textSecondary)

                    Spacer(Modifier.height(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BackupMetricRow("Memories", "${liveCounts.memories} saved", colors.textSecondary, colors.accentPrimary)
                        BackupMetricRow("Conversations", "${liveCounts.messages} messages", colors.textSecondary, colors.accentPrimary)
                        BackupMetricRow("Tasks & Reminders", "${liveCounts.tasks} items", colors.textSecondary, colors.accentPrimary)
                        BackupMetricRow("Emergency SOS contacts", "$contactsCount configured", colors.textSecondary, colors.accentPrimary)
                    }

                    Spacer(Modifier.height(12.dp))
                    SettingsTipBanner(
                        text = "Saved as compressed binary .anu file (not plain text). API keys, GitHub tokens, and voice prints are never exported."
                    )
                }
            }

            item {
                SettingsCardContainer {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.UploadFile, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export .anu Backup File", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }
                    Text("Save directly to device storage or share via WhatsApp / Drive as a .anu file", fontSize = 11.5.sp, color = colors.textSecondary)

                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            enabled = !isWorking,
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                saveAnuBackupLauncher.launch("Anu_Backup_$stamp.anu")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Icon(Icons.Outlined.Save, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save .anu file", fontSize = 12.sp, color = Color.White)
                        }

                        Button(
                            enabled = !isWorking,
                            onClick = {
                                scope.launch {
                                    isWorking = true
                                    runCatching {
                                        val bytes = AnuBackupCodec.encodeBackupBytes(context, store)
                                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                        val dir = File(context.cacheDir, "backups").apply { mkdirs() }
                                        val outFile = File(dir, "Anu_Backup_$stamp.anu")
                                        withContext(Dispatchers.IO) { outFile.writeBytes(bytes) }
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            outFile
                                        )
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/octet-stream"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            putExtra(Intent.EXTRA_SUBJECT, "$assistantName Backup (.anu)")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(sendIntent, "Share $assistantName Backup File")
                                        )
                                    }.onSuccess {
                                        statusIsError = false
                                        statusMessage = "Ready to share .anu backup file."
                                    }.onFailure { err ->
                                        statusIsError = true
                                        statusMessage = "Share failed: ${err.message ?: "unknown error"}"
                                    }
                                    isWorking = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.chipBackground),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Icon(Icons.Outlined.Share, null, tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share file", fontSize = 12.sp, color = colors.textPrimary)
                        }
                    }
                }
            }

            item {
                SettingsCardContainer {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.DownloadForOffline, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Restore from .anu File", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }
                    Text("Pick your saved .anu backup file to restore memories, chats, tasks & settings", fontSize = 11.5.sp, color = colors.textSecondary)

                    Spacer(Modifier.height(14.dp))
                    Button(
                        enabled = !isWorking,
                        onClick = { restoreAnuFileLauncher.launch(arrayOf("*/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary.copy(alpha = 0.16f)),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Outlined.FolderOpen, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Select .anu Backup File", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.accentPrimary)
                    }

                    Spacer(Modifier.height(10.dp))
                    SettingsTipBanner(
                        text = "Restoring safely merges backed-up items with what is already on this phone — duplicates are skipped automatically."
                    )
                }
            }

            if (statusMessage != null) {
                item {
                    val accent = if (statusIsError) Color(0xFFEF4444) else Color(0xFF10B981)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accent.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusMessage!!,
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupMetricRow(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = labelColor, fontSize = 13.sp)
        Text(value, color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
