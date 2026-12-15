package com.ghaniram.zoya

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Headless front-camera capture helper for Touch Guard stealth intruder evidence.
 * Gracefully aborts on missing permission or background camera restriction without crashing.
 */
object AnuStealthCameraHelper {
    private val inFlight = AtomicBoolean(false)

    fun captureIntruderPhotoAsync(context: Context, reason: String) {
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        if (!inFlight.compareAndSet(false, true)) return

        val thread = HandlerThread("AnuStealthCamera").apply { start() }
        val handler = Handler(thread.looper)
        var reader: ImageReader? = null
        var cameraDevice: CameraDevice? = null
        var session: CameraCaptureSession? = null
        val closed = AtomicBoolean(false)

        fun cleanup() {
            if (!closed.compareAndSet(false, true)) return
            runCatching { session?.close() }
            runCatching { cameraDevice?.close() }
            runCatching { reader?.close() }
            runCatching { thread.quitSafely() }
            inFlight.set(false)
        }

        // Safety watchdog: never leave camera locked for more than 4.5s
        handler.postDelayed({ cleanup() }, 4500L)

        runCatching {
            val manager = app.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: run {
                cleanup()
                return
            }
            val frontId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            } ?: manager.cameraIdList.firstOrNull() ?: run {
                cleanup()
                return
            }

            val imgReader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 1)
            reader = imgReader

            imgReader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull()
                if (image != null) {
                    try {
                        val buffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        savePhotoBytes(app, bytes, reason)
                    } catch (_: Throwable) {
                    } finally {
                        runCatching { image.close() }
                        cleanup()
                    }
                } else {
                    cleanup()
                }
            }, handler)

            manager.openCamera(frontId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    runCatching {
                        val surface = imgReader.surface
                        val reqBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                            addTarget(surface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            set(CaptureRequest.JPEG_QUALITY, 75.toByte())
                        }
                        val sessionCb = object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(capSession: CameraCaptureSession) {
                                session = capSession
                                runCatching {
                                    capSession.capture(reqBuilder.build(), null, handler)
                                }.onFailure { cleanup() }
                            }

                            override fun onConfigureFailed(capSession: CameraCaptureSession) {
                                cleanup()
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            val config = SessionConfiguration(
                                SessionConfiguration.SESSION_REGULAR,
                                listOf(OutputConfiguration(surface)),
                                Executors.newSingleThreadExecutor(),
                                sessionCb
                            )
                            camera.createCaptureSession(config)
                        } else {
                            @Suppress("DEPRECATION")
                            camera.createCaptureSession(listOf(surface), sessionCb, handler)
                        }
                    }.onFailure { cleanup() }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    cleanup()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    cleanup()
                }
            }, handler)
        }.onFailure {
            cleanup()
        }
    }

    private fun savePhotoBytes(context: Context, bytes: ByteArray, reason: String) {
        if (bytes.isEmpty()) return
        val dir = File(context.filesDir, "touch_guard_photos").apply { mkdirs() }
        val file = File(dir, "intruder_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { it.write(bytes) }
        val stamp = SimpleDateFormat("hh:mm a, dd MMM", Locale.getDefault()).format(Date())
        AnuSettingsStore.getInstance(context).addTouchGuardPhoto(file.absolutePath, stamp, reason)
    }
}
