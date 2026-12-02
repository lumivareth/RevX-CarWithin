package com.example.carwithin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.locks.LockSupport

internal enum class InstrumentModel(val title: String, val profile: StreamProfile, val easyConnDiscovery: Boolean = false) {
    NINEBOT_FIVE("九号 5 寸", StreamProfile.defaults()),
    NINEBOT_SEVEN("九号 7 寸（实验）", StreamProfile.sevenInch()),
    TAILING("台铃 4.3 寸", StreamProfile.tailing43()),
    ZEEHO("极核 6.2 寸", StreamProfile.zeeho62()),
    NINEBOT_JPEG("九号 4.3 寸（实验）", StreamProfile.jpeg43()),
    SHOUQU("首驱 480×208（移植预览）", StreamProfile.shouqu()),
    CFMOTO_FIVE("春风 5 寸", StreamProfile.cfmoto(800, 386, 25, 2_500_000)),
    CFMOTO_SIX("春风 6.2 寸", StreamProfile.cfmoto(1024, 516, 30, 4_500_000)),
    CFMOTO_700("春风 700MT-ADV（实验）", StreamProfile.cfmoto(1280, 720, 30, 3_500_000), true),
    CFMOTO_800("春风 800MT（实验）", StreamProfile.cfmoto(1280, 720, 30, 3_500_000), true),
    CFMOTO_675("春风 675SRR（实验）", StreamProfile.cfmoto(1280, 720, 30, 3_500_000), true);

    val usesWifiHotspot get() = this == SHOUQU || profile.transport() == StreamProfile.Transport.CFMOTO_TCP

    fun matches(name: String?) = when (this) {
        NINEBOT_SEVEN -> name?.matches(Regex("DIRECT-[A-Za-z0-9]{8}")) == true
        TAILING -> DeviceCatalog.tailingCandidate(name)
        ZEEHO -> DeviceCatalog.zeehoCandidate(name)
        SHOUQU -> false
        CFMOTO_FIVE, CFMOTO_SIX, CFMOTO_700, CFMOTO_800, CFMOTO_675 -> DeviceCatalog.cfmotoCandidate(name)
        else -> DeviceCatalog.ninebotCandidate(name)
    }
}

/** The decoder owns its input bitmap. Copy once only for an active instrument output. */
internal class VideoPreview {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var bitmap: Bitmap? = null
    private var serial = 0L

    @Synchronized
    fun update(frame: Bitmap) {
        val previous = bitmap
        val target = if (previous?.width == frame.width && previous.height == frame.height) {
            previous
        } else {
            previous?.recycle()
            Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        }
        Canvas(target).drawBitmap(frame, 0f, 0f, paint)
        serial++
    }

    @Synchronized
    fun clear() {
        bitmap?.recycle()
        bitmap = null
        serial++
    }

    fun source(profile: StreamProfile): MirrorSession.FrameSource = object : MirrorSession.FrameSource {
        private var drawn = -1L
        private var previousCanvas: Canvas? = null
        private var fresh = false
        private var updates = 0L
        private val area = RectF()

        override fun draw(canvas: Canvas, paint: Paint, frame: Int): Boolean = synchronized(this@VideoPreview) {
            val picture = bitmap ?: return@synchronized false
            if (drawn != serial || previousCanvas !== canvas) {
                val bounds = profile.rect(picture.width, picture.height, canvas.width, canvas.height)
                area.set(bounds[0], bounds[1], bounds[2], bounds[3])
                canvas.drawColor(Color.BLACK)
                canvas.drawBitmap(picture, null, area, this@VideoPreview.paint)
                drawn = serial
                previousCanvas = canvas
                fresh = true
                updates++
            }
            true
        }

        override fun hasFreshFrame(): Boolean = synchronized(this@VideoPreview) {
            bitmap != null && (drawn != serial || fresh)
        }
        override fun freshFrame() = fresh
        override fun freshFrames() = updates
        override fun submitted() { fresh = false }
    }
}

internal class InstrumentOutput(
    private val context: Context,
    private val route: P2pController.Route?,
    private val wifiRoute: InstrumentWifiRoute?,
    private val model: InstrumentModel,
    private val profile: StreamProfile,
    private val preview: VideoPreview?,
    private val surfaceInput: MirrorSession.SurfaceInput?,
    onStatus: (String) -> Unit,
    onLog: (String) -> Unit,
    private val onFault: (String) -> Unit,
    private val onFinished: () -> Unit,
) {
    private val lock = Any()
    @Volatile private var stopped = false
    @Volatile var freshFramesSent = 0L
        private set
    private var session: MirrorSession? = null
    private var shouqu: ShouquConnection? = null
    private var outputFaultActive = false
    private val listener = object : MirrorSession.Listener {
        override fun log(message: String) {
            if (!message.startsWith("FPS：") && !message.startsWith("手机耗时") &&
                !message.startsWith("新来源帧") && !message.startsWith("封包/发送") &&
                !message.startsWith("节奏：") && !message.startsWith("RTCP #") &&
                !message.startsWith("RTCP RX") && !message.startsWith("JPEG RTCP RX") &&
                !message.startsWith("KCP待确认")) onLog(message)
        }
        override fun fault(message: String) {
            if (stopped) return
            if (outputFaultActive) onLog(message)
            else {
                outputFaultActive = true
                onFault(message)
            }
        }
        override fun stats(message: String) = onStatus(message)
        override fun finished() = Unit
        override fun freshFrameSent() {
            freshFramesSent++
            if (outputFaultActive) {
                outputFaultActive = false
                onLog("仪表已恢复发送新帧 · 累计 $freshFramesSent")
            }
        }
    }

    fun run() {
        val delays = longArrayOf(1500, 3000, 5000)
        var retry = 0
        var retryStartedAt: Long? = null
        var disconnectedAt = android.os.SystemClock.elapsedRealtime()
        try {
            if (model == InstrumentModel.SHOUQU) {
                runShouqu()
                return
            }
            while (!stopped) {
                val attemptStartedAt = SystemClock.elapsedRealtime()
                retryStartedAt?.let { listener.log("春风仪表开始重连 · 实际等待 ${attemptStartedAt - it} ms") }
                val attempt = MirrorSession(context, route, wifiRoute, model.easyConnDiscovery,
                    null, false, profile, preview?.source(profile), surfaceInput, listener)
                synchronized(lock) {
                    if (stopped) return
                    session = attempt
                }
                attempt.run()
                val error = attempt.failure()
                if (stopped || profile.transport() != StreamProfile.Transport.CFMOTO_TCP) return
                val now = SystemClock.elapsedRealtime()
                val delivered = attempt.deliveredFrames()
                listener.log("春风仪表 TCP 会话结束 · ${error?.javaClass?.simpleName ?: "正常结束"}" +
                    " · 本次发送 $delivered 帧 · 运行 ${now - attemptStartedAt} ms")
                if (error !is IOException && error !is android.media.MediaCodec.CodecException) return
                if (delivered > 0) {
                    disconnectedAt = now
                    retry = 0
                }
                if (now - disconnectedAt >= 180_000) {
                    if (!stopped) onFault("春风仪表 TCP 重连超时")
                    return
                }
                val delay = delays[retry.coerceAtMost(delays.lastIndex)]
                listener.stats("春风投屏中断，${delay / 1000.0} 秒后重连")
                retry++
                retryStartedAt = now
                val next = now + delay
                while (!stopped && SystemClock.elapsedRealtime() < next) Thread.sleep(100)
            }
        } finally {
            synchronized(lock) { session = null }
            onFinished()
        }
    }

    fun stop() = synchronized(lock) {
        stopped = true
        session?.stop()
        shouqu?.close()
    }

    fun videoProgress(): String = synchronized(lock) {
        session?.instrumentVideoProgress() ?: "仪表 TCP 会话未建立"
    }

    private fun runShouqu() {
        val selected = wifiRoute ?: return
        val connection = ShouquConnection(context, selected, listener)
        val source = preview?.source(profile) ?: MirrorSession.FrameSource { canvas, paint, frame ->
            canvas.save()
            canvas.scale(canvas.width / 848f, canvas.height / 480f)
            TestPattern.draw(canvas, paint, frame, profile.fps())
            canvas.restore()
            true
        }
        var bitmap: Bitmap? = null
        try {
            synchronized(lock) {
                if (stopped) return
                shouqu = connection
            }
            connection.start()
            val image = Bitmap.createBitmap(profile.width(), profile.height(), Bitmap.Config.ARGB_8888)
                .also { bitmap = it }
            val canvas = Canvas(image)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val encoded = ByteArrayOutputStream(ShouquConnection.MAXIMUM_JPEG_BYTES)
            val qualities = intArrayOf(profile.jpegQuality(), 50, 35, 20)
            var next = SystemClock.elapsedRealtime()
            var frames = 0
            while (!stopped) {
                connection.checkHealth()
                if (SystemClock.elapsedRealtime() >= next) {
                    if (source.hasFreshFrame() && source.draw(canvas, paint, frames)) {
                        for (quality in qualities) {
                            encoded.reset()
                            if (!image.compress(Bitmap.CompressFormat.JPEG, quality, encoded)) throw IOException("JPEG 编码失败")
                            if (encoded.size() <= ShouquConnection.MAXIMUM_JPEG_BYTES) {
                                connection.send(encoded.toByteArray())
                                frames++
                                break
                            }
                        }
                        source.submitted()
                    }
                    next = FramePacing.nextDeadline(SystemClock.elapsedRealtime(), next, profile.fps())
                }
                LockSupport.parkNanos(4_000_000)
            }
        } catch (error: Exception) {
            if (!stopped) listener.fault("首驱投屏失败：${error.message}")
        } finally {
            connection.close()
            synchronized(lock) { shouqu = null }
            bitmap?.recycle()
            source.close()
        }
    }

    companion object {
        const val WIDTH = 848
        const val HEIGHT = 480
        const val FPS = 20
    }
}
