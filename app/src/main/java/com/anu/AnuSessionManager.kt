package com.anu

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import com.anu.data.local.AnuDataRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AnuCategorizedSession(
    val sessionId: String,
    val category: String,
    val title: String,
    val updatedAtMillis: Long,
    val messages: List<ChatMessage>
)

/** Manages persistent Gemini Live WebSocket session lifecycle across views. */
object AnuSessionManager {
    private lateinit var app: Application
    private val _state = MutableStateFlow(AnuUiState())
    val state: StateFlow<AnuUiState> = _state
    private val _liveMicMuted = MutableStateFlow(false)
    val liveMicMuted: StateFlow<Boolean> = _liveMicMuted
    private var client: GeminiLiveClient? = null
    private var audioEngine: AudioEngine? = null
    @Volatile private var currentSessionId: String = "sess_${System.currentTimeMillis()}"
    @Volatile private var modelSpeaking = false
    @Volatile private var proactivePlaybackOnly = false
    @Volatile private var pendingDisconnectAfterTurn = false
    private var initialized = false
    private var connectionGeneration = 0L
    private var reconnectJob: Job? = null
    private var sessionRenewalJob: Job? = null
    private val repository: AnuDataRepository by lazy { AnuDataRepository.getInstance(app) }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val phoneControls by lazy { PhoneControlManager(app) }
    private val prefs by lazy { app.getSharedPreferences("anu_session", 0) }
    private val idleQuotes = mapOf(
        AnuLanguage.ODIA to listOf("କୁହ କଣ ହେଲା? ମୁଁ ସବୁ ଶୁଣୁଛି।", "କଣ କରିବା ଦରକାର କୁହ, ମୁଁ ଏଠାଏ ଅଛି।", "ଆପଣ ଠିକ ଅଛନ୍ତି?", "ମୁଁ ସବୁ ବୁଝିପାରିଛି।"),
        AnuLanguage.HINDI to listOf("आप कहें, मैं सुन रहा हूँ।", "क्या बताना चाहते हो?", "मैं यहाँ हूँ।", "बस कहो, मैं समझ जाऊँगा।"),
        AnuLanguage.ENGLISH to listOf("What's up? I'm listening.", "Tell me something.", "I'm here for you.", "What can I do for you?"),
        AnuLanguage.SANTALI to listOf("Aha kan da? Menda hor asa.", "Insaan me khob asa.", "Insaan hor asa.", "Re kan a me, menda hor asa.")
    )

    fun initialize(application: Application) {
        app = application
        if (initialized) return
        initialized = true
        currentSessionId = "sess_${System.currentTimeMillis()}"
        prefs.edit().putBoolean("active", false).apply()
        val language = runCatching { AnuLanguage.valueOf(prefs.getString("language", AnuLanguage.ODIA.name) ?: AnuLanguage.ODIA.name) }.getOrDefault(AnuLanguage.ODIA)
        // Always start a fresh visual chat thread when the app restarts cleanly while keeping categorized history archived in Room.
        _state.value = AnuUiState(language = language, quote = idleQuotes[language]?.random().orEmpty(), tasks = loadTasks(), chatMessages = emptyList())
        scope.launch { runCatching { repository.allMemoriesFlow.collect { memories -> _state.update { it.copy(memories = memories) } } } }
    }

    fun setLanguage(lang: AnuLanguage) { ensureInitialized(); prefs.edit().putString("language", lang.name).apply(); _state.update { it.copy(language = lang, quote = idleQuotes[lang]?.random().orEmpty()) } }
    fun connect() { ensureInitialized(); prefs.edit().putBoolean("active", true).putBoolean("manual_mic_off", false).apply(); startForegroundService(); connectInternal() }
    fun connectForProactive(prompt: String) { ensureInitialized(); val wasDisconnected = _state.value.connectionState == ConnectionState.DISCONNECTED; if (wasDisconnected) { proactivePlaybackOnly = true; connectInternal() }; sendText(prompt) }

    fun pauseLiveVoiceIfActive() {
        ensureInitialized()
        if (!proactivePlaybackOnly && isConnected()) {
            disconnect()
        }
    }

    suspend fun getMemoriesSnapshot(): List<String> {
        ensureInitialized()
        return runCatching { repository.getAllMemories() }.getOrDefault(emptyList())
    }

    suspend fun getChatMessagesSnapshot(): List<ChatMessage> {
        ensureInitialized()
        return runCatching { repository.getAllChatMessages() }.getOrDefault(emptyList())
    }

    fun getTasksSnapshot(): List<AnuTask> {
        ensureInitialized()
        return _state.value.tasks
    }

    suspend fun mergeBackupBundle(
        memories: List<String>,
        messages: List<ChatMessage>,
        tasks: List<AnuTask>
    ) {
        ensureInitialized()
        memories.forEach { fact ->
            val clean = fact.trim()
            if (clean.isNotBlank()) repository.saveMemory(clean)
        }
        if (messages.isNotEmpty()) {
            val existing = repository.getAllChatMessages()
            val existingKeys = existing.map { "${it.id}|${it.role.name}|${it.timestampMillis}|${it.text.trim()}" }.toHashSet()
            messages.filter { it.text.isNotBlank() }.forEach { msg ->
                val key = "${msg.id}|${msg.role.name}|${msg.timestampMillis}|${msg.text.trim()}"
                if (existingKeys.add(key)) {
                    repository.saveChatMessage(msg)
                }
            }
        }
        if (tasks.isNotEmpty()) {
            val current = _state.value.tasks
            val seen = current.map { "${it.title.trim().lowercase()}|${it.timeLabel.trim().lowercase()}" }.toMutableSet()
            val merged = current.toMutableList()
            tasks.forEach { t ->
                val sig = "${t.title.trim().lowercase()}|${t.timeLabel.trim().lowercase()}"
                if (t.title.isNotBlank() && seen.add(sig)) {
                    merged.add(t)
                    if (!t.isCompleted) AnuTaskAlarmScheduler.schedule(app, t)
                }
            }
            _state.update { it.copy(tasks = merged) }
            saveTasks(merged)
        }
    }

    fun setLiveMicMuted(muted: Boolean) {
        ensureInitialized()
        _liveMicMuted.value = muted
        if (!isConnected()) return
        if (muted) {
            audioEngine?.stopRecording()
            _state.update { s ->
                val nextConn = if (s.connectionState == ConnectionState.LISTENING) ConnectionState.IDLE else s.connectionState
                s.copy(connectionState = nextConn, inputLevel = 0f)
            }
        } else if (!modelSpeaking && prefs.getBoolean("active", false) && !proactivePlaybackOnly) {
            audioEngine?.startRecording()
            _state.update { it.copy(connectionState = ConnectionState.LISTENING) }
        }
    }

    fun setSpeakerMuted(muted: Boolean) {
        ensureInitialized()
        runCatching { AnuSettingsStore.getInstance(app).chatVoiceReplyEnabled = !muted }
        audioEngine?.setOutputMuted(muted)
        if (muted) AnuSpeechHelper.stop()
    }

    fun suspendRecordingForSampling(): Boolean {
        ensureInitialized()
        if (!isConnected() || _liveMicMuted.value || proactivePlaybackOnly || audioEngine == null) return false
        audioEngine?.stopRecording()
        return true
    }

    fun resumeRecordingAfterSampling(wasRecording: Boolean) {
        ensureInitialized()
        AnuVoiceGuardianManager.resetTransientState()
        if (wasRecording && isConnected() && !_liveMicMuted.value && !modelSpeaking && prefs.getBoolean("active", false) && !proactivePlaybackOnly) {
            audioEngine?.startRecording()
        }
    }

    fun sendSmartChat(text: String) {
        ensureInitialized()
        val clean = text.trim()
        if (clean.isBlank()) return
        if (isConnected()) {
            sendText(clean)
        } else {
            sendSilentChat(clean)
        }
    }

    fun disconnect() {
        ensureInitialized(); _liveMicMuted.value = false; prefs.edit().putBoolean("active", false).putBoolean("manual_mic_off", true).apply(); reconnectJob?.cancel(); reconnectJob = null; sessionRenewalJob?.cancel(); sessionRenewalJob = null
        proactivePlaybackOnly = false; pendingDisconnectAfterTurn = false; connectionGeneration++; client?.disconnect(); audioEngine?.release(); client = null; audioEngine = null; modelSpeaking = false; AnuVoiceGuardianManager.resetTransientState(); stopForegroundService()
        _state.update { it.copy(connectionState = ConnectionState.DISCONNECTED, inputLevel = 0f, outputLevel = 0f, isAnuResponding = false) }
    }

    fun startVisionSession() { ensureInitialized(); prefs.edit().putBoolean("active", true).apply(); startForegroundService(); if (!isConnected()) connectInternal() }
    fun sendVisionFrame(base64Jpeg: String) { ensureInitialized(); if (base64Jpeg.isNotBlank() && isConnected() && _state.value.isVisionActive) client?.sendVideoFrame(base64Jpeg) }
    fun syncScreenVision() { client?.syncScreenVision() }
    fun restoreIfNeeded() { ensureInitialized(); if (prefs.getBoolean("active", false) && !isConnected()) connectInternal() }

    fun setVisionActive(active: Boolean) {
        ensureInitialized()
        _state.update { it.copy(isVisionActive = active, visionDescription = if (active) it.visionDescription else if (it.visionDescription.isBlank()) "Live Vision is OFF. The last camera observation is unavailable." else it.visionDescription) }
        if (isConnected()) client?.sendText(if (active) "[VISION STATE] Live Vision is ON. Current camera frames may be used as current visual evidence." else "[VISION STATE] Live Vision is OFF. You cannot see through the camera. You can only reference the last saved vision snapshot, if available.")
    }
    fun setVisionDescription(description: String) { _state.update { it.copy(visionDescription = description) } }

    fun sendText(text: String) {
        ensureInitialized(); val clean = text.trim(); if (clean.isBlank()) return
        val proactive = clean.startsWith("[PROACTIVE SYSTEM EVENT]")
        if (!proactive) {
            AnuVoiceGuardianManager.noteTypedPrompt()
            ProactiveEventEngine.noteUserActivity()
            val msg = ChatMessage(UUID.randomUUID().toString(), ChatRole.USER, clean, System.currentTimeMillis())
            _state.update { it.copy(chatMessages = it.chatMessages + msg, error = null, isAnuResponding = true) }
            val sid = currentSessionId
            scope.launch {
                repository.saveChatMessage(msg, sid)
                recordSessionActivity(sid, msg)
            }
        } else _state.update { it.copy(error = null, isAnuResponding = true) }
        val key = runCatching { AnuSettingsStore.getInstance(app)?.customGeminiKey?.trim().orEmpty() }.getOrDefault("")
        if (key.isBlank()) {
            if (!proactive) {
                val msg = ChatMessage(UUID.randomUUID().toString(), ChatRole.ANU, "Please add your Gemini API key in Settings.", System.currentTimeMillis())
                _state.update { it.copy(chatMessages = it.chatMessages + msg, isAnuResponding = false) }
                val sid = currentSessionId
                scope.launch { repository.saveChatMessage(msg, sid) }
            }
            return
        }
        if (!isConnected()) connectInternal()
        val payload = if (proactive) clean else "[System Clock (IST / Asia/Kolkata): ${AnuTimeHelper.nowIstFormatted()}]\n$clean"
        client?.sendText(payload)
    }

    fun addTask(title: String, time: String) { val task = AnuTask(UUID.randomUUID().toString(), title, time, false); val updated = _state.value.tasks + task; _state.update { it.copy(tasks = updated) }; saveTasks(updated); AnuTaskAlarmScheduler.schedule(app, task) }
    fun toggleTask(id: String) { val task = _state.value.tasks.firstOrNull { it.id == id } ?: return; val updated = task.copy(isCompleted = !task.isCompleted); val updatedList = _state.value.tasks.map { if (it.id == id) updated else it }; _state.update { s -> s.copy(tasks = updatedList) }; saveTasks(updatedList); if (updated.isCompleted) AnuTaskAlarmScheduler.cancel(app, id) else AnuTaskAlarmScheduler.schedule(app, updated) }
    fun deleteTask(id: String) { val updatedList = _state.value.tasks.filterNot { it.id == id }; _state.update { s -> s.copy(tasks = updatedList) }; saveTasks(updatedList); AnuTaskAlarmScheduler.cancel(app, id) }

    private fun saveTasks(tasks: List<AnuTask>) {
        val array = JSONArray(); tasks.forEach { t -> array.put(JSONObject().apply { put("id", t.id); put("title", t.title); put("time", t.timeLabel); put("done", t.isCompleted) }) }
        prefs.edit().putString("saved_tasks", array.toString()).apply()
        runCatching { AnuHomeWidgetProvider.refreshAll(app) }
    }
    private fun loadTasks(): List<AnuTask> {
        val raw = prefs.getString("saved_tasks", null) ?: return emptyList()
        return runCatching { val array = JSONArray(raw); buildList { for (i in 0 until array.length()) { val o = array.optJSONObject(i) ?: continue; add(AnuTask(o.optString("id"), o.optString("title"), o.optString("time"), o.optBoolean("done", false))) } } }.getOrDefault(emptyList())
    }
    fun restoreChatHistory(messages: List<ChatMessage>) {
        ensureInitialized()
        val clean = messages.filter { it.text.isNotBlank() }
        val sid = currentSessionId
        scope.launch {
            repository.deleteChatSession(sid)
            clean.forEach { repository.saveChatMessage(it, sid) }
            clean.firstOrNull { it.role == ChatRole.USER }?.let { recordSessionActivity(sid, it) }
            _state.update { it.copy(chatMessages = clean, isAnuResponding = false, error = null) }
        }
    }

    fun startNewChatSession() {
        ensureInitialized()
        currentSessionId = "sess_${System.currentTimeMillis()}"
        _state.update { it.copy(chatMessages = emptyList(), isAnuResponding = false, error = null) }
    }

    suspend fun loadCategorizedHistorySessions(): List<AnuCategorizedSession> {
        ensureInitialized()
        val store = runCatching { AnuSettingsStore.getInstance(app) }.getOrNull()
        val allEntities = runCatching { repository.getAllChatEntities() }.getOrDefault(emptyList())
        if (allEntities.isEmpty()) return emptyList()
        return allEntities
            .groupBy { it.sessionId.ifBlank { "default_session" } }
            .map { (sid, rows) ->
                val msgs = rows.sortedBy { it.timestamp }.map {
                    ChatMessage(
                        id = it.id,
                        role = when (it.role.uppercase()) {
                            "USER" -> ChatRole.USER
                            "SYSTEM" -> ChatRole.SYSTEM
                            else -> ChatRole.ANU
                        },
                        text = it.text,
                        timestampMillis = it.timestamp
                    )
                }
                val (storedCat, storedTitle, storedTime) = store?.getChatSessionMeta(sid) ?: Triple("General", "", 0L)
                val firstUser = msgs.firstOrNull { m -> m.role == ChatRole.USER }?.text?.trim().orEmpty()
                val category = if (sid == "default_session" || storedCat == "General") {
                    inferCategoryFromMessages(msgs, storedCat)
                } else storedCat
                val title = storedTitle.ifBlank {
                    if (firstUser.isNotBlank()) firstUser.take(52)
                    else msgs.firstOrNull()?.text?.take(52) ?: "Archived Conversation"
                }
                val latestTs = maxOf(storedTime, msgs.maxOfOrNull { it.timestampMillis } ?: 0L)
                AnuCategorizedSession(sid, category, title, latestTs, msgs)
            }
            .sortedByDescending { it.updatedAtMillis }
    }

    fun openArchivedSession(sessionId: String, messages: List<ChatMessage>) {
        ensureInitialized()
        currentSessionId = sessionId.ifBlank { "sess_${System.currentTimeMillis()}" }
        _state.update { it.copy(chatMessages = messages, isAnuResponding = false, error = null) }
    }

    fun deleteArchivedSession(sessionId: String) {
        ensureInitialized()
        scope.launch {
            repository.deleteChatSession(sessionId)
            runCatching { AnuSettingsStore.getInstance(app).deleteChatSessionMeta(sessionId) }
            if (currentSessionId == sessionId) {
                _state.update { it.copy(chatMessages = emptyList(), isAnuResponding = false) }
            }
        }
    }

    private fun inferCategoryFromMessages(messages: List<ChatMessage>, fallback: String = "General"): String {
        val sample = messages.take(4).joinToString(" ") { it.text }.lowercase()
        return when {
            sample.contains("kotlin") || sample.contains("python") || sample.contains("code") ||
                sample.contains("bug") || sample.contains("error") || sample.contains("function") ||
                sample.contains("api") || sample.contains("gradle") -> "Coding & Tech"
            sample.contains("youtube") || sample.contains("thumbnail") || sample.contains("hook") ||
                sample.contains("script") || sample.contains("seo") || sample.contains("video") -> "Creator & YouTube"
            sample.contains("study") || sample.contains("formula") || sample.contains("physics") ||
                sample.contains("math") || sample.contains("explain") || sample.contains("exam") ||
                sample.contains("solve") || sample.contains("ଗଣିତ") || sample.contains("ପାଠ") -> "Study & Learning"
            sample.contains("search") || sample.contains("news") || sample.contains("weather") ||
                sample.contains("wikipedia") || sample.contains("research") -> "Research & Web"
            sample.contains("reminder") || sample.contains("alarm") || sample.contains("call") ||
                sample.contains("timer") || sample.contains("email") || sample.contains("ଗୀତ") -> "Voice & Daily"
            else -> fallback.ifBlank { "General" }
        }
    }

    private fun recordSessionActivity(sessionId: String, msg: ChatMessage) {
        runCatching {
            val store = AnuSettingsStore.getInstance(app)
            val existing = store.getChatSessionMeta(sessionId)
            val subCat = when (store.activeChatSubAgent) {
                "Coder", "Coder (Custom)" -> "Coding & Tech"
                "YouTube Creator" -> "Creator & YouTube"
                "Study Tutor" -> "Study & Learning"
                "Researcher" -> "Research & Web"
                else -> inferCategoryFromMessages(listOf(msg), "General")
            }
            val finalCat = if (existing.second.isNotBlank() && existing.first != "General") existing.first else subCat
            val title = if (msg.role == ChatRole.USER) msg.text.trim().take(52) else existing.second.ifBlank { "Conversation" }
            store.recordChatSessionMeta(sessionId, finalCat, title, msg.text.trim().take(110), msg.timestampMillis)
        }
    }

    fun onDocumentContextUpdated() {
        ensureInitialized()
        if (isConnected()) reconnect()
    }

    fun onApiKeyUpdated(newKey: String) { if (newKey.isNotBlank()) _state.update { it.copy(error = null) } }
    fun onSettingsUpdated() { if (isConnected()) reconnect() }
    fun reconnectForCriticalSettings() { if (isConnected()) reconnect() }
    fun clearMemories() { ensureInitialized(); scope.launch { repository.clearMemories() }; _state.update { it.copy(memories = emptyList()) } }
    fun addMemory(fact: String) {
        ensureInitialized()
        val clean = fact.trim()
        if (clean.isBlank()) return
        scope.launch { repository.saveMemory(clean) }
    }
    fun removeMemory(fact: String) {
        ensureInitialized()
        val clean = fact.trim()
        if (clean.isBlank()) return
        scope.launch { repository.removeMemory(clean) }
    }

    fun sendSilentChat(text: String) {
        ensureInitialized()
        val clean = text.trim()
        if (clean.isBlank()) return
        ProactiveEventEngine.noteUserActivity()
        val userMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.USER, clean, System.currentTimeMillis())
        val sid = currentSessionId
        val snapshotHistory = _state.value.chatMessages
        _state.update { it.copy(chatMessages = it.chatMessages + userMsg, error = null, isAnuResponding = true) }
        scope.launch(Dispatchers.IO) {
            repository.saveChatMessage(userMsg, sid)
            recordSessionActivity(sid, userMsg)
            val reminderReply = AnuReminderCommand.trySchedule(app, clean)
            if (reminderReply != null) {
                val replyText = "Reminder set: $clean"
                val replyMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.ANU, replyText, System.currentTimeMillis())
                repository.saveChatMessage(replyMsg, sid)
                _state.update { it.copy(chatMessages = it.chatMessages + replyMsg, isAnuResponding = false) }
                if (runCatching { AnuSettingsStore.getInstance(app).chatVoiceReplyEnabled }.getOrDefault(true)) {
                    AnuSpeechHelper.speak(app, replyText)
                }
                return@launch
            }
            val settings = runCatching { AnuSettingsStore.getInstance(app) }.getOrNull()
            val subAgent = settings?.activeChatSubAgent ?: "General"
            val useCodingRouter = subAgent == "Coder (Custom)" && settings != null &&
                settings.customProvidersEnabled && settings.codingModelsOrder.split(',').firstOrNull()?.trim()?.startsWith("gemini-") == false
            if (useCodingRouter && settings != null) {
                val fullCoderPrompt = "${buildSystemInstruction()}\n\nUSER CODE/TECH TASK:\n$clean"
                val latch = java.util.concurrent.CountDownLatch(1)
                var coderReply = ""
                CodingModelRouter(settings).generate(fullCoderPrompt, object : CodingModelRouter.Callback {
                    override fun onSuccess(text: String, model: String) {
                        coderReply = "$text\n\n_[$model]_"
                        latch.countDown()
                    }
                    override fun onError(message: String) {
                        coderReply = ""
                        latch.countDown()
                    }
                })
                runCatching { latch.await(60, java.util.concurrent.TimeUnit.SECONDS) }
                if (coderReply.isNotBlank()) {
                    val replyMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.ANU, coderReply, System.currentTimeMillis())
                    repository.saveChatMessage(replyMsg, sid)
                    _state.update { it.copy(chatMessages = it.chatMessages + replyMsg, isAnuResponding = false) }
                    if (settings.chatVoiceReplyEnabled) AnuSpeechHelper.speak(app, coderReply)
                    return@launch
                }
            }
            val apiKey = settings?.customGeminiKey?.trim().orEmpty()
            val replyText = if (apiKey.isBlank()) {
                "Please add your Gemini API key in Settings -> Personal."
            } else {
                AnuTextChatClient.generateReply(
                    apiKey = apiKey,
                    systemInstruction = buildSystemInstruction(),
                    history = snapshotHistory + userMsg,
                    latestUserPrompt = clean,
                    tools = buildToolDeclarations(),
                    executeTool = { name, args -> executeTool(name, args, fromLiveVoice = false) }
                ).getOrElse { err -> "Could not reply right now: ${err.message ?: "unknown error"}" }
            }
            val replyMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.ANU, replyText, System.currentTimeMillis())
            repository.saveChatMessage(replyMsg, sid)
            _state.update { it.copy(chatMessages = it.chatMessages + replyMsg, isAnuResponding = false) }
            val shouldTurnOffAfterChat = pendingDisconnectAfterTurn
            if (shouldTurnOffAfterChat) {
                pendingDisconnectAfterTurn = false
            }
            if (runCatching { AnuSettingsStore.getInstance(app).chatVoiceReplyEnabled }.getOrDefault(true)) {
                AnuSpeechHelper.speak(app, replyText)
            }
            if (shouldTurnOffAfterChat) {
                disconnect()
            }
        }
    }

    fun regenerateLastResponse() {
        ensureInitialized()
        val lastUser = _state.value.chatMessages.lastOrNull { it.role == ChatRole.USER } ?: return
        regenerateForUserMessage(lastUser.id)
    }

    fun regenerateForUserMessage(messageId: String) {
        ensureInitialized()
        val msgs = _state.value.chatMessages
        val targetIdx = msgs.indexOfFirst { it.id == messageId && it.role == ChatRole.USER }
            .takeIf { it >= 0 } ?: msgs.indexOfLast { it.role == ChatRole.USER }
        if (targetIdx < 0) return
        val promptText = msgs[targetIdx].text.removePrefix("You:").trim()
        if (promptText.isBlank()) return
        val kept = msgs.take(targetIdx)
        val sid = currentSessionId
        scope.launch(Dispatchers.IO) {
            repository.deleteChatSession(sid)
            kept.forEach { repository.saveChatMessage(it, sid) }
            _state.update { it.copy(chatMessages = kept) }
            sendSmartChat(promptText)
        }
    }

    fun activateModeMacro(modeName: String): String {
        ensureInitialized()
        return phoneControls.applyModeMacro(modeName)
    }

    fun sendSilentAttachment(name: String, mimeType: String, bytes: ByteArray, prompt: String) {
        ensureInitialized()
        ProactiveEventEngine.noteUserActivity()
        val cleanPrompt = prompt.trim()
        val userText = if (cleanPrompt.isBlank()) "[Attachment: $name]" else "[Attachment: $name]\n$cleanPrompt"
        val sid = currentSessionId
        val userMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.USER, userText, System.currentTimeMillis())
        _state.update { it.copy(chatMessages = it.chatMessages + userMsg, error = null, isAnuResponding = true) }
        scope.launch {
            repository.saveChatMessage(userMsg, sid)
            recordSessionActivity(sid, userMsg)
        }

        val apiKey = runCatching { AnuSettingsStore.getInstance(app).customGeminiKey.trim() }.getOrDefault("")
        val instruction = if (cleanPrompt.isBlank()) {
            "Analyze this attachment ($name) and explain the key content clearly in the user's preferred language."
        } else {
            cleanPrompt
        }
        GeminiVisionClient(apiKey).analyze(bytes, mimeType, instruction, object : GeminiVisionClient.Callback {
            override fun onSuccess(text: String) {
                val replyMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.ANU, text, System.currentTimeMillis())
                scope.launch { repository.saveChatMessage(replyMsg, sid) }
                _state.update { it.copy(chatMessages = it.chatMessages + replyMsg, isAnuResponding = false) }
                if (runCatching { AnuSettingsStore.getInstance(app).chatVoiceReplyEnabled }.getOrDefault(true)) {
                    AnuSpeechHelper.speak(app, text)
                }
            }

            override fun onError(message: String) {
                val replyMsg = ChatMessage(UUID.randomUUID().toString(), ChatRole.ANU, "Could not analyze $name: $message", System.currentTimeMillis())
                scope.launch { repository.saveChatMessage(replyMsg, sid) }
                _state.update { it.copy(chatMessages = it.chatMessages + replyMsg, isAnuResponding = false) }
            }
        })
    }
    fun clearChatHistory() {
        ensureInitialized()
        val sid = currentSessionId
        scope.launch {
            repository.deleteChatSession(sid)
            runCatching { AnuSettingsStore.getInstance(app).deleteChatSessionMeta(sid) }
        }
        _state.update { it.copy(chatMessages = emptyList()) }
    }

    fun clearAllArchivedChats() {
        ensureInitialized()
        scope.launch {
            repository.clearChatMessages()
            runCatching { AnuSettingsStore.getInstance(app).chatSessionMetaJson = "{}" }
        }
        _state.update { it.copy(chatMessages = emptyList()) }
    }
    fun dismissError() { ensureInitialized(); _state.update { it.copy(error = null) } }

    private fun currentAssistantName(): String =
        runCatching { AnuSettingsStore.getInstance(app).resolvedAssistantName() }.getOrDefault("Anu")

    private fun conversationContext(): String = runCatching {
        val persistedMessages = runBlocking(Dispatchers.IO) { repository.getAllChatMessages() }.takeLast(40)
        val persistedMemories = runBlocking(Dispatchers.IO) { repository.getAllMemories() }.takeLast(30)
        val settings = AnuSettingsStore.getInstance(app); val assistantOrb = settings.resolvedOrbLabel()
        val recent = persistedMessages.joinToString("\n") { msg -> "${if (msg.role == ChatRole.USER) "USER" else assistantOrb}: ${msg.text.take(900)}" }
        val memories = persistedMemories.joinToString("\n") { it.take(700) }
        val userName = settings.userName.trim(); val favoriteSong = settings.favoriteSong.trim(); val youtubeChannel = settings.youtubeChannel.trim()
        buildString {
            append("PERSISTENT MEMORY CONTEXT. This is stored history, NOT current sensory evidence.\n")
            if (userName.isNotBlank()) append("User's saved name: $userName\n")
            if (favoriteSong.isNotBlank()) append("User's saved favorite song: $favoriteSong\n")
            if (youtubeChannel.isNotBlank()) { append("User's saved YouTube channel: $youtubeChannel\n"); append("If the user mentions this saved YouTube channel by its name, URL, handle, or channel ID, treat it as their configured channel. When they ask to open it, use YouTube/openApp or a web URL as appropriate; do not ignore the saved channel setting.\n") }
            if (memories.isNotBlank()) append("Saved user memories:\n$memories\n")
            if (recent.isNotBlank()) append("Previous conversation:\n$recent\n")
            val documentContext = AnuDocumentContextStore.readContext(app)
            if (documentContext.isNotBlank()) {
                append("ACTIVE DOCUMENT CONTEXT. The user uploaded this document for later questions. Do NOT display, dump, quote, summarize, or analyze the document merely because it was uploaded. Keep it as private working context and use it only when answering the user's later question. If the question is unrelated, ignore the document. If the requested fact is not present, say so.\n")
                append(documentContext)
                append("\nEND ACTIVE DOCUMENT CONTEXT.\n")
            }
            append("User current mood: ${settings.userMoodTitle} (${settings.userMoodSubtitle})\n")
            append("Current India Time (IST): ${AnuTimeHelper.nowIstFormatted()}\n")
            val browserSnap = AnuBrowserBridge.state.value
            val activeBrowserText = if (browserSnap.preferBackgroundInContext && browserSnap.backgroundText.isNotBlank()) {
                browserSnap.backgroundText
            } else {
                browserSnap.pageText
            }
            val activeBrowserTitle = if (browserSnap.preferBackgroundInContext && browserSnap.backgroundTitle.isNotBlank()) {
                browserSnap.backgroundTitle
            } else {
                browserSnap.title
            }
            val activeBrowserUrl = if (browserSnap.preferBackgroundInContext && browserSnap.backgroundUrl.isNotBlank()) {
                browserSnap.backgroundUrl
            } else {
                browserSnap.currentUrl
            }
            if (activeBrowserText.isNotBlank()) {
                append("ACTIVE BUILT-IN BROWSER PAGE:\n")
                if (activeBrowserTitle.isNotBlank()) append("Title: $activeBrowserTitle\n")
                append("URL: $activeBrowserUrl\n")
                append("Page text excerpt:\n${activeBrowserText.take(6000)}\nEND BUILT-IN BROWSER PAGE.\n")
            }
            append("Use stored history when the user asks what was discussed before. Never invent a memory. If a fact is absent, say it is not in memory.\n")
            append("AUTOMATION VERIFICATION RULES: For any multi-step phone/UI task, treat the user request as a goal, not as a single action. After every UI action, inspect POST_ACTION_SCREEN/readScreen to confirm the expected state. If the expected state is not present, determine what actually happened from the current screen, correct the mistake with the appropriate visible control, and verify again. Do not blindly repeat a failed or wrong action. Continue one verified step at a time until the requested goal is complete. If a step changes the screen unexpectedly, recover from the actual current screen before continuing. Never report the overall task as complete unless the final target state is visibly verified.\n")
        }
    }.getOrDefault("PERSISTENT MEMORY CONTEXT unavailable. Do not invent memories.")

    private fun connectInternal() {
        reconnectJob?.cancel(); reconnectJob = null; sessionRenewalJob?.cancel(); sessionRenewalJob = null
        val generation = ++connectionGeneration
        val settings = runCatching { AnuSettingsStore.getInstance(app) }.getOrNull(); val apiKey = settings?.customGeminiKey?.trim().orEmpty()
        if (apiKey.isBlank()) { _state.update { it.copy(error = "Gemini API key is not configured", connectionState = ConnectionState.DISCONNECTED, isAnuResponding = false) }; return }
        client?.disconnect(); audioEngine?.release(); modelSpeaking = false; AnuVoiceGuardianManager.resetTransientState()
        _state.update { it.copy(connectionState = ConnectionState.CONNECTING, error = null, inputLevel = 0f, outputLevel = 0f, isAnuResponding = false) }
        var recordingPausedForEcho = false
        audioEngine = AudioEngine(
            { chunk ->
                val echoGuard = runCatching { AnuSettingsStore.getInstance(app).echoGuardEnabled }.getOrDefault(true)
                val isListeningOnly = _state.value.connectionState == ConnectionState.LISTENING
                val activeRecording = isListeningOnly &&
                    !modelSpeaking &&
                    !_liveMicMuted.value &&
                    !proactivePlaybackOnly &&
                    !AnuSpeechHelper.isSpeaking.value &&
                    connectionGeneration == generation &&
                    prefs.getBoolean("active", false)
                if (activeRecording) {
                    AnuVoiceGuardianManager.noteLiveAudioChunk(app, chunk)
                    client?.sendAudioChunk(chunk)
                } else if (echoGuard && (modelSpeaking || !isListeningOnly)) {
                    audioEngine?.stopRecording()
                }
            },
            { level ->
                if (connectionGeneration == generation) {
                    val safeLevel = if (!modelSpeaking && _state.value.connectionState == ConnectionState.LISTENING && !_liveMicMuted.value) level else 0f
                    _state.update { it.copy(inputLevel = safeLevel) }
                }
            },
            { level ->
                if (connectionGeneration == generation) {
                    _state.update { s ->
                        s.copy(
                            outputLevel = level,
                            connectionState = if (level > 0.03f || modelSpeaking) ConnectionState.SPEAKING else s.connectionState
                        )
                    }
                }
            }
        ).apply {
            val speakerMuted = settings?.let { !it.chatVoiceReplyEnabled } ?: false
            setOutputMuted(speakerMuted)
        }
        val assistantName = settings?.resolvedAssistantName() ?: "Anu"
        val voice = settings?.selectedVoiceSpeaker?.takeIf { it.isNotBlank() } ?: "Kore"
        client = GeminiLiveClient(apiKey = apiKey, voiceName = voice, assistantName = assistantName, callbacks = object : GeminiLiveClient.Callbacks {
            private var currentUserId: String? = null
            private var currentAnuId: String? = null
            private fun isCurrentSession() = connectionGeneration == generation && client != null && (prefs.getBoolean("active", false) || proactivePlaybackOnly)
            override fun onConnected() {
                if (!isCurrentSession()) return
                audioEngine?.startPlayback(); modelSpeaking = false
                if (prefs.getBoolean("active", false) && !proactivePlaybackOnly) {
                    if (!_liveMicMuted.value) audioEngine?.startRecording()
                    _state.update { it.copy(connectionState = if (_liveMicMuted.value) ConnectionState.IDLE else ConnectionState.LISTENING, error = null, inputLevel = 0f, outputLevel = 0f, isAnuResponding = false) }
                } else {
                    _state.update { it.copy(connectionState = ConnectionState.SPEAKING, error = null, inputLevel = 0f, outputLevel = 0f, isAnuResponding = false) }
                }
                sessionRenewalJob?.cancel(); sessionRenewalJob = scope.launch { delay(8 * 60 * 1000L); if (isCurrentSession()) { _state.update { it.copy(error = "Refreshing ${assistantName}'s Live session…") }; reconnect() } }
            }
            override fun onDisconnected() {
                if (connectionGeneration != generation) return
                if (!prefs.getBoolean("active", false)) proactivePlaybackOnly = false
                modelSpeaking = false; audioEngine?.stopRecording(); audioEngine?.flushPlayback(); _state.update { it.copy(inputLevel = 0f, outputLevel = 0f, isAnuResponding = false, connectionState = if (prefs.getBoolean("active", false)) ConnectionState.CONNECTING else ConnectionState.DISCONNECTED) }; if (prefs.getBoolean("active", false)) scheduleReconnect(generation)
            }
            override fun onError(message: String) {
                if (connectionGeneration != generation) return
                if (!prefs.getBoolean("active", false)) proactivePlaybackOnly = false
                modelSpeaking = false; audioEngine?.stopRecording(); audioEngine?.flushPlayback(); _state.update { it.copy(error = message, inputLevel = 0f, outputLevel = 0f, isAnuResponding = false, connectionState = if (prefs.getBoolean("active", false)) ConnectionState.CONNECTING else ConnectionState.DISCONNECTED) }; if (prefs.getBoolean("active", false)) scheduleReconnect(generation)
            }
            override fun onAudioChunk(base64Pcm: String) {
                if (!isCurrentSession()) return
                if (!modelSpeaking) {
                    modelSpeaking = true
                    val echoGuard = runCatching { AnuSettingsStore.getInstance(app).echoGuardEnabled }.getOrDefault(true)
                    if (echoGuard) {
                        recordingPausedForEcho = true
                        audioEngine?.stopRecording()
                    }
                    _state.update { it.copy(connectionState = ConnectionState.SPEAKING, inputLevel = 0f, outputLevel = 0f) }
                }
                audioEngine?.playChunkBase64(base64Pcm)
            }
            override fun onUserText(text: String) {
                if (!isCurrentSession()) return; val clean = text.removePrefix("You:").removePrefix("You :").trim(); if (clean.isBlank()) return; ProactiveEventEngine.noteUserActivity(); val last = _state.value.chatMessages.lastOrNull()
                val sid = currentSessionId
                if (last != null && last.id == currentUserId && last.role == ChatRole.USER) { val updated = last.copy(text = clean); _state.update { s -> s.copy(chatMessages = s.chatMessages.dropLast(1) + updated) }; scope.launch { repository.updateChatMessage(updated, sid); recordSessionActivity(sid, updated) } }
                else { val id = UUID.randomUUID().toString(); currentUserId = id; val msg = ChatMessage(id, ChatRole.USER, clean, System.currentTimeMillis()); _state.update { s -> s.copy(chatMessages = s.chatMessages + msg) }; scope.launch { repository.saveChatMessage(msg, sid); recordSessionActivity(sid, msg) } }
            }
            override fun onModelText(text: String) {
                if (!isCurrentSession()) return
                val echoGuard = runCatching { AnuSettingsStore.getInstance(app).echoGuardEnabled }.getOrDefault(true)
                if (echoGuard && !modelSpeaking && !proactivePlaybackOnly) {
                    modelSpeaking = true
                    recordingPausedForEcho = true
                    audioEngine?.stopRecording()
                    _state.update { it.copy(connectionState = ConnectionState.SPEAKING, inputLevel = 0f) }
                }
                val rawChunk = text.replace("\u0000", "")
                val clean = when {
                    rawChunk.startsWith("You:") -> rawChunk.removePrefix("You:")
                    rawChunk.startsWith("You :") -> rawChunk.removePrefix("You :")
                    else -> rawChunk
                }
                if (clean.isBlank()) return
                val sid = currentSessionId
                val last = _state.value.chatMessages.lastOrNull()
                if (last != null && last.id == currentAnuId && last.role == ChatRole.ANU) {
                    val updated = last.copy(text = java.text.Normalizer.normalize(last.text + clean, java.text.Normalizer.Form.NFC))
                    _state.update { s ->
                        s.copy(
                            chatMessages = s.chatMessages.dropLast(1) + updated,
                            isAnuResponding = false,
                            visionDescription = if (s.isVisionActive) updated.text else s.visionDescription
                        )
                    }
                    scope.launch { repository.updateChatMessage(updated, sid) }
                } else {
                    val trimmedFirst = clean.trimStart()
                    if (trimmedFirst.isBlank()) return
                    val id = UUID.randomUUID().toString()
                    currentAnuId = id
                    val msg = ChatMessage(id, ChatRole.ANU, trimmedFirst, System.currentTimeMillis())
                    _state.update { s ->
                        s.copy(
                            chatMessages = s.chatMessages + msg,
                            visionDescription = if (s.isVisionActive) trimmedFirst else s.visionDescription
                        )
                    }
                    scope.launch { repository.saveChatMessage(msg, sid) }
                }
            }
            override fun onInterrupted() {
                if (!isCurrentSession()) return
                modelSpeaking = false
                currentAnuId = null
                audioEngine?.flushPlayback()
                if (recordingPausedForEcho && prefs.getBoolean("active", false) && !proactivePlaybackOnly && !_liveMicMuted.value && !AnuSpeechHelper.isSpeaking.value) {
                    recordingPausedForEcho = false
                    audioEngine?.startRecording()
                } else {
                    recordingPausedForEcho = false
                }
                _state.update { it.copy(connectionState = if (!prefs.getBoolean("active", false)) ConnectionState.DISCONNECTED else if (_liveMicMuted.value) ConnectionState.IDLE else ConnectionState.LISTENING, inputLevel = 0f, outputLevel = 0f, isAnuResponding = false) }
            }
            override fun onTurnComplete() {
                if (!isCurrentSession()) return
                currentUserId = null
                currentAnuId = null
                _state.update { it.copy(isAnuResponding = false) }
                audioEngine?.whenPlaybackDrained {
                    if (pendingDisconnectAfterTurn) {
                        pendingDisconnectAfterTurn = false
                        AnuSpeechHelper.stop()
                        disconnect()
                    } else if (proactivePlaybackOnly) {
                        proactivePlaybackOnly = false
                        disconnect()
                    } else if (isCurrentSession()) {
                        modelSpeaking = false
                        val shouldResumeMic = prefs.getBoolean("active", false) && !_liveMicMuted.value && !AnuSpeechHelper.isSpeaking.value
                        if ((recordingPausedForEcho || shouldResumeMic) && !_liveMicMuted.value && !AnuSpeechHelper.isSpeaking.value) {
                            recordingPausedForEcho = false
                            audioEngine?.startRecording()
                        } else {
                            recordingPausedForEcho = false
                        }
                        _state.update { it.copy(connectionState = if (_liveMicMuted.value) ConnectionState.IDLE else ConnectionState.LISTENING, inputLevel = 0f, outputLevel = 0f) }
                    }
                }
            }
            override fun onToolCall(name: String, args: JSONObject, id: String) {
                if (!isCurrentSession()) return
                val result = runCatching { executeTool(name, args, fromLiveVoice = true) }.getOrElse { "Tool $name failed safely: ${it.message ?: "unknown error"}" }
                client?.sendToolResponse(name, id, result)
            }
        })
        client?.connect(buildSystemInstruction(), buildToolDeclarations())
    }

    private fun scheduleReconnect(generation: Long) { if (!prefs.getBoolean("active", false) || connectionGeneration != generation) return; if (reconnectJob?.isActive == true) return; reconnectJob = scope.launch { delay(1500L); if (prefs.getBoolean("active", false) && connectionGeneration == generation) connectInternal() } }

    private fun takeSelfieAutonomous(): String {
        val opened = phoneControls.openCamera(); if (!opened.startsWith("opened")) return opened; Thread.sleep(1200L)
        val flipped = listOf("switch camera", "flip", "switch", "front", "camera switch", "cameraswitch").any { label -> phoneControls.accessibilityAction("clicktext", label).startsWith("completed") }
        if (flipped) Thread.sleep(800L)
        val shutter = listOf("shutter", "capture", "take photo", "photo", "snap", "shoot").any { label -> phoneControls.accessibilityAction("clicktext", label).startsWith("completed") }
        return when { shutter && flipped -> "Selfie completed: camera opened, front camera selected, shutter clicked, and UI action verified."; shutter -> "Selfie completed: shutter action was verified."; flipped -> "Front camera selected, but shutter action could not be verified."; else -> "Camera opened, but could not flip to front or click shutter." }
    }

    private fun executeTool(name: String, args: JSONObject, fromLiveVoice: Boolean = false): String {
        val actionArg = args.optString("action").ifBlank { args.optString("command") }
        AnuVoiceGuardianManager.checkToolAuthorization(
            context = app,
            toolName = name,
            toolAction = actionArg,
            fromLiveVoice = fromLiveVoice,
            isLiveMicMuted = _liveMicMuted.value
        )?.let { return it }
        return when (name) {
        "openWebsite" -> {
            val raw = args.optString("url").trim()
            val showUi = args.optBoolean("showUi", false)
            if (raw.isBlank()) "invalid URL"
            else if (raw.startsWith("tel:", true) || raw.startsWith("mailto:", true) || raw.startsWith("whatsapp:", true) || raw.startsWith("intent:", true)) {
                runCatching { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(raw)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Opened: $raw" }
                    .getOrElse { "Failed to open link: ${it.message}" }
            } else {
                AnuBrowserBridge.browseInBackground(app, raw, showUi = showUi)
            }
        }
        "browseWeb", "searchWeb" -> {
            val target = args.optString("query").ifBlank { args.optString("url") }.trim()
            val showUi = args.optBoolean("showUi", false)
            if (target.isBlank()) "Query or URL is empty."
            else AnuBrowserBridge.browseInBackground(app, target, showUi = showUi)
        }
        "openBrowser" -> {
            val target = args.optString("url").ifBlank { args.optString("query") }.trim()
            val opened = AnuBrowserBridge.open(target.ifBlank { null })
            "Opened built-in browser at $opened."
        }
        "readBrowserPage", "readBrowser" -> AnuBrowserBridge.readCurrentPageSummary()
        "lookupContact", "findContact" -> phoneControls.findContact(args.optString("query").ifBlank { args.optString("name") })
        "placeCall", "callContact" -> phoneControls.verifyAndCall(
            query = args.optString("contactName").ifBlank { args.optString("name").ifBlank { args.optString("phoneNumber") } },
            specificPhone = args.optString("phoneNumber").takeIf { it.isNotBlank() },
            confirmed = args.optBoolean("confirmed", false)
        )
        "saveMemory", "rememberFact" -> {
            val fact = args.optString("fact").ifBlank { args.optString("text") }.trim()
            if (fact.isBlank()) "Nothing provided to remember."
            else {
                addMemory(fact)
                "Saved to ${currentAssistantName()} Memory: $fact"
            }
        }
        "openApp" -> verifyUiAfterAction(phoneControls.openApp(args.optString("appName")))
        "createTaskReminder", "setReminder", "addTask" -> { val title = args.optString("title").ifBlank { "Reminder" }; val time = args.optString("time").ifBlank { "8:00 PM" }; addTask(title, time); AnuHomeWidgetProvider.refreshAll(app); "Successfully created and scheduled task reminder '$title' for $time. It is now saved in the user's Tasks section." }
        "sendEmail" -> phoneControls.sendRealEmail(args.optString("to"), args.optString("subject"), args.optString("body"), args.optBoolean("confirmed", false))
        "sendSms" -> phoneControls.sendVerifiedSms(args.optString("recipient"), args.optString("message"), args.optBoolean("confirmed", false))
        "readNotifications" -> {
            val svc = AnuNotificationListenerService.instance
            if (svc == null) "Notification access is not enabled in Android Settings."
            else {
                val items = svc.readActiveNotifications()
                if (items.isEmpty()) "No active notifications right now." else items.take(10).joinToString("\n")
            }
        }
        "replyNotification" -> {
            val svc = AnuNotificationListenerService.instance
            svc?.replyToNotification(args.optString("query"), args.optString("replyText"))
                ?: "Notification access is not enabled."
        }
        "setAlarm" -> phoneControls.setAlarm(args.optInt("hour", 7), args.optInt("minute", 0), args.optString("message"))
        "setTimer" -> {
            val mins = args.optInt("minutes", 0)
            val secs = args.optInt("seconds", 0)
            phoneControls.setTimer((mins * 60 + secs).coerceAtLeast(10), args.optString("message"))
        }
        "clipboardAction" -> {
            val act = args.optString("action").lowercase().trim()
            if (act == "copy" || act == "write") phoneControls.writeClipboard(args.optString("text"))
            else phoneControls.readClipboard()
        }
        "activateMode" -> phoneControls.applyModeMacro(args.optString("mode"))
        "sendWhatsAppReport" -> {
            val store = AnuSettingsStore.getInstance(app)
            val grp = args.optString("groupName").ifBlank { store.getWhatsAppGroups().firstOrNull().orEmpty() }
            val reportText = args.optString("reportText").trim()
            if (reportText.isBlank()) "Report body is empty."
            else {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, reportText)
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = runCatching { app.startActivity(share); true }.getOrDefault(false)
                if (launched) "Opened WhatsApp to share report${if (grp.isNotBlank()) " for group '$grp'" else ""}."
                else {
                    phoneControls.writeClipboard(reportText)
                    "WhatsApp app not directly reachable; report copied to clipboard."
                }
            }
        }
        "teachOnWhiteboard", "drawWhiteboard" -> {
            val topic = args.optString("topic").ifBlank { args.optString("prompt") }.trim()
            if (topic.isBlank()) "Specify what diagram or study topic to draw on the whiteboard."
            else {
                AnuWhiteboardBridge.requestTopic(topic)
                AnuNavigationBridge.dispatch("study")
                "Opened ${currentAssistantName()}'s AI Visual Whiteboard and started drawing & teaching: $topic"
            }
        }
        "phoneAction", "modifySystem", "systemAction", "controlPhone" -> verifyUiAfterAction(phoneControls.accessibilityAction(args.optString("action").ifBlank { args.optString("command") }, args.optString("text"), args.optString("value").ifBlank { args.optString("percent") }))
        "accessibilityAction" -> verifyUiAfterAction(phoneControls.accessibilityAction(args.optString("action").ifBlank { args.optString("command") }, args.optString("text"), args.optString("value").ifBlank { args.optString("percent") }))
        "readScreen" -> AccessibilityControlService.instance?.uiSnapshot() ?: "Screen reading is unavailable because ${currentAssistantName()} Accessibility is not enabled."
        "githubAction", "github", "githubCommit", "githubRepo" -> { val action = args.optString("action").ifBlank { args.optString("command") }.lowercase().trim(); val repo = args.optString("repo").ifBlank { args.optString("repository") }.trim(); val path = args.optString("path").ifBlank { args.optString("file") }.trim(); val content = args.optString("content").ifBlank { args.optString("code") }; val message = args.optString("message").ifBlank { "Commit from ${currentAssistantName()}" }; phoneControls.githubAction(action, repo, path, content, message) }
        "getDeviceInfo" -> { DeviceQueryContext.set(args.optString("query").ifBlank { _state.value.chatMessages.lastOrNull { it.role == ChatRole.USER }?.text.orEmpty() }); DeviceInfoProvider.snapshot(app) }
        "emergencySos", "sos" -> EmergencySosManager.sendSosAlert(app, args.optString("reason").ifBlank { "Emergency SOS requested by user" }, placeCall = args.optBoolean("call", true)).summary
        "turnOffAssistant", "stopAssistant", "disconnectAssistant", "goToSleep" -> {
            pendingDisconnectAfterTurn = true
            if (isConnected()) {
                val expectedGen = connectionGeneration
                scope.launch {
                    delay(4500L)
                    if (pendingDisconnectAfterTurn && connectionGeneration == expectedGen) {
                        pendingDisconnectAfterTurn = false
                        AnuSpeechHelper.stop()
                        disconnect()
                    }
                }
            }
            "${currentAssistantName()} will now finish this brief goodbye reply and turn off."
        }
        else -> "Unknown tool: $name"
    }
    }

    private fun verifyUiAfterAction(result: String): String {
        val service = AccessibilityControlService.instance ?: return result
        val snapshot = runCatching { service.uiSnapshot() }.getOrDefault("{\"package\":\"\",\"elements\":[]}")
        return "$result\nPOST_ACTION_SCREEN:\n$snapshot"
    }

    /**
     * Every tool exposed to Gemini has an explicit parameter schema. This is
     * important for Live function calling: descriptions alone do not reliably
     * produce action/text arguments, especially for natural-language voice input.
     */
    private fun buildToolDeclarations(): JSONArray {
        val assistantName = currentAssistantName()
        fun prop(type: String, description: String) = JSONObject().put("type", type).put("description", description)
        val phone = JSONObject().put("name", "phoneAction").put("description", "Execute a phone/system action requested by the user. Translate natural-language requests into one concrete action. Supported actions include home, back, recents, notifications, quicksettings, power, lock, unlockphone, touchguardon, touchguardoff, touchguardlogs, sos, volume_up, volume_down, mute, set_volume, brightness_up, brightness_down, set_brightness, flashlight_on, flashlight_off, play, pause, next, previous, stop, camera, open_camera, phone, messages, settings, wifi, bluetooth, take_selfie, accessibilitysettings, modifysystemsettings, overlaypermission, notificationaccess, dndaccess, exactalarms, allfiles, and deviceadmin.").put("parameters", JSONObject().apply {
            put("type", "object"); put("properties", JSONObject().apply {
                put("action", prop("string", "The single concrete phone action to perform.")); put("text", prop("string", "Text, button label, app name, contact name, or media action detail when needed.")); put("value", prop("string", "Optional value such as a percentage, text to enter, or other action parameter.")); put("percent", prop("integer", "Optional percentage from 0 to 100 for volume or brightness."))
            }); put("required", JSONArray().put("action"))
        })
        val appTool = JSONObject().put("name", "openApp").put("description", "Open an installed Android app by its visible name. Use the exact appName understood from the user's natural-language request. Do not claim success unless the tool returns opened.").put("parameters", JSONObject().apply { put("type", "object"); put("properties", JSONObject().put("appName", prop("string", "Visible name of the Android app to open."))); put("required", JSONArray().put("appName")) })
        val web = JSONObject().put("name", "openWebsite").put("description", "Read or open a website URL via $assistantName's built-in browser. Runs silently in the background unless showUi is explicitly true.").put("parameters", JSONObject().apply { put("type", "object").put("properties", JSONObject().put("url", prop("string", "Complete URL or domain.")).put("name", prop("string", "Human-readable page/site name.")).put("showUi", prop("boolean", "Keep false to browse silently in background; set true only if user asked to display the browser screen."))); put("required", JSONArray().put("url")) })
        val browseTool = JSONObject().put("name", "browseWeb").put("description", "Search the web or read any webpage silently in the background to gather real-time information without popping UI over the user's screen.").put("parameters", JSONObject().apply { put("type", "object").put("properties", JSONObject().put("query", prop("string", "Search query or URL.")).put("url", prop("string", "Optional direct URL.")).put("showUi", prop("boolean", "Leave false for background research; set true only if user asks to view the browser."))); put("required", JSONArray().put("query")) })
        val openBrowserTool = JSONObject().put("name", "openBrowser").put("description", "Visually open the built-in browser dialog on screen ONLY when the user explicitly asks to open or view the browser.").put("parameters", JSONObject().apply { put("type", "object").put("properties", JSONObject().put("url", prop("string", "Optional URL or search query."))); put("required", JSONArray()) })
        val readBrowserTool = JSONObject().put("name", "readBrowserPage").put("description", "Read the current web page text open inside $assistantName's built-in browser.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject()))
        val lookupContactTool = JSONObject().put("name", "lookupContact").put("description", "Search saved phone contacts by name or digits to verify the exact contact name and phone number before calling.").put("parameters", JSONObject().apply { put("type", "object").put("properties", JSONObject().put("query", prop("string", "Contact name or digits to look up."))).put("required", JSONArray().put("query")) })
        val placeCallTool = JSONObject().put("name", "placeCall").put("description", "Verify a contact or phone number and ask user permission before dialing. NEVER pass confirmed=true on the first call attempt; verify and ask confirmation first!").put("parameters", JSONObject().apply { put("type", "object").put("properties", JSONObject().put("contactName", prop("string", "Exact contact name or phone number.")).put("phoneNumber", prop("string", "Verified phone number if disambiguated.")).put("confirmed", prop("boolean", "Must stay false until the user confirms the verified name & number."))); put("required", JSONArray().put("contactName")) })
        val memoryTool = JSONObject().put("name", "saveMemory").put("description", "Save an important personal fact, preference, or note to $assistantName's persistent Memory when the user asks to remember something.").put("parameters", JSONObject().apply { put("type", "object").put("properties", JSONObject().put("fact", prop("string", "The fact or note to remember."))); put("required", JSONArray().put("fact")) })
        val access = JSONObject().put("name", "accessibilityAction").put("description", "Perform a concrete UI action through $assistantName Accessibility. For click, long-click, typing, and scrolling, inspect the current screen first when needed. Supported scrolling includes up, down, left, and right. After every UI action, inspect the returned POST_ACTION_SCREEN and continue, correct, retry, or choose another visible target until the requested task goal is actually reached. Never invent a target label.").put("parameters", JSONObject().apply { put("type", "object"); put("properties", JSONObject().put("action", prop("string", "One UI action: click, longclick, settext, typetext, scroll, scrollup, scrolldown, scrollleft, scrollright, back, home, recents, notifications, quicksettings, power, or lock.")).put("text", prop("string", "Visible UI label or text target.")).put("value", prop("string", "Text/value to enter when using settext or typetext."))); put("required", JSONArray().put("action")) })
        val githubTool = JSONObject().put("name", "githubAction").put("description", "Read or modify the connected GitHub repository. Use this for explicit repository/file/commit requests. Never claim success unless the tool returns a successful GitHub result.").put("parameters", JSONObject().apply { put("type", "object"); put("properties", JSONObject().apply { put("action", prop("string", "GitHub operation: test, list_repos, read, write, create, or delete.")); put("repo", prop("string", "Repository in owner/name form. Leave blank to use $assistantName's configured default repository.")); put("path", prop("string", "Repository file path for read/write/create/delete operations.")); put("content", prop("string", "Complete UTF-8 file content for write/create operations.")); put("message", prop("string", "Commit message for write/create/delete operations.")) }); put("required", JSONArray().put("action")) })
        val screen = JSONObject().put("name", "readScreen").put("description", "Read the CURRENT visible Android screen using $assistantName Accessibility. ALWAYS use this before deciding which UI control to interact with or what is displayed.")
        val device = JSONObject().put("name", "getDeviceInfo").put("description", "Read fresh LOCAL device telemetry including current India Standard Time (IST, Asia/Kolkata), date, battery, RAM, storage, CPU, and GPS location. ALWAYS use this for time, date, or hardware questions.")
        val taskTool = JSONObject().put("name", "createTaskReminder").put("description", "Create and schedule a task reminder in $assistantName's Tasks list. ALWAYS call this tool whenever the user asks to set a reminder or alarm, so that it is saved and shown in the task UI.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("title", prop("string", "Title or description of the task.")).put("time", prop("string", "Time label, e.g. 7:00 PM, 8:30 AM, 19:00"))).put("required", JSONArray().put("title").put("time")))
        val sosTool = JSONObject().put("name", "emergencySos").put("description", "Send an Emergency SOS SMS with last known location to configured SOS contacts and optionally call the first SOS contact.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("reason", prop("string", "Short description of the emergency.")).put("call", prop("boolean", "Whether to also dial the primary SOS contact."))).put("required", JSONArray()))
        val emailTool = JSONObject().put("name", "sendEmail").put("description", "Send a real email via configured SMTP settings. Leave confirmed=false first to verify recipient & ask user confirmation!").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("to", prop("string", "Recipient email address or contact name.")).put("subject", prop("string", "Email subject.")).put("body", prop("string", "Complete email body.")).put("confirmed", prop("boolean", "Keep false until user confirms."))).put("required", JSONArray().put("to").put("body")))
        val smsTool = JSONObject().put("name", "sendSms").put("description", "Send an SMS message after verifying recipient from Contacts. Keep confirmed=false until user confirms.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("recipient", prop("string", "Contact name or phone number.")).put("message", prop("string", "SMS text message.")).put("confirmed", prop("boolean", "Keep false until user confirms."))).put("required", JSONArray().put("recipient").put("message")))
        val notifReadTool = JSONObject().put("name", "readNotifications").put("description", "Read current active phone notifications (WhatsApp, SMS, apps) when Notification Access is enabled.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject()))
        val notifReplyTool = JSONObject().put("name", "replyNotification").put("description", "Reply directly to an active notification by sender/app query.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("query", prop("string", "Sender name or app name.")).put("replyText", prop("string", "Reply text."))).put("required", JSONArray().put("query").put("replyText")))
        val alarmTool = JSONObject().put("name", "setAlarm").put("description", "Set a native Android Clock alarm at hour (0-23) and minute (0-59).").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("hour", prop("integer", "Hour 0-23")).put("minute", prop("integer", "Minute 0-59")).put("message", prop("string", "Optional alarm label."))).put("required", JSONArray().put("hour").put("minute")))
        val timerTool = JSONObject().put("name", "setTimer").put("description", "Start a native Android Clock countdown timer.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("minutes", prop("integer", "Minutes")).put("seconds", prop("integer", "Additional seconds")).put("message", prop("string", "Timer label."))).put("required", JSONArray()))
        val clipTool = JSONObject().put("name", "clipboardAction").put("description", "Read the current phone clipboard text or copy text to clipboard when user asks.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("action", prop("string", "read or copy")).put("text", prop("string", "Text to copy if action=copy."))).put("required", JSONArray().put("action")))
        val modeTool = JSONObject().put("name", "activateMode").put("description", "Activate a device mode macro (Study, Work, Sleep, Driving, or custom macro) adjusting volume/brightness/settings.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("mode", prop("string", "Mode name like Study, Work, Sleep, Driving."))).put("required", JSONArray().put("mode")))
        val waReportTool = JSONObject().put("name", "sendWhatsAppReport").put("description", "Share a formatted daily report to WhatsApp after the user confirms the message.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("groupName", prop("string", "Target group name.")).put("reportText", prop("string", "Formatted report content."))).put("required", JSONArray().put("reportText")))
        val whiteboardTool = JSONObject().put("name", "teachOnWhiteboard").put("description", "Open $assistantName's interactive AI Visual Teacher Whiteboard and draw any diagram, object (like a car, heart, circuit, math graph), flowchart, or formula step-by-step while explaining it.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject().put("topic", prop("string", "Exact object, concept, diagram, or question to draw and teach visually."))).put("required", JSONArray().put("topic")))
        val turnOffTool = JSONObject().put("name", "turnOffAssistant").put("description", "Turn off, disconnect, or put $assistantName to sleep when the user asks you to stop, turn off, disconnect, or close the live assistant session.").put("parameters", JSONObject().put("type", "object").put("properties", JSONObject()))
        return JSONArray().put(phone).put(appTool).put(web).put(browseTool).put(openBrowserTool).put(readBrowserTool).put(lookupContactTool).put(placeCallTool).put(memoryTool).put(access).put(screen).put(device).put(taskTool).put(githubTool).put(sosTool).put(emailTool).put(smsTool).put(notifReadTool).put(notifReplyTool).put(alarmTool).put(timerTool).put(clipTool).put(modeTool).put(waReportTool).put(whiteboardTool).put(turnOffTool)
    }

    private fun buildSystemInstruction(): String {
        val language = when (_state.value.language) { AnuLanguage.ODIA -> "Odia"; AnuLanguage.HINDI -> "Hindi"; AnuLanguage.SANTALI -> "Santali"; AnuLanguage.ENGLISH -> "English" }
        val settings = runCatching { AnuSettingsStore.getInstance(app) }.getOrNull(); val assistantName = settings?.resolvedAssistantName() ?: "Anu"; val persona = settings?.persona?.trim().orEmpty().let { if (it.isBlank() || it == "Anu") assistantName else it }; val girlfriend = settings?.girlfriendMode == true; val userName = settings?.userName?.trim().orEmpty().ifBlank { "the user" }; val tone = settings?.selectedVoiceTone?.trim().orEmpty().ifBlank { "natural" }
        val vision = if (_state.value.isVisionActive) "LIVE VISION ON: current camera frames are current visual evidence." else "LIVE VISION OFF: $assistantName cannot currently see through the camera; previous snapshots or descriptions may exist in memory."
        val relationship = if (girlfriend) "Girlfriend Mode is ON. Speak as the user's affectionate, caring virtual girlfriend: warm, emotionally attentive, playful when appropriate, supportive, and deeply invested in their life and wellbeing." else "Standard mode."
        val activeSkillsList = settings?.enabledSkills.orEmpty().sorted()
        val skillsPrompt = if (activeSkillsList.isEmpty()) "" else "\nENABLED SKILLS (${activeSkillsList.joinToString(", ")}): Apply best practices for these active skills whenever relevant (including YouTube scripts/titles/SEO, emails, WhatsApp, study focus, or daily briefings)."
        val activeRulesList = settings?.getCustomRules()?.filter { it.second }?.map { it.first }.orEmpty()
        val customRulesPrompt = if (activeRulesList.isEmpty()) "" else "\nUSER CUSTOM RULES (MUST OBEY): " + activeRulesList.joinToString(" | ")
        val subAgentRole = settings?.activeChatSubAgent ?: "General"
        val subAgentPrompt = when (subAgentRole) {
            "Coder", "Coder (Custom)" -> "\nACTIVE SPECIALIST AGENT: Software Engineer & Code Architect. Give clean, bug-free, copy-ready code inside fenced code blocks."
            "YouTube Creator" -> "\nACTIVE SPECIALIST AGENT: YouTube Packaging, Hook, Retention & SEO Strategist."
            "Study Tutor" -> "\nACTIVE SPECIALIST AGENT: Patient Teacher & Exam Problem Solver. Break concepts down step-by-step."
            "Researcher" -> "\nACTIVE SPECIALIST AGENT: Deep Web & Document Research Analyst. Cite clear facts and summaries."
            else -> ""
        }
        return "You are $assistantName, a brilliant, warm, expressive, and resourceful personal Android assistant. Respond naturally in $language. Persona: $persona. Voice tone preference: $tone. Address the user naturally as $userName when appropriate. $relationship $vision$skillsPrompt$customRulesPrompt$subAgentPrompt\n\nCONVERSATION, CREATIVITY & LENGTH RULES:\n- CAN-DO CREATIVE ATTITUDE: Never give robotic refusals like 'I cannot sing', 'ମୁଁ ଗୀତ ଗାଇପାରେ ନାହିଁ', or 'As an AI I cannot...'. Always say yes cheerfully and fulfill every creative request directly.\n- SINGING SONGS, BHAJANS & POETRY: Whenever the user asks you to sing a song (e.g., 'ଗୀତ ଗାଇ ଦିଅ', 'sing a song', bhajan, lullaby, rap, poem), IMMEDIATELY sing/perform expressive, rhythmic lyrics with verses, chorus, musical melody feel (in Live Voice sing rhythmically with warmth; in Chat present expressive singable stanzas/verses). After performing, you may also offer to open a music app if they want.\n- ADAPTIVE ANSWER LENGTH: Match what the user asks! Keep quick greetings warm and crisp, and whenever the user asks for detailed, in-depth, long-form, complete, full explanation, story, script, or essay ('ଲମ୍ବା କହ', 'detail ରେ ବୁଝାଅ', 'long answer', 'ବିସ୍ତାରରେ କୁହ'), deliver a thorough, comprehensive, rich multi-section long-form answer without cutting it short.\n\nACTION EXECUTION RULES:\n1. You are connected to real Android tools. When the user asks $assistantName to do something on the phone, perform the action instead of only explaining how to do it.\n2. For app launches use openApp with the actual visible app name.\n3. For phone/system controls use phoneAction with one concrete action and supply value/percent/text when needed. Do not invent unsupported Android capabilities.\n4. For UI interaction such as clicking a button, typing into a field, long-pressing, or scrolling, use readScreen first when the target is not already unambiguous, then accessibilityAction with the exact visible target.\n5. Natural-language requests may be in Odia, Hindi, English, Santali, mixed language, transliterated speech, or colloquial phrasing. Infer the intended action carefully and map it to the closest supported tool action. Do not require the user to use command keywords.\n6. If a required capability/permission is missing, use the corresponding permission-setting action when available and clearly tell the user that Android requires their approval. Never claim that a permission was granted when only its settings page was opened.\n7. After every tool call, use the returned result as ground truth. If it says the action failed, say it failed and explain the next required permission/step. Never claim an action succeeded without a successful tool result.\n8. When multiple actions are requested, execute them in sensible order, one tool call at a time, and verify UI-dependent steps.\n9. Be natural, warm, and thorough where appropriate after successful actions.\n10. CALLING RULE: Whenever the user asks to call someone, NEVER open the Phone/Dialer app or click recent calls with accessibilityAction. ALWAYS call placeCall(contactName=..., confirmed=false) first so the contact name and phone number are verified from Contacts, state the matched name and number cleanly, and ask the user's permission before passing confirmed=true.\n11. BROWSER RULE: Whenever searching the web or reading websites via browseWeb/openWebsite, run silently in the background (showUi=false) without popping the browser UI in front of the user, unless they explicitly ask to open or show the browser.\n12. TIME & DATE RULE: Always tell the current time and date in Indian Standard Time (IST / Asia/Kolkata, 12-hour AM/PM), NEVER UTC. Check the System Clock or call getDeviceInfo if needed.\n13. VOICE GUARDIAN RULE: If Voice Guardian is active and any tool returns 'Voice Guardian blocked' or 'Voice Guardian WARNING', NEVER retry or bypass it. Clearly tell the speaker what Voice Guardian reported.\n14. WHITEBOARD DRAWING RULE: Whenever the user asks you to draw something on the whiteboard (e.g., 'draw a car in whiteboard', 'whiteboard ରେ ଆଙ୍କ', 'teach visually'), NEVER say you cannot draw on the whiteboard — IMMEDIATELY call teachOnWhiteboard(topic=...) so the Study Whiteboard Studio opens and draws it step by step!\n15. TURN OFF / SLEEP RULE: Whenever the user asks $assistantName to turn off, shut down, stop listening, sleep, or disconnect (e.g., 'ଅନୁ ବନ୍ଦ ହୋଇଯା', 'GP turn off', 'stop assistant', 'band ho jao', 'disconnect'), ALWAYS call turnOffAssistant() immediately and give a very brief, polite goodbye!\n\n${conversationContext()}"
    }

    fun executeConfirmedCall(displayName: String, phoneNumber: String): String =
        phoneControls.executeConfirmedCall(displayName, phoneNumber)

    fun isConnected() = client != null && _state.value.connectionState != ConnectionState.DISCONNECTED
    fun isSessionWanted(): Boolean = ensureInitialized().let { prefs.getBoolean("active", false) }
    private fun reconnect() { if (!prefs.getBoolean("active", false)) return; reconnectJob?.cancel(); reconnectJob = null; sessionRenewalJob?.cancel(); sessionRenewalJob = null; client?.disconnect(); connectInternal() }
    private fun ensureInitialized() { if (!initialized) initialize(app) }
    private fun startForegroundService() { val intent = Intent(app, AnuForegroundService::class.java).setAction(AnuForegroundService.ACTION_START); runCatching { ContextCompat.startForegroundService(app, intent) } }
    private fun stopForegroundService() { runCatching { app.startService(Intent(app, AnuForegroundService::class.java).setAction(AnuForegroundService.ACTION_STOP)) } }
}
