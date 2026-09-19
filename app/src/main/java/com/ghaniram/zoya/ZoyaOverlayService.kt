package com.ghaniram.zoya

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
class ZoyaOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var companionView: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var rigView: MeshAnuView? = null
    private var faceView: FaceAnimationView? = null
    private val handler = Handler(Looper.getMainLooper())

    private val hideReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_HIDE) {
                hideCompanion()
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

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(
            this,
            hideReceiver,
            IntentFilter(ACTION_HIDE),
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

    private fun hideCompanion() {
        handler.removeCallbacks(animationFrameRunnable)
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
        const val ACTION_HIDE = "com.ghaniram.zoya.action.HIDE_OVERLAY"

        fun start(context: Context) {
            context.startService(Intent(context, ZoyaOverlayService::class.java))
        }
        fun stop(context: Context) {
            // The service is already running while the overlay is visible.
            // Deliver the hide command directly so Android does not need to
            // start/restart a background service just to turn the overlay off.
            context.sendBroadcast(Intent(ACTION_HIDE).setPackage(context.packageName))
        }
    }

    /**
     * Proper 2D skeletal-style rig using a weighted bitmap mesh.
     *
     * The artwork remains one transparent 2D texture. A set of logical bones
     * (root, head, both arms and both legs) drives weighted vertices. This
     * avoids the old duplicated-layer/polygon-mask approach and keeps the
     * character as one coherent image while allowing localized joint motion.
     */
    private class MeshAnuView(
        context: Context,
        private val sourceBitmap: Bitmap
    ) : View(context) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            isFilterBitmap = true
        }

        private val meshWidth = 24
        private val meshHeight = 36
        private val vertexCount = (meshWidth + 1) * (meshHeight + 1)
        private val originalVerts = FloatArray(vertexCount * 2)
        private val animatedVerts = FloatArray(vertexCount * 2)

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
                    animatedVerts[i] = x
                    animatedVerts[i + 1] = y
                }
            }
        }

        private data class Bone(
            val pivotX: Float,
            val pivotY: Float,
            val radiusX: Float,
            val radiusY: Float,
            val maxRotation: Float,
            val maxX: Float,
            val maxY: Float,
            val phase: Float
        )

        private val headBone = Bone(
            pivotX = 515f, pivotY = 285f,
            radiusX = 255f, radiusY = 220f,
            maxRotation = 4.5f, maxX = 13f, maxY = 7f,
            phase = 0f
        )

        private val leftArmBone = Bone(
            pivotX = 375f, pivotY = 430f,
            radiusX = 190f, radiusY = 330f,
            maxRotation = 7f, maxX = 34f, maxY = 13f,
            phase = 1.7f
        )

        private val rightArmBone = Bone(
            pivotX = 620f, pivotY = 425f,
            radiusX = 205f, radiusY = 340f,
            maxRotation = 8f, maxX = 38f, maxY = 14f,
            phase = 3.1f
        )

        private val leftLegBone = Bone(
            pivotX = 470f, pivotY = 810f,
            radiusX = 155f, radiusY = 560f,
            maxRotation = 4.5f, maxX = 22f, maxY = 3f,
            phase = 0.9f
        )

        private val rightLegBone = Bone(
            pivotX = 575f, pivotY = 810f,
            radiusX = 165f, radiusY = 570f,
            maxRotation = 4.5f, maxX = 22f, maxY = 3f,
            phase = 3.8f
        )

        private fun smoothStep(v: Float): Float {
            val t = v.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun ellipseWeight(
            x: Float,
            y: Float,
            cx: Float,
            cy: Float,
            rx: Float,
            ry: Float
        ): Float {
            val dx = (x - cx) / rx
            val dy = (y - cy) / ry
            val d2 = dx * dx + dy * dy
            if (d2 >= 1f) return 0f
            return smoothStep(1f - d2)
        }

        private fun boneWeight(x: Float, y: Float, bone: Bone): Float {
            var weight = ellipseWeight(
                x, y,
                bone.pivotX, bone.pivotY,
                bone.radiusX, bone.radiusY
            )

            // Keep the torso/root stable. Each limb/head influence fades near
            // its joint instead of cutting a hard polygon through the artwork.
            when (bone) {
                headBone -> {
                    val lowerFade = 1f - ((y - 300f) / 190f).coerceIn(0f, 1f)
                    weight *= lowerFade
                }
                leftArmBone -> {
                    val shoulderFade = ((y - 330f) / 150f).coerceIn(0f, 1f)
                    weight *= 0.25f + 0.75f * shoulderFade
                    if (x > 470f) weight *= 0.35f
                }
                rightArmBone -> {
                    val shoulderFade = ((y - 330f) / 150f).coerceIn(0f, 1f)
                    weight *= 0.25f + 0.75f * shoulderFade
                    if (x < 490f) weight *= 0.35f
                }
                leftLegBone, rightLegBone -> {
                    val hipFade = ((y - 760f) / 150f).coerceIn(0f, 1f)
                    weight *= 0.18f + 0.82f * hipFade
                }
            }
            return weight.coerceIn(0f, 1f)
        }

        private fun transformedDelta(
            x: Float,
            y: Float,
            bone: Bone,
            timeSeconds: Float
        ): Pair<Float, Float> {
            val rotation = kotlin.math.sin(
                timeSeconds * (2.0 * Math.PI / when (bone) {
                    headBone -> 5.4
                    leftArmBone -> 3.1
                    rightArmBone -> 3.4
                    leftLegBone -> 4.6
                    else -> 4.9
                }) + bone.phase
            ).toFloat() * bone.maxRotation

            val tx = kotlin.math.sin(
                timeSeconds * (2.0 * Math.PI / when (bone) {
                    headBone -> 5.8
                    leftArmBone -> 3.8
                    rightArmBone -> 4.1
                    leftLegBone -> 4.8
                    else -> 5.1
                }) + bone.phase
            ).toFloat() * bone.maxX

            val ty = kotlin.math.sin(
                timeSeconds * (2.0 * Math.PI / when (bone) {
                    headBone -> 6.2
                    leftArmBone -> 4.2
                    rightArmBone -> 4.4
                    leftLegBone -> 5.2
                    else -> 5.5
                }) + bone.phase + 0.8f
            ).toFloat() * bone.maxY

            val radians = Math.toRadians(rotation.toDouble())
            val s = kotlin.math.sin(radians).toFloat()
            val c = kotlin.math.cos(radians).toFloat()
            val dx = x - bone.pivotX
            val dy = y - bone.pivotY
            val rotatedX = dx * c - dy * s
            val rotatedY = dx * s + dy * c

            return Pair(
                rotatedX - dx + tx,
                rotatedY - dy + ty
            )
        }

        fun setAnimationClock(time: Long) {
            val t = time / 1000f

            // Public head state is shared with the facial animation layer so
            // eyes/mouth stay locked to the moving head.
            headDx = kotlin.math.sin(t * 2.0 * Math.PI / 5.8).toFloat() * headBone.maxX
            headDy = kotlin.math.sin(t * 2.0 * Math.PI / 6.2 + 0.8f).toFloat() * headBone.maxY
            headRotation = kotlin.math.sin(t * 2.0 * Math.PI / 5.4).toFloat() * headBone.maxRotation

            for (i in originalVerts.indices step 2) {
                val x = originalVerts[i]
                val y = originalVerts[i + 1]

                var wHead = boneWeight(x, y, headBone)
                var wLeftArm = boneWeight(x, y, leftArmBone)
                var wRightArm = boneWeight(x, y, rightArmBone)
                var wLeftLeg = boneWeight(x, y, leftLegBone)
                var wRightLeg = boneWeight(x, y, rightLegBone)

                // Legs begin below the skirt so the waist/skirt remains stable.
                val legGate = smoothStep(((y - 790f) / 170f).coerceIn(0f, 1f))
                wLeftLeg *= legGate
                wRightLeg *= legGate

                // The upper head influence must not deform the chest.
                val headGate = 1f - smoothStep(((y - 345f) / 130f).coerceIn(0f, 1f))
                wHead *= headGate

                val total = wHead + wLeftArm + wRightArm + wLeftLeg + wRightLeg
                if (total > 1f) {
                    val inv = 1f / total
                    wHead *= inv
                    wLeftArm *= inv
                    wRightArm *= inv
                    wLeftLeg *= inv
                    wRightLeg *= inv
                }

                var dx = 0f
                var dy = 0f

                if (wHead > 0f) {
                    val d = transformedDelta(x, y, headBone, t)
                    dx += d.first * wHead
                    dy += d.second * wHead
                }
                if (wLeftArm > 0f) {
                    val d = transformedDelta(x, y, leftArmBone, t)
                    dx += d.first * wLeftArm
                    dy += d.second * wLeftArm
                }
                if (wRightArm > 0f) {
                    val d = transformedDelta(x, y, rightArmBone, t)
                    dx += d.first * wRightArm
                    dy += d.second * wRightArm
                }
                if (wLeftLeg > 0f) {
                    val d = transformedDelta(x, y, leftLegBone, t)
                    dx += d.first * wLeftLeg
                    dy += d.second * wLeftLeg
                }
                if (wRightLeg > 0f) {
                    val d = transformedDelta(x, y, rightLegBone, t)
                    dx += d.first * wRightLeg
                    dy += d.second * wRightLeg
                }

                animatedVerts[i] = x + dx
                animatedVerts[i + 1] = y + dy
            }

            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return

            val scale = minOf(
                width.toFloat() / sourceBitmap.width,
                height.toFloat() / sourceBitmap.height
            )
            val ox = (width - sourceBitmap.width * scale) * 0.5f
            val oy = (height - sourceBitmap.height * scale) * 0.5f

            canvas.save()
            canvas.translate(ox, oy)
            canvas.scale(scale, scale)
            canvas.drawBitmapMesh(
                sourceBitmap,
                meshWidth,
                meshHeight,
                animatedVerts,
                0,
                null,
                0,
                paint
            )
            canvas.restore()
        }

        fun release() {
            // The bitmap is shared with FaceAnimationView. Do not recycle it
            // here; the owner becomes unreachable after overlay removal.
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
