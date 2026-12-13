package com.ghaniram.zoya

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Encodes and decodes compressed binary `.anu` backup files (`ANU1` + GZIP payload).
 * Keeps API keys, tokens, and voice prints out of portable backup files.
 */
object AnuBackupCodec {
    private val MAGIC = byteArrayOf('A'.code.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), '1'.code.toByte())

    data class BackupCounts(
        val memories: Int,
        val messages: Int,
        val tasks: Int
    )

    data class RestoreResult(
        val memoriesImported: Int,
        val messagesImported: Int,
        val tasksImported: Int,
        val settingsRestored: Boolean
    )

    suspend fun currentCounts(): BackupCounts = withContext(Dispatchers.IO) {
        BackupCounts(
            memories = ZoyaSessionManager.getMemoriesSnapshot().size,
            messages = ZoyaSessionManager.getChatMessagesSnapshot().size,
            tasks = ZoyaSessionManager.getTasksSnapshot().size
        )
    }

    suspend fun encodeBackupBytes(context: Context, store: AnuSettingsStore): ByteArray = withContext(Dispatchers.IO) {
        val memories = ZoyaSessionManager.getMemoriesSnapshot()
        val messages = ZoyaSessionManager.getChatMessagesSnapshot()
        val tasks = ZoyaSessionManager.getTasksSnapshot()

        val root = JSONObject().apply {
            put("schemaVersion", 2)
            put("app", "Anu")
            put("createdAt", System.currentTimeMillis())

            put("memories", JSONArray().apply { memories.forEach { put(it) } })

            put("chat_messages", JSONArray().apply {
                messages.forEach { m ->
                    put(
                        JSONObject().apply {
                            put("id", m.id)
                            put("role", m.role.name)
                            put("text", m.text)
                            put("timestampMillis", m.timestampMillis)
                        }
                    )
                }
            })

            put("tasks", JSONArray().apply {
                tasks.forEach { t ->
                    put(
                        JSONObject().apply {
                            put("id", t.id)
                            put("title", t.title)
                            put("timeLabel", t.timeLabel)
                            put("isCompleted", t.isCompleted)
                        }
                    )
                }
            })

            put("connected_accounts", JSONArray().apply { store.connectedAccounts.forEach { put(it) } })
            put("enabled_skills", JSONArray().apply { store.enabledSkills.forEach { put(it) } })
            put("sos_contacts", JSONArray().apply { store.getSosContacts().forEach { put(it) } })

            put("settings", JSONObject().apply {
                put("assistantName", store.resolvedAssistantName())
                put("orbLabel", store.resolvedOrbLabel())
                put("userName", store.userName)
                put("userGender", store.userGender)
                put("userPhone", store.userPhone)
                put("musicApp", store.musicApp)
                put("favoriteSong", store.favoriteSong)
                put("persona", store.persona)
                put("girlfriendMode", store.girlfriendMode)
                put("themePreset", store.themePreset)
                put("themeMode", store.themeMode)
                put("typeface", store.typeface)
                put("textSize", store.textSize)
                put("surfaceStyle", store.surfaceStyle)
                put("surfaceCorners", store.surfaceCorners)
                put("orbStyle", store.orbStyle)
                put("orbColorName", store.orbColorName)
                put("orbSizeDp", store.orbSizeDp.toDouble())
                put("useOrbOnHome", store.useOrbOnHome)
                put("chatVoiceReplyEnabled", store.chatVoiceReplyEnabled)
                put("userMoodTitle", store.userMoodTitle)
                put("userMoodSubtitle", store.userMoodSubtitle)
                put("sosMessage", store.sosMessage)
                put("codingModelsOrder", store.codingModelsOrder)
                put("githubUsername", store.githubUsername)
                put("githubDefaultRepo", store.githubDefaultRepo)
                put("selectedVoiceSpeaker", store.selectedVoiceSpeaker)
                put("selectedVoiceTone", store.selectedVoiceTone)
            })
        }

        val payloadBytes = root.toString().toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.write(MAGIC)
        GZIPOutputStream(out).use { gzip ->
            gzip.write(payloadBytes)
        }
        out.toByteArray()
    }

    suspend fun restoreFromBytes(
        context: Context,
        store: AnuSettingsStore,
        rawBytes: ByteArray
    ): Result<RestoreResult> = withContext(Dispatchers.IO) {
        runCatching {
            val jsonStr = decodePayloadString(rawBytes)
            val root = JSONObject(jsonStr)
            if (root.optString("app") != "Anu" && !root.has("memories") && !root.has("chat_messages") && !root.has("messages") && !root.has("settings")) {
                error("This file is not a valid Anu backup.")
            }

            val memories = buildList {
                val arr = root.optJSONArray("memories") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val f = arr.optString(i).trim()
                    if (f.isNotBlank()) add(f)
                }
            }

            val msgArray = root.optJSONArray("chat_messages") ?: root.optJSONArray("messages") ?: JSONArray()
            val messages = buildList {
                for (i in 0 until msgArray.length()) {
                    val o = msgArray.optJSONObject(i) ?: continue
                    val role = runCatching { ChatRole.valueOf(o.optString("role")) }.getOrNull() ?: continue
                    val text = o.optString("text").trim()
                    if (text.isNotBlank()) {
                        add(
                            ChatMessage(
                                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                                role = role,
                                text = text,
                                timestampMillis = o.optLong("timestampMillis", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }

            val taskArray = root.optJSONArray("tasks") ?: JSONArray()
            val tasks = buildList {
                for (i in 0 until taskArray.length()) {
                    val o = taskArray.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isNotBlank()) {
                        add(
                            AnuTask(
                                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                                title = title,
                                timeLabel = o.optString("timeLabel").ifBlank { o.optString("time", "8:00 AM") },
                                isCompleted = o.optBoolean("isCompleted", o.optBoolean("done", false))
                            )
                        )
                    }
                }
            }

            ZoyaSessionManager.mergeBackupBundle(memories, messages, tasks)

            root.optJSONArray("connected_accounts")?.let { arr ->
                val list = mutableSetOf<String>()
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { list.add(it) }
                if (list.isNotEmpty()) store.connectedAccounts = list
            }
            root.optJSONArray("enabled_skills")?.let { arr ->
                val list = mutableSetOf<String>()
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { list.add(it) }
                if (list.isNotEmpty()) store.enabledSkills = list
            }
            root.optJSONArray("sos_contacts")?.let { arr ->
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { list.add(it) }
                if (list.isNotEmpty()) store.saveSosContacts(list)
            }

            val s = root.optJSONObject("settings")
            var settingsRestored = false
            if (s != null) {
                if (s.has("assistantName")) {
                    val name = s.optString("assistantName").trim()
                    if (name.isNotBlank()) store.assistantName = name
                }
                if (s.has("orbLabel")) {
                    val lbl = s.optString("orbLabel").trim()
                    if (lbl.isNotBlank()) store.orbLabel = lbl
                }
                if (s.has("userName")) store.userName = s.optString("userName")
                if (s.has("userGender")) store.userGender = s.optString("userGender")
                if (s.has("userPhone")) store.userPhone = s.optString("userPhone")
                if (s.has("musicApp")) store.musicApp = s.optString("musicApp")
                if (s.has("favoriteSong")) store.favoriteSong = s.optString("favoriteSong")
                if (s.has("persona")) store.persona = s.optString("persona")
                if (s.has("girlfriendMode")) store.girlfriendMode = s.optBoolean("girlfriendMode")
                if (s.has("themePreset")) store.themePreset = s.optString("themePreset")
                if (s.has("themeMode")) store.themeMode = s.optString("themeMode")
                if (s.has("typeface")) store.typeface = s.optString("typeface")
                if (s.has("textSize")) store.textSize = s.optString("textSize")
                if (s.has("surfaceStyle")) store.surfaceStyle = s.optString("surfaceStyle")
                if (s.has("surfaceCorners")) store.surfaceCorners = s.optString("surfaceCorners")
                if (s.has("orbStyle")) store.orbStyle = s.optString("orbStyle")
                if (s.has("orbColorName")) store.orbColorName = s.optString("orbColorName")
                if (s.has("orbSizeDp")) store.orbSizeDp = s.optDouble("orbSizeDp", 190.0).toFloat()
                if (s.has("useOrbOnHome")) store.useOrbOnHome = s.optBoolean("useOrbOnHome")
                if (s.has("chatVoiceReplyEnabled")) store.chatVoiceReplyEnabled = s.optBoolean("chatVoiceReplyEnabled")
                if (s.has("userMoodTitle")) store.userMoodTitle = s.optString("userMoodTitle")
                if (s.has("userMoodSubtitle")) store.userMoodSubtitle = s.optString("userMoodSubtitle")
                if (s.has("sosMessage")) store.sosMessage = s.optString("sosMessage")
                if (s.has("codingModelsOrder")) store.codingModelsOrder = s.optString("codingModelsOrder")
                if (s.has("githubUsername")) store.githubUsername = s.optString("githubUsername")
                if (s.has("githubDefaultRepo")) store.githubDefaultRepo = s.optString("githubDefaultRepo")
                if (s.has("selectedVoiceSpeaker")) store.selectedVoiceSpeaker = s.optString("selectedVoiceSpeaker")
                if (s.has("selectedVoiceTone")) store.selectedVoiceTone = s.optString("selectedVoiceTone")
                settingsRestored = true
            }

            RestoreResult(
                memoriesImported = memories.size,
                messagesImported = messages.size,
                tasksImported = tasks.size,
                settingsRestored = settingsRestored
            )
        }
    }

    private fun decodePayloadString(rawBytes: ByteArray): String {
        if (rawBytes.size >= 4 &&
            rawBytes[0] == MAGIC[0] &&
            rawBytes[1] == MAGIC[1] &&
            rawBytes[2] == MAGIC[2] &&
            rawBytes[3] == MAGIC[3]
        ) {
            return GZIPInputStream(ByteArrayInputStream(rawBytes, 4, rawBytes.size - 4)).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        }
        if (rawBytes.size >= 2 &&
            rawBytes[0] == 0x1f.toByte() &&
            rawBytes[1] == 0x8b.toByte()
        ) {
            return GZIPInputStream(ByteArrayInputStream(rawBytes)).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        }
        return rawBytes.toString(Charsets.UTF_8)
    }
}
