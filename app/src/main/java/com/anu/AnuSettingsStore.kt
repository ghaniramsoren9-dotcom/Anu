package com.anu

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Central persistent store for all Anu settings, options, configurations, and triggers.
 * Ensures every option in the 34-page specification is properly reactive, persisted,
 * and working smoothly.
 */
class AnuSettingsStore private constructor(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("anu_settings_preferences", Context.MODE_PRIVATE)

    // Reactive StateFlow for UI updates
    private val _stateVersion = MutableStateFlow(0)
    val stateVersion: StateFlow<Int> = _stateVersion.asStateFlow()

    private fun notifyChanged() {
        _stateVersion.value += 1
    }

    // -------------------------------------------------------------
    // PERSONAL
    // -------------------------------------------------------------
    var userName: String
        get() = prefs.getString("user_name", "") ?: ""
        set(value) { prefs.edit().putString("user_name", value).apply(); notifyChanged() }

    fun resolvedUserName(): String = userName.trim()

    fun resolvedUserNameOr(fallback: String): String = userName.trim().ifBlank { fallback }

    @Composable
    fun rememberUserName(): String {
        val version by stateVersion.collectAsState()
        return remember(version) { resolvedUserName() }
    }

    var userGender: String
        get() = prefs.getString("user_gender", "Male") ?: "Male"
        set(value) { prefs.edit().putString("user_gender", value).apply(); notifyChanged() }

    var userPhone: String
        get() = prefs.getString("user_phone", "") ?: ""
        set(value) { prefs.edit().putString("user_phone", value).apply(); notifyChanged() }

    var musicApp: String
        get() = prefs.getString("music_app", "YouTube") ?: "YouTube"
        set(value) { prefs.edit().putString("music_app", value).apply(); notifyChanged() }

    var favoriteSong: String
        get() = prefs.getString("favorite_song", "") ?: ""
        set(value) { prefs.edit().putString("favorite_song", value).apply(); notifyChanged() }

    var customGeminiKey: String
        get() = prefs.getString("custom_gemini_key", "") ?: ""
        set(value) { prefs.edit().putString("custom_gemini_key", value).apply(); notifyChanged() }

    var youtubeChannel: String
        get() = prefs.getString("youtube_channel", "") ?: ""
        set(value) { prefs.edit().putString("youtube_channel", value).apply(); notifyChanged() }

    var youtubeApiKey: String
        get() = prefs.getString("youtube_api_key", "") ?: ""
        set(value) { prefs.edit().putString("youtube_api_key", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // ANU ASSISTANT
    // -------------------------------------------------------------
    var assistantName: String
        get() = prefs.getString("assistant_name", "Anu") ?: "Anu"
        set(value) { prefs.edit().putString("assistant_name", value).apply(); notifyChanged() }

    fun resolvedAssistantName(): String = assistantName.trim().ifBlank { "Anu" }

    fun resolvedOrbLabel(): String = resolvedAssistantName().uppercase(Locale.ROOT)

    @Composable
    fun rememberAssistantName(): String {
        val version by stateVersion.collectAsState()
        return remember(version) { resolvedAssistantName() }
    }

    @Composable
    fun rememberOrbLabel(): String {
        val version by stateVersion.collectAsState()
        return remember(version) { resolvedOrbLabel() }
    }

    fun hasCustomDrivingAutoReplyText(): Boolean = prefs.contains("driving_auto_reply_text")

    var persona: String
        get() = prefs.getString("persona", "Anu") ?: "Anu"
        set(value) { prefs.edit().putString("persona", value).apply(); notifyChanged() }

    var girlfriendMode: Boolean
        get() = prefs.getBoolean("girlfriend_mode", false)
        set(value) { prefs.edit().putBoolean("girlfriend_mode", value).apply(); notifyChanged() }

    var rememberOnHerOwn: Boolean
        get() = prefs.getBoolean("remember_on_her_own", false)
        set(value) { prefs.edit().putBoolean("remember_on_her_own", value).apply(); notifyChanged() }

    var incognitoMemory: Boolean
        get() = prefs.getBoolean("incognito_memory", false)
        set(value) { prefs.edit().putBoolean("incognito_memory", value).apply(); notifyChanged() }

    var selectedVoiceCategory: String
        get() = prefs.getString("voice_category", "Anu") ?: "Anu"
        set(value) { prefs.edit().putString("voice_category", value).apply(); notifyChanged() }

    var selectedVoiceTone: String
        get() = prefs.getString("voice_tone", "Breezy") ?: "Breezy"
        set(value) { prefs.edit().putString("voice_tone", value).apply(); notifyChanged() }

    var selectedVoiceSpeaker: String
        get() = prefs.getString("voice_speaker", "Aoede") ?: "Aoede"
        set(value) { prefs.edit().putString("voice_speaker", value).apply(); notifyChanged() }

    var bringWakeWordBack: Boolean
        get() = prefs.getBoolean("bring_wake_word_back", false)
        set(value) { prefs.edit().putBoolean("bring_wake_word_back", value).apply(); notifyChanged() }

    var proactiveAnu: Boolean
        get() = prefs.getBoolean("proactive_anu", false)
        set(value) { prefs.edit().putBoolean("proactive_anu", value).apply(); notifyChanged() }

    var announceIncomingCalls: Boolean
        get() = prefs.getBoolean("announce_incoming_calls", false)
        set(value) { prefs.edit().putBoolean("announce_incoming_calls", value).apply(); notifyChanged() }

    var keepRingtonePlaying: Boolean
        get() = prefs.getBoolean("keep_ringtone_playing", false)
        set(value) { prefs.edit().putBoolean("keep_ringtone_playing", value).apply(); notifyChanged() }

    var drivingModeRejectCalls: Boolean
        get() = prefs.getBoolean("driving_mode_reject_calls", false)
        set(value) { prefs.edit().putBoolean("driving_mode_reject_calls", value).apply(); notifyChanged() }

    var drivingAutoReplyText: String
        get() = prefs.getString("driving_auto_reply_text", null)
            ?: "{name} abhi drive kar rahe hain, isliye call nahi utha paye. Free hote hi call karenge. - ${resolvedAssistantName()} (auto reply)"
        set(value) { prefs.edit().putString("driving_auto_reply_text", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // SKILLS
    // -------------------------------------------------------------
    val defaultEnabledSkills = setOf(
        "pro-email", "group-report", "pro-whatsapp", "youtube-script",
        "youtube-title-thumbnail", "youtube-upload", "social-posting",
        "web-design", "coding-agent", "code-publish", "whatsapp-pro"
    )

    var enabledSkills: Set<String>
        get() = prefs.getStringSet("enabled_skills", defaultEnabledSkills) ?: defaultEnabledSkills
        set(value) { prefs.edit().putStringSet("enabled_skills", value).apply(); notifyChanged() }

    fun toggleSkill(skillId: String) {
        val current = enabledSkills.toMutableSet()
        if (current.contains(skillId)) current.remove(skillId) else current.add(skillId)
        enabledSkills = current
    }

    var installedStoreSkills: Set<String>
        get() = prefs.getStringSet("installed_store_skills", emptySet()) ?: emptySet()
        set(value) { prefs.edit().putStringSet("installed_store_skills", value).apply(); notifyChanged() }

    fun installStoreSkill(skillId: String) {
        val storeSet = installedStoreSkills.toMutableSet()
        storeSet.add(skillId)
        installedStoreSkills = storeSet
        val activeSet = enabledSkills.toMutableSet()
        activeSet.add(skillId)
        enabledSkills = activeSet
    }

    // -------------------------------------------------------------
    // SUB-AGENTS
    // -------------------------------------------------------------
    var codingModelsOrder: String
        get() = prefs.getString("coding_models_order", "gemini-3.8-flash,claude-3-7-sonnet,deepseek-r1,qwen-2.5-coder-32b,gemini-flash-latest,claude-3-5-sonnet,gpt-4o,gemini-3-flash-preview,gemini-2.5-flash")
            ?: "gemini-3.8-flash,claude-3-7-sonnet,deepseek-r1,qwen-2.5-coder-32b,gemini-flash-latest,claude-3-5-sonnet,gpt-4o,gemini-3-flash-preview,gemini-2.5-flash"
        set(value) { prefs.edit().putString("coding_models_order", value).apply(); notifyChanged() }

    var customProvidersEnabled: Boolean
        get() = prefs.getBoolean("custom_providers_enabled", true)
        set(value) { prefs.edit().putBoolean("custom_providers_enabled", value).apply(); notifyChanged() }

    var defaultGeminiProviderActive: Boolean
        get() = prefs.getBoolean("default_gemini_provider_active", true)
        set(value) { prefs.edit().putBoolean("default_gemini_provider_active", value).apply(); notifyChanged() }

    var customProvidersJson: String
        get() = prefs.getString("custom_providers_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("custom_providers_json", value).apply(); notifyChanged() }

    var activeCodingModel: String
        get() = prefs.getString("active_coding_model", "gemini-3.8-flash") ?: "gemini-3.8-flash"
        set(value) { prefs.edit().putString("active_coding_model", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // EMAIL
    // -------------------------------------------------------------
    var emailAddress: String
        get() = prefs.getString("email_address", "") ?: ""
        set(value) { prefs.edit().putString("email_address", value).apply(); notifyChanged() }

    var emailAppPassword: String
        get() = prefs.getString("email_app_password", "") ?: ""
        set(value) { prefs.edit().putString("email_app_password", value).apply(); notifyChanged() }

    var emailSenderName: String
        get() = prefs.getString("email_sender_name", "") ?: ""
        set(value) { prefs.edit().putString("email_sender_name", value).apply(); notifyChanged() }

    var emailSignature: String
        get() = prefs.getString("email_signature", "") ?: ""
        set(value) { prefs.edit().putString("email_signature", value).apply(); notifyChanged() }

    var emailSmtpHost: String
        get() = prefs.getString("email_smtp_host", "") ?: ""
        set(value) { prefs.edit().putString("email_smtp_host", value).apply(); notifyChanged() }

    var emailSmtpPort: String
        get() = prefs.getString("email_smtp_port", "465") ?: "465"
        set(value) { prefs.edit().putString("email_smtp_port", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // WHATSAPP GROUPS & REPORTS
    // -------------------------------------------------------------
    fun getWhatsAppGroups(): List<String> {
        val raw = prefs.getString("whatsapp_groups_list", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("|||").filter { it.isNotBlank() }
    }

    fun addWhatsAppGroup(name: String) {
        val current = getWhatsAppGroups().toMutableList()
        if (!current.contains(name.trim())) {
            current.add(name.trim())
            prefs.edit().putString("whatsapp_groups_list", current.joinToString("|||")).apply()
            notifyChanged()
        }
    }

    fun removeWhatsAppGroup(name: String) {
        val current = getWhatsAppGroups().toMutableList()
        current.remove(name.trim())
        prefs.edit().putString("whatsapp_groups_list", current.joinToString("|||")).apply()
        notifyChanged()
    }

    fun getReportFormats(): List<String> {
        val raw = prefs.getString("report_formats_list", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("|||").filter { it.isNotBlank() }
    }

    fun addReportFormat(format: String) {
        val current = getReportFormats().toMutableList()
        current.add(format.trim())
        prefs.edit().putString("report_formats_list", current.joinToString("|||")).apply()
        notifyChanged()
    }

    fun removeReportFormat(index: Int) {
        val current = getReportFormats().toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            prefs.edit().putString("report_formats_list", current.joinToString("|||")).apply()
            notifyChanged()
        }
    }

    // -------------------------------------------------------------
    // SOCIAL MEDIA
    // -------------------------------------------------------------
    var socialHandle: String
        get() = prefs.getString("social_handle", "") ?: ""
        set(value) { prefs.edit().putString("social_handle", value).apply(); notifyChanged() }

    var socialPlatform: String
        get() = prefs.getString("social_platform", "Instagram") ?: "Instagram"
        set(value) { prefs.edit().putString("social_platform", value).apply(); notifyChanged() }

    var socialCaptionVoice: String
        get() = prefs.getString("social_caption_voice", "") ?: ""
        set(value) { prefs.edit().putString("social_caption_voice", value).apply(); notifyChanged() }

    var dailyStoryEnabled: Boolean
        get() = prefs.getBoolean("daily_story_enabled", false)
        set(value) { prefs.edit().putBoolean("daily_story_enabled", value).apply(); notifyChanged() }

    var autoPostWithoutAsking: Boolean
        get() = prefs.getBoolean("auto_post_without_asking", false)
        set(value) { prefs.edit().putBoolean("auto_post_without_asking", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // CONNECTORS
    // -------------------------------------------------------------
    var connectedAccounts: Set<String>
        get() = prefs.getStringSet("connected_accounts", emptySet()) ?: emptySet()
        set(value) { prefs.edit().putStringSet("connected_accounts", value).apply(); notifyChanged() }

    fun toggleConnector(name: String) {
        val current = connectedAccounts.toMutableSet()
        if (current.contains(name)) current.remove(name) else current.add(name)
        connectedAccounts = current
    }

    fun getConnectorToken(connectorId: String): String =
        prefs.getString("connector_token_$connectorId", "") ?: ""

    fun setConnectorToken(connectorId: String, token: String) {
        prefs.edit().putString("connector_token_$connectorId", token.trim()).apply()
        val current = connectedAccounts.toMutableSet()
        if (token.isNotBlank()) current.add(connectorId) else current.remove(connectorId)
        connectedAccounts = current
        notifyChanged()
    }

    fun removeConnector(connectorId: String) {
        prefs.edit().remove("connector_token_$connectorId").apply()
        val current = connectedAccounts.toMutableSet()
        current.remove(connectorId)
        connectedAccounts = current
        notifyChanged()
    }

    var githubToken: String
        get() = getConnectorToken("github")
        set(value) = setConnectorToken("github", value)

    var githubUsername: String
        get() = prefs.getString("github_username", "") ?: ""
        set(value) { prefs.edit().putString("github_username", value.trim()).apply(); notifyChanged() }

    var githubDefaultRepo: String
        get() = prefs.getString("github_default_repo", "") ?: ""
        set(value) { prefs.edit().putString("github_default_repo", value.trim()).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // THEME & APPEARANCE
    // -------------------------------------------------------------
    var themeMode: String
        get() = prefs.getString("theme_mode", "Light") ?: "Light"
        set(value) { prefs.edit().putString("theme_mode", value).apply(); notifyChanged() }

    var themePreset: String
        get() = prefs.getString("theme_preset", "Midnight") ?: "Midnight"
        set(value) { prefs.edit().putString("theme_preset", value).apply(); notifyChanged() }

    var typeface: String
        get() = prefs.getString("typeface_choice", "Inter") ?: "Inter"
        set(value) { prefs.edit().putString("typeface_choice", value).apply(); notifyChanged() }

    var textSize: String
        get() = prefs.getString("text_size_choice", "Default") ?: "Default"
        set(value) { prefs.edit().putString("text_size_choice", value).apply(); notifyChanged() }

    var surfaceStyle: String
        get() = prefs.getString("surface_style_choice", "Flat") ?: "Flat"
        set(value) { prefs.edit().putString("surface_style_choice", value).apply(); notifyChanged() }

    var surfaceCorners: String
        get() = prefs.getString("surface_corners_choice", "Rounded") ?: "Rounded"
        set(value) { prefs.edit().putString("surface_corners_choice", value).apply(); notifyChanged() }

    var orbStyle: String
        get() = prefs.getString("orb_style", "Anu 2047") ?: "Anu 2047"
        set(value) { prefs.edit().putString("orb_style", value).apply(); notifyChanged() }

    var orbColorName: String
        get() = prefs.getString("orb_color_name", "Persona") ?: "Persona"
        set(value) { prefs.edit().putString("orb_color_name", value).apply(); notifyChanged() }

    var orbSizeDp: Float
        get() = prefs.getFloat("orb_size_dp", 190f)
        set(value) { prefs.edit().putFloat("orb_size_dp", value).apply(); notifyChanged() }

    var useOrbOnHome: Boolean
        get() = prefs.getBoolean("use_orb_on_home", false)
        set(value) { prefs.edit().putBoolean("use_orb_on_home", value).apply(); notifyChanged() }

    var chatVoiceReplyEnabled: Boolean
        get() = prefs.getBoolean("chat_voice_reply_enabled", true)
        set(value) { prefs.edit().putBoolean("chat_voice_reply_enabled", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // BEHAVIOUR
    // -------------------------------------------------------------
    var floatingOrbEnabled: Boolean
        get() = prefs.getBoolean("floating_orb_enabled", false)
        set(value) { prefs.edit().putBoolean("floating_orb_enabled", value).apply(); notifyChanged() }

    var edgeGlowEnabled: Boolean
        get() = prefs.getBoolean("edge_glow_enabled", false)
        set(value) { prefs.edit().putBoolean("edge_glow_enabled", value).apply(); notifyChanged() }

    var echoGuardEnabled: Boolean
        get() {
            if (!prefs.getBoolean("echo_guard_default_v2", false)) {
                prefs.edit()
                    .putBoolean("echo_guard_enabled", true)
                    .putBoolean("echo_guard_default_v2", true)
                    .apply()
                return true
            }
            return prefs.getBoolean("echo_guard_enabled", true)
        }
        set(value) {
            prefs.edit()
                .putBoolean("echo_guard_default_v2", true)
                .putBoolean("echo_guard_enabled", value)
                .apply()
            notifyChanged()
        }

    var screenRecordingMode: Boolean
        get() = prefs.getBoolean("screen_recording_mode", false)
        set(value) { prefs.edit().putBoolean("screen_recording_mode", value).apply(); notifyChanged() }

    var startOnBoot: Boolean
        get() = prefs.getBoolean("start_on_boot", false)
        set(value) { prefs.edit().putBoolean("start_on_boot", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // TYPING
    // -------------------------------------------------------------
    var humanTypingInEditors: Boolean
        get() = prefs.getBoolean("human_typing_in_editors", false)
        set(value) { prefs.edit().putBoolean("human_typing_in_editors", value).apply(); notifyChanged() }

    var typingSpeed: String
        get() = prefs.getString("typing_speed", "Normal") ?: "Normal"
        set(value) { prefs.edit().putString("typing_speed", value).apply(); notifyChanged() }

    var realisticTypingWhileCoding: Boolean
        get() = prefs.getBoolean("realistic_typing_while_coding", false)
        set(value) { prefs.edit().putBoolean("realistic_typing_while_coding", value).apply(); notifyChanged() }

    var typingTargetApps: String
        get() = prefs.getString(
            "typing_target_apps",
            "com.google.android.keep,com.google.android.apps.docs.editors.docs,com.samsung.android.app.notes,com.termux,net.gsantner.markor,com.foxdebug.acode,org.jotdown.jota,io.spck,com.microsoft.office.word,com.notion.id"
        ) ?: "com.google.android.keep,com.google.android.apps.docs.editors.docs,com.samsung.android.app.notes,com.termux,net.gsantner.markor,com.foxdebug.acode,org.jotdown.jota,io.spck,com.microsoft.office.word,com.notion.id"
        set(value) { prefs.edit().putString("typing_target_apps", value).apply(); notifyChanged() }

    var longTextFastPaste: Boolean
        get() = prefs.getBoolean("long_text_fast_paste", false)
        set(value) { prefs.edit().putBoolean("long_text_fast_paste", value).apply(); notifyChanged() }

    var maxTypingLengthUnlimited: Boolean
        get() = prefs.getBoolean("max_typing_length_unlimited", false)
        set(value) { prefs.edit().putBoolean("max_typing_length_unlimited", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // VOICE GUARDIAN
    // -------------------------------------------------------------
    var voiceGuardianOn: Boolean
        get() = prefs.getBoolean("voice_guardian_on", false)
        set(value) { prefs.edit().putBoolean("voice_guardian_on", value).apply(); notifyChanged() }

    var awayGuardModeLock: Boolean
        get() = prefs.getBoolean("away_guard_mode_lock", false)
        set(value) { prefs.edit().putBoolean("away_guard_mode_lock", value).apply(); notifyChanged() }

    var voiceListenMode: String
        get() = prefs.getString("voice_listen_mode", "Everyone") ?: "Everyone"
        set(value) { prefs.edit().putString("voice_listen_mode", value).apply(); notifyChanged() }

    var voiceMatchStrictness: Float
        get() = prefs.getFloat("voice_match_strictness", 0.40f)
        set(value) { prefs.edit().putFloat("voice_match_strictness", value).apply(); notifyChanged() }

    var enrolledVoicesJson: String
        get() = prefs.getString("enrolled_voices_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("enrolled_voices_json", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // EMERGENCY SOS
    // -------------------------------------------------------------
    var sosCountryCode: String
        get() = prefs.getString("sos_country_code", "India (+91)") ?: "India (+91)"
        set(value) { prefs.edit().putString("sos_country_code", value).apply(); notifyChanged() }

    fun getSosContacts(): List<String> {
        val raw = prefs.getString("sos_contacts_list", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("|||").filter { it.isNotBlank() }
    }

    fun addSosContact(contact: String) {
        val current = getSosContacts().toMutableList()
        if (!current.contains(contact)) {
            current.add(contact)
            prefs.edit().putString("sos_contacts_list", current.joinToString("|||")).apply()
            notifyChanged()
        }
    }

    fun removeSosContact(contact: String) {
        val current = getSosContacts().toMutableList()
        current.remove(contact)
        prefs.edit().putString("sos_contacts_list", current.joinToString("|||")).apply()
        notifyChanged()
    }

    // -------------------------------------------------------------
    // TOUCH GUARD
    // -------------------------------------------------------------
    var touchGuardEnabled: Boolean
        get() = prefs.getBoolean("touch_guard_enabled", false)
        set(value) { prefs.edit().putBoolean("touch_guard_enabled", value).apply(); notifyChanged() }

    var touchGuardArmed: Boolean
        get() = prefs.getBoolean("touch_guard_armed", false)
        set(value) { prefs.edit().putBoolean("touch_guard_armed", value).apply(); notifyChanged() }

    var godModeEnabled: Boolean
        get() = prefs.getBoolean("god_mode_enabled", false)
        set(value) { prefs.edit().putBoolean("god_mode_enabled", value).apply(); notifyChanged() }

    var letAnyoneDisarmByVoice: Boolean
        get() = prefs.getBoolean("let_anyone_disarm_by_voice", false)
        set(value) { prefs.edit().putBoolean("let_anyone_disarm_by_voice", value).apply(); notifyChanged() }

    var warnFirstSirenSecond: Boolean
        get() = prefs.getBoolean("warn_first_siren_second", false)
        set(value) { prefs.edit().putBoolean("warn_first_siren_second", value).apply(); notifyChanged() }

    var lockScreenImmediatelyOnTouch: Boolean
        get() = prefs.getBoolean("lock_screen_immediately_on_touch", false)
        set(value) { prefs.edit().putBoolean("lock_screen_immediately_on_touch", value).apply(); notifyChanged() }

    var blinkTorchWithSiren: Boolean
        get() = prefs.getBoolean("blink_torch_with_siren", false)
        set(value) { prefs.edit().putBoolean("blink_torch_with_siren", value).apply(); notifyChanged() }

    var textSosAfter3Touches: Boolean
        get() = prefs.getBoolean("text_sos_after_3_touches", false)
        set(value) { prefs.edit().putBoolean("text_sos_after_3_touches", value).apply(); notifyChanged() }

    var touchMovementSensitivity: String
        get() = prefs.getString("touch_movement_sensitivity", "Medium") ?: "Medium"
        set(value) { prefs.edit().putString("touch_movement_sensitivity", value).apply(); notifyChanged() }

    var tripWhenChargerPulled: Boolean
        get() = prefs.getBoolean("trip_when_charger_pulled", false)
        set(value) { prefs.edit().putBoolean("trip_when_charger_pulled", value).apply(); notifyChanged() }

    var stealthRecordOnlyNoSound: Boolean
        get() = prefs.getBoolean("stealth_record_only_no_sound", false)
        set(value) { prefs.edit().putBoolean("stealth_record_only_no_sound", value).apply(); notifyChanged() }

    var touchGuardTripCount: Int
        get() = prefs.getInt("touch_guard_trip_count", 0)
        set(value) { prefs.edit().putInt("touch_guard_trip_count", value).apply(); notifyChanged() }

    fun getTouchGuardLogs(): List<String> {
        val raw = prefs.getString("touch_guard_logs", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("|||").filter { it.isNotBlank() }
    }

    fun addTouchGuardLog(entry: String) {
        val current = getTouchGuardLogs().toMutableList()
        current.add(0, entry)
        val bounded = current.take(40)
        prefs.edit().putString("touch_guard_logs", bounded.joinToString("|||")).apply()
        notifyChanged()
    }

    fun clearTouchGuardLogs() {
        prefs.edit().putString("touch_guard_logs", "").putInt("touch_guard_trip_count", 0).apply()
        notifyChanged()
    }

    var touchGuardPhotosJson: String
        get() = prefs.getString("touch_guard_photos_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("touch_guard_photos_json", value).apply(); notifyChanged() }

    fun getTouchGuardPhotoEntries(): List<Triple<String, String, String>> {
        val raw = touchGuardPhotosJson
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val path = obj.optString("path").trim()
                    if (path.isNotBlank() && java.io.File(path).exists()) {
                        add(Triple(path, obj.optString("time"), obj.optString("reason")))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addTouchGuardPhoto(path: String, timeLabel: String, reason: String) {
        if (path.isBlank()) return
        val existing = getTouchGuardPhotoEntries().toMutableList()
        existing.add(0, Triple(path, timeLabel, reason))
        val kept = existing.take(20)
        existing.drop(20).forEach { (oldPath, _, _) ->
            runCatching { java.io.File(oldPath).delete() }
        }
        val arr = JSONArray()
        kept.forEach { (p, t, r) ->
            arr.put(JSONObject().apply {
                put("path", p)
                put("time", t)
                put("reason", r)
            })
        }
        touchGuardPhotosJson = arr.toString()
    }

    fun deleteTouchGuardPhoto(path: String) {
        val remaining = getTouchGuardPhotoEntries().filterNot { it.first == path }
        runCatching { java.io.File(path).delete() }
        val arr = JSONArray()
        remaining.forEach { (p, t, r) ->
            arr.put(JSONObject().apply {
                put("path", p)
                put("time", t)
                put("reason", r)
            })
        }
        touchGuardPhotosJson = arr.toString()
    }

    fun clearTouchGuardPhotos() {
        getTouchGuardPhotoEntries().forEach { (p, _, _) ->
            runCatching { java.io.File(p).delete() }
        }
        touchGuardPhotosJson = "[]"
    }

    var morningBriefingEnabled: Boolean
        get() = prefs.getBoolean("morning_briefing_enabled", false)
        set(value) { prefs.edit().putBoolean("morning_briefing_enabled", value).apply(); notifyChanged() }

    var morningBriefingTime: String
        get() = prefs.getString("morning_briefing_time", "07:30 AM") ?: "07:30 AM"
        set(value) { prefs.edit().putString("morning_briefing_time", value).apply(); notifyChanged() }

    var eveningRecapEnabled: Boolean
        get() = prefs.getBoolean("evening_recap_enabled", false)
        set(value) { prefs.edit().putBoolean("evening_recap_enabled", value).apply(); notifyChanged() }

    var eveningRecapTime: String
        get() = prefs.getString("evening_recap_time", "08:30 PM") ?: "08:30 PM"
        set(value) { prefs.edit().putString("evening_recap_time", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // SCREEN LOCK
    // -------------------------------------------------------------
    var wakeScreenWhenNeeded: Boolean
        get() = prefs.getBoolean("wake_screen_when_needed", false)
        set(value) { prefs.edit().putBoolean("wake_screen_when_needed", value).apply(); notifyChanged() }

    var unlockForMe: Boolean
        get() = prefs.getBoolean("unlock_for_me", false)
        set(value) { prefs.edit().putBoolean("unlock_for_me", value).apply(); notifyChanged() }

    var savedPin: String
        get() = prefs.getString("saved_pin", "") ?: ""
        set(value) { prefs.edit().putString("saved_pin", value).apply(); notifyChanged() }

    var savedPatternDots: String
        get() = prefs.getString("saved_pattern_dots", "") ?: ""
        set(value) { prefs.edit().putString("saved_pattern_dots", value).apply(); notifyChanged() }

    var readPositionOffLockScreen: Boolean
        get() = prefs.getBoolean("read_position_off_lock_screen", false)
        set(value) { prefs.edit().putBoolean("read_position_off_lock_screen", value).apply(); notifyChanged() }

    var lockVerticalPosition: Float
        get() = prefs.getFloat("lock_vertical_position", 0.5f)
        set(value) { prefs.edit().putFloat("lock_vertical_position", value).apply(); notifyChanged() }

    var lockGridSize: Float
        get() = prefs.getFloat("lock_grid_size", 0.5f)
        set(value) { prefs.edit().putFloat("lock_grid_size", value).apply(); notifyChanged() }

    var lockDrawingSpeedMs: Float
        get() = prefs.getFloat("lock_drawing_speed_ms", 150f)
        set(value) { prefs.edit().putFloat("lock_drawing_speed_ms", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // WHATSAPP AUTO-REPLY
    // -------------------------------------------------------------
    var whatsAppAutoReplyEnabled: Boolean
        get() = prefs.getBoolean("whatsapp_auto_reply_enabled", false)
        set(value) { prefs.edit().putBoolean("whatsapp_auto_reply_enabled", value).apply(); notifyChanged() }

    var replyOnlyWhileAsleep: Boolean
        get() = prefs.getBoolean("reply_only_while_asleep", false)
        set(value) { prefs.edit().putBoolean("reply_only_while_asleep", value).apply(); notifyChanged() }

    var replyIncludeGroups: Boolean
        get() = prefs.getBoolean("reply_include_groups", false)
        set(value) { prefs.edit().putBoolean("reply_include_groups", value).apply(); notifyChanged() }

    var replyInstructions: String
        get() = prefs.getString(
            "reply_instructions",
            "Politely say I am busy right now and will reply myself soon. Keep it short, warm and friendly. Reply in the same language they wrote in."
        ) ?: "Politely say I am busy right now and will reply myself soon. Keep it short, warm and friendly. Reply in the same language they wrote in."
        set(value) { prefs.edit().putString("reply_instructions", value).apply(); notifyChanged() }

    var replyFallbackNoInternet: String
        get() = prefs.getString("reply_fallback_no_internet", "") ?: ""
        set(value) { prefs.edit().putString("reply_fallback_no_internet", value).apply(); notifyChanged() }

    var replySignatureNote: String
        get() = prefs.getString("reply_signature_note", null)
            ?: "- ${resolvedAssistantName()} (auto-reply)"
        set(value) { prefs.edit().putString("reply_signature_note", value).apply(); notifyChanged() }

    var replyOnlyChats: String
        get() = prefs.getString("reply_only_chats", "") ?: ""
        set(value) { prefs.edit().putString("reply_only_chats", value).apply(); notifyChanged() }

    var replyNeverChats: String
        get() = prefs.getString("reply_never_chats", "") ?: ""
        set(value) { prefs.edit().putString("reply_never_chats", value).apply(); notifyChanged() }

    var whatsAppReplyDayStartMs: Long
        get() = prefs.getLong("wa_reply_day_start_ms", 0L)
        set(value) { prefs.edit().putLong("wa_reply_day_start_ms", value).apply() }

    var whatsAppReplyCountToday: Int
        get() = prefs.getInt("wa_reply_count_today", 0)
        set(value) { prefs.edit().putInt("wa_reply_count_today", value).apply(); notifyChanged() }

    var whatsAppPerChatCountsJson: String
        get() = prefs.getString("wa_per_chat_counts_json", "{}") ?: "{}"
        set(value) { prefs.edit().putString("wa_per_chat_counts_json", value).apply() }

    fun getWhatsAppReplyLogs(): List<String> {
        val raw = prefs.getString("wa_reply_logs", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("|||").filter { it.isNotBlank() }
    }

    fun addWhatsAppReplyLog(entry: String) {
        val current = getWhatsAppReplyLogs().toMutableList()
        current.add(0, entry)
        prefs.edit().putString("wa_reply_logs", current.take(25).joinToString("|||")).apply()
        notifyChanged()
    }

    // -------------------------------------------------------------
    // EVENT TRIGGERS
    // -------------------------------------------------------------
    var eventAnnouncementsMaster: Boolean
        get() = prefs.getBoolean("event_announcements_master", false)
        set(value) { prefs.edit().putBoolean("event_announcements_master", value).apply(); notifyChanged() }

    var speakWhileAsleep: Boolean
        get() = prefs.getBoolean("speak_while_asleep", false)
        set(value) { prefs.edit().putBoolean("speak_while_asleep", value).apply(); notifyChanged() }

    var speakOnSilentToo: Boolean
        get() = prefs.getBoolean("speak_on_silent_too", false)
        set(value) { prefs.edit().putBoolean("speak_on_silent_too", value).apply(); notifyChanged() }

    // Triggers switches
    var triggerChargerPlugged: Boolean
        get() = prefs.getBoolean("trig_charger_plugged", false)
        set(value) { prefs.edit().putBoolean("trig_charger_plugged", value).apply(); notifyChanged() }

    var triggerChargerUnplugged: Boolean
        get() = prefs.getBoolean("trig_charger_unplugged", false)
        set(value) { prefs.edit().putBoolean("trig_charger_unplugged", value).apply(); notifyChanged() }

    var triggerBatteryFull: Boolean
        get() = prefs.getBoolean("trig_battery_full", false)
        set(value) { prefs.edit().putBoolean("trig_battery_full", value).apply(); notifyChanged() }

    var triggerBatteryLow: Boolean
        get() = prefs.getBoolean("trig_battery_low", false)
        set(value) { prefs.edit().putBoolean("trig_battery_low", value).apply(); notifyChanged() }

    var triggerBatteryCritical: Boolean
        get() = prefs.getBoolean("trig_battery_critical", false)
        set(value) { prefs.edit().putBoolean("trig_battery_critical", value).apply(); notifyChanged() }

    var triggerBatterySaverOn: Boolean
        get() = prefs.getBoolean("trig_battery_saver_on", false)
        set(value) { prefs.edit().putBoolean("trig_battery_saver_on", value).apply(); notifyChanged() }

    var triggerBatterySaverOff: Boolean
        get() = prefs.getBoolean("trig_battery_saver_off", false)
        set(value) { prefs.edit().putBoolean("trig_battery_saver_off", value).apply(); notifyChanged() }

    var triggerHeadphonesPlugged: Boolean
        get() = prefs.getBoolean("trig_headphones_plugged", false)
        set(value) { prefs.edit().putBoolean("trig_headphones_plugged", value).apply(); notifyChanged() }

    var triggerHeadphonesUnplugged: Boolean
        get() = prefs.getBoolean("trig_headphones_unplugged", false)
        set(value) { prefs.edit().putBoolean("trig_headphones_unplugged", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // HOME CARDS (MOOD & WEATHER CACHE) + BROWSER STATE
    // -------------------------------------------------------------
    var userMoodTitle: String
        get() = prefs.getString("user_mood_title", "Happy") ?: "Happy"
        set(value) { prefs.edit().putString("user_mood_title", value).apply(); notifyChanged() }

    var userMoodSubtitle: String
        get() = prefs.getString("user_mood_subtitle", "Upbeat") ?: "Upbeat"
        set(value) { prefs.edit().putString("user_mood_subtitle", value).apply(); notifyChanged() }

    var cachedWeatherTemp: String
        get() = prefs.getString("cached_weather_temp", "—") ?: "—"
        set(value) { prefs.edit().putString("cached_weather_temp", value).apply(); notifyChanged() }

    var cachedWeatherDesc: String
        get() = prefs.getString("cached_weather_desc", "No data") ?: "No data"
        set(value) { prefs.edit().putString("cached_weather_desc", value).apply(); notifyChanged() }

    var cachedWeatherUpdatedAtMs: Long
        get() = prefs.getLong("cached_weather_updated_at_ms", 0L)
        set(value) { prefs.edit().putLong("cached_weather_updated_at_ms", value).apply() }

    var browserBookmarksJson: String
        get() = prefs.getString("browser_bookmarks_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("browser_bookmarks_json", value).apply(); notifyChanged() }

    var browserHistoryJson: String
        get() = prefs.getString("browser_history_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("browser_history_json", value).apply(); notifyChanged() }

    var browserAdBlockEnabled: Boolean
        get() = prefs.getBoolean("browser_ad_block_enabled", false)
        set(value) { prefs.edit().putBoolean("browser_ad_block_enabled", value).apply(); notifyChanged() }

    var browserDesktopMode: Boolean
        get() = prefs.getBoolean("browser_desktop_mode", false)
        set(value) { prefs.edit().putBoolean("browser_desktop_mode", value).apply(); notifyChanged() }

    var triggerBluetoothConnected: Boolean
        get() = prefs.getBoolean("trig_bluetooth_connected", false)
        set(value) { prefs.edit().putBoolean("trig_bluetooth_connected", value).apply(); notifyChanged() }

    var triggerBluetoothDisconnected: Boolean
        get() = prefs.getBoolean("trig_bluetooth_disconnected", false)
        set(value) { prefs.edit().putBoolean("trig_bluetooth_disconnected", value).apply(); notifyChanged() }

    var triggerWifiConnected: Boolean
        get() = prefs.getBoolean("trig_wifi_connected", false)
        set(value) { prefs.edit().putBoolean("trig_wifi_connected", value).apply(); notifyChanged() }

    var triggerWifiDisconnected: Boolean
        get() = prefs.getBoolean("trig_wifi_disconnected", false)
        set(value) { prefs.edit().putBoolean("trig_wifi_disconnected", value).apply(); notifyChanged() }

    // -------------------------------------------------------------
    // PERSISTENT INPUT & ATTACHMENT DRAFTS + CUSTOM RULES
    // -------------------------------------------------------------
    var homeDraftText: String
        get() = prefs.getString("draft_home_text", "") ?: ""
        set(value) { prefs.edit().putString("draft_home_text", value).apply() }

    var chatDraftText: String
        get() = prefs.getString("draft_chat_text", "") ?: ""
        set(value) { prefs.edit().putString("draft_chat_text", value).apply() }

    var chatDraftAttachmentsJson: String
        get() = prefs.getString("draft_chat_attachments_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("draft_chat_attachments_json", value).apply() }

    fun getChatDraftAttachmentTuples(): List<Triple<String, String, String>> {
        return runCatching {
            val arr = JSONArray(chatDraftAttachmentsJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("uri")
                    val n = o.optString("name")
                    val m = o.optString("mime").ifBlank { "application/octet-stream" }
                    if (u.isNotBlank()) add(Triple(u, n, m))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveChatDraftAttachmentTuples(items: List<Triple<String, String, String>>) {
        val arr = JSONArray()
        items.forEach { (u, n, m) ->
            arr.put(JSONObject().apply {
                put("uri", u)
                put("name", n)
                put("mime", m)
            })
        }
        chatDraftAttachmentsJson = arr.toString()
    }

    var visionDraftPrompt: String
        get() = prefs.getString("draft_vision_prompt", "") ?: ""
        set(value) { prefs.edit().putString("draft_vision_prompt", value).apply() }

    var visionDraftModeId: String
        get() = prefs.getString("draft_vision_mode_id", "live") ?: "live"
        set(value) { prefs.edit().putString("draft_vision_mode_id", value).apply() }

    var visionDraftGalleryPath: String
        get() = prefs.getString("draft_vision_gallery_path", "") ?: ""
        set(value) { prefs.edit().putString("draft_vision_gallery_path", value).apply() }

    var creatorDraftTool: String
        get() = prefs.getString("draft_creator_tool", "TITLES") ?: "TITLES"
        set(value) { prefs.edit().putString("draft_creator_tool", value).apply() }

    var creatorDraftLanguage: String
        get() = prefs.getString("draft_creator_language", "Odia") ?: "Odia"
        set(value) { prefs.edit().putString("draft_creator_language", value).apply() }

    var creatorDraftChannel: String
        get() = prefs.getString("draft_creator_channel", "") ?: ""
        set(value) { prefs.edit().putString("draft_creator_channel", value).apply() }

    var creatorDraftTopic: String
        get() = prefs.getString("draft_creator_topic", "") ?: ""
        set(value) { prefs.edit().putString("draft_creator_topic", value).apply() }

    var creatorDraftOutput: String
        get() = prefs.getString("draft_creator_output", "") ?: ""
        set(value) { prefs.edit().putString("draft_creator_output", value).apply() }

    var studyDraftPrompt: String
        get() = prefs.getString("draft_study_prompt", "") ?: ""
        set(value) { prefs.edit().putString("draft_study_prompt", value).apply() }

    var studyDraftStrokesJson: String
        get() = prefs.getString("draft_study_strokes_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("draft_study_strokes_json", value).apply() }

    var taskDraftTitle: String
        get() = prefs.getString("draft_task_title", "") ?: ""
        set(value) { prefs.edit().putString("draft_task_title", value).apply() }

    var taskDraftTime: String
        get() = prefs.getString("draft_task_time", "7:00 PM") ?: "7:00 PM"
        set(value) { prefs.edit().putString("draft_task_time", value).apply() }

    var marketsDraftQuery: String
        get() = prefs.getString("draft_markets_query", "") ?: ""
        set(value) { prefs.edit().putString("draft_markets_query", value).apply() }

    var customRulesJson: String
        get() = prefs.getString("anu_custom_rules_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("anu_custom_rules_json", value).apply(); notifyChanged() }

    fun getCustomRules(): List<Pair<String, Boolean>> {
        return runCatching {
            val arr = JSONArray(customRulesJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rule = o.optString("rule").trim()
                    if (rule.isNotBlank()) add(rule to o.optBoolean("enabled", true))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addCustomRule(rule: String) {
        val clean = rule.trim()
        if (clean.isBlank()) return
        val list = getCustomRules().filterNot { it.first.equals(clean, ignoreCase = true) }.toMutableList()
        list.add(0, clean to true)
        saveCustomRules(list)
    }

    fun toggleCustomRule(rule: String) {
        val list = getCustomRules().map {
            if (it.first == rule) it.first to !it.second else it
        }
        saveCustomRules(list)
    }

    fun deleteCustomRule(rule: String) {
        saveCustomRules(getCustomRules().filterNot { it.first == rule })
    }

    private fun saveCustomRules(items: List<Pair<String, Boolean>>) {
        val arr = JSONArray()
        items.forEach { (r, on) ->
            arr.put(JSONObject().apply {
                put("rule", r)
                put("enabled", on)
            })
        }
        customRulesJson = arr.toString()
    }

    // -------------------------------------------------------------
    // TTS SPEED/PITCH, SUB-AGENT MODE, TRANSLATOR, MACROS & CLIPBOARD
    // -------------------------------------------------------------
    var ttsSpeechRate: Float
        get() = prefs.getFloat("tts_speech_rate", 1.0f)
        set(value) { prefs.edit().putFloat("tts_speech_rate", value.coerceIn(0.6f, 2.0f)).apply(); notifyChanged() }

    var ttsSpeechPitch: Float
        get() = prefs.getFloat("tts_speech_pitch", 1.0f)
        set(value) { prefs.edit().putFloat("tts_speech_pitch", value.coerceIn(0.6f, 1.6f)).apply(); notifyChanged() }

    var activeChatSubAgent: String
        get() = prefs.getString("active_chat_sub_agent", "General") ?: "General"
        set(value) { prefs.edit().putString("active_chat_sub_agent", value).apply(); notifyChanged() }

    var translatorSourceLang: String
        get() = prefs.getString("translator_source_lang", "Odia") ?: "Odia"
        set(value) { prefs.edit().putString("translator_source_lang", value).apply() }

    var translatorTargetLang: String
        get() = prefs.getString("translator_target_lang", "English") ?: "English"
        set(value) { prefs.edit().putString("translator_target_lang", value).apply() }

    var translatorDraftText: String
        get() = prefs.getString("translator_draft_text", "") ?: ""
        set(value) { prefs.edit().putString("translator_draft_text", value).apply() }

    var clipboardHistoryJson: String
        get() = prefs.getString("clipboard_history_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("clipboard_history_json", value).apply(); notifyChanged() }

    fun getClipboardHistory(): List<Pair<String, String>> = runCatching {
        val arr = JSONArray(clipboardHistoryJson)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val txt = o.optString("text")
                if (txt.isNotBlank()) add(txt to o.optString("time"))
            }
        }
    }.getOrDefault(emptyList())

    fun addClipboardHistory(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val time = java.text.SimpleDateFormat("hh:mm a", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        }.format(java.util.Date())
        val current = getClipboardHistory().filterNot { it.first == clean }.toMutableList()
        current.add(0, clean to time)
        val arr = JSONArray()
        current.take(25).forEach { (t, tm) ->
            arr.put(JSONObject().apply {
                put("text", t.take(2000))
                put("time", tm)
            })
        }
        clipboardHistoryJson = arr.toString()
    }

    fun clearClipboardHistory() {
        clipboardHistoryJson = "[]"
    }

    var customMacrosJson: String
        get() = prefs.getString("custom_macros_json", "[]") ?: "[]"
        set(value) { prefs.edit().putString("custom_macros_json", value).apply(); notifyChanged() }

    fun getCustomMacros(): List<Triple<String, Int, Int>> = runCatching {
        val arr = JSONArray(customMacrosJson)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isNotBlank()) {
                    add(Triple(name, o.optInt("vol", 30), o.optInt("bright", 60)))
                }
            }
        }
    }.getOrDefault(emptyList())

    fun addCustomMacro(name: String, volPercent: Int, brightPercent: Int) {
        val clean = name.trim()
        if (clean.isBlank()) return
        val list = getCustomMacros().filterNot { it.first.equals(clean, ignoreCase = true) }.toMutableList()
        list.add(0, Triple(clean, volPercent.coerceIn(0, 100), brightPercent.coerceIn(5, 100)))
        val arr = JSONArray()
        list.take(20).forEach { (n, v, b) ->
            arr.put(JSONObject().apply {
                put("name", n)
                put("vol", v)
                put("bright", b)
            })
        }
        customMacrosJson = arr.toString()
    }

    fun deleteCustomMacro(name: String) {
        val list = getCustomMacros().filterNot { it.first.equals(name, ignoreCase = true) }
        val arr = JSONArray()
        list.forEach { (n, v, b) ->
            arr.put(JSONObject().apply {
                put("name", n)
                put("vol", v)
                put("bright", b)
            })
        }
        customMacrosJson = arr.toString()
    }

    // -------------------------------------------------------------
    // GITHUB UPDATES & RELEASE CHANGELOG NOTIFICATIONS
    // -------------------------------------------------------------
    var latestRemoteTag: String
        get() = prefs.getString("latest_remote_tag", "") ?: ""
        set(value) { prefs.edit().putString("latest_remote_tag", value).apply(); notifyChanged() }

    var latestRemoteBuild: Int
        get() = prefs.getInt("latest_remote_build", 0)
        set(value) { prefs.edit().putInt("latest_remote_build", value).apply(); notifyChanged() }

    var latestChangelog: String
        get() = prefs.getString("latest_changelog", "") ?: ""
        set(value) { prefs.edit().putString("latest_changelog", value).apply(); notifyChanged() }

    var latestApkUrl: String
        get() = prefs.getString("latest_apk_url", "") ?: ""
        set(value) { prefs.edit().putString("latest_apk_url", value).apply(); notifyChanged() }

    var lastNotifiedBuild: Int
        get() = prefs.getInt("last_notified_build", 0)
        set(value) { prefs.edit().putInt("last_notified_build", value).apply() }

    var lastUpdateCheckMs: Long
        get() = prefs.getLong("last_update_check_ms", 0L)
        set(value) { prefs.edit().putLong("last_update_check_ms", value).apply() }

    // -------------------------------------------------------------
    // CATEGORIZED CHAT SESSION METADATA & STUDY STUDIO PREFS
    // -------------------------------------------------------------
    var studyBoardStyle: Int
        get() = prefs.getInt("study_board_style", 0)
        set(value) { prefs.edit().putInt("study_board_style", value).apply(); notifyChanged() }

    var studyTeachLanguage: String
        get() = prefs.getString("study_teach_language", "Odia") ?: "Odia"
        set(value) { prefs.edit().putString("study_teach_language", value).apply(); notifyChanged() }

    var chatSessionMetaJson: String
        get() = prefs.getString("chat_session_meta_json", "{}") ?: "{}"
        set(value) { prefs.edit().putString("chat_session_meta_json", value).apply(); notifyChanged() }

    fun recordChatSessionMeta(
        sessionId: String,
        category: String,
        title: String,
        preview: String,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        if (sessionId.isBlank()) return
        val root = runCatching { JSONObject(chatSessionMetaJson) }.getOrElse { JSONObject() }
        val existing = root.optJSONObject(sessionId)
        val finalTitle = existing?.optString("title")?.takeIf { it.isNotBlank() } ?: title.take(64)
        val obj = JSONObject().apply {
            put("category", category.ifBlank { "General" })
            put("title", finalTitle.ifBlank { "Conversation" })
            put("preview", preview.take(120))
            put("updatedAt", updatedAt)
        }
        root.put(sessionId, obj)
        chatSessionMetaJson = root.toString()
    }

    fun getChatSessionMeta(sessionId: String): Triple<String, String, Long> {
        val root = runCatching { JSONObject(chatSessionMetaJson) }.getOrNull() ?: return Triple("General", "", 0L)
        val o = root.optJSONObject(sessionId) ?: return Triple("General", "", 0L)
        return Triple(
            o.optString("category", "General").ifBlank { "General" },
            o.optString("title", ""),
            o.optLong("updatedAt", 0L)
        )
    }

    fun deleteChatSessionMeta(sessionId: String) {
        val root = runCatching { JSONObject(chatSessionMetaJson) }.getOrElse { JSONObject() }
        root.remove(sessionId)
        chatSessionMetaJson = root.toString()
    }

    // -------------------------------------------------------------
    // EXPORT / IMPORT JSON
    // -------------------------------------------------------------
    fun exportSettingsJson(): String {
        val root = JSONObject()
        val connArray = JSONArray()
        connectedAccounts.forEach { connArray.put(it) }
        root.put("connected_accounts", connArray)

        val skillsArray = JSONArray()
        enabledSkills.forEach { skillsArray.put(it) }
        root.put("enabled_skills", skillsArray)

        val sosArray = JSONArray()
        getSosContacts().forEach { sosArray.put(it) }
        root.put("sos_contacts", sosArray)

        val settingsObj = JSONObject()
        settingsObj.put("assistantName", resolvedAssistantName())
        settingsObj.put("userName", userName)
        settingsObj.put("userGender", userGender)
        settingsObj.put("musicApp", musicApp)
        settingsObj.put("favoriteSong", favoriteSong)
        settingsObj.put("persona", persona)
        settingsObj.put("girlfriendMode", girlfriendMode)
        settingsObj.put("themePreset", themePreset)
        settingsObj.put("orbStyle", orbStyle)
        settingsObj.put("orbColorName", orbColorName)
        settingsObj.put("codingModelsOrder", codingModelsOrder)
        settingsObj.put("githubUsername", githubUsername)
        settingsObj.put("githubDefaultRepo", githubDefaultRepo)
        settingsObj.put("morningBriefingEnabled", morningBriefingEnabled)
        settingsObj.put("morningBriefingTime", morningBriefingTime)
        settingsObj.put("eveningRecapEnabled", eveningRecapEnabled)
        settingsObj.put("eveningRecapTime", eveningRecapTime)
        root.put("settings", settingsObj)

        return root.toString(2)
    }

    companion object {
        @Volatile
        private var INSTANCE: AnuSettingsStore? = null

        fun getInstance(context: Context): AnuSettingsStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AnuSettingsStore(context).also { INSTANCE = it }
            }
        }
    }
}
