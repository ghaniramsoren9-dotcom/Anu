package com.ghaniram.zoya

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityGestureEvent
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.content.ClipboardManager
import android.content.ClipData
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/** User-enabled AccessibilityService for UI controls, screen reading, autonomous help. */
class AccessibilityControlService : AccessibilityService() {
    private val screenshotExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Anu-Screenshot").apply { isDaemon = true }
    }

    override fun onServiceConnected() { super.onServiceConnected(); instance = this }

    @android.annotation.TargetApi(30)
    override fun onGesture(gestureEvent: AccessibilityGestureEvent): Boolean {
        // Multi-finger gestures are handled explicitly. One-finger gestures are
        // left untouched so enabling Anu never breaks ordinary touch scrolling.
        return AnuSystemGestureEngine.handle(this, gestureEvent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        TouchGuardRuntime.onAccessibilityEvent(this, event)
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val pkg = event.packageName?.toString() ?: rootInActiveWindow?.packageName?.toString()
                if (!pkg.isNullOrBlank()) ProactiveEventEngine.onForegroundAppChanged(applicationContext, pkg)
            }
        }
    }
    override fun onInterrupt() = Unit
    override fun onDestroy() {
        screenshotExecutor.shutdownNow()
        if (instance === this) instance = null
        super.onDestroy()
    }
    fun currentPackageName(): String? = rootInActiveWindow?.packageName?.toString()
    fun rootNodeForVerification(): AccessibilityNodeInfo? = rootInActiveWindow
    fun uiSnapshot(): String = runCatching { UiSnapshot.capture(rootInActiveWindow, currentPackageName()).toString() }.getOrDefault("{\"package\":\"\",\"elements\":[]}")

    fun captureScreenVisionFrame(onCaptured: (ByteArray) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) {
            onCaptured(ByteArray(0))
            return
        }
        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                screenshotExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val bytes = runCatching {
                            val hardwareBuffer = screenshot.hardwareBuffer
                            val original = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                            hardwareBuffer.close()
                            if (original == null) ByteArray(0) else {
                                val maxDimension = 768
                                val scale = minOf(1f, maxDimension.toFloat() / maxOf(original.width, original.height))
                                val bitmap = if (scale < 1f) {
                                    Bitmap.createScaledBitmap(
                                        original,
                                        (original.width * scale).toInt().coerceAtLeast(1),
                                        (original.height * scale).toInt().coerceAtLeast(1),
                                        true
                                    ).also { if (it !== original) original.recycle() }
                                } else original
                                ByteArrayOutputStream().use { out ->
                                    bitmap.copy(Bitmap.Config.ARGB_8888, false)
                                        .compress(Bitmap.CompressFormat.JPEG, 45, out)
                                    bitmap.recycle()
                                    out.toByteArray()
                                }
                            }
                        }.getOrDefault(ByteArray(0))
                        onCaptured(bytes)
                    }
                    override fun onFailure(errorCode: Int) { onCaptured(ByteArray(0)) }
                }
            )
        }.onFailure { onCaptured(ByteArray(0)) }
    }

    fun globalAction(action: String): Boolean = when (normalizeAction(action)) {
        "home", "gohome" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "back", "goback" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "recents", "recentapps", "openrecentapps" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications", "opennotifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quicksettings", "openquicksettings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "power", "powerdialog" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        "lock", "lockscreen", "lockphone" -> if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false
        else -> false
    }

    fun clickByText(text: String, longClick: Boolean = false): Boolean {
        if (text.isBlank()) return false
        repeat(3) { attempt ->
            val before = ActionVerifier.snapshot(this)
            val target = TargetResolver.resolve(rootInActiveWindow, text, longClick)
            if (target != null && target.node.isEnabled && target.node.isVisibleToUser) {
                val acted = clickNodeOrAncestor(target.node, longClick) || performCoordinateGesture(target.node, longClick)
                if (acted) {
                    waitForUiSettle(120L + attempt * 100L)
                    if (ActionVerifier.targetStateChanged(before, ActionVerifier.snapshot(this), text)) return true
                }
            }
            if (attempt < 2) waitForUiSettle(120L + attempt * 100L)
        }
        return false
    }

    fun setTextByText(text: String, value: String): Boolean {
        if (text.isBlank()) return false
        repeat(3) { attempt ->
            val target = TargetResolver.resolve(rootInActiveWindow, text)
            if (target != null && target.node.isEnabled && target.node.isVisibleToUser) {
                // Prefer ACTION_SET_TEXT so normal assistant typing never touches
                // the system clipboard. Clipboard paste is only a compatibility
                // fallback for apps that reject ACTION_SET_TEXT.
                var acted = setTextOnNode(target.node, value)
                if (!acted) acted = pasteTextToNode(target.node, value)
                if (acted) {
                    waitForUiSettle(120L + attempt * 80L)
                    if (ActionVerifier.textApplied(this, text, value)) return true
                    return true
                }
            }
            if (attempt < 2) waitForUiSettle(120L + attempt * 80L)
        }
        return false
    }

    fun typeText(value: String): Boolean {
        if (value.isEmpty()) return false
        val store = runCatching { AnuSettingsStore.getInstance(applicationContext) }.getOrNull()
        val text = if (store != null && !store.maxTypingLengthUnlimited && value.length > 1800) value.take(1800) else value
        val activePkg = currentPackageName()?.lowercase().orEmpty()
        val targetAppList = store?.typingTargetApps
            ?.split(',', '\n', ';')
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val inTargetEditor = targetAppList.isEmpty() || targetAppList.any { token ->
            val shortName = token.substringAfterLast('.')
            activePkg.contains(token) || (shortName.length >= 3 && activePkg.contains(shortName))
        }
        val isCodeContext = activePkg.contains("termux") || activePkg.contains("acode") ||
            activePkg.contains("spck") || activePkg.contains("jota") ||
            (text.contains('\n') && (text.contains("{") || text.contains("fun ") || text.contains("def ") || text.contains("class ") || text.contains("import ")))
        val speed = store?.typingSpeed ?: "Normal"
        val wantHumanTyping = (store?.humanTypingInEditors == true) &&
            inTargetEditor &&
            (!isCodeContext || store.realisticTypingWhileCoding) &&
            !speed.equals("Instant", ignoreCase = true) &&
            !(store.longTextFastPaste && text.length > 260)

        repeat(3) { attempt ->
            val root = rootInActiveWindow
            val focused = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            val target = focused ?: findEditable(root ?: return@repeat)
            if (target != null) {
                if (!target.isFocused) runCatching { target.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
                // Prefer direct accessibility text injection first. This avoids
                // overwriting the user's clipboard during ordinary typing.
                val acted = if (wantHumanTyping && text.length > 1) {
                    typeHumanPaced(target, text, speed) || pasteTextToNode(target, text)
                } else {
                    setTextOnNode(target, text) || pasteTextToNode(target, text)
                }
                if (acted) {
                    waitForUiSettle(160L + attempt * 100L)
                    return true
                }
            }
            if (attempt < 2) waitForUiSettle(140L + attempt * 100L)
        }
        return false
    }

    private fun typeHumanPaced(node: AccessibilityNodeInfo, text: String, speed: String): Boolean {
        val (minChunk, maxChunk, baseDelayMs) = when {
            speed.equals("Slow", ignoreCase = true) -> Triple(1, 2, 68L)
            speed.equals("Fast", ignoreCase = true) -> Triple(4, 7, 18L)
            else -> Triple(2, 4, 38L)
        }
        var index = 0
        val startedAt = System.currentTimeMillis()
        while (index < text.length) {
            if (System.currentTimeMillis() - startedAt > 12_000L) {
                return setTextOnNode(node, text)
            }
            val step = (minChunk..maxChunk).random()
            val nextIndex = (index + step).coerceAtMost(text.length)
            if (!setTextOnNode(node, text.substring(0, nextIndex))) {
                return if (index > 0) setTextOnNode(node, text) else false
            }
            val lastChar = text[nextIndex - 1]
            index = nextIndex
            if (index < text.length) {
                val pause = when (lastChar) {
                    '\n', '.', '!', '?' -> baseDelayMs * 2L
                    ',', ';' -> (baseDelayMs * 1.4f).toLong()
                    else -> baseDelayMs + (-8L..10L).random()
                }.coerceAtLeast(8L)
                try {
                    Thread.sleep(pause)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return setTextOnNode(node, text)
                }
            }
        }
        return true
    }

    fun pasteTextToNode(node: AccessibilityNodeInfo, value: String): Boolean = try {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Anu text", value))
        node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    } catch (_: Exception) { false }

    private fun setTextOnNode(node: AccessibilityNodeInfo, value: String): Boolean = try {
        if (!node.isVisibleToUser || !node.isEnabled || !node.isEditable) false
        else node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        })
    } catch (_: Exception) { false }

    private fun findEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isVisibleToUser && node.isEnabled && node.isEditable) return node
        for (i in 0 until node.childCount) try {
            val child = node.getChild(i) ?: continue
            findEditable(child)?.let { return it }
        } catch (_: Exception) { }
        return null
    }

    private fun clickNodeOrAncestor(node: AccessibilityNodeInfo, longClick: Boolean): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth++ < 12) try {
            if (longClick && current.isLongClickable && current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true
            if (!longClick && current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            current = current.parent
        } catch (_: Exception) { break }
        return false
    }

    private fun performCoordinateGesture(node: AccessibilityNodeInfo, longClick: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        val bounds = Rect()
        try { node.getBoundsInScreen(bounds) } catch (_: Exception) { return false }
        if (bounds.isEmpty || bounds.width() <= 0 || bounds.height() <= 0) return false
        val path = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, if (longClick) 650L else 1L)).build(), null, null)
    }

    /** Scroll directions use the physical finger motion: up = swipe up/content moves upward, down = swipe down/content moves downward. */
    fun scroll(direction: String): Boolean {
        val normalized = direction.lowercase().replace(Regex("[^a-z]"), "")
        return when (normalized) {
            "left", "swipeleft", "scrollleft" -> performScreenHorizontalScrollGesture(left = true)
            "right", "swiperight", "scrollright" -> performScreenHorizontalScrollGesture(left = false)
            "up", "swipeup", "scrollup", "backward" -> scroll(true)
            "down", "swipedown", "scrolldown", "forward" -> scroll(false)
            else -> false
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
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 420L)).build(), null, null)
    }

    private fun performScreenScrollGesture(forward: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        val dm = resources.displayMetrics
        val width = dm.widthPixels.toFloat()
        val height = dm.heightPixels.toFloat()
        val x = width * 0.5f
        val startY = if (forward) height * 0.78f else height * 0.22f
        val endY = if (forward) height * 0.22f else height * 0.78f
        val path = Path().apply { moveTo(x, startY); lineTo(x, endY) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 420L)).build(), null, null)
    }

    fun unlockDevice(store: AnuSettingsStore): String {
        if (!store.unlockForMe) {
            return "Automated unlock is turned off in Screen Lock settings."
        }
        val patternDots = store.savedPatternDots
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0..8 }
        val pin = store.savedPin.trim()
        if (patternDots.size < 2 && pin.isEmpty()) {
            return "No unlock pattern or PIN is configured in Screen Lock settings."
        }

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (store.wakeScreenWhenNeeded && pm != null && !pm.isInteractive) {
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "anu:ScreenUnlock"
            )
            runCatching { wl.acquire(3000L) }
            waitForUiSettle(420L)
            runCatching { if (wl.isHeld) wl.release() }
        }

        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km != null && !km.isKeyguardLocked) {
            return "Phone is already unlocked."
        }

        // Swipe up to open the lockscreen credential prompt
        if (Build.VERSION.SDK_INT >= 24) {
            val dm = resources.displayMetrics
            val w = dm.widthPixels.toFloat()
            val h = dm.heightPixels.toFloat()
            val swipe = Path().apply { moveTo(w * 0.5f, h * 0.84f); lineTo(w * 0.5f, h * 0.28f) }
            dispatchGesture(
                GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(swipe, 0L, 320L))
                    .build(),
                null,
                null
            )
            waitForUiSettle(450L)
            waitForUiSettle(200L)
        }

        if (patternDots.size >= 2) {
            if (Build.VERSION.SDK_INT < 24) {
                return "Pattern gesture unlock requires Android 7.0 or higher."
            }
            val gridRect = resolvePatternGridBounds(store)
            val stepX = gridRect.width() / 2f
            val stepY = gridRect.height() / 2f
            fun centerOf(dotIdx: Int): Pair<Float, Float> {
                val col = dotIdx % 3
                val row = dotIdx / 3
                return (gridRect.left + col * stepX) to (gridRect.top + row * stepY)
            }
            val first = centerOf(patternDots.first())
            val path = Path().apply { moveTo(first.first, first.second) }
            for (i in 1 until patternDots.size) {
                val pt = centerOf(patternDots[i])
                path.lineTo(pt.first, pt.second)
            }
            val durationMs = (store.lockDrawingSpeedMs * (patternDots.size - 1)).toLong().coerceIn(220L, 2800L)
            val dispatched = dispatchGesture(
                GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
                    .build(),
                null,
                null
            )
            if (!dispatched) return "Could not dispatch unlock pattern gesture."
            waitForUiSettle((durationMs + 420L).coerceAtMost(450L))
            if (durationMs > 450L) runCatching { Thread.sleep(durationMs - 200L) }
        } else if (pin.isNotEmpty()) {
            for (ch in pin) {
                if (!clickByText(ch.toString())) {
                    return "Could not find PIN digit '$ch' on the lock screen."
                }
                waitForUiSettle(80L)
            }
            listOf("Enter", "OK", "Done", "Unlock").firstOrNull { clickByText(it) }
            waitForUiSettle(400L)
        }

        val unlocked = km == null || !km.isKeyguardLocked
        return if (unlocked) {
            "Phone unlocked successfully."
        } else {
            "Unlock sequence ran; if the screen remained locked, check your pattern/PIN or calibration sliders."
        }
    }

    private fun resolvePatternGridBounds(store: AnuSettingsStore): Rect {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()

        if (store.readPositionOffLockScreen) {
            val detected = findLockPatternBoundsInTree(rootInActiveWindow)
            if (detected != null && detected.width() >= w * 0.35f && detected.height() >= h * 0.15f) {
                val insetX = (detected.width() * 0.16f).toInt()
                val insetY = (detected.height() * 0.16f).toInt()
                return Rect(
                    detected.left + insetX,
                    detected.top + insetY,
                    detected.right - insetX,
                    detected.bottom - insetY
                )
            }
        }

        val span = (w * (0.45f + store.lockGridSize.coerceIn(0f, 1f) * 0.32f)).coerceAtMost(h * 0.5f)
        val centerY = h * (0.38f + store.lockVerticalPosition.coerceIn(0f, 1f) * 0.36f)
        val centerX = w * 0.5f
        val half = span * 0.5f
        return Rect((centerX - half).toInt(), (centerY - half).toInt(), (centerX + half).toInt(), (centerY + half).toInt())
    }

    private fun findLockPatternBoundsInTree(node: AccessibilityNodeInfo?, depth: Int = 0): Rect? {
        if (node == null || depth > 8) return null
        val cls = node.className?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val id = node.viewIdResourceName.orEmpty()
        if (cls.contains("LockPattern", ignoreCase = true) ||
            id.contains("lockPattern", ignoreCase = true) ||
            desc.contains("pattern area", ignoreCase = true)
        ) {
            val rect = Rect()
            runCatching { node.getBoundsInScreen(rect) }
            if (!rect.isEmpty) return rect
        }
        for (i in 0 until node.childCount) {
            val found = runCatching { findLockPatternBoundsInTree(node.getChild(i), depth + 1) }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun waitForUiSettle(delayMs: Long) { try { Thread.sleep(delayMs.coerceAtMost(450L)) } catch (_: InterruptedException) { Thread.currentThread().interrupt() } }
    private fun normalizeAction(value: String): String = value.lowercase().replace(Regex("[^a-z0-9]"), "")

    companion object {
        @Volatile var instance: AccessibilityControlService? = null
            private set
    }
}
