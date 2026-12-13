package com.ghaniram.zoya

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Single source of truth for Indian Standard Time (IST / Asia/Kolkata) formatting.
 */
object AnuTimeHelper {
    private val istZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    fun nowIstFormatted(): String {
        val fmt = SimpleDateFormat("h:mm:ss a, EEEE, dd MMMM yyyy", Locale.ENGLISH).apply {
            timeZone = istZone
        }
        return "${fmt.format(Date())} (India Standard Time, Asia/Kolkata, UTC+05:30)"
    }

    fun nowIstShort(): String {
        val fmt = SimpleDateFormat("h:mm a", Locale.ENGLISH).apply {
            timeZone = istZone
        }
        return "${fmt.format(Date())} IST"
    }
}
