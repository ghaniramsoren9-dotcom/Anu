package com.ghaniram.zoya

import android.app.Service
import android.content.Context
import android.content.Intent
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
    private var rigView: LayeredAnuView? = null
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

                // Keep Anu's torso/body fixed. Only the individual 2D bones
                // (head, arms/hands and legs) are animated inside the rig.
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

        val rig = LayeredAnuView(this, anuBitmap).apply {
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
    /**
     * Real layered 2D cut-out rig.
     *
     * The original transparent artwork is split once at startup into a fixed
     * torso/base layer plus five alpha-masked motion layers. Each motion layer
     * is transformed with Canvas around a real joint. The torso never moves.
     * No mesh warping, 3D, GLB or GLTF is involved.
     */
    private class LayeredAnuView(
        context: Context,
        source: Bitmap
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            isFilterBitmap = true
        }
        private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        private val sourceBitmap = source.copy(Bitmap.Config.ARGB_8888, true)
        private val baseBitmap: Bitmap
        private val headLayer: Layer
        private val leftArmLayer: Layer
        private val rightArmLayer: Layer
        private val leftLegLayer: Layer
        private val rightLegLayer: Layer

        var headDx = 0f
            private set
        var headDy = 0f
            private set
        var headRotation = 0f
            private set

        private data class Layer(val bitmap: Bitmap, val left: Int, val top: Int)

        init {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            baseBitmap = buildBase()
            headLayer = buildLayer(headPartPath())
            leftArmLayer = buildLayer(leftArmPath())
            rightArmLayer = buildLayer(rightArmPath())
            leftLegLayer = buildLayer(leftLegPath())
            rightLegLayer = buildLayer(rightLegPath())
        }

        private fun pathOf(points: Array<FloatArray>): Path {
            return Path().apply {
                moveTo(points[0][0], points[0][1])
                for (i in 1 until points.size) lineTo(points[i][0], points[i][1])
                close()
            }
        }

        private fun headPartPath() = pathOf(arrayOf(
            floatArrayOf(285f, 0f), floatArrayOf(430f, 0f), floatArrayOf(560f, 10f),
            floatArrayOf(635f, 80f), floatArrayOf(665f, 180f), floatArrayOf(660f, 300f),
            floatArrayOf(630f, 390f), floatArrayOf(600f, 470f), floatArrayOf(550f, 520f),
            floatArrayOf(480f, 530f), floatArrayOf(410f, 500f), floatArrayOf(350f, 450f),
            floatArrayOf(300f, 380f), floatArrayOf(270f, 280f), floatArrayOf(275f, 140f)
        ))

        private fun headCutPath() = pathOf(arrayOf(
            floatArrayOf(300f, 0f), floatArrayOf(420f, 0f), floatArrayOf(555f, 15f),
            floatArrayOf(630f, 80f), floatArrayOf(650f, 180f), floatArrayOf(645f, 290f),
            floatArrayOf(620f, 360f), floatArrayOf(590f, 420f), floatArrayOf(540f, 470f),
            floatArrayOf(480f, 485f), floatArrayOf(420f, 460f), floatArrayOf(360f, 420f),
            floatArrayOf(320f, 360f), floatArrayOf(295f, 280f), floatArrayOf(295f, 150f)
        ))

        private fun leftArmPath() = pathOf(arrayOf(
            floatArrayOf(340f, 430f), floatArrayOf(425f, 430f), floatArrayOf(445f, 520f),
            floatArrayOf(430f, 650f), floatArrayOf(395f, 790f), floatArrayOf(350f, 830f),
            floatArrayOf(305f, 790f), floatArrayOf(290f, 700f), floatArrayOf(300f, 580f),
            floatArrayOf(320f, 480f)
        ))

        private fun leftArmCutPath() = pathOf(arrayOf(
            floatArrayOf(360f, 500f), floatArrayOf(425f, 500f), floatArrayOf(435f, 580f),
            floatArrayOf(420f, 680f), floatArrayOf(390f, 790f), floatArrayOf(350f, 820f),
            floatArrayOf(320f, 780f), floatArrayOf(310f, 700f), floatArrayOf(320f, 600f),
            floatArrayOf(340f, 530f)
        ))

        private fun rightArmPath() = pathOf(arrayOf(
            floatArrayOf(600f, 350f), floatArrayOf(680f, 330f), floatArrayOf(740f, 380f),
            floatArrayOf(770f, 470f), floatArrayOf(755f, 580f), floatArrayOf(720f, 680f),
            floatArrayOf(675f, 710f), floatArrayOf(635f, 650f), floatArrayOf(610f, 560f)
        ))

        private fun rightArmCutPath() = pathOf(arrayOf(
            floatArrayOf(620f, 410f), floatArrayOf(680f, 400f), floatArrayOf(730f, 440f),
            floatArrayOf(750f, 500f), floatArrayOf(735f, 580f), floatArrayOf(705f, 650f),
            floatArrayOf(675f, 670f), floatArrayOf(645f, 620f), floatArrayOf(625f, 550f)
        ))

        private fun leftLegPath() = pathOf(arrayOf(
            floatArrayOf(425f, 960f), floatArrayOf(530f, 950f), floatArrayOf(545f, 1030f),
            floatArrayOf(515f, 1160f), floatArrayOf(480f, 1290f), floatArrayOf(450f, 1330f),
            floatArrayOf(410f, 1310f), floatArrayOf(400f, 1200f), floatArrayOf(415f, 1080f)
        ))

        private fun leftLegCutPath() = pathOf(arrayOf(
            floatArrayOf(440f, 1020f), floatArrayOf(515f, 1010f), floatArrayOf(525f, 1060f),
            floatArrayOf(505f, 1150f), floatArrayOf(475f, 1270f), floatArrayOf(450f, 1310f),
            floatArrayOf(420f, 1290f), floatArrayOf(415f, 1200f), floatArrayOf(430f, 1090f)
        ))

        private fun rightLegPath() = pathOf(arrayOf(
            floatArrayOf(515f, 960f), floatArrayOf(610f, 960f), floatArrayOf(635f, 1040f),
            floatArrayOf(625f, 1160f), floatArrayOf(605f, 1290f), floatArrayOf(590f, 1360f),
            floatArrayOf(535f, 1350f), floatArrayOf(515f, 1230f), floatArrayOf(525f, 1080f)
        ))

        private fun rightLegCutPath() = pathOf(arrayOf(
            floatArrayOf(535f, 1020f), floatArrayOf(600f, 1015f), floatArrayOf(615f, 1060f),
            floatArrayOf(610f, 1150f), floatArrayOf(595f, 1270f), floatArrayOf(580f, 1340f),
            floatArrayOf(545f, 1330f), floatArrayOf(530f, 1220f), floatArrayOf(540f, 1090f)
        ))

        private fun drawMask(canvas: Canvas, path: Path, mode: PorterDuff.Mode) {
            maskPaint.xfermode = PorterDuffXfermode(mode)
            canvas.drawPath(path, maskPaint)
            maskPaint.xfermode = null
        }

        private fun buildBase(): Bitmap {
            val result = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            canvas.drawBitmap(sourceBitmap, 0f, 0f, paint)
            // Remove exactly the same regions that are rebuilt as moving
            // layers below. The previous narrow cut masks left the original
            // artwork visible underneath the wider motion layers, producing
            // duplicate/ghost body parts.
            drawMask(canvas, headPartPath(), PorterDuff.Mode.DST_OUT)
            drawMask(canvas, leftArmPath(), PorterDuff.Mode.DST_OUT)
            drawMask(canvas, rightArmPath(), PorterDuff.Mode.DST_OUT)
            drawMask(canvas, leftLegPath(), PorterDuff.Mode.DST_OUT)
            drawMask(canvas, rightLegPath(), PorterDuff.Mode.DST_OUT)
            return result
        }

        private fun buildLayer(path: Path): Layer {
            val full = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(full)
            canvas.drawBitmap(sourceBitmap, 0f, 0f, paint)
            drawMask(canvas, path, PorterDuff.Mode.DST_IN)

            val bounds = alphaBounds(full)
            if (bounds.isEmpty) {
                full.recycle()
                return Layer(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), 0, 0)
            }
            val cropped = Bitmap.createBitmap(full, bounds.left, bounds.top, bounds.width(), bounds.height())
            full.recycle()
            return Layer(cropped, bounds.left, bounds.top)
        }

        private fun alphaBounds(bitmap: Bitmap): Rect {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            var left = bitmap.width
            var top = bitmap.height
            var right = -1
            var bottom = -1
            for (y in 0 until bitmap.height) {
                val row = y * bitmap.width
                for (x in 0 until bitmap.width) {
                    if (Color.alpha(pixels[row + x]) > 8) {
                        if (x < left) left = x
                        if (x > right) right = x
                        if (y < top) top = y
                        if (y > bottom) bottom = y
                    }
                }
            }
            return if (right < left || bottom < top) Rect() else Rect(left, top, right + 1, bottom + 1)
        }

        fun setAnimationClock(time: Long) {
            val t = time / 1000f
            headDx = sin(t * 2.0 * Math.PI / 5.8).toFloat() * 7.0f
            headDy = sin(t * 2.0 * Math.PI / 4.7).toFloat() * 4.0f
            headRotation = sin(t * 2.0 * Math.PI / 5.2).toFloat() * 3.0f

            // Deliberately visible motion; the torso itself remains fixed.
            leftArmAngle = sin(t * 2.0 * Math.PI / 3.4).toFloat() * 9.0f
            rightArmAngle = sin(t * 2.0 * Math.PI / 3.7 + 1.4f).toFloat() * 9.0f
            leftLegAngle = sin(t * 2.0 * Math.PI / 4.2 + 0.4f).toFloat() * 7.0f
            rightLegAngle = sin(t * 2.0 * Math.PI / 4.6 + 2.0f).toFloat() * 7.0f
            invalidate()
        }

        private var leftArmAngle = 0f
        private var rightArmAngle = 0f
        private var leftLegAngle = 0f
        private var rightLegAngle = 0f

        private fun drawLayer(canvas: Canvas, layer: Layer, angle: Float, pivotX: Float, pivotY: Float, scale: Float, ox: Float, oy: Float) {
            canvas.save()
            canvas.translate(ox, oy)
            canvas.scale(scale, scale)
            canvas.rotate(angle, pivotX, pivotY)
            canvas.drawBitmap(layer.bitmap, layer.left.toFloat(), layer.top.toFloat(), paint)
            canvas.restore()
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
            canvas.drawBitmap(baseBitmap, 0f, 0f, paint)
            canvas.restore()

            // Joint motion is intentionally small enough to preserve the artwork
            // while remaining visibly different from the old frozen/mesh result.
            drawLayer(canvas, headLayer, headRotation, 515f, 320f, scale, ox + headDx * scale, oy + headDy * scale)
            drawLayer(canvas, leftArmLayer, leftArmAngle, 385f, 470f, scale, ox, oy)
            drawLayer(canvas, rightArmLayer, rightArmAngle, 640f, 410f, scale, ox, oy)
            drawLayer(canvas, leftLegLayer, leftLegAngle, 475f, 1020f, scale, ox, oy)
            drawLayer(canvas, rightLegLayer, rightLegAngle, 570f, 1020f, scale, ox, oy)
        }

        fun release() {
            if (!baseBitmap.isRecycled) baseBitmap.recycle()
            if (!sourceBitmap.isRecycled) sourceBitmap.recycle()
            listOf(headLayer, leftArmLayer, rightArmLayer, leftLegLayer, rightLegLayer).forEach {
                if (!it.bitmap.isRecycled) it.bitmap.recycle()
            }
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
