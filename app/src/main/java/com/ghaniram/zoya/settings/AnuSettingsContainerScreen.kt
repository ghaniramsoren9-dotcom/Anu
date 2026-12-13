package com.ghaniram.zoya.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.ghaniram.zoya.AnuSettingsStore
import com.ghaniram.zoya.ZoyaLanguage
import com.ghaniram.zoya.ZoyaSessionManager
import com.ghaniram.zoya.ZoyaUiState

/**
 * Host container for the Anu Settings hierarchy.
 * Preserves destination stack and scroll positions across sub-screens and tabs.
 */
@Composable
fun AnuSettingsContainerScreen(
    state: ZoyaUiState,
    onSelectLanguage: (ZoyaLanguage) -> Unit,
    onClearMemory: () -> Unit,
    onOpenControlCenter: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { AnuSettingsStore.getInstance(context) }

    var navNames by rememberSaveable { mutableStateOf(listOf(SettingsScreenDestination.HOME.name)) }
    val navStack = navNames.mapNotNull { name -> runCatching { SettingsScreenDestination.valueOf(name) }.getOrNull() }
        .ifEmpty { listOf(SettingsScreenDestination.HOME) }
    val currentScreen = navStack.last()

    val settingsHomeListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val advancedListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val themeListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val memoryListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    var lastStackSize by remember { mutableIntStateOf(navStack.size) }
    val isGoingForward = navStack.size >= lastStackSize
    SideEffect { lastStackSize = navStack.size }

    fun navigateTo(dest: SettingsScreenDestination) {
        if (navNames.lastOrNull() != dest.name) {
            navNames = navNames + dest.name
        }
    }

    fun navigateBack() {
        if (navNames.size > 1) navNames = navNames.dropLast(1)
    }

    BackHandler(enabled = navNames.size > 1) {
        navigateBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = {
                if (isGoingForward) {
                    (fadeIn(tween(200)) + slideInHorizontally(tween(220)) { it / 6 }) togetherWith
                        (fadeOut(tween(160)) + slideOutHorizontally(tween(180)) { -it / 6 })
                } else {
                    (fadeIn(tween(200)) + slideInHorizontally(tween(220)) { -it / 6 }) togetherWith
                        (fadeOut(tween(160)) + slideOutHorizontally(tween(180)) { it / 6 })
                }
            },
            label = "settingsNavTransition"
        ) { target ->
            when (target) {
                SettingsScreenDestination.HOME -> AnuSettingsHomeScreen(
                    store = store,
                    listState = settingsHomeListState,
                    memoriesCount = state.memories.size,
                    onNavigate = { navigateTo(it) }
                )
                SettingsScreenDestination.PERSONAL -> AnuPersonalSettingsScreen(
                    store = store,
                    onBack = { navigateBack() }
                )
                SettingsScreenDestination.ASSISTANT_ANU -> AnuAssistantSettingsScreen(
                    store = store,
                    currentLanguage = state.language,
                    onSelectLanguage = onSelectLanguage,
                    onOpenVoicePicker = { navigateTo(SettingsScreenDestination.VOICE_PICKER) },
                    onBack = { navigateBack() }
                )
                SettingsScreenDestination.VOICE_PICKER -> AnuVoicePickerScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.SKILLS -> AnuSkillsSettingsScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.SUB_AGENTS -> AnuSubAgentsScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.EMAIL -> AnuEmailSettingsScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.WHATSAPP_REPORTS -> AnuWhatsAppReportsScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.SOCIAL_MEDIA -> AnuSocialMediaScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.CONNECTORS -> AnuConnectorsScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.BACKUP_RESTORE -> AnuBackupRestoreScreen(store = store, state = state, onBack = { navigateBack() })
                SettingsScreenDestination.MEMORY -> AnuMemorySettingsScreen(
                    store = store,
                    memories = state.memories,
                    listState = memoryListState,
                    onAddMemory = { ZoyaSessionManager.addMemory(it) },
                    onRemoveMemory = { ZoyaSessionManager.removeMemory(it) },
                    onClearAll = onClearMemory,
                    onBack = { navigateBack() }
                )
                SettingsScreenDestination.ADVANCED -> AnuAdvancedSettingsScreen(
                    store = store,
                    listState = advancedListState,
                    onNavigate = { navigateTo(it) },
                    onBack = { navigateBack() }
                )
                SettingsScreenDestination.THEME_CUSTOMIZATION -> AnuThemeSettingsScreen(
                    store = store,
                    listState = themeListState,
                    onBack = { navigateBack() }
                )
                SettingsScreenDestination.APPEARANCE_ORB -> AnuAppearanceScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.BEHAVIOUR -> AnuBehaviourScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.TYPING -> AnuTypingScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.VOICE_GUARDIAN -> AnuVoiceGuardianScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.EMERGENCY_SOS -> AnuEmergencySosScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.TOUCH_GUARD -> AnuTouchGuardScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.SCREEN_LOCK -> AnuScreenLockScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.PERMISSIONS -> AnuPermissionsSettingsScreen(onBack = { navigateBack() })
                SettingsScreenDestination.WHATSAPP_AUTO_REPLY -> AnuWhatsAppAutoReplyScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.EVENT_TRIGGERS -> AnuEventTriggersScreen(store = store, onBack = { navigateBack() })
                SettingsScreenDestination.OPTIONAL_PLACES -> AnuOptionalPlacesScreen(store = store, onBack = { navigateBack() })
            }
        }
    }
}
