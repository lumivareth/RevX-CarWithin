package com.example.carwithin

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.WindowManager
import java.io.Closeable
import kotlin.math.roundToInt

/** Android-authorized screen sharing as the video source for an instrument session. */
internal class PhoneScreenSource(
    private val context: Context,
    private val preview: VideoPreview,
    private val log: (String) -> Unit,
    private val fault: (String) -> Unit,
    private val onStop: () -> Unit,
) : Closeable {
    private val thread = HandlerThread("CarWithin screen capture").apply { start() }
    private val handler = Handler(thread.looper)
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var padded: Bitmap? = null
    private var cropped: Bitmap? = null
    private var closed = false
    private var lastCapture = 0L
    private val density = context.resources.displayMetrics.densityDpi
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() = this@PhoneScreenSource.onStop()

        override fun onCapturedContentResize(width: Int, height: Int) {
            synchronized(this@PhoneScreenSource) {
                if (!closed) runCatching { resize(width, height) }.onFailure {
                    fault("手机镜像调整画面尺寸失败：${it.javaClass.simpleName}")
                    onStop()
                }
            }
        }
    }

    @Synchronized
    fun start(resultCode: Int, data: Intent) {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        val capture = checkNotNull(manager.getMediaProjection(resultCode, data))
        projection = capture
        capture.registerCallback(callback, handler)
        val size = Point()
        @Suppress("DEPRECATION")
        context.getSystemService(WindowManager::class.java).defaultDisplay.getRealSize(size)
        val first = newReader(size.x, size.y)
        reader = first
        display = checkNotNull(capture.createVirtualDisplay(
            "CarWithin", first.width, first.height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, first.surface, null, handler,
        ))
    }

    private fun resize(width: Int, height: Int) {
        val active = display ?: return
        val (targetWidth, targetHeight) = dimensions(width, height)
        if (targetWidth == reader?.width && targetHeight == reader?.height) return
        val next = newReader(width, height)
        val previous = reader
        reader = next
        try {
            active.resize(next.width, next.height, density)
            active.surface = next.surface
        } finally {
            previous?.close()
        }
    }

    private fun dimensions(width: Int, height: Int): Pair<Int, Int> {
        val scale = minOf(1.0, 1280.0 / maxOf(width, height).coerceAtLeast(1))
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }

    private fun newReader(width: Int, height: Int): ImageReader {
        val (targetWidth, targetHeight) = dimensions(width, height)
        return ImageReader.newInstance(targetWidth, targetHeight, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ source -> readFrame(source) }, handler)
        }
    }

    @Synchronized
    private fun readFrame(source: ImageReader) {
        if (closed || reader !== source) return
        try {
            source.acquireLatestImage()?.use { image ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastCapture < 32) return
                val plane = image.planes.first()
                val widthWithPadding = plane.rowStride / plane.pixelStride
                val bufferBitmap = sizedBitmap(padded, widthWithPadding, image.height).also { padded = it }
                val byteBuffer = plane.buffer
                byteBuffer.rewind()
                if (byteBuffer.remaining() < bufferBitmap.byteCount) {
                    // A producer may omit padding after the final row.
                    val complete = java.nio.ByteBuffer.allocate(bufferBitmap.byteCount)
                    complete.put(byteBuffer)
                    complete.rewind()
                    bufferBitmap.copyPixelsFromBuffer(complete)
                } else {
                    bufferBitmap.copyPixelsFromBuffer(byteBuffer)
                }
                val frame = if (widthWithPadding == image.width) bufferBitmap else {
                    val output = sizedBitmap(cropped, image.width, image.height).also { cropped = it }
                    val crop = Rect(0, 0, image.width, image.height)
                    Canvas(output).drawBitmap(bufferBitmap, crop, crop, null)
                    output
                }
                preview.update(frame)
                if (lastCapture == 0L) log("手机镜像已采集首帧 · ${image.width}×${image.height}")
                lastCapture = now
            }
        } catch (error: RuntimeException) {
            fault("手机镜像无法读取画面：${error.javaClass.simpleName}")
            onStop()
        }
    }

    private fun sizedBitmap(reuse: Bitmap?, width: Int, height: Int): Bitmap {
        if (reuse?.width == width && reuse.height == height) return reuse
        reuse?.recycle()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        display?.release()
        reader?.close()
        projection?.let {
            it.unregisterCallback(callback)
            it.stop()
        }
        padded?.recycle()
        cropped?.recycle()
        thread.quitSafely()
    }
}
