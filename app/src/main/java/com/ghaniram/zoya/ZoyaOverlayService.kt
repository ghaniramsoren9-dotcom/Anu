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
    private var companionImage: AnuRigView? = null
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

    private val animationFrameRunnable = object : Runnable {
        override fun run() {
            val rig = companionImage
            val face = blinkView
            if (rig != null && face != null) {
                val time = SystemClock.uptimeMillis()
                val speaking = runCatching {
                    ZoyaSessionManager.state.value.connectionState == ConnectionState.SPEAKING
                }.getOrDefault(false)

                rig.setAnimationClock(time)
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
        val rigView = AnuRigView(this, anuBitmap).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.VISIBLE
            alpha = 1f
            contentDescription = "Anu 2D rigged floating companion"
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

        root.addView(rigView)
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
            rigView.visibility = View.VISIBLE
            rigView.alpha = 1f
            companionView = root
            companionImage = rigView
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

    /**
     * True 2D cut-out rig built from the supplied Anu artwork.
     *
     * The original character is still one transparent bitmap, but it is
     * separated at runtime into head, left/right arm and left/right leg
     * layers. Each layer has its own pivot and transform, so the body parts
     * can move independently without any 3D/GLB/GLTF system.
     */
    private class AnuRigView(
        context: android.content.Context,
        source: Bitmap?
    ) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        }

        private val base: Bitmap?
        private val head: Bitmap?
        private val leftArm: Bitmap?
        private val rightArm: Bitmap?
        private val leftLeg: Bitmap?
        private val rightLeg: Bitmap?

        private val headRect = intArrayOf(245, 0, 690, 380)
        private val leftArmRect = intArrayOf(235, 285, 420, 665)
        private val rightArmRect = intArrayOf(565, 250, 800, 595)
        private val leftLegRect = intArrayOf(400, 760, 590, 1535)
        private val rightLegRect = intArrayOf(505, 760, 735, 1535)

        // Joint/pivot coordinates in the original 1024x1536 artwork.
        private val headPivot = floatArrayOf(515f, 275f)
        private val leftShoulder = floatArrayOf(365f, 365f)
        private val rightShoulder = floatArrayOf(610f, 345f)
        private val leftHip = floatArrayOf(485f, 790f)
        private val rightHip = floatArrayOf(570f, 790f)

        private var animationClock = SystemClock.uptimeMillis()

        init {
            val src = source
            if (src == null) {
                base = null
                head = null
                leftArm = null
                rightArm = null
                leftLeg = null
                rightLeg = null
            } else {
                val masks = listOf(
                polygon(
                    270f, 0f, 650f, 0f, 690f, 120f, 675f, 285f,
                    625f, 365f, 560f, 380f, 455f, 370f, 365f, 345f,
                    280f, 300f, 245f, 170f
                ),
                polygon(
                    290f, 300f, 390f, 315f, 415f, 405f, 385f, 500f,
                    365f, 585f, 325f, 665f, 255f, 625f, 245f, 535f,
                    275f, 430f
                ),
                polygon(
                    565f, 250f, 675f, 265f, 750f, 345f, 800f, 430f,
                    770f, 535f, 705f, 595f, 640f, 545f, 600f, 465f,
                    575f, 390f
                ),
                polygon(
                    405f, 760f, 535f, 755f, 570f, 900f, 545f, 1060f,
                    510f, 1190f, 485f, 1320f, 470f, 1450f, 420f, 1535f,
                    400f, 1410f, 420f, 1280f, 455f, 1130f, 480f, 1020f,
                    445f, 900f
                ),
                polygon(
                    515f, 760f, 625f, 760f, 690f, 900f, 675f, 1060f,
                    650f, 1210f, 635f, 1360f, 620f, 1490f, 580f, 1535f,
                    525f, 1490f, 540f, 1350f, 560f, 1200f, 575f, 1060f,
                    555f, 930f
                )
            )

            base = src.copy(Bitmap.Config.ARGB_8888, true)
            masks.forEach { clearPolygon(base, it) }

            head = extract(src, headRect, masks[0])
            leftArm = extract(src, leftArmRect, masks[1])
            rightArm = extract(src, rightArmRect, masks[2])
            leftLeg = extract(src, leftLegRect, masks[3])
                rightLeg = extract(src, rightLegRect, masks[4])
            }
        }

        private fun polygon(vararg values: Float): Path {
            val path = Path()
            if (values.size >= 4) {
                path.moveTo(values[0], values[1])
                var i = 2
                while (i + 1 < values.size) {
                    path.lineTo(values[i], values[i + 1])
                    i += 2
                }
                path.close()
            }
            return path
        }

        private fun clearPolygon(bitmap: Bitmap?, path: Path) {
            if (bitmap == null) return
            val canvas = Canvas(bitmap)
            canvas.drawPath(path, clearPaint)
        }

        private fun extract(source: Bitmap, rect: IntArray, mask: Path): Bitmap {
            val l = rect[0]
            val t = rect[1]
            val r = rect[2]
            val b = rect[3]
            val out = Bitmap.createBitmap(
                (r - l).coerceAtLeast(1),
                (b - t).coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(out)
            val local = Path(mask)
            local.offset(-l.toFloat(), -t.toFloat())
            canvas.save()
            canvas.clipPath(local)
            canvas.drawBitmap(source, -l.toFloat(), -t.toFloat(), paint)
            canvas.restore()
            return out
        }

        fun setAnimationClock(time: Long) {
            animationClock = time
            invalidate()
        }

        private fun drawLayer(
            canvas: Canvas,
            bitmap: Bitmap?,
            rect: IntArray,
            pivotX: Float,
            pivotY: Float,
            scale: Float,
            rotation: Float,
            dx: Float,
            dy: Float,
            drawScale: Float
        ) {
            if (bitmap == null) return
            val sx = scale * drawScale
            val sy = scale * drawScale
            canvas.save()
            canvas.translate(dx, dy)
            canvas.rotate(rotation, pivotX * drawScale, pivotY * drawScale)
            canvas.scale(sx, sy, pivotX * drawScale, pivotY * drawScale)
            val left = rect[0] * drawScale
            val top = rect[1] * drawScale
            canvas.drawBitmap(bitmap, left, top, paint)
            canvas.restore()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val source = base ?: return
            if (width <= 0 || height <= 0) return

            val scale = minOf(width / 1024f, height / 1536f)
            val offsetX = (width - 1024f * scale) * 0.5f
            val offsetY = (height - 1536f * scale) * 0.5f

            canvas.save()
            canvas.translate(offsetX, offsetY)
            canvas.scale(scale, scale)

            // Base torso/skirt/hair layer.
            canvas.drawBitmap(source, 0f, 0f, paint)

            val t = animationClock / 1000f

            // Independent head motion: subtle nod + side tilt.
            val headBob = kotlin.math.sin(t * 2.0 * Math.PI / 3.1).toFloat() * 3.0f
            val headTilt = kotlin.math.sin(t * 2.0 * Math.PI / 4.0).toFloat() * 2.2f
            drawLayer(
                canvas, head, headRect,
                headPivot[0], headPivot[1],
                1f, headTilt, 0f, headBob, 1f
            )

            // Left arm + hand: gentle natural swing.
            val leftSwing = kotlin.math.sin(t * 2.0 * Math.PI / 2.9).toFloat() * 8.0f
            drawLayer(
                canvas, leftArm, leftArmRect,
                leftShoulder[0], leftShoulder[1],
                1f, leftSwing, 0f, 0f, 1f
            )

            // Right arm + hand: alternating movement so both sides are not synchronized.
            val rightSwing = kotlin.math.sin(t * 2.0 * Math.PI / 3.7 + 1.2).toFloat() * 10.0f
            drawLayer(
                canvas, rightArm, rightArmRect,
                rightShoulder[0], rightShoulder[1],
                1f, rightSwing, 0f, 0f, 1f
            )

            // Legs: small alternating hip rotations keep the pose believable.
            val leftLegSwing = kotlin.math.sin(t * 2.0 * Math.PI / 4.4).toFloat() * 3.0f
            val rightLegSwing = kotlin.math.sin(t * 2.0 * Math.PI / 4.4 + Math.PI).toFloat() * 3.0f
            drawLayer(
                canvas, leftLeg, leftLegRect,
                leftHip[0], leftHip[1],
                1f, leftLegSwing, 0f, 0f, 1f
            )
            drawLayer(
                canvas, rightLeg, rightLegRect,
                rightHip[0], rightHip[1],
                1f, rightLegSwing, 0f, 0f, 1f
            )

            canvas.restore()
            postInvalidateDelayed(33L)
        }
    }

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
        private var headDx = 0f
        private var headDy = 0f
        private var headRotation = 0f

        // Actual facial landmarks measured from the supplied 1024x1536 artwork.
        private val leftEye = floatArrayOf(470f, 175f)
        private val rightEye = floatArrayOf(547f, 200f)
        private val mouth = floatArrayOf(513f, 232f)

        fun setAnimationClock(time: Long, speaking: Boolean) {
            animationClock = time
            isSpeaking = speaking
            val t = time / 1000f
            headDx = 0f
            headDy = kotlin.math.sin(t * 2.0 * Math.PI / 3.1).toFloat() * 3.0f
            headRotation = kotlin.math.sin(t * 2.0 * Math.PI / 4.0).toFloat() * 2.2f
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

            val headPivotX = offsetX + 515f * scale
            val headPivotY = offsetY + 275f * scale
            canvas.save()
            canvas.translate(headDx * scale, headDy * scale)
            canvas.rotate(headRotation, headPivotX, headPivotY)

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

            canvas.restore()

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
