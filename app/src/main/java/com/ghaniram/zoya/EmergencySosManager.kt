package com.ghaniram.zoya

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

/** Executes real Emergency SOS SMS, location lookup, and calling using configured contacts. */
object EmergencySosManager {

    data class SosOutcome(
        val success: Boolean,
        val summary: String
    )

    fun resolvePickedContact(context: Context, contactUri: Uri): Pair<String, String>? {
        if (!hasPermission(context, Manifest.permission.READ_CONTACTS)) return null
        val cr = context.contentResolver
        var contactId: String? = null
        var displayName = ""
        cr.query(
            contactUri,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                if (idIdx >= 0) contactId = cursor.getString(idIdx)
                if (nameIdx >= 0) displayName = cursor.getString(nameIdx).orEmpty().trim()
            }
        }
        val id = contactId ?: return null
        var phone = ""
        cr.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(id),
            null
        )?.use { phoneCursor ->
            if (phoneCursor.moveToFirst()) {
                val numIdx = phoneCursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (numIdx >= 0) phone = phoneCursor.getString(numIdx).orEmpty().trim()
            }
        }
        return if (phone.isNotBlank()) (displayName.ifBlank { "SOS Contact" } to phone) else null
    }

    fun extractPhoneNumber(entry: String): String {
        val parenMatch = Regex("""\(([^()]+)\)""").findAll(entry).lastOrNull()?.groupValues?.getOrNull(1)
        val candidate = (parenMatch ?: entry).trim()
        val cleaned = buildString {
            for (ch in candidate) {
                if (ch.isDigit() || (ch == '+' && isEmpty())) append(ch)
            }
        }
        return cleaned
    }

    fun formatNumberForCountry(rawNumber: String, countrySetting: String): String {
        val cleaned = rawNumber.trim().filter { it.isDigit() || it == '+' }
        if (cleaned.isBlank()) return ""
        if (cleaned.startsWith("+")) return cleaned
        val countryPrefix = Regex("""\+(\d{1,4})""").find(countrySetting)?.groupValues?.getOrNull(1)?.let { "+$it" }
            ?: "+91"
        val digits = cleaned.filter(Char::isDigit)
        if (digits.startsWith("00") && digits.length > 4) return "+${digits.drop(2)}"
        val trimmedZero = digits.trimStart('0')
        return if (trimmedZero.length == 10 || (digits.startsWith("0") && trimmedZero.isNotEmpty())) {
            "$countryPrefix$trimmedZero"
        } else {
            digits
        }
    }

    fun sendSosAlert(
        context: Context,
        reason: String = "Emergency SOS triggered",
        placeCall: Boolean = false
    ): SosOutcome {
        val store = AnuSettingsStore.getInstance(context)
        val assistantName = store.resolvedAssistantName()
        val rawContacts = store.getSosContacts()
        val numbers = rawContacts
            .map { formatNumberForCountry(extractPhoneNumber(it), store.sosCountryCode) }
            .filter { it.count(Char::isDigit) >= 6 }
            .distinct()

        val locationLine = readLastLocationLink(context)
        val owner = store.resolvedUserName()
        val senderPrefix = if (owner.isNotBlank()) "from $owner via $assistantName" else "via $assistantName"
        val body = buildString {
            append("EMERGENCY SOS $senderPrefix: $reason.")
            if (!locationLine.isNullOrBlank()) append(" Location: $locationLine")
        }

        var smsSent = 0
        var smsFailed = 0
        val hasSmsPerm = hasPermission(context, Manifest.permission.SEND_SMS)
        if (hasSmsPerm && numbers.isNotEmpty()) {
            val smsManager = getSmsManager(context)
            numbers.forEach { number ->
                val ok = runCatching {
                    val parts = smsManager.divideMessage(body)
                    if (parts.size > 1) {
                        smsManager.sendMultipartTextMessage(number, null, parts, null, null)
                    } else {
                        smsManager.sendTextMessage(number, null, body, null, null)
                    }
                    true
                }.getOrDefault(false)
                if (ok) smsSent++ else smsFailed++
            }
        }

        var callNote = ""
        if (placeCall) {
            val dialTarget = numbers.firstOrNull() ?: "112"
            val hasCallPerm = hasPermission(context, Manifest.permission.CALL_PHONE)
            val intentAction = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val callOk = runCatching {
                context.startActivity(
                    Intent(intentAction, Uri.parse("tel:${Uri.encode(dialTarget)}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            }.getOrDefault(false)
            callNote = if (callOk) {
                if (hasCallPerm) " Calling $dialTarget." else " Opened dialer for $dialTarget (CALL_PHONE not granted)."
            } else {
                " Could not launch emergency dialer."
            }
        }

        val smsNote = when {
            numbers.isEmpty() -> "No SOS contacts configured."
            !hasSmsPerm -> "SMS permission missing for ${numbers.size} contact(s)."
            smsSent > 0 && smsFailed == 0 -> "Sent SOS SMS to $smsSent contact(s)."
            smsSent > 0 -> "Sent SOS SMS to $smsSent contact(s), $smsFailed failed."
            else -> "Failed to send SOS SMS."
        }
        val overallSuccess = smsSent > 0 || (placeCall && callNote.contains("Calling"))
        return SosOutcome(overallSuccess, "$smsNote$callNote".trim())
    }

    private fun readLastLocationLink(context: Context): String? {
        if (!hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        ) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val loc = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time } ?: return null
        return "https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
    }

    @Suppress("DEPRECATION")
    private fun getSmsManager(context: Context): SmsManager {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
        } else {
            SmsManager.getDefault()
        }
    }

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
