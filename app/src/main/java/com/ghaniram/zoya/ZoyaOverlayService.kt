package com.ghaniram.zoya

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/**
 * Full-size 2D Anu companion overlay.
 *
 * The character remains a single 2D transparent asset. Face animation is
 * layered on top of that asset; no 3D/GLB/GLTF system is used.
 */
class ZoyaOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var companionView: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var blinkView: FaceAnimationView? = null
    private var companionImage: ImageView? = null
    private val handler = Handler(Looper.getMainLooper())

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
            openControlCenter()
        }
    }

    private val blinkRunnable = object : Runnable {
        override fun run() {
            val overlay = blinkView ?: return
            if (!moved && !longPressTriggered) {
                overlay.blink()
            }
            // Natural-looking, deliberately irregular blink interval.
            handler.postDelayed(this, (2800L..5600L).random())
        }
    }

    private val faceAnimationRunnable = object : Runnable {
        override fun run() {
            blinkView?.animateFace()
            handler.postDelayed(this, 2400L)
        }
    }

    private val animationFrameRunnable = object : Runnable {
        override fun run() {
            val image = companionImage
            val face = blinkView
            if (image != null && face != null) {
                val time = SystemClock.uptimeMillis()
                val t = time / 1000f
                val poseIndex = ((time / 7000L) % 6L).toInt()
                val breathing = kotlin.math.sin(t * 2.0 * Math.PI / 3.2).toFloat()
                val sway = kotlin.math.sin(t * 2.0 * Math.PI / 4.8).toFloat()
                val bob = kotlin.math.sin(t * 2.0 * Math.PI / 3.6).toFloat()

                // Six lightweight 2D full-body poses. The artwork itself stays
                // untouched; only the whole transparent character is transformed.
                when (poseIndex) {
                    0 -> { // relaxed idle
                        image.scaleX = 1f + breathing * 0.012f
                        image.scaleY = 1f + breathing * 0.016f
                        image.translationX = sway * 2.5f
                        image.translationY = bob * 3.5f
                        image.rotation = sway * 0.55f
                    }
                    1 -> { // happy bounce
                        val bounce = kotlin.math.sin(t * 2.0 * Math.PI / 1.15).toFloat()
                        image.scaleX = 1f + breathing * 0.010f
                        image.scaleY = 1f + breathing * 0.014f + max(0f, bounce) * 0.018f
                        image.translationX = sway * 3.0f
                        image.translationY = -abs(bounce) * 7f + bob * 1.5f
                        image.rotation = sway * 0.8f
                    }
                    2 -> { // shy sway
                        val shy = kotlin.math.sin(t * 2.0 * Math.PI / 2.4).toFloat()
                        image.scaleX = 1f + breathing * 0.010f
                        image.scaleY = 1f + breathing * 0.014f
                        image.translationX = shy * 5.5f
                        image.translationY = bob * 2f
                        image.rotation = shy * 1.25f
                    }
                    3 -> { // thinking lean
                        val lean = kotlin.math.sin(t * 2.0 * Math.PI / 3.0).toFloat()
                        image.scaleX = 1f + breathing * 0.010f
                        image.scaleY = 1f + breathing * 0.014f
                        image.translationX = 3f + lean * 2.5f
                        image.translationY = -2f + bob * 2f
                        image.rotation = -2.0f + lean * 1.0f
                    }
                    4 -> { // surprised pose
                        val pulse = max(0f, kotlin.math.sin(t * 2.0 * Math.PI / 1.5).toFloat())
                        image.scaleX = 1f + pulse * 0.028f
                        image.scaleY = 1f + pulse * 0.040f
                        image.translationX = sway * 1.5f
                        image.translationY = -pulse * 5f
                        image.rotation = sway * 0.35f
                    }
                    else -> { // playful wave-like pose
                        val wave = kotlin.math.sin(t * 2.0 * Math.PI / 1.8).toFloat()
                        image.scaleX = 1f + breathing * 0.010f
                        image.scaleY = 1f + breathing * 0.014f
                        image.translationX = wave * 4.0f
                        image.translationY = bob * 2.5f
                        image.rotation = wave * 1.35f
                    }
                }
                val speaking = runCatching {
                    ZoyaSessionManager.state.value.connectionState == ConnectionState.SPEAKING
                }.getOrDefault(false)
                face.setAnimationClock(time, speaking)
            }
            handler.postDelayed(this, 33L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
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
        val anuBitmap = createTransparentAnuBitmap()
        val image = ImageView(this).apply {
            // The supplied Anu artwork has a black background. Convert only the
            // edge-connected black background to transparency so the 2D character
            // remains intact, including dark hair and outlines.
            setImageBitmap(anuBitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            setImageAlpha(255)
            contentDescription = "Anu floating companion"
            visibility = View.VISIBLE
            alpha = 1f
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val faceOverlay = FaceAnimationView(this, anuBitmap).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            isClickable = false
            isFocusable = false
            visibility = View.INVISIBLE
            alpha = 1f
        }

        root.addView(image)
        root.addView(faceOverlay)
        root.isClickable = true
        root.isFocusable = false
        root.setOnLongClickListener { true }
        root.setOnTouchListener(::handleTouch)

        val density = resources.displayMetrics.density
        val configuredDp = runCatching {
            AnuSettingsStore.getInstance(applicationContext).orbSizeDp
        }.getOrDefault(190f)

        // 140–320dp keeps the full-body character usable without creating
        // an oversized overlay on smaller screens.
        val sizeDp = configuredDp.coerceIn(140f, 320f)
        val sizePx = (sizeDp * density).toInt()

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
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 10
            y = 150
        }

        try {
            windowManager?.addView(root, layoutParams)
            root.visibility = View.VISIBLE
            root.alpha = 1f
            image.visibility = View.VISIBLE
            image.alpha = 1f
            companionView = root
            companionImage = image
            blinkView = faceOverlay
            params = layoutParams

            handler.removeCallbacks(animationFrameRunnable)
            handler.removeCallbacks(blinkRunnable)
            handler.post(animationFrameRunnable)
            handler.postDelayed(blinkRunnable, 2600L)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun createTransparentAnuBitmap(): Bitmap? {
        val source = BitmapFactory.decodeResource(resources, R.drawable.anu_floating_companion)
            ?: return null

        if (source.config == Bitmap.Config.ALPHA_8) return source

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

        fun isBackground(index: Int): Boolean {
            val color = pixels[index]
            return Color.alpha(color) > 0 &&
                Color.red(color) <= 45 &&
                Color.green(color) <= 45 &&
                Color.blue(color) <= 45
        }

        fun enqueue(index: Int) {
            if (!visited[index] && isBackground(index)) {
                visited[index] = true
                queue[tail++] = index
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
            val index = queue[head++]
            pixels[index] = Color.TRANSPARENT

            val x = index % width
            val y = index / width

            if (x > 0) enqueue(index - 1)
            if (x < width - 1) enqueue(index + 1)
            if (y > 0) enqueue(index - width)
            if (y < height - 1) enqueue(index + width)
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

                    if (now - lastTapAt < 320L) {
                        lastTapAt = 0L
                        openAnu()
                    } else {
                        lastTapAt = now
                        openAnu()
                    }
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
        val targetX = if (lp.x + view.width / 2 < displayWidth / 2) {
            10
        } else {
            max(10, displayWidth - view.width - 10)
        }

        val startX = lp.x
        val distance = abs(targetX - startX)
        val duration = (180L + distance * 2L).coerceAtMost(520L)
        val startTime = SystemClock.uptimeMillis()

        val snapRunnable = object : Runnable {
            override fun run() {
                val elapsed = SystemClock.uptimeMillis() - startTime
                val t = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
                val eased = 1f - (1f - t) * (1f - t)

                lp.x = (startX + (targetX - startX) * eased).toInt()

                try {
                    wm.updateViewLayout(view, lp)
                } catch (_: Exception) {
                    return
                }

                if (t < 1f) handler.postDelayed(this, 16L)
            }
        }

        handler.post(snapRunnable)
    }

    private fun openAnu() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                }
            )
        } catch (_: Exception) {
        }
    }

    private fun openControlCenter() {
        try {
            startActivity(
                Intent(this, ZoyaControlCenterActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: Exception) {
            openAnu()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        handler.removeCallbacks(animationFrameRunnable)
        companionImage?.animate()?.cancel()
        companionView?.animate()?.cancel()
        companionView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        blinkView = null
        companionImage = null
        companionView = null
        params = null
        windowManager = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private class FaceAnimationView(
        context: android.content.Context,
        private val sourceBitmap: Bitmap?
    ) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        private var blinking = false
        private var animationClock = SystemClock.uptimeMillis()
        private var blinkVersion = 0L
        private var isSpeaking = false

        // Actual facial landmarks measured from the supplied 1024x1536 artwork.
        private val leftEye = floatArrayOf(470f, 175f)
        private val rightEye = floatArrayOf(547f, 200f)
        private val mouth = floatArrayOf(513f, 232f)

        fun setAnimationClock(time: Long, speaking: Boolean) {
            animationClock = time
            isSpeaking = speaking
            if (visibility != VISIBLE) visibility = VISIBLE
            invalidate()
        }

        fun blink() {
            if (blinking || width <= 0 || height <= 0) return
            blinking = true
            val version = ++blinkVersion
            invalidate()

            // The open-eye pixels are covered with sampled skin tone. No dark
            // eyelid/lash line is drawn, so there is no black flash.
            postDelayed({
                if (version != blinkVersion) return@postDelayed
                blinking = false
                invalidate()
            }, 125L)
        }

        private fun mapX(sourceX: Float, scale: Float, offsetX: Float): Float =
            offsetX + sourceX * scale

        private fun mapY(sourceY: Float, scale: Float, offsetY: Float): Float =
            offsetY + sourceY * scale

        private fun sampleSkinColor(cx: Int, cy: Int): Int {
            val bitmap = sourceBitmap ?: return 0xFFF7C7B8.toInt()
            val radius = 7
            var r = 0L
            var g = 0L
            var b = 0L
            var count = 0

            for (y in (cy - radius)..(cy + radius)) {
                for (x in (cx - radius)..(cx + radius)) {
                    if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) continue
                    val color = bitmap.getPixel(x, y)
                    if (android.graphics.Color.alpha(color) < 220) continue
                    val rr = android.graphics.Color.red(color)
                    val gg = android.graphics.Color.green(color)
                    val bb = android.graphics.Color.blue(color)
                    if (rr > 150 && gg > 110 && bb > 90 && rr > bb) {
                        r += rr
                        g += gg
                        b += bb
                        count++
                    }
                }
            }

            if (count == 0) return 0xFFF7C7B8.toInt()
            return android.graphics.Color.rgb(
                (r / count).toInt().coerceIn(0, 255),
                (g / count).toInt().coerceIn(0, 255),
                (b / count).toInt().coerceIn(0, 255)
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return

            val w = width.toFloat()
            val h = height.toFloat()
            val sourceW = 1024f
            val sourceH = 1536f
            val scale = minOf(w / sourceW, h / sourceH)
            val offsetX = (w - sourceW * scale) * 0.5f
            val offsetY = (h - sourceH * scale) * 0.5f

            val leftX = mapX(leftEye[0], scale, offsetX)
            val leftY = mapY(leftEye[1], scale, offsetY)
            val rightX = mapX(rightEye[0], scale, offsetX)
            val rightY = mapY(rightEye[1], scale, offsetY)
            val mouthX = mapX(mouth[0], scale, offsetX)
            val mouthY = mapY(mouth[1], scale, offsetY)

            val now = animationClock
            val t = now / 1000f
            val poseIndex = ((now / 7000L) % 6L).toInt()

            if (blinking) {
                fun closeEye(cx: Float, cy: Float, skinColor: Int, angle: Float) {
                    paint.style = Paint.Style.FILL
                    paint.color = skinColor
                    canvas.save()
                    canvas.rotate(angle, cx, cy)
                    canvas.drawOval(
                        cx - 37f * scale,
                        cy - 14f * scale,
                        cx + 37f * scale,
                        cy + 14f * scale,
                        paint
                    )
                    canvas.restore()
                }
                closeEye(leftX, leftY, sampleSkinColor(470, 202), -7f)
                closeEye(rightX, rightY, sampleSkinColor(547, 222), 7f)
                return
            }

            // Natural gaze: smooth left/right/up/down motion with a short hold.
            val gazeX = kotlin.math.sin(t * 2.0 * Math.PI / 4.2).toFloat() * 2.4f * scale
            val gazeY = kotlin.math.sin(t * 2.0 * Math.PI / 5.7).toFloat() * 1.3f * scale
            paint.color = 0xCC4A2630.toInt()
            paint.style = Paint.Style.FILL
            canvas.drawCircle(leftX + gazeX, leftY + gazeY, max(1.0f, 2.1f * scale), paint)
            canvas.drawCircle(rightX + gazeX, rightY + gazeY, max(1.0f, 2.1f * scale), paint)

            // Expression + talking animation. The original artwork remains the
            // base layer; these are small, localized facial changes only.
            val talkPulse = kotlin.math.sin(t * 2.0 * Math.PI / 0.34).toFloat()
            val speaking = isSpeaking
            val mouthW: Float
            val mouthH: Float

            when (poseIndex) {
                0 -> { // neutral
                    mouthW = 6f
                    mouthH = 2.5f
                }
                1 -> { // happy
                    mouthW = 10f
                    mouthH = 4.5f
                }
                2 -> { // shy
                    mouthW = 7f
                    mouthH = 3.2f
                }
                3 -> { // thinking
                    mouthW = 5f
                    mouthH = 2.4f
                }
                4 -> { // surprised
                    mouthW = 5.5f
                    mouthH = 8f
                }
                else -> { // playful
                    mouthW = 8f
                    mouthH = 5f
                }
            }

            val dynamicH = if (speaking) mouthH + max(0f, talkPulse) * 2.5f else mouthH
            paint.color = if (poseIndex == 1) 0xA86F294D.toInt() else 0x8A8E3558.toInt()
            canvas.drawOval(
                mouthX - mouthW * scale,
                mouthY - dynamicH * 0.45f * scale,
                mouthX + mouthW * scale,
                mouthY + dynamicH * 0.55f * scale,
                paint
            )

            // Soft cheek tint for happy/shy states; deliberately translucent.
            if (poseIndex == 1 || poseIndex == 2) {
                paint.color = 0x284F1830
                canvas.drawOval(
                    mouthX - 62f * scale,
                    mouthY + 3f * scale,
                    mouthX - 42f * scale,
                    mouthY + 12f * scale,
                    paint
                )
                canvas.drawOval(
                    mouthX + 42f * scale,
                    mouthY + 3f * scale,
                    mouthX + 62f * scale,
                    mouthY + 12f * scale,
                    paint
                )
            }

            // Keep the face animation alive at display cadence.
            postInvalidateDelayed(33L)
        }
    }

    companion object {
        fun start(context: android.content.Context) {
            context.startService(
                Intent(context, ZoyaOverlayService::class.java)
            )
        }

        fun stop(context: android.content.Context) {
            context.stopService(
                Intent(context, ZoyaOverlayService::class.java)
            )
        }
    }
}
