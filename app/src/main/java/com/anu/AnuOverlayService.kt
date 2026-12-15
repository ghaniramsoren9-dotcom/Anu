package com.anu

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/**
 * Full-size 2D Anu companion overlay.
 *
 * The artwork stays a single transparent bitmap, but AnuRigView applies a
 * mesh-based 2D deformation so the head, both arms/hands and both legs can
 * move independently without the old polygon-mask/clipping problem.
 *
 * No 3D / GLB / GLTF code is used.
 */
class AnuOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var companionView: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var quickMenuView: android.widget.LinearLayout? = null
    private var rigView: MeshAnuView? = null
    private var faceView: FaceAnimationView? = null
    private val handler = Handler(Looper.getMainLooper())

    private val hideReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_HIDE -> hideCompanion()
                ACTION_UPDATE_SIZE -> resizeCompanion()
            }
        }
    }

    private var lastTapAt = 0L
    private var downRawX = 0f
    private var downRawY = 0f
    private var downX = 0
    private var downY = 0
    private var moved = false
    private var longPressTriggered = false

    private val longPressRunnable = Runnable {
        if (!moved) {
            longPressTriggered = true
            companionView?.performLongClick()
            showQuickMenuPopup()
        }
    }

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (!moved && !longPressTriggered) faceView?.blink()
            handler.postDelayed(this, (2800L..5600L).random())
        }
    }

    private val animationFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val rig = rigView
            val face = faceView
            if (rig != null && face != null && companionView != null) {
                val time = SystemClock.uptimeMillis()
                val speaking = runCatching {
                    AnuSessionManager.state.value.connectionState == ConnectionState.SPEAKING
                }.getOrDefault(false)
                rig.translationX = 0f
                rig.translationY = 0f
                rig.rotation = 0f
                rig.scaleX = 1f
                rig.scaleY = 1f
                face.translationX = 0f
                face.translationY = 0f
                face.rotation = 0f
                face.scaleX = 1f
                face.scaleY = 1f
                rig.setAnimationClock(time, speaking)
                face.setAnimationClock(time, speaking, rig.headDx, rig.headDy, rig.headRotation)
            }
            if (rigView != null && companionView != null) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(ACTION_HIDE)
            addAction(ACTION_UPDATE_SIZE)
        }
        ContextCompat.registerReceiver(
            this,
            hideReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_HIDE) {
            hideCompanion()
            return START_STICKY
        }
        if (intent?.action == ACTION_UPDATE_SIZE) {
            resizeCompanion()
            return START_STICKY
        }
        val enabled = runCatching { AnuSettingsStore.getInstance(applicationContext).floatingOrbEnabled }.getOrDefault(true)
        if (!enabled) {
            hideCompanion()
            return START_STICKY
        }
        if (companionView == null) showCompanion()
        return START_STICKY
    }

    private fun showCompanion() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = FrameLayout(this).apply {
            visibility = View.VISIBLE
            alpha = 1f
        }

        val anuBitmap = createTransparentAnuBitmap() ?: run {
            stopSelf()
            return
        }

        val rig = MeshAnuView(this, anuBitmap).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            isClickable = false
            contentDescription = "Anu 2D floating companion"
        }

        val face = FaceAnimationView(this, anuBitmap).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            isClickable = false
            isFocusable = false
            visibility = View.INVISIBLE
        }

        root.addView(rig)
        root.addView(face)
        root.isClickable = true
        root.setOnLongClickListener { true }
        root.setOnTouchListener(::handleTouch)

        val density = resources.displayMetrics.density
        val configuredDp = runCatching {
            AnuSettingsStore.getInstance(applicationContext).orbSizeDp
        }.getOrDefault(190f)
        val sizePx = (configuredDp.coerceIn(140f, 320f) * density).toInt()

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val layoutParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 10
            y = 150
        }

        try {
            windowManager?.addView(root, layoutParams)
            companionView = root
            rigView = rig
            faceView = face
            params = layoutParams
            Choreographer.getInstance().removeFrameCallback(animationFrameCallback)
            handler.removeCallbacks(blinkRunnable)
            Choreographer.getInstance().postFrameCallback(animationFrameCallback)
            handler.postDelayed(blinkRunnable, 2600L)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun createTransparentAnuBitmap(): Bitmap? {
        val source = BitmapFactory.decodeResource(resources, R.drawable.anu_floating_companion)
            ?: return null
        val bitmap = source.copy(Bitmap.Config.ARGB_8888, true)
        source.recycle()

        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val visited = BooleanArray(pixels.size)
        val queue = IntArray(pixels.size)
        var head = 0
        var tail = 0

        fun isBackground(i: Int): Boolean {
            val c = pixels[i]
            return Color.alpha(c) > 0 &&
                Color.red(c) <= 45 && Color.green(c) <= 45 && Color.blue(c) <= 45
        }
        fun enqueue(i: Int) {
            if (!visited[i] && isBackground(i)) {
                visited[i] = true
                queue[tail++] = i
            }
        }

        for (x in 0 until width) {
            enqueue(x)
            enqueue((height - 1) * width + x)
        }
        for (y in 0 until height) {
            enqueue(y * width)
            enqueue(y * width + width - 1)
        }
        while (head < tail) {
            val i = queue[head++]
            pixels[i] = Color.TRANSPARENT
            val x = i % width
            val y = i / width
            if (x > 0) enqueue(i - 1)
            if (x < width - 1) enqueue(i + 1)
            if (y > 0) enqueue(i - width)
            if (y < height - 1) enqueue(i + width)
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    private fun handleTouch(view: View, event: MotionEvent): Boolean {
        val wm = windowManager ?: return false
        val lp = params ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                downX = lp.x
                downY = lp.y
                moved = false
                longPressTriggered = false
                handler.removeCallbacks(longPressRunnable)
                handler.postDelayed(longPressRunnable, 650L)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - downRawX).toInt()
                val dy = (event.rawY - downRawY).toInt()
                if (abs(dx) > 6 || abs(dy) > 6) {
                    moved = true
                    handler.removeCallbacks(longPressRunnable)
                }
                lp.x = downX + dx
                lp.y = downY + dy
                try {
                    wm.updateViewLayout(view, lp)
                } catch (_: Exception) {
                    return false
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                if (!moved && !longPressTriggered) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTapAt < 320L) lastTapAt = 0L else lastTapAt = now
                    openAnu()
                } else if (moved) {
                    snapToEdge()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                return true
            }
        }
        return false
    }

    private fun snapToEdge() {
        val wm = windowManager ?: return
        val lp = params ?: return
        val view = companionView ?: return
        val displayWidth = resources.displayMetrics.widthPixels
        val targetX = if (lp.x + view.width / 2 < displayWidth / 2) 10
        else max(10, displayWidth - view.width - 10)
        val startX = lp.x
        val duration = (180L + abs(targetX - startX) * 2L).coerceAtMost(520L)
        val startTime = SystemClock.uptimeMillis()

        val runnable = object : Runnable {
            override fun run() {
                val t = ((SystemClock.uptimeMillis() - startTime).toFloat() / duration).coerceIn(0f, 1f)
                val eased = 1f - (1f - t) * (1f - t)
                lp.x = (startX + (targetX - startX) * eased).toInt()
                try { wm.updateViewLayout(view, lp) } catch (_: Exception) { return }
                if (t < 1f) handler.postDelayed(this, 16L)
            }
        }
        handler.post(runnable)
    }

    private fun openAnu() {
        try {
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            })
        } catch (_: Exception) {}
    }

    private fun openControlCenter() {
        try {
            startActivity(Intent(this, AnuControlCenterActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) {
            openAnu()
        }
    }

    private fun showQuickMenuPopup() {
        val wm = windowManager ?: return
        dismissQuickMenuPopup()
        val density = resources.displayMetrics.density
        val pad = (10 * density).toInt()
        val bg = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.parseColor("#F5FFFFFF"))
            setStroke((1 * density).toInt(), android.graphics.Color.parseColor("#446C38FF"))
            cornerRadius = 18 * density
        }
        val menu = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = bg
            setPadding(pad, pad, pad, pad)
        }
        fun addMenuItem(label: String, onTap: () -> Unit) {
            val tv = android.widget.TextView(this).apply {
                text = label
                textSize = 13f
                setTextColor(android.graphics.Color.parseColor("#1A1230"))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding((10 * density).toInt(), (8 * density).toInt(), (14 * density).toInt(), (8 * density).toInt())
                setOnClickListener {
                    dismissQuickMenuPopup()
                    onTap()
                }
            }
            menu.addView(tv)
        }
        addMenuItem("🎙 Talk") {
            startActivity(AnuNavigationBridge.launchActionIntent(this, "voice"))
        }
        addMenuItem("💬 Chat") {
            startActivity(AnuNavigationBridge.launchActionIntent(this, "chat"))
        }
        addMenuItem("👁 Vision") {
            startActivity(AnuNavigationBridge.launchActionIntent(this, "vision"))
        }
        addMenuItem("⚡ Macros") {
            startActivity(AnuNavigationBridge.launchActionIntent(this, "macros"))
        }
        addMenuItem("🎛 Control Center") {
            openControlCenter()
        }
        addMenuItem("✕ Close Menu") {
            dismissQuickMenuPopup()
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val baseX = params?.x ?: 20
        val baseY = params?.y ?: 160
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (baseX + (40 * density)).toInt().coerceAtLeast(16)
            y = baseY.coerceAtLeast(80)
        }
        runCatching {
            wm.addView(menu, lp)
            quickMenuView = menu
            handler.postDelayed({ dismissQuickMenuPopup() }, 8000L)
        }
    }

    private fun dismissQuickMenuPopup() {
        quickMenuView?.let { runCatching { windowManager?.removeView(it) } }
        quickMenuView = null
    }

    private fun resizeCompanion() {
        val wm = windowManager ?: return
        val lp = params ?: return
        val view = companionView ?: return
        val density = resources.displayMetrics.density
        val configuredDp = runCatching {
            AnuSettingsStore.getInstance(applicationContext).orbSizeDp
        }.getOrDefault(190f)
        val sizePx = (configuredDp.coerceIn(120f, 320f) * density).toInt()
        lp.width = sizePx
        lp.height = sizePx
        runCatching { wm.updateViewLayout(view, lp) }
    }

    private fun hideCompanion() {
        dismissQuickMenuPopup()
        Choreographer.getInstance().removeFrameCallback(animationFrameCallback)
        handler.removeCallbacks(blinkRunnable)
        handler.removeCallbacks(longPressRunnable)

        // Stop the face view before releasing the shared bitmap. The face
        // view previously scheduled delayed invalidations, so it could draw
        // once more after the overlay was removed/released.
        faceView?.visibility = View.GONE

        companionView?.let { try { windowManager?.removeView(it) } catch (_: Exception) {} }
        rigView?.release()
        faceView = null
        rigView = null
        companionView = null
        params = null
    }

    override fun onDestroy() {
        dismissQuickMenuPopup()
        handler.removeCallbacksAndMessages(null)
        companionView?.let { try { windowManager?.removeView(it) } catch (_: Exception) {} }
        rigView?.release()
        faceView = null
        rigView = null
        companionView = null
        params = null
        windowManager = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_HIDE = "com.anu.action.HIDE_OVERLAY"
        const val ACTION_UPDATE_SIZE = "com.anu.action.UPDATE_OVERLAY_SIZE"

        fun start(context: Context) {
            context.startService(Intent(context, AnuOverlayService::class.java))
        }
        fun stop(context: Context) {
            // The service is already running while the overlay is visible.
            // Deliver the hide command directly so Android does not need to
            // start/restart a background service just to turn the overlay off.
            context.sendBroadcast(Intent(ACTION_HIDE).setPackage(context.packageName))
        }
        fun updateSize(context: Context) {
            context.sendBroadcast(Intent(ACTION_UPDATE_SIZE).setPackage(context.packageName))
        }
    }

    /** Single-bitmap 2D deformation rig: no duplicated cut-out layers. */
    private class MeshAnuView(
        context: Context,
        private val sourceBitmap: Bitmap
    ) : View(context) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { isFilterBitmap = true }
        private val meshWidth = 24
        private val meshHeight = 36
        private val originalVerts = FloatArray((meshWidth + 1) * (meshHeight + 1) * 2)
        private val animatedVerts = originalVerts.copyOf()

        var headDx = 0f
            private set
        var headDy = 0f
            private set
        var headRotation = 0f
            private set

        init {
            for (row in 0..meshHeight) {
                val y = sourceBitmap.height * row.toFloat() / meshHeight
                for (col in 0..meshWidth) {
                    val x = sourceBitmap.width * col.toFloat() / meshWidth
                    val i = (row * (meshWidth + 1) + col) * 2
                    originalVerts[i] = x
                    originalVerts[i + 1] = y
                }
            }
        }

        private fun smooth(v: Float): Float {
            val t = v.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun influence(x: Float, y: Float, cx: Float, cy: Float, rx: Float, ry: Float): Float {
            val dx = (x - cx) / rx
            val dy = (y - cy) / ry
            val d = dx * dx + dy * dy
            return if (d >= 1f) 0f else smooth(1f - d)
        }

        private fun rotateDelta(x: Float, y: Float, px: Float, py: Float, angleDeg: Float): Pair<Float, Float> {
            val a = Math.toRadians(angleDeg.toDouble())
            val s = kotlin.math.sin(a).toFloat()
            val co = kotlin.math.cos(a).toFloat()
            val dx = x - px
            val dy = y - py
            return Pair(dx * co - dy * s - dx, dx * s + dy * co - dy)
        }

        fun setAnimationClock(time: Long, speaking: Boolean) {
            val t = time / 1000f
            // Deliberately visible idle motion. The torso stays fixed; only
            // localized head/arm/leg regions receive displacement.
            val headX = sin(t * 2.0 * Math.PI / 4.8).toFloat() * 30f
            val headY = sin(t * 2.0 * Math.PI / 5.4).toFloat() * 16f
            val headAngle = sin(t * 2.0 * Math.PI / 5.2).toFloat() * 7f
            val leftArmX = sin(t * 2.0 * Math.PI / 2.8).toFloat() * 105f
            val leftArmY = sin(t * 2.0 * Math.PI / 3.1 + 0.8f).toFloat() * 38f
            val leftArmAngle = sin(t * 2.0 * Math.PI / 3.0 + 0.6f).toFloat() * 11f
            val rightArmX = sin(t * 2.0 * Math.PI / 3.0 + 1.7f).toFloat() * 105f
            val rightArmY = sin(t * 2.0 * Math.PI / 3.4 + 2.2f).toFloat() * 38f
            val rightArmAngle = sin(t * 2.0 * Math.PI / 3.2 + 1.4f).toFloat() * 12f
            val leftLegX = sin(t * 2.0 * Math.PI / 3.8 + 0.3f).toFloat() * 48f
            val leftLegY = sin(t * 2.0 * Math.PI / 4.4 + 1.1f).toFloat() * 8f
            val leftLegAngle = sin(t * 2.0 * Math.PI / 4.0 + 0.3f).toFloat() * 5f
            val rightLegX = sin(t * 2.0 * Math.PI / 4.1 + 2.0f).toFloat() * 48f
            val rightLegY = sin(t * 2.0 * Math.PI / 4.6 + 2.4f).toFloat() * 8f
            val rightLegAngle = sin(t * 2.0 * Math.PI / 4.3 + 2.0f).toFloat() * 5f
            val breathe = sin(t * 2.0 * Math.PI / 3.6).toFloat()
            val bodySway = sin(t * 2.0 * Math.PI / 7.0 + 0.7f).toFloat() * 7f
            val speakingBounce = if (speaking) abs(sin(t * 2.0 * Math.PI / 0.55)).toFloat() * 5f else 0f

            headDx = headX
            headDy = headY
            headRotation = headAngle

            for (i in originalVerts.indices step 2) {
                val x = originalVerts[i]
                val y = originalVerts[i + 1]
                var dx = 0f
                var dy = 0f

                val rootWeight = influence(x, y, 515f, 760f, 360f, 700f)
                dx += bodySway * rootWeight
                dy += (breathe * 4.5f + speakingBounce) * rootWeight

                val hw = influence(x, y, 510f, 250f, 255f, 225f)
                val headFade = (1f - ((y - 240f) / 260f).coerceIn(0f, 1f))
                dx += headX * hw * headFade
                dy += headY * hw * headFade
                val hd = rotateDelta(x, y, 510f, 285f, headAngle)
                dx += hd.first * hw * headFade
                dy += hd.second * hw * headFade

                val lw = influence(x, y, 360f, 610f, 165f, 315f)
                dx += leftArmX * lw
                dy += leftArmY * lw
                val ld = rotateDelta(x, y, 375f, 440f, leftArmAngle)
                dx += ld.first * lw
                dy += ld.second * lw

                val rw = influence(x, y, 665f, 560f, 170f, 320f)
                dx += rightArmX * rw
                dy += rightArmY * rw
                val rd = rotateDelta(x, y, 625f, 435f, rightArmAngle)
                dx += rd.first * rw
                dy += rd.second * rw

                val llw = influence(x, y, 455f, 1210f, 135f, 300f)
                val llFade = ((y - 900f) / 170f).coerceIn(0f, 1f)
                dx += leftLegX * llw * llFade
                dy += leftLegY * llw * llFade
                val lld = rotateDelta(x, y, 455f, 900f, leftLegAngle)
                dx += lld.first * llw * llFade
                dy += lld.second * llw * llFade

                val rlw = influence(x, y, 570f, 1210f, 135f, 305f)
                val rlFade = ((y - 900f) / 170f).coerceIn(0f, 1f)
                dx += rightLegX * rlw * rlFade
                dy += rightLegY * rlw * rlFade
                val rld = rotateDelta(x, y, 570f, 900f, rightLegAngle)
                dx += rld.first * rlw * rlFade
                dy += rld.second * rlw * rlFade

                animatedVerts[i] = x + dx
                animatedVerts[i + 1] = y + dy
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return
            val scale = minOf(width.toFloat() / sourceBitmap.width, height.toFloat() / sourceBitmap.height)
            val ox = (width - sourceBitmap.width * scale) * 0.5f
            val oy = (height - sourceBitmap.height * scale) * 0.5f
            canvas.save()
            canvas.translate(ox, oy)
            canvas.scale(scale, scale)
            canvas.drawBitmapMesh(sourceBitmap, meshWidth, meshHeight, animatedVerts, 0, null, 0, paint)
            canvas.restore()
        }

        fun release() {
            // MeshAnuView and FaceAnimationView share the same bitmap.
            // Do not recycle it here: the sibling face view can still hold
            // a reference during overlay removal. Let the bitmap become
            // unreachable and be reclaimed safely by the GC instead.
        }
    }

    private class FaceAnimationView(
        context: Context,
        private val sourceBitmap: Bitmap
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private var blinking = false
        private var animationClock = SystemClock.uptimeMillis()
        private var isSpeaking = false
        private var headDx = 0f
        private var headDy = 0f
        private var headRotation = 0f

        private val leftEye = floatArrayOf(470f, 175f)
        private val rightEye = floatArrayOf(547f, 200f)
        private val mouth = floatArrayOf(513f, 232f)

        fun setAnimationClock(
            time: Long,
            speaking: Boolean,
            rigHeadDx: Float,
            rigHeadDy: Float,
            rigHeadRotation: Float
        ) {
            animationClock = time
            isSpeaking = speaking
            headDx = rigHeadDx
            headDy = rigHeadDy
            headRotation = rigHeadRotation
            if (visibility != VISIBLE) visibility = VISIBLE
            invalidate()
        }

        fun blink() {
            if (blinking || width <= 0 || height <= 0) return
            blinking = true
            invalidate()
            postDelayed({
                blinking = false
                invalidate()
            }, 125L)
        }

        private fun skin(cx: Int, cy: Int): Int {
            val radius = 7
            var r = 0L
            var g = 0L
            var b = 0L
            var count = 0
            for (y in cy - radius..cy + radius) {
                for (x in cx - radius..cx + radius) {
                    if (x !in 0 until sourceBitmap.width || y !in 0 until sourceBitmap.height) continue
                    val c = sourceBitmap.getPixel(x, y)
                    if (Color.alpha(c) < 220) continue
                    val rr = Color.red(c)
                    val gg = Color.green(c)
                    val bb = Color.blue(c)
                    if (rr > 150 && gg > 110 && bb > 90 && rr > bb) {
                        r += rr; g += gg; b += bb; count++
                    }
                }
            }
            return if (count == 0) 0xFFF7C7B8.toInt()
            else Color.rgb((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return

            val w = width.toFloat()
            val h = height.toFloat()
            val scale = minOf(w / 1024f, h / 1536f)
            val ox = (w - 1024f * scale) * 0.5f
            val oy = (h - 1536f * scale) * 0.5f

            fun x(s: Float) = ox + s * scale
            fun y(s: Float) = oy + s * scale

            val pivotX = x(515f)
            val pivotY = y(285f)
            canvas.save()
            canvas.translate(headDx * scale, headDy * scale)
            canvas.rotate(headRotation, pivotX, pivotY)

            val now = animationClock
            val t = now / 1000f
            val lx = x(leftEye[0])
            val ly = y(leftEye[1])
            val rx = x(rightEye[0])
            val ry = y(rightEye[1])
            val mx = x(mouth[0])
            val my = y(mouth[1])

            if (blinking) {
                paint.color = skin(470, 202)
                canvas.drawOval(lx - 37f * scale, ly - 14f * scale, lx + 37f * scale, ly + 14f * scale, paint)
                paint.color = skin(547, 222)
                canvas.drawOval(rx - 37f * scale, ry - 14f * scale, rx + 37f * scale, ry + 14f * scale, paint)
            } else {
                val gx = sin(t * 2.0 * Math.PI / 4.2).toFloat() * 2.4f * scale
                val gy = sin(t * 2.0 * Math.PI / 5.7).toFloat() * 1.3f * scale
                paint.color = 0xCC4A2630.toInt()
                canvas.drawCircle(lx + gx, ly + gy, max(1f, 2.1f * scale), paint)
                canvas.drawCircle(rx + gx, ry + gy, max(1f, 2.1f * scale), paint)

                val pose = ((now / 7000L) % 6L).toInt()
                val talk = if (isSpeaking) max(0f, sin(t * 2.0 * Math.PI / 0.34).toFloat()) else 0f
                val mw = when (pose) {
                    1 -> 10f
                    2 -> 7f
                    3 -> 5f
                    4 -> 5.5f
                    else -> 8f
                }
                val mh = when (pose) {
                    1 -> 4.5f
                    2 -> 3.2f
                    3 -> 2.4f
                    4 -> 8f
                    else -> 5f
                } + talk * 2.5f

                paint.color = if (pose == 1) 0xA86F294D.toInt() else 0x8A8E3558.toInt()
                canvas.drawOval(mx - mw * scale, my - mh * 0.45f * scale, mx + mw * scale, my + mh * 0.55f * scale, paint)

                if (pose == 1 || pose == 2) {
                    paint.color = 0x284F1830
                    canvas.drawOval(mx - 62f * scale, my + 3f * scale, mx - 42f * scale, my + 12f * scale, paint)
                    canvas.drawOval(mx + 42f * scale, my + 3f * scale, mx + 62f * scale, my + 12f * scale, paint)
                }
            }
            canvas.restore()
        }
    }
}
