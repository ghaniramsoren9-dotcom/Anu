package com.ghaniram.zoya

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
class ZoyaOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var companionView: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var rigView: AnuRigView? = null
    private var faceView: FaceAnimationView? = null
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
            if (!moved && !longPressTriggered) faceView?.blink()
            handler.postDelayed(this, (2800L..5600L).random())
        }
    }

    private val animationFrameRunnable = object : Runnable {
        override fun run() {
            val rig = rigView
            val face = faceView
            if (rig != null && face != null) {
                val time = SystemClock.uptimeMillis()
                val speaking = runCatching {
                    ZoyaSessionManager.state.value.connectionState == ConnectionState.SPEAKING
                }.getOrDefault(false)

                val t = time / 1000f
                val bob = sin(t * 2.0 * Math.PI / 2.8).toFloat()
                val sway = sin(t * 2.0 * Math.PI / 4.2).toFloat()
                val breathe = 1f + sin(t * 2.0 * Math.PI / 3.6).toFloat() * 0.012f
                val bodyRotation = sway * 1.8f

                // Whole-character idle motion.
                rig.translationX = sway * 3f
                rig.translationY = bob * 4f
                rig.rotation = bodyRotation
                rig.scaleX = breathe
                rig.scaleY = breathe

                face.translationX = sway * 3f
                face.translationY = bob * 4f
                face.rotation = bodyRotation
                face.scaleX = breathe
                face.scaleY = breathe

                rig.setAnimationClock(time)
                face.setAnimationClock(time, speaking, rig.headDx, rig.headDy, rig.headRotation)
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

        val anuBitmap = createTransparentAnuBitmap() ?: run {
            stopSelf()
            return
        }

        val rig = AnuRigView(this, anuBitmap).apply {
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
            startActivity(Intent(this, ZoyaControlCenterActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) {
            openAnu()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        companionView?.let { try { windowManager?.removeView(it) } catch (_: Exception) {} }
        faceView = null
        rigView = null
        companionView = null
        params = null
        windowManager = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(context: Context) {
            context.startService(Intent(context, ZoyaOverlayService::class.java))
        }
        fun stop(context: Context) {
            context.stopService(Intent(context, ZoyaOverlayService::class.java))
        }
    }

    /**
     * Mesh-based 2D rig.
     *
     * The bitmap is never cut into polygons. A dense destination mesh bends
     * selected regions of the original artwork:
     *  - head/hair: gentle tilt + nod
     *  - left arm/hand: independent shoulder swing
     *  - right arm/hand: independent shoulder swing
     *  - left leg: independent hip motion
     *  - right leg: independent hip motion
     *
     * This avoids the vertical-slice/clipping failure caused by the previous
     * polygon-mask experiment.
     */
    private class AnuRigView(
        context: Context,
        private val bitmap: Bitmap
    ) : View(context) {
        private val meshCols = 9
        private val meshRows = 17
        private val vertices = FloatArray(meshCols * meshRows * 2)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            isFilterBitmap = true
        }

        var headDx = 0f
            private set
        var headDy = 0f
            private set
        var headRotation = 0f
            private set

        private var clock = SystemClock.uptimeMillis()

        fun setAnimationClock(time: Long) {
            clock = time
            val t = time / 1000f

            // Head: slow nod + small side tilt.
            headDx = sin(t * 2.0 * Math.PI / 5.2).toFloat() * 4.5f
            headDy = sin(t * 2.0 * Math.PI / 3.8).toFloat() * 3.5f
            headRotation = sin(t * 2.0 * Math.PI / 4.8).toFloat() * 5.0f

            val armLeft = sin(t * 2.0 * Math.PI / 3.1).toFloat() * 8.0f
            val armRight = sin(t * 2.0 * Math.PI / 3.7 + 1.2f).toFloat() * 10.0f
            val legLeft = sin(t * 2.0 * Math.PI / 4.4 + 0.8f).toFloat() * 4.5f
            val legRight = sin(t * 2.0 * Math.PI / 4.9 + 2.0f).toFloat() * 4.5f
            buildMesh(armLeft, armRight, legLeft, legRight)
            invalidate()
        }

        private fun rotatePoint(
            x: Float,
            y: Float,
            px: Float,
            py: Float,
            degrees: Float
        ): FloatArray {
            val r = Math.toRadians(degrees.toDouble())
            val c = kotlin.math.cos(r).toFloat()
            val s = kotlin.math.sin(r).toFloat()
            val dx = x - px
            val dy = y - py
            return floatArrayOf(
                px + dx * c - dy * s,
                py + dx * s + dy * c
            )
        }

        private fun influence(y: Float, start: Float, end: Float): Float {
            if (y <= start || y >= end) return 0f
            val a = ((y - start) / 100f).coerceIn(0f, 1f)
            val b = ((end - y) / 120f).coerceIn(0f, 1f)
            return minOf(1f, a, b)
        }

        private fun buildMesh(
            armLeft: Float,
            armRight: Float,
            legLeft: Float,
            legRight: Float
        ) {
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            val viewW = width.toFloat().coerceAtLeast(1f)
            val viewH = height.toFloat().coerceAtLeast(1f)
            val scale = minOf(viewW / w, viewH / h)
            val ox = (viewW - w * scale) * 0.5f
            val oy = (viewH - h * scale) * 0.5f

            var p = 0
            for (row in 0 until meshRows) {
                val sy = h * row / (meshRows - 1)
                for (col in 0 until meshCols) {
                    val sx = w * col / (meshCols - 1)
                    var x = sx
                    var y = sy

                    // Head/hair region.
                    val headInfluence = ((360f - sy) / 330f).coerceIn(0f, 1f)
                    if (headInfluence > 0f && sx > 220f && sx < 780f) {
                        val hp = rotatePoint(x, y, 515f, 285f, headRotation * headInfluence)
                        x = hp[0] + headDx * headInfluence
                        y = hp[1] + headDy * headInfluence
                    }

                    // Viewer-left arm and hand.
                    val li = influence(sy, 330f, 910f)
                    if (li > 0f && sx < 455f) {
                        val lp = rotatePoint(x, y, 360f, 455f, armLeft * li)
                        x = x * (1f - li) + lp[0] * li
                        y = y * (1f - li) + lp[1] * li
                    }

                    // Viewer-right arm and hand.
                    val ri = influence(sy, 270f, 760f)
                    if (ri > 0f && sx > 555f) {
                        val rp = rotatePoint(x, y, 610f, 365f, armRight * ri)
                        x = x * (1f - ri) + rp[0] * ri
                        y = y * (1f - ri) + rp[1] * ri
                    }

                    // Crossing legs, separated around their natural hip lines.
                    val legStart = ((sy - 760f) / 620f).coerceIn(0f, 1f)
                    if (legStart > 0f) {
                        if (sx < 535f) {
                            val lp = rotatePoint(x, y, 500f, 800f, legLeft * legStart)
                            x = x * (1f - legStart) + lp[0] * legStart
                            y = y * (1f - legStart) + lp[1] * legStart
                        } else {
                            val rp = rotatePoint(x, y, 575f, 800f, legRight * legStart)
                            x = x * (1f - legStart) + rp[0] * legStart
                            y = y * (1f - legStart) + rp[1] * legStart
                        }
                    }

                    vertices[p++] = ox + x * scale
                    vertices[p++] = oy + y * scale
                }
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            buildMesh(0f, 0f, 0f, 0f)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawBitmapMesh(
                bitmap,
                meshCols - 1,
                meshRows - 1,
                vertices,
                0,
                null,
                0,
                paint
            )
            postInvalidateDelayed(33L)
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
            postInvalidateDelayed(33L)
        }
    }
}
