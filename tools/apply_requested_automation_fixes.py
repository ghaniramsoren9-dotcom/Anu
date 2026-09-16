from pathlib import Path

ROOT = Path('.')
ACC = ROOT / 'app/src/main/java/com/ghaniram/zoya/AccessibilityControlService.kt'
PHONE = ROOT / 'app/src/main/java/com/ghaniram/zoya/PhoneControlManager.kt'
CONTACTS = ROOT / 'app/src/main/java/com/ghaniram/zoya/DeviceContactLocationManager.kt'
SESSION = ROOT / 'app/src/main/java/com/ghaniram/zoya/ZoyaSessionManager.kt'

s = ACC.read_text(encoding='utf-8')
old = '''    fun scroll(forward: Boolean): Boolean {
        val before = ActionVerifier.snapshot(this)
        val acted = performScreenScrollGesture(forward)
        waitForUiSettle(220L)
        return acted || ActionVerifier.changed(before, ActionVerifier.snapshot(this))
    }
'''
new = '''    fun scroll(direction: String): Boolean {
        val normalized = direction.lowercase().replace(Regex("[^a-z]"), "")
        return when (normalized) {
            "left", "swipeleft", "scrollleft" -> performScreenHorizontalScrollGesture(left = true)
            "right", "swiperight", "scrollright" -> performScreenHorizontalScrollGesture(left = false)
            "up", "swipeup", "scrollup", "backward" -> scroll(false)
            else -> scroll(true)
        }
    }

    fun scroll(forward: Boolean): Boolean {
        val before = ActionVerifier.snapshot(this)
        val acted = performScreenScrollGesture(forward)
        waitForUiSettle(220L)
        return acted || ActionVerifier.changed(before, ActionVerifier.snapshot(this))
    }

    private fun performScreenHorizontalScrollGesture(left: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        val dm = resources.displayMetrics
        val width = dm.widthPixels.toFloat()
        val height = dm.heightPixels.toFloat()
        val y = height * 0.5f
        val startX = if (left) width * 0.78f else width * 0.22f
        val endX = if (left) width * 0.22f else width * 0.78f
        val path = Path().apply { moveTo(startX, y); lineTo(endX, y) }
        return dispatchGesture(
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, 420L))
                .build(),
            null,
            null
        )
    }
'''
if old not in s:
    raise SystemExit('Accessibility scroll block not found')
ACC.write_text(s.replace(old, new, 1), encoding='utf-8')

s = PHONE.read_text(encoding='utf-8')
old = '''                "scroll", "scrollforward", "scrolldown", "down", "swipedown", "swipeup",
                "scrollbackward", "scrollup", "up"
'''
new = '''                "scroll", "scrollforward", "scrolldown", "down", "swipedown", "swipeup",
                "scrollbackward", "scrollup", "up", "scrollleft", "scrollright", "left", "right", "swipeleft", "swiperight"
'''
if old not in s:
    raise SystemExit('Phone accessibility list not found')
s = s.replace(old, new, 1)
old = '''            "scroll", "scrollforward", "scrolldown", "down", "swipedown", "swipeup" -> service.scroll(true)
            "scrollbackward", "scrollup", "up" -> service.scroll(false)
'''
new = '''            "scrollleft", "left", "swipeleft" -> service.scroll("left")
            "scrollright", "right", "swiperight" -> service.scroll("right")
            "scroll", "scrollforward", "scrolldown", "down", "swipedown", "swipeup" -> service.scroll(true)
            "scrollbackward", "scrollup", "up" -> service.scroll(false)
'''
if old not in s:
    raise SystemExit('Phone scroll mapping not found')
PHONE.write_text(s.replace(old, new, 1), encoding='utf-8')

s = CONTACTS.read_text(encoding='utf-8')
start = s.index('    fun directCall(query: String): String {')
end = s.index('\n    fun currentLocation()', start)
method = '''    fun directCall(query: String): String {
        val raw = query.trim()
        if (raw.isBlank()) return "Please provide the exact contact name or phone number. I will not place a call without a specific target."
        if (!has(Manifest.permission.READ_CONTACTS)) return "Contacts permission is not enabled for Anu."
        if (!has(Manifest.permission.CALL_PHONE)) return "Phone call permission is not enabled for Anu."

        val compactNumber = raw.filter { it.isDigit() || it == '+' }
        val looksLikeNumber = compactNumber.count { it.isDigit() } >= 5
        val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        val matches = mutableListOf<Pair<String, String>>()
        val wantedName = normalize(raw)
        app.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC")?.use { c ->
            val ni = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val pi = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (c.moveToNext()) {
                val name = c.getString(ni).orEmpty().trim()
                val number = c.getString(pi).orEmpty().trim()
                if (name.isBlank() || number.isBlank()) continue
                if (looksLikeNumber) {
                    val requestedDigits = compactNumber.filter(Char::isDigit)
                    val contactDigits = number.filter(Char::isDigit)
                    if (contactDigits == requestedDigits || contactDigits.takeLast(10) == requestedDigits.takeLast(10)) matches.add(name to number)
                } else if (normalize(name) == wantedName) {
                    matches.add(name to number)
                }
            }
        }
        val unique = matches.distinct()
        if (unique.isEmpty()) return "I couldn't find an exact contact or phone number matching '$raw'. No call was placed."
        if (unique.map { normalize(it.first) }.distinct().size > 1 && !looksLikeNumber) {
            return "More than one contact matches '$raw'. Please specify the exact name or phone number. No call was placed."
        }
        if (unique.size > 1 && !looksLikeNumber) {
            val numbers = unique.joinToString("; ") { "${it.first}: ${it.second}" }
            return "The exact contact '$raw' has multiple phone numbers: $numbers. Please specify the number. No call was placed."
        }
        val contact = unique.first()
        return runCatching {
            app.startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(contact.second)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "calling ${contact.first} (${contact.second})"
        }.getOrElse { "I couldn't call ${contact.first}: ${it.message ?: "unknown error"}" }
    }
'''
CONTACTS.write_text(s[:start] + method + s[end:], encoding='utf-8')

s = SESSION.read_text(encoding='utf-8')
old = '''        "openApp" -> phoneControls.openApp(args.optString("appName"))
        "createTaskReminder", "setReminder", "addTask" -> { val title = args.optString("title").ifBlank { "Reminder" }; val time = args.optString("time").ifBlank { "8:00 PM" }; addTask(title, time); "Successfully created and scheduled task reminder '$title' for $time. It is now saved in the user's Tasks section." }
        "phoneAction", "modifySystem", "systemAction", "controlPhone" -> phoneControls.accessibilityAction(args.optString("action").ifBlank { args.optString("command") }, args.optString("text"), args.optString("value").ifBlank { args.optString("percent") })
        "accessibilityAction" -> phoneControls.accessibilityAction(args.optString("action").ifBlank { args.optString("command") }, args.optString("text"), args.optString("value").ifBlank { args.optString("percent") })
'''
new = '''        "openApp" -> verifyUiAfterAction(phoneControls.openApp(args.optString("appName")))
        "createTaskReminder", "setReminder", "addTask" -> { val title = args.optString("title").ifBlank { "Reminder" }; val time = args.optString("time").ifBlank { "8:00 PM" }; addTask(title, time); "Successfully created and scheduled task reminder '$title' for $time. It is now saved in the user's Tasks section." }
        "phoneAction", "modifySystem", "systemAction", "controlPhone" -> verifyUiAfterAction(phoneControls.accessibilityAction(args.optString("action").ifBlank { args.optString("command") }, args.optString("text"), args.optString("value").ifBlank { args.optString("percent") }))
        "accessibilityAction" -> verifyUiAfterAction(phoneControls.accessibilityAction(args.optString("action").ifBlank { args.optString("command") }, args.optString("text"), args.optString("value").ifBlank { args.optString("percent") }))
'''
if old not in s:
    raise SystemExit('executeTool block not found')
s = s.replace(old, new, 1)
marker = '''    /**
     * Every tool exposed to Gemini has an explicit parameter schema.'''
helper = '''    private fun verifyUiAfterAction(result: String): String {
        val service = AccessibilityControlService.instance ?: return result
        val snapshot = runCatching { service.uiSnapshot() }.getOrDefault("{\\"package\\":\\"\\",\\"elements\\":[]}")
        return "$result\\nPOST_ACTION_SCREEN:\\n$snapshot"
    }

'''
if marker not in s:
    raise SystemExit('tool declaration marker not found')
s = s.replace(marker, helper + marker, 1)
old = 'put("description", "Perform a concrete UI action through Anu Accessibility. For click, long-click, typing, and scrolling, first call readScreen when the target is not already unambiguous. Never invent a target label.")'
new = 'put("description", "Perform a concrete UI action through Anu Accessibility. For click, long-click, typing, and scrolling, inspect the current screen first when needed. Supported scrolling includes up, down, left, and right. After every UI action, inspect the returned POST_ACTION_SCREEN and continue, correct, retry, or choose another visible target until the requested task goal is actually reached. Never invent a target label.")'
if old not in s:
    raise SystemExit('accessibility tool description not found')
s = s.replace(old, new, 1)
old = 'put("action", prop("string", "One UI action: click, longclick, settext, typetext, scroll, scrollbackward, back, home, recents, notifications, quicksettings, power, or lock."))'
new = 'put("action", prop("string", "One UI action: click, longclick, settext, typetext, scroll, scrollup, scrolldown, scrollleft, scrollright, back, home, recents, notifications, quicksettings, power, or lock."))'
if old not in s:
    raise SystemExit('accessibility action schema not found')
s = s.replace(old, new, 1)
old = 'append("Use stored history when the user asks what was discussed before. Never invent a memory. If a fact is absent, say it is not in memory.\\n")'
new = 'append("Use stored history when the user asks what was discussed before. Never invent a memory. If a fact is absent, say it is not in memory.\\n")\n            append("AUTOMATION VERIFICATION RULES: For any multi-step phone/UI task, treat the user request as a goal, not as a single action. After every UI action, inspect POST_ACTION_SCREEN/readScreen to confirm the expected state. If the expected state is not present, determine what actually happened from the current screen, correct the mistake with the appropriate visible control, and verify again. Do not blindly repeat a failed or wrong action. Continue one verified step at a time until the requested goal is complete. If a step changes the screen unexpectedly, recover from the actual current screen before continuing. Never report the overall task as complete unless the final target state is visibly verified.\\n")'
if old not in s:
    raise SystemExit('system instruction memory line not found')
SESSION.write_text(s.replace(old, new, 1), encoding='utf-8')
print('Requested fixes applied.')
