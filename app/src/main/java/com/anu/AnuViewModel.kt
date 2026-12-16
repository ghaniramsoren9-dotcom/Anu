package com.anu

import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

/** UI facade. The session manager owns the Gemini/audio session across Activity recreation. */
class AnuViewModel(application: Application) : AndroidViewModel(application) {
    init {
        AnuSessionManager.initialize(application)
        // Keep an ongoing Gemini Live conversation connected across background switches and Activity reopens.
        if (AnuSessionManager.isSessionWanted() || AnuSessionManager.isConnected()) {
            AnuSessionManager.restoreIfNeeded()
        } else {
            AnuSessionManager.disconnect()
        }
    }
    val state: StateFlow<AnuUiState> = AnuSessionManager.state
    val liveMicMuted: StateFlow<Boolean> = AnuSessionManager.liveMicMuted
    fun setLanguage(lang: AnuLanguage) = AnuSessionManager.setLanguage(lang)
    fun connect() = AnuSessionManager.connect()
    fun startVisionSession() = AnuSessionManager.startVisionSession()
    fun sendVisionFrame(base64Jpeg: String) = AnuSessionManager.sendVisionFrame(base64Jpeg)
    fun disconnect() = AnuSessionManager.disconnect()
    fun pauseLiveVoiceIfActive() = AnuSessionManager.pauseLiveVoiceIfActive()
    fun setLiveMicMuted(muted: Boolean) = AnuSessionManager.setLiveMicMuted(muted)
    fun setSpeakerMuted(muted: Boolean) = AnuSessionManager.setSpeakerMuted(muted)

    fun sendText(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val reminderReply = AnuReminderCommand.trySchedule(getApplication(), clean)
            if (reminderReply != null) {
                AnuSessionManager.sendText(reminderReply)
                return@launch
            }
            val lower = clean.lowercase()
            val deviceRequest = lower.contains("battery") || lower.contains("ବ୍ୟାଟେରୀ") ||
                lower.contains("cpu") || lower.contains("gpu") || lower.contains("ram") ||
                lower.contains("storage") || lower.contains("device information") ||
                lower.contains("device info") || lower.contains("phone information") ||
                lower.contains("phone info") || lower.contains("ମୋ ଫୋନ") || lower.contains("phone")
            if (deviceRequest) DeviceQueryContext.set(clean)
            ensureSessionReady()
            AnuSessionManager.sendText(clean)
        }
    }

    private suspend fun ensureSessionReady() {
        val current = state.value.connectionState
        if (current == ConnectionState.DISCONNECTED) AnuSessionManager.connect()
        withTimeoutOrNull(12_000L) {
            state.first {
                it.connectionState == ConnectionState.LISTENING ||
                    it.connectionState == ConnectionState.IDLE ||
                    it.connectionState == ConnectionState.SPEAKING
            }
        }
    }

    fun sendSmartChat(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val reminderReply = AnuReminderCommand.trySchedule(getApplication(), clean)
            if (reminderReply != null) {
                AnuSessionManager.sendSmartChat(reminderReply)
                return@launch
            }
            val lower = clean.lowercase()
            val needsTelemetry = lower.contains("battery") || lower.contains("ବ୍ୟାଟେରୀ") ||
                lower.contains("cpu") || lower.contains("gpu") || lower.contains("ram") ||
                lower.contains("storage") || lower.contains("device") ||
                lower.contains("phone") || lower.contains("time") ||
                lower.contains("samay") || lower.contains("kitne") ||
                lower.contains("ସମୟ") || lower.contains("କେତେ ବାଜି")
            if (needsTelemetry) DeviceQueryContext.set(clean)
            AnuSessionManager.sendSmartChat(clean)
        }
    }

    fun sendSilentChat(text: String) = AnuSessionManager.sendSilentChat(text)
    fun regenerateLastResponse() = AnuSessionManager.regenerateLastResponse()
    fun regenerateForUserMessage(messageId: String) = AnuSessionManager.regenerateForUserMessage(messageId)
    fun startNewChatSession() = AnuSessionManager.startNewChatSession()
    suspend fun loadCategorizedHistorySessions(): List<AnuCategorizedSession> = AnuSessionManager.loadCategorizedHistorySessions()
    fun openArchivedSession(sessionId: String, messages: List<ChatMessage>) = AnuSessionManager.openArchivedSession(sessionId, messages)
    fun deleteArchivedSession(sessionId: String) = AnuSessionManager.deleteArchivedSession(sessionId)
    fun clearAllArchivedChats() = AnuSessionManager.clearAllArchivedChats()
    fun activateModeMacro(modeName: String): String = AnuSessionManager.activateModeMacro(modeName)
    fun sendSilentAttachment(name: String, mimeType: String, bytes: ByteArray, prompt: String) =
        AnuSessionManager.sendSilentAttachment(name, mimeType, bytes, prompt)

    fun addMemory(fact: String) = AnuSessionManager.addMemory(fact)
    fun removeMemory(fact: String) = AnuSessionManager.removeMemory(fact)
    fun clearMemories() = AnuSessionManager.clearMemories()
    fun clearChatHistory() = AnuSessionManager.clearChatHistory()
    fun restoreChatHistory(messages: List<ChatMessage>) = AnuSessionManager.restoreChatHistory(messages)
    fun dismissError() = AnuSessionManager.dismissError()

    fun addTask(title: String, time: String) {
        val cleanTitle = title.trim()
        val cleanTime = time.trim()
        if (cleanTitle.isBlank() || cleanTime.isBlank()) return
        AnuSessionManager.addTask(cleanTitle, cleanTime)
        val task = state.value.tasks.lastOrNull { it.title == cleanTitle && it.timeLabel == cleanTime && !it.isCompleted }
        val taskId = task?.id ?: "${cleanTitle.hashCode()}_${cleanTime.hashCode()}"
        AnuTaskAlarmScheduler.schedule(getApplication(), taskId, cleanTitle, cleanTime)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = getApplication<Application>().getSystemService(AlarmManager::class.java)
            if (alarmManager != null && !alarmManager.canScheduleExactAlarms()) {
                runCatching {
                    getApplication<Application>().startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                            data = Uri.parse("package:${getApplication<Application>().packageName}")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            }
        }
    }

    fun toggleTask(id: String) {
        val task = state.value.tasks.firstOrNull { it.id == id }
        AnuSessionManager.toggleTask(id)
        if (task != null) {
            if (task.isCompleted) AnuTaskAlarmScheduler.schedule(getApplication(), task.copy(isCompleted = false))
            else AnuTaskAlarmScheduler.cancel(getApplication(), task.id)
        }
    }

    fun deleteTask(id: String) {
        AnuTaskAlarmScheduler.cancel(getApplication(), id)
        AnuSessionManager.deleteTask(id)
    }

    fun setVisionActive(active: Boolean) = AnuSessionManager.setVisionActive(active)
    fun setVisionDescription(desc: String) = AnuSessionManager.setVisionDescription(desc)

    /** One-shot camera analysis is routed into the SAME Anu Live session. */
    fun analyzeVisionFrame(jpegBytes: ByteArray, prompt: String, onComplete: ((String) -> Unit)? = null) {
        if (jpegBytes.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            ensureSessionReady()
            val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            AnuSessionManager.sendVisionFrame(base64)
            val language = when (state.value.language) {
                AnuLanguage.ODIA -> "Respond in natural Odia."
                AnuLanguage.HINDI -> "Respond in natural Hindi."
                AnuLanguage.SANTALI -> "Respond in natural Santali."
                AnuLanguage.ENGLISH -> "Respond in clear natural English."
            }
            val assistantName = AnuSettingsStore.getInstance(getApplication()).resolvedAssistantName()
            AnuSessionManager.sendText(
                "[LIVE CAMERA VISION] $prompt $language " +
                    "Use the latest camera frame as your only visual evidence. " +
                    "Answer aloud as $assistantName. Do not use screen/accessibility data and do not invent anything outside the visible camera frame."
            )
            withContext(Dispatchers.Main) { onComplete?.invoke("$assistantName is analyzing the live camera view and will answer aloud.") }
        }
    }

    /** Silent high-precision camera/gallery analysis (OCR, Translate, Solve, Identify, QR) via Gemini Vision API. */
    fun analyzeVisionSilent(
        jpegBytes: ByteArray,
        prompt: String,
        speakAloud: Boolean = false,
        onResult: ((String, String?) -> Unit)? = null
    ) {
        if (jpegBytes.isEmpty()) return
        val app = getApplication<Application>()
        val store = AnuSettingsStore.getInstance(app)
        val key = store.customGeminiKey.trim()
        val assistantName = store.resolvedAssistantName()
        if (key.isBlank()) {
            val msg = "Please add your Gemini API key in Settings -> Personal -> Secrets to use $assistantName Vision Lens."
            AnuSessionManager.setVisionDescription(msg)
            onResult?.invoke(msg, null)
            return
        }
        val languageHint = when (state.value.language) {
            AnuLanguage.ODIA -> "Respond clearly in natural Odia (except verbatim OCR text or URLs)."
            AnuLanguage.HINDI -> "Respond clearly in natural Hindi (except verbatim OCR text or URLs)."
            AnuLanguage.SANTALI -> "Respond clearly in natural Santali (except verbatim OCR text or URLs)."
            AnuLanguage.ENGLISH -> "Respond clearly in concise natural English."
        }
        val instruction = "$prompt\n$languageHint Be accurate, well-formatted, and concise. Do not hallucinate details not visible in the image."
        GeminiVisionClient(key).analyze(
            bytes = jpegBytes,
            mimeType = "image/jpeg",
            instruction = instruction,
            callback = object : GeminiVisionClient.Callback {
                override fun onSuccess(text: String) {
                    val clean = text.trim()
                    val urlMatch = Regex("https?://[^\\s\\)\\]>\"']+").find(clean)?.value
                    AnuSessionManager.setVisionDescription(clean)
                    viewModelScope.launch(Dispatchers.Main) {
                        if (speakAloud && store.chatVoiceReplyEnabled) {
                            AnuSpeechHelper.speak(app, clean)
                        }
                        onResult?.invoke(clean, urlMatch)
                    }
                }

                override fun onError(message: String) {
                    val err = "Vision error: $message"
                    AnuSessionManager.setVisionDescription(err)
                    viewModelScope.launch(Dispatchers.Main) {
                        onResult?.invoke(err, null)
                    }
                }
            }
        )
    }

    fun onDocumentContextUpdated() = AnuSessionManager.onDocumentContextUpdated()

    fun onApiKeyUpdated(newKey: String) = AnuSessionManager.onApiKeyUpdated(newKey)
    fun onSettingsUpdated() = AnuSessionManager.onSettingsUpdated()
    override fun onCleared() { super.onCleared() }
}