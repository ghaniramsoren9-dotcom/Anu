package com.anu

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Local device data with strict contact verification and confirmation gating before dialing. */
class DeviceContactLocationManager(private val app: Application) {
    data class ContactMatch(
        val displayName: String,
        val phoneNumber: String,
        val matchScore: Int
    )

    private fun assistantName(): String =
        runCatching { AnuSettingsStore.getInstance(app).resolvedAssistantName() }.getOrDefault("Anu")

    fun searchContacts(query: String): List<ContactMatch> {
        if (!has(Manifest.permission.READ_CONTACTS)) return emptyList()
        val raw = query.trim()
        if (raw.isBlank()) return emptyList()
        val wantedNorm = normalize(raw)
        val wantedTokens = raw.lowercase(Locale.ROOT).split(Regex("\\s+")).map(::normalize).filter { it.isNotBlank() }
        val compactDigits = raw.filter(Char::isDigit)
        val looksLikeNumber = compactDigits.length >= 5 && raw.none { it.isLetter() }

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val seenKeys = HashSet<String>()
        val results = mutableListOf<ContactMatch>()

        app.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
        )?.use { c ->
            val ni = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val pi = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (c.moveToNext()) {
                val name = c.getString(ni).orEmpty().trim()
                val number = c.getString(pi).orEmpty().trim()
                if (name.isBlank() || number.isBlank()) continue
                val normName = normalize(name)
                val nameTokens = name.lowercase(Locale.ROOT).split(Regex("\\s+")).map(::normalize).filter { it.isNotBlank() }
                val numDigits = number.filter(Char::isDigit)

                val score = when {
                    looksLikeNumber -> {
                        if (numDigits == compactDigits || (compactDigits.length >= 7 && numDigits.endsWith(compactDigits.takeLast(10)))) 98 else 0
                    }
                    normName == wantedNorm -> 100
                    normName.startsWith(wantedNorm) -> 90
                    nameTokens.any { it == wantedNorm } -> 85
                    wantedTokens.isNotEmpty() && wantedTokens.all { tok -> normName.contains(tok) } -> 75
                    else -> 0
                }
                if (score > 0) {
                    val dedupKey = "$normName:${numDigits.takeLast(10).ifBlank { number }}"
                    if (seenKeys.add(dedupKey)) {
                        results.add(ContactMatch(name, number, score))
                    }
                }
            }
        }
        return results.sortedWith(compareByDescending<ContactMatch> { it.matchScore }.thenBy { it.displayName.length }).take(6)
    }

    fun findContact(query: String): String {
        if (!has(Manifest.permission.READ_CONTACTS)) return "Contacts permission is not enabled for ${assistantName()}."
        if (query.isBlank()) return "contact name is missing"
        val matches = searchContacts(query)
        if (matches.isEmpty()) return "I couldn't find a contact matching '$query'."
        return matches.joinToString("\n") { "${it.displayName}: ${it.phoneNumber}" }
    }

    fun directCall(query: String): String = verifyAndCall(query, specificPhoneNumber = null, userConfirmed = false)

    fun verifyAndCall(
        query: String,
        specificPhoneNumber: String? = null,
        userConfirmed: Boolean = false
    ): String {
        val raw = query.trim()
        val explicitNum = specificPhoneNumber?.trim().orEmpty()
        if (raw.isBlank() && explicitNum.isBlank()) {
            return "Please provide the exact contact name or phone number. No call was placed."
        }
        if (!has(Manifest.permission.READ_CONTACTS)) {
            return "Contacts permission (READ_CONTACTS) is not granted for ${assistantName()}. Please grant Contacts permission first."
        }
        if (!has(Manifest.permission.CALL_PHONE)) {
            return "Phone call permission (CALL_PHONE) is not granted for ${assistantName()}. Please grant Phone Calls permission first."
        }

        val targetQuery = raw.ifBlank { explicitNum }
        val compactDigits = targetQuery.filter(Char::isDigit)
        val isRawNumberCall = compactDigits.length >= 7 && targetQuery.none { it.isLetter() }

        if (isRawNumberCall) {
            val matchedContacts = searchContacts(targetQuery)
            val label = matchedContacts.firstOrNull()?.displayName ?: "Number $targetQuery"
            return if (!userConfirmed) {
                AnuCallConfirmBridge.requestConfirmation(label, targetQuery)
                "CALL PERMISSION REQUIRED: Ready to call $label ($targetQuery). Ask the user to confirm permission before placing the call, or they can tap Confirm & Call on screen."
            } else {
                dialVerifiedNumber(label, targetQuery)
            }
        }

        val matches = searchContacts(targetQuery)
        if (matches.isEmpty()) {
            AnuCallConfirmBridge.clear()
            return "No contact found matching '$targetQuery'. I did NOT call anyone. Ask the user for the exact contact name or phone number."
        }

        val bestScore = matches.first().matchScore
        val topTier = matches.filter { it.matchScore == bestScore }
        val distinctNames = topTier.map { normalize(it.displayName) }.distinct()

        // If a specific phone number was supplied, verify it matches one of our real contacts for this name
        val selected: ContactMatch = if (explicitNum.isNotBlank()) {
            val reqDigits = explicitNum.filter(Char::isDigit).takeLast(10)
            val verifiedByNum = matches.firstOrNull {
                val md = it.phoneNumber.filter(Char::isDigit).takeLast(10)
                md.isNotEmpty() && md == reqDigits
            }
            if (verifiedByNum == null) {
                val list = matches.joinToString("; ") { "${it.displayName} (${it.phoneNumber})" }
                AnuCallConfirmBridge.clear()
                return "Contact verification mismatch: '$explicitNum' does not match '$targetQuery' in Contacts. Found instead: $list. Ask the user which one to call."
            }
            verifiedByNum
        } else if (distinctNames.size > 1) {
            val list = topTier.joinToString("; ") { "${it.displayName} (${it.phoneNumber})" }
            AnuCallConfirmBridge.clear()
            return "Multiple contacts match '$targetQuery': $list. Ask the user which exact person they want to call. Do NOT call anyone yet."
        } else if (topTier.size > 1) {
            val list = topTier.joinToString("; ") { "${it.displayName}: ${it.phoneNumber}" }
            AnuCallConfirmBridge.clear()
            return "${topTier.first().displayName} has multiple numbers: $list. Ask the user which number to call."
        } else {
            topTier.first()
        }

        if (!userConfirmed) {
            AnuCallConfirmBridge.requestConfirmation(selected.displayName, selected.phoneNumber)
            return "CALL PERMISSION REQUIRED: Verified contact is ${selected.displayName} (${selected.phoneNumber}). Ask the user for explicit confirmation before calling, or they can tap Confirm & Call on screen."
        }

        return dialVerifiedNumber(selected.displayName, selected.phoneNumber)
    }

    fun executeConfirmedCall(displayName: String, phoneNumber: String): String {
        if (!has(Manifest.permission.CALL_PHONE)) {
            return "Phone call permission (CALL_PHONE) is missing."
        }
        return dialVerifiedNumber(displayName, phoneNumber)
    }

    private fun dialVerifiedNumber(displayName: String, phoneNumber: String): String {
        AnuCallConfirmBridge.clear()
        return runCatching {
            app.startActivity(
                Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(phoneNumber)}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Calling verified contact $displayName ($phoneNumber)."
        }.getOrElse {
            "Could not call $displayName: ${it.message ?: "unknown error"}"
        }
    }

    fun currentLocation(): String {
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION) && !has(Manifest.permission.ACCESS_COARSE_LOCATION)) return "Location permission is not enabled for ${assistantName()}."
        val lm = app.getSystemService(LocationManager::class.java) ?: return "Location service is unavailable."
        val location = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
            ?: return "I don't have a recent device location yet. Turn on Location and try again."
        val ageMinutes = ((System.currentTimeMillis() - location.time).coerceAtLeast(0L)) / 60000L
        val address = runCatching {
            if (Geocoder.isPresent()) Geocoder(app, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()?.let { a ->
                listOfNotNull(a.featureName, a.subLocality, a.locality, a.adminArea, a.countryName).distinct().joinToString(", ")
            } else null
        }.getOrNull()
        return buildString { append("latitude=${location.latitude}, longitude=${location.longitude}"); if (!address.isNullOrBlank()) append(", address=$address"); append(", locationAgeMinutes=$ageMinutes, source=${location.provider}") }
    }

    fun indiaTime(): String = AnuTimeHelper.nowIstFormatted()

    fun lookupContactEmails(query: String): List<Pair<String, String>> {
        if (!has(Manifest.permission.READ_CONTACTS) || query.isBlank()) return emptyList()
        val wanted = normalize(query)
        val out = mutableListOf<Pair<String, String>>()
        app.contentResolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Email.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Email.ADDRESS
            ),
            null,
            null,
            ContactsContract.CommonDataKinds.Email.DISPLAY_NAME + " COLLATE NOCASE ASC"
        )?.use { c ->
            val ni = c.getColumnIndex(ContactsContract.CommonDataKinds.Email.DISPLAY_NAME)
            val ei = c.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
            while (c.moveToNext()) {
                val name = c.getString(ni).orEmpty().trim()
                val email = c.getString(ei).orEmpty().trim()
                if (name.isNotBlank() && email.contains("@") && normalize(name).contains(wanted)) {
                    out.add(name to email)
                }
            }
        }
        return out.distinctBy { it.second.lowercase(Locale.ROOT) }.take(5)
    }

    fun sendVerifiedSms(query: String, message: String, userConfirmed: Boolean = false): String {
        val cleanMsg = message.trim()
        if (cleanMsg.isBlank()) return "SMS message text is empty."
        if (!has(Manifest.permission.SEND_SMS)) {
            return "SMS permission (SEND_SMS) is not enabled for ${assistantName()}."
        }
        val raw = query.trim()
        val digits = raw.filter(Char::isDigit)
        val isRawNumber = digits.length >= 7 && raw.none { it.isLetter() }
        val (targetName, targetNumber) = if (isRawNumber) {
            (searchContacts(raw).firstOrNull()?.displayName ?: raw) to raw
        } else {
            val matches = searchContacts(raw)
            if (matches.isEmpty()) return "No contact found matching '$raw'. No SMS was sent."
            val best = matches.first()
            best.displayName to best.phoneNumber
        }
        if (!userConfirmed) {
            return "SMS CONFIRMATION REQUIRED: Ready to send SMS to $targetName ($targetNumber) with text: \"$cleanMsg\". Ask the user to confirm before calling sendSms with confirmed=true."
        }
        return runCatching {
            val smsManager = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                app.getSystemService(android.telephony.SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                android.telephony.SmsManager.getDefault()
            } ?: error("SmsManager unavailable")
            val parts = smsManager.divideMessage(cleanMsg)
            if (parts.size > 1) smsManager.sendMultipartTextMessage(targetNumber, null, parts, null, null)
            else smsManager.sendTextMessage(targetNumber, null, cleanMsg, null, null)
            "SMS sent to $targetName ($targetNumber)."
        }.getOrElse { "Could not send SMS: ${it.message ?: "unknown error"}" }
    }

    private fun has(permission: String): Boolean = ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
    private fun normalize(value: String): String = value.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
}
