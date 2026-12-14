package com.ghaniram.zoya.settings

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ghaniram.zoya.AnuSettingsStore
import com.ghaniram.zoya.ui.theme.LocalAnuColors

data class PermissionItem(
    val id: String,
    val category: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val runtimePermissions: List<String> = emptyList()
)

/**
 * Redesigned Permissions Screen showing all runtime and special Android permissions
 * declared by Anu, grouped clearly with progress summary and one-tap runtime request.
 */
@Composable
fun AnuPermissionsSettingsScreen(
    listState: LazyListState = rememberLazyListState(),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val assistantName = remember { AnuSettingsStore.getInstance(context) }.rememberAssistantName()
    var refreshTrigger by remember { mutableIntStateOf(0) }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTrigger++
    }

    val activityResultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshTrigger++
    }

    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionsList = remember(assistantName) {
        buildList {
            // Core AI & Voice
            add(
                PermissionItem(
                    id = "assistant",
                    category = "Core AI & Voice",
                    title = "Default assistant app",
                    description = "Set $assistantName as your primary system assistant",
                    icon = Icons.Outlined.AutoAwesome
                )
            )
            add(
                PermissionItem(
                    id = "mic",
                    category = "Core AI & Voice",
                    title = "Microphone",
                    description = "Voice commands and live speech conversations",
                    icon = Icons.Outlined.Mic,
                    runtimePermissions = listOf(Manifest.permission.RECORD_AUDIO)
                )
            )
            add(
                PermissionItem(
                    id = "camera",
                    category = "Core AI & Voice",
                    title = "Camera",
                    description = "Live Vision perception and document scanning",
                    icon = Icons.Outlined.CameraAlt,
                    runtimePermissions = listOf(Manifest.permission.CAMERA)
                )
            )

            // Calls, Contacts & SMS
            add(
                PermissionItem(
                    id = "calls",
                    category = "Communication",
                    title = "Phone calls",
                    description = "Place verified calls to saved contacts",
                    icon = Icons.Outlined.Call,
                    runtimePermissions = listOf(Manifest.permission.CALL_PHONE)
                )
            )
            add(
                PermissionItem(
                    id = "phone_state",
                    category = "Communication",
                    title = "Phone & call state",
                    description = "Detect incoming calls and manage call state",
                    icon = Icons.Outlined.Phone,
                    runtimePermissions = listOf(Manifest.permission.READ_PHONE_STATE)
                )
            )
            add(
                PermissionItem(
                    id = "contacts",
                    category = "Communication",
                    title = "Contacts",
                    description = "Verify names & numbers for calls and SOS",
                    icon = Icons.Outlined.Contacts,
                    runtimePermissions = listOf(Manifest.permission.READ_CONTACTS)
                )
            )
            add(
                PermissionItem(
                    id = "sms",
                    category = "Communication",
                    title = "SMS messages",
                    description = "Send SOS alerts and hands-free auto-replies",
                    icon = Icons.Outlined.Sms,
                    runtimePermissions = listOf(Manifest.permission.SEND_SMS)
                )
            )

            // Location, Nearby & Files
            add(
                PermissionItem(
                    id = "location",
                    category = "Location & Media",
                    title = "Location",
                    description = "Local weather, SOS GPS coordinates & geo triggers",
                    icon = Icons.Outlined.LocationOn,
                    runtimePermissions = listOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(
                    PermissionItem(
                        id = "bluetooth",
                        category = "Location & Media",
                        title = "Nearby Bluetooth devices",
                        description = "Headset detection and Bluetooth triggers",
                        icon = Icons.Outlined.Bluetooth,
                        runtimePermissions = listOf(
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.BLUETOOTH_SCAN
                        )
                    )
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    PermissionItem(
                        id = "media",
                        category = "Location & Media",
                        title = "Photos, video & audio",
                        description = "Read images, clips and audio attachments in chat",
                        icon = Icons.Outlined.PhotoLibrary,
                        runtimePermissions = listOf(
                            Manifest.permission.READ_MEDIA_IMAGES,
                            Manifest.permission.READ_MEDIA_VIDEO,
                            Manifest.permission.READ_MEDIA_AUDIO
                        )
                    )
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(
                    PermissionItem(
                        id = "all_files",
                        category = "Location & Media",
                        title = "All files access",
                        description = "Upload any PDF, Word, Excel or ZIP document",
                        icon = Icons.Outlined.FolderOpen
                    )
                )
            }

            // System & Automation
            add(
                PermissionItem(
                    id = "notif",
                    category = "System & Automation",
                    title = "App notifications",
                    description = "Task reminders, alerts and service status",
                    icon = Icons.Outlined.Notifications,
                    runtimePermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        listOf(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        emptyList()
                    }
                )
            )
            add(
                PermissionItem(
                    id = "notif_listener",
                    category = "System & Automation",
                    title = "Notification access",
                    description = "Read incoming messages & WhatsApp auto-reply",
                    icon = Icons.Outlined.NotificationsActive
                )
            )
            add(
                PermissionItem(
                    id = "accessibility",
                    category = "System & Automation",
                    title = "Accessibility service",
                    description = "Screen reading and hands-free UI control",
                    icon = Icons.Outlined.TouchApp
                )
            )
            add(
                PermissionItem(
                    id = "overlay",
                    category = "System & Automation",
                    title = "Display over other apps",
                    description = "Floating assistant orb and quick overlay",
                    icon = Icons.Outlined.Layers
                )
            )
            add(
                PermissionItem(
                    id = "write_settings",
                    category = "System & Automation",
                    title = "Modify system settings",
                    description = "Adjust brightness and device audio settings",
                    icon = Icons.Outlined.Tune
                )
            )
            add(
                PermissionItem(
                    id = "dnd",
                    category = "System & Automation",
                    title = "Do Not Disturb access",
                    description = "Switch silent, vibrate and ring modes by command",
                    icon = Icons.Outlined.NotificationsOff
                )
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(
                    PermissionItem(
                        id = "exact_alarm",
                        category = "System & Automation",
                        title = "Alarms & reminders",
                        description = "Deliver scheduled reminders right on time",
                        icon = Icons.Outlined.Alarm
                    )
                )
            }
            add(
                PermissionItem(
                    id = "battery",
                    category = "System & Automation",
                    title = "Unrestricted battery",
                    description = "Prevent Android from sleeping background services",
                    icon = Icons.Outlined.Bolt
                )
            )
        }
    }

    fun isGranted(item: PermissionItem): Boolean {
        return when (item.id) {
            "overlay" -> Settings.canDrawOverlays(context)
            "write_settings" -> Settings.System.canWrite(context)
            "all_files" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true
            "dnd" -> {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.isNotificationPolicyAccessGranted == true
            }
            "exact_alarm" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                am?.canScheduleExactAlarms() == true
            } else true
            "battery" -> {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
            }
            "accessibility" -> {
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: ""
                enabledServices.contains(context.packageName)
            }
            "notif_listener" -> {
                val listeners = Settings.Secure.getString(
                    context.contentResolver,
                    "enabled_notification_listeners"
                ) ?: ""
                listeners.contains(context.packageName)
            }
            "assistant" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val rm = context.getSystemService(RoleManager::class.java)
                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                        rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                    } else {
                        Settings.Secure.getString(context.contentResolver, "assistant")
                            ?.contains(context.packageName) == true
                    }
                } else {
                    Settings.Secure.getString(context.contentResolver, "assistant")
                        ?.contains(context.packageName) == true
                }
            }
            "notif" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                } else {
                    NotificationManagerCompat.from(context).areNotificationsEnabled()
                }
            }
            else -> {
                if (item.runtimePermissions.isEmpty()) true
                else item.runtimePermissions.all {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                }
            }
        }
    }

    fun launchGrant(item: PermissionItem) {
        val appUri = Uri.parse("package:${context.packageName}")
        val fallbackAppInfo = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri))
            }
        }
        when (item.id) {
            "overlay" -> runCatching {
                activityResultLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, appUri))
            }.onFailure { fallbackAppInfo() }
            "write_settings" -> runCatching {
                activityResultLauncher.launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, appUri))
            }.onFailure { fallbackAppInfo() }
            "all_files" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching {
                        activityResultLauncher.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, appUri))
                    }.onFailure {
                        runCatching {
                            activityResultLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }.onFailure { fallbackAppInfo() }
                    }
                }
            }
            "dnd" -> runCatching {
                activityResultLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }.onFailure { fallbackAppInfo() }
            "exact_alarm" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        activityResultLauncher.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, appUri))
                    }.onFailure { fallbackAppInfo() }
                }
            }
            "accessibility" -> runCatching {
                activityResultLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }.onFailure { fallbackAppInfo() }
            "notif_listener" -> runCatching {
                activityResultLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }.onFailure { fallbackAppInfo() }
            "battery" -> runCatching {
                activityResultLauncher.launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, appUri))
            }.onFailure { fallbackAppInfo() }
            "assistant" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val rm = context.getSystemService(RoleManager::class.java)
                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                        activityResultLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                    } else {
                        runCatching { activityResultLauncher.launch(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                    }
                } else {
                    runCatching { activityResultLauncher.launch(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                }
            }
            "notif" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    multiPermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                } else {
                    runCatching {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        activityResultLauncher.launch(intent)
                    }.onFailure { fallbackAppInfo() }
                }
            }
            else -> {
                val missing = item.runtimePermissions.filter {
                    ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                }.toTypedArray()
                if (missing.isNotEmpty()) {
                    multiPermissionLauncher.launch(missing)
                } else {
                    fallbackAppInfo()
                }
            }
        }
    }

    fun openManageSettings(item: PermissionItem) {
        val appUri = Uri.parse("package:${context.packageName}")
        val fallbackAppInfo = {
            runCatching {
                activityResultLauncher.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri))
            }
        }
        android.widget.Toast.makeText(
            context,
            "Change '${item.title}' in Android Settings",
            android.widget.Toast.LENGTH_SHORT
        ).show()
        when (item.id) {
            "battery" -> runCatching {
                activityResultLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure { fallbackAppInfo() }
            "notif" -> runCatching {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                activityResultLauncher.launch(intent)
            }.onFailure { fallbackAppInfo() }
            "overlay", "write_settings", "all_files", "dnd", "exact_alarm",
            "accessibility", "notif_listener", "assistant" -> launchGrant(item)
            else -> fallbackAppInfo()
        }
    }

    val statusMap = remember(refreshTrigger, permissionsList) {
        permissionsList.associate { it.id to isGranted(it) }
    }
    val grantedCount = statusMap.values.count { it }
    val totalCount = permissionsList.size
    val missingRuntimePerms = permissionsList
        .flatMap { it.runtimePermissions }
        .distinct()
        .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }

    val grouped = remember(permissionsList) { permissionsList.groupBy { it.category } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        SettingsTopBar(
            title = "Permissions",
            onBack = onBack
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 104.dp)
        ) {
            // Summary Overview Card
            item {
                val progress = if (totalCount > 0) grantedCount.toFloat() / totalCount.toFloat() else 0f
                val overviewCorner = maxOf(colors.cardCornerDp, 22f).dp
                Surface(
                    shape = RoundedCornerShape(overviewCorner),
                    color = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.24f)),
                    shadowElevation = if (colors.surfaceStyle == "Flat") 1.dp else colors.cardElevationDp.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(colors.accentPrimary.copy(alpha = if (colors.isDark) 0.16f else 0.09f))
                                        .border(1.dp, colors.accentPrimary.copy(alpha = 0.24f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Outlined.GppGood,
                                        contentDescription = null,
                                        tint = colors.accentPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "$grantedCount of $totalCount Allowed",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = if (grantedCount == totalCount) "All capabilities unlocked for $assistantName" else "Toggle any switch below to allow or manage access",
                                        fontSize = 11.5.sp,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = if (grantedCount == totalCount) Color(0xFF10B981) else colors.accentPrimary,
                            trackColor = colors.cardBorder
                        )

                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (missingRuntimePerms.isNotEmpty()) {
                                Button(
                                    onClick = { multiPermissionLauncher.launch(missingRuntimePerms.toTypedArray()) },
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f).height(36.dp)
                                ) {
                                    Text("Allow Runtime (${missingRuntimePerms.size})", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:${context.packageName}")
                                            )
                                        )
                                    }
                                },
                                border = BorderStroke(1.dp, colors.cardBorder),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Icon(Icons.Outlined.Settings, null, tint = colors.textPrimary, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("App Info", fontSize = 12.sp, color = colors.textPrimary)
                            }
                        }
                    }
                }
            }

            grouped.forEach { (category, groupItems) ->
                item(key = "header_$category") {
                    SettingsSectionHeader(category)
                }

                items(groupItems, key = { it.id }) { item ->
                    val granted = statusMap[item.id] == true
                    val cardCorner = maxOf(colors.cardCornerDp, 22f).dp
                    val iconTint = if (granted) Color(0xFF10B981) else colors.accentPrimary
                    val glassFill = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f)
                    val glassBorder = if (granted) {
                        colors.cardBorder
                    } else {
                        colors.accentPrimary.copy(alpha = if (colors.isDark) 0.34f else 0.24f)
                    }
                    Surface(
                        shape = RoundedCornerShape(cardCorner),
                        color = glassFill,
                        border = BorderStroke(1.dp, glassBorder),
                        shadowElevation = if (colors.surfaceStyle == "Flat") 1.dp else colors.cardElevationDp.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(cardCorner))
                            .clickable {
                                if (granted) openManageSettings(item) else launchGrant(item)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 15.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(iconTint.copy(alpha = if (colors.isDark) 0.14f else 0.08f))
                                    .border(1.dp, iconTint.copy(alpha = if (colors.isDark) 0.28f else 0.20f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.description,
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    lineHeight = 15.sp
                                )
                            }

                            Spacer(Modifier.width(10.dp))

                            Switch(
                                checked = granted,
                                onCheckedChange = { wantEnable ->
                                    if (wantEnable && !granted) {
                                        launchGrant(item)
                                    } else {
                                        openManageSettings(item)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = colors.accentPrimary,
                                    uncheckedThumbColor = colors.textSecondary,
                                    uncheckedTrackColor = colors.cardBorder.copy(alpha = 0.7f),
                                    uncheckedBorderColor = Color.Transparent
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
