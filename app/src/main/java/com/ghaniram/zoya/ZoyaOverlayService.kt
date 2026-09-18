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

    private val idleRunnable = object : Runnable {
        override fun run() {
            val image = companionImage ?: return

            // Continuous, very small 2D idle motion. The image itself moves so
            // dragging the overlay is never disturbed by the animation.
            image.animate().cancel()
            when ((SystemClock.uptimeMillis() / 2400L).toInt() % 4) {
                0 -> image.animate()
                    .scaleX(1.025f).scaleY(1.025f)
                    .setDuration(1100L)
                    .withEndAction {
                        image.animate().scaleX(1f).scaleY(1f).setDuration(1100L).start()
                    }.start()

                1 -> image.animate()
                    .translationY(-6f)
                    .setDuration(850L)
                    .withEndAction {
                        image.animate().translationY(0f).setDuration(850L).start()
                    }.start()

                2 -> image.animate()
                    .rotation(1.0f)
                    .setDuration(650L)
                    .withEndAction {
                        image.animate().rotation(-1.0f).setDuration(900L)
                            .withEndAction {
                                image.animate().rotation(0f).setDuration(650L).start()
                            }.start()
                    }.start()

                else -> image.animate()
                    .translationX(4.5f)
                    .setDuration(650L)
                    .withEndAction {
                        image.animate().translationX(-4.5f).setDuration(900L)
                            .withEndAction {
                                image.animate().translationX(0f).setDuration(650L).start()
                            }.start()
                    }.start()
            }

            handler.postDelayed(this, 2400L)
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
        val image = ImageView(this).apply {
            // The supplied Anu artwork has a black background. Convert only the
            // edge-connected black background to transparency so the 2D character
            // remains intact, including dark hair and outlines.
            setImageBitmap(createTransparentAnuBitmap())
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

        val faceOverlay = FaceAnimationView(this).apply {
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

            handler.removeCallbacks(idleRunnable)
            handler.removeCallbacks(blinkRunnable)
            handler.postDelayed(idleRunnable, 900L)
            handler.postDelayed(blinkRunnable, 2600L)
            handler.postDelayed(faceAnimationRunnable, 1200L)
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

    private class FaceAnimationView(context: android.content.Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 3.0f
            color = 0xFF4A2630.toInt()
        }
        private val path = Path()
        private var blinking = false
        private var eyeOffset = 0f
        private var expression = 0
        private var talking = false
        private var cueVisible = false

        fun blink() {
            if (blinking || width <= 0 || height <= 0) return
            blinking = true
            cueVisible = true
            visibility = VISIBLE
            alpha = 1f
            invalidate()

            // Close -> hold -> open. The eyelids are drawn using a skin-toned
            // filled mask over the real artwork, so the original eyes are
            // actually hidden during the blink instead of a black line flashing.
            postDelayed({
                invalidate()
                postDelayed({
                    blinking = false
                    cueVisible = false
                    visibility = INVISIBLE
                    invalidate()
                }, 85L)
            }, 75L)
        }

        fun animateFace() {
            // Keep the face cues visible long enough to be perceptible, while the
            // underlying character remains a single untouched 2D image.
            eyeOffset = when ((SystemClock.uptimeMillis() / 2200L).toInt() % 5) {
                1 -> -0.010f
                2 -> 0.010f
                3 -> 0.006f
                else -> 0f
            }
            expression = (SystemClock.uptimeMillis() / 5200L).toInt() % 4
            talking = (SystemClock.uptimeMillis() / 320L).toInt() % 4 != 0
            cueVisible = true
            visibility = VISIBLE
            invalidate()
            postDelayed({
                cueVisible = false
                visibility = INVISIBLE
                invalidate()
            }, 900L)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return

            val w = width.toFloat()
            val h = height.toFloat()

            // The ImageView uses FIT_CENTER for the 1024x1536 artwork inside
            // this square overlay. Map real artwork coordinates into the
            // displayed image so the eyelids/pupil cues land on the actual eyes.
            val sourceW = 1024f
            val sourceH = 1536f
            val scale = minOf(w / sourceW, h / sourceH)
            val offsetX = (w - sourceW * scale) * 0.5f
            val offsetY = (h - sourceH * scale) * 0.5f

            fun sx(x: Float): Float = offsetX + x * scale
            fun sy(y: Float): Float = offsetY + y * scale

            val leftEyeX = sx(476f)
            val leftEyeY = sy(190f)
            val rightEyeX = sx(550f)
            val rightEyeY = sy(207f)

            if (blinking) {
                // Skin-toned closed-eye masks cover the original open eyes.
                // A dark curved lash line remains visible on top, producing
                // an actual closed-eye frame rather than a black flash.
                val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = 0xFFF9C8BA.toInt()
                }
                val lashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeWidth = max(1.8f, w * 0.009f)
                    color = 0xFF4A2630.toInt()
                }

                fun closedEye(cx: Float, cy: Float) {
                    canvas.drawOval(
                        cx - w * 0.040f,
                        cy - h * 0.017f,
                        cx + w * 0.040f,
                        cy + h * 0.019f,
                        skinPaint
                    )
                    path.reset()
                    path.moveTo(cx - w * 0.034f, cy + h * 0.003f)
                    path.quadTo(
                        cx,
                        cy + h * 0.015f,
                        cx + w * 0.034f,
                        cy + h * 0.003f
                    )
                    canvas.drawPath(path, lashPaint)
                }

                closedEye(leftEyeX, leftEyeY)
                closedEye(rightEyeX, rightEyeY)
                return
            }

            if (!cueVisible) return

            // Tiny gaze cue over the existing irises. The movement is mapped
            // to the real artwork coordinates instead of the overlay bounds.
            paint.style = Paint.Style.FILL
            val gazeX = when ((SystemClock.uptimeMillis() / 2200L).toInt() % 5) {
                1 -> -w * 0.006f
                2 -> w * 0.006f
                3 -> w * 0.003f
                else -> 0f
            }
            canvas.drawCircle(
                leftEyeX + gazeX,
                leftEyeY,
                max(1.0f, w * 0.0045f),
                paint
            )
            canvas.drawCircle(
                rightEyeX + gazeX,
                rightEyeY,
                max(1.0f, w * 0.0045f),
                paint
            )

            // Four subtle mouth expressions, positioned on the real artwork.
            paint.style = Paint.Style.STROKE
            val mouthX = sx(513f)
            val mouthY = sy(238f)
            path.reset()
            when (expression) {
                1 -> {
                    path.moveTo(mouthX - w * 0.026f, mouthY)
                    path.quadTo(mouthX, mouthY + h * 0.012f, mouthX + w * 0.026f, mouthY)
                }
                2 -> {
                    path.moveTo(mouthX - w * 0.021f, mouthY)
                    path.quadTo(mouthX, mouthY + h * 0.007f, mouthX + w * 0.021f, mouthY)
                }
                3 -> {
                    path.addOval(
                        mouthX - w * 0.013f,
                        mouthY - h * 0.010f,
                        mouthX + w * 0.013f,
                        mouthY + h * 0.018f,
                        Path.Direction.CW
                    )
                }
                else -> {
                    path.moveTo(mouthX - w * 0.019f, mouthY)
                    path.lineTo(mouthX + w * 0.019f, mouthY)
                }
            }
            canvas.drawPath(path, paint)

            // Small talking pulse; real audio-linked lip-sync can be connected
            // later to the assistant's speaking state without changing the 2D asset.
            if (talking) {
                paint.strokeWidth = max(1.6f, w * 0.007f)
                canvas.drawLine(
                    mouthX - w * 0.013f,
                    mouthY + h * 0.020f,
                    mouthX + w * 0.013f,
                    mouthY + h * 0.020f,
                    paint
                )
            }
            paint.strokeWidth = 3.0f
        }    }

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
