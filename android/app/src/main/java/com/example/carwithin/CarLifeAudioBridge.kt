package com.example.carwithin

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Process
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal data class CarLifeAudioSpec(
    val sampleRate: Int,
    val channelCount: Int,
    val bitsPerSample: Int,
)

internal data class BluetoothAudioStatus(
    val connected: Boolean = false,
    val deviceName: String = "",
)

internal object CarLifeAudioConfig {
    private val journalPrefixes = arrayOf(
        "MEDIA",
        "TTS",
        "收到未处理音频消息",
        "收到 CarLife 转入后台通知",
        "解密失败",
        "通道结束",
        "请求 CarLife 前台出画失败",
    )

    fun resolveSpec(sampleRateField: Int, channelField: Int, sampleFormatField: Int, tts: Boolean): CarLifeAudioSpec {
        val sampleRate = if (sampleRateField in 8_000..192_000) sampleRateField else if (tts) 16_000 else 44_100
        val channelCount = when (channelField) {
            1, 4 -> 1
            2, 12 -> 2
            else -> if (tts) 1 else 2
        }
        val bitsPerSample = when (sampleFormatField) {
            8, 3 -> 8
            16, 2 -> 16
            else -> 16
        }
        return CarLifeAudioSpec(sampleRate, channelCount, bitsPerSample)
    }

    fun isBluetoothMediaDeviceType(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true
        return Build.VERSION.SDK_INT >= 31 &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
    }

    fun formatDeviceName(rawName: CharSequence?): String {
        val trimmed = rawName?.toString()?.trim().orEmpty()
        return trimmed.ifEmpty { "蓝牙音频设备" }
    }

    fun shouldJournalCarLifeLog(message: String): Boolean =
        journalPrefixes.any { message.startsWith(it) }

    fun usesFloatPcm(spec: CarLifeAudioSpec): Boolean = spec.bitsPerSample == 16

    fun pcm16LeToFloat(pcm: ByteArray): FloatArray {
        val count = pcm.size / 2
        if (count == 0) return FloatArray(0)
        val out = FloatArray(count)
        val scale = 1f / 32768f
        for (i in 0 until count) {
            val idx = i * 2
            val low = pcm[idx].toInt() and 0xFF
            val high = pcm[idx + 1].toInt()
            val sample = ((high shl 8) or low).toShort()
            out[i] = sample * scale
        }
        return out
    }

    fun computeTrackBufferBytes(spec: CarLifeAudioSpec, minBufferBytes: Int, tts: Boolean): Int {
        val outputBytesPerSample = if (usesFloatPcm(spec)) 4 else 1
        val frameBytes = (spec.channelCount * outputBytesPerSample).coerceAtLeast(1)
        val targetMs = if (tts) 240 else 320
        val targetBytes = ((spec.sampleRate.toLong() * frameBytes * targetMs) / 1000L).toInt()
        val minFloor = if (minBufferBytes > 0) minBufferBytes * 4 else targetBytes
        val raw = maxOf(minFloor, targetBytes).coerceAtLeast(1024)
        val remainder = raw % frameBytes
        return if (remainder == 0) raw else raw + (frameBytes - remainder)
    }

    fun computePreRollSamples(spec: CarLifeAudioSpec, bufferBytes: Int, tts: Boolean): Int {
        val outputBytesPerSample = if (usesFloatPcm(spec)) 4 else 1
        val channels = spec.channelCount.coerceAtLeast(1)
        val preRollMs = if (tts) 80L else 120L
        val targetSamples = ((spec.sampleRate.toLong() * channels * preRollMs) / 1000L).toInt()
        val halfCapacitySamples = (bufferBytes / (outputBytesPerSample * 2)).coerceAtLeast(channels)
        val capped = targetSamples.coerceAtMost(halfCapacitySamples).coerceAtLeast(channels)
        val remainder = capped % channels
        return if (remainder == 0) capped else (capped - remainder).coerceAtLeast(channels)
    }

    fun shouldResetStreamForSpec(playing: Boolean, currentSpec: CarLifeAudioSpec, nextSpec: CarLifeAudioSpec): Boolean =
        !playing || currentSpec != nextSpec
}

internal class CarLifeAudioBridge(
    context: Context,
    private val mainHandler: Handler,
    private val onStatusChanged: (BluetoothAudioStatus) -> Unit,
    private val onLog: (String) -> Unit,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val closed = AtomicBoolean(false)
    private val mediaSink = StreamSink("carlife-audio-media", tts = false)
    private val ttsSink = StreamSink("carlife-audio-tts", tts = true)
    private val mediaWrittenPackets = AtomicLong(0L)
    private val ttsWrittenPackets = AtomicLong(0L)
    private val droppedNoBluetoothPackets = AtomicLong(0L)
    private val droppedQueuePackets = AtomicLong(0L)
    private val underrunCount = AtomicLong(0L)
    private val writeErrors = AtomicLong(0L)
    @Volatile private var activeDevice: AudioDeviceInfo? = null
    @Volatile private var status = BluetoothAudioStatus()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refreshBluetoothDevice()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refreshBluetoothDevice()
    }

    init {
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        refreshBluetoothDevice()
    }

    fun currentStatus(): BluetoothAudioStatus = status

    fun diagnosticSummary(): String {
        val current = status
        val btState = if (current.connected) "已连接(${current.deviceName})" else "未连接"
        return "蓝牙音频 $btState · 写入 M=${mediaWrittenPackets.get()}/T=${ttsWrittenPackets.get()}" +
            " · 无蓝牙丢弃 ${droppedNoBluetoothPackets.get()} · 队列丢弃 ${droppedQueuePackets.get()}" +
            " · 欠载 ${underrunCount.get()} · 写错 ${writeErrors.get()}"
    }

    fun onAudioInit(tts: Boolean, sampleRate: Int, channelConfig: Int, sampleFormat: Int) {
        if (closed.get()) return
        val spec = CarLifeAudioConfig.resolveSpec(sampleRate, channelConfig, sampleFormat, tts)
        sink(tts).configure(spec)
    }

    fun onAudioData(tts: Boolean, pcm: ByteArray) {
        if (closed.get() || pcm.isEmpty()) return
        if (activeDevice == null) {
            if (droppedNoBluetoothPackets.incrementAndGet() == 1L) {
                onLog("CarLife 收到 ${if (tts) "TTS" else "MEDIA"} 音频但当前无蓝牙音频设备，已丢弃")
            }
            return
        }
        sink(tts).enqueue(pcm)
    }

    fun onAudioStop(tts: Boolean) {
        if (closed.get()) return
        sink(tts).stop()
    }

    fun stopPlayback() {
        mediaSink.stop()
        ttsSink.stop()
        mediaWrittenPackets.set(0L)
        ttsWrittenPackets.set(0L)
        droppedNoBluetoothPackets.set(0L)
        droppedQueuePackets.set(0L)
        underrunCount.set(0L)
        writeErrors.set(0L)
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        mediaSink.shutdown()
        ttsSink.shutdown()
    }

    private fun sink(tts: Boolean): StreamSink = if (tts) ttsSink else mediaSink

    private fun refreshBluetoothDevice() {
        if (closed.get()) return
        val selected = selectBluetoothMediaDevice()
        val previous = activeDevice
        activeDevice = selected
        val nextStatus = if (selected != null) {
            BluetoothAudioStatus(connected = true, deviceName = CarLifeAudioConfig.formatDeviceName(selected.productName))
        } else {
            BluetoothAudioStatus(connected = false, deviceName = "")
        }
        val statusChanged = nextStatus != status
        val deviceChanged = previous?.id != selected?.id
        status = nextStatus
        if (deviceChanged) {
            mediaSink.setDevice(selected)
            ttsSink.setDevice(selected)
        }
        if (statusChanged) {
            onStatusChanged(nextStatus)
            onLog(
                if (nextStatus.connected) "蓝牙音频已连接 · ${nextStatus.deviceName}"
                else "蓝牙音频已断开",
            )
        }
    }

    private fun selectBluetoothMediaDevice(): AudioDeviceInfo? {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            ?: outputs.firstOrNull { CarLifeAudioConfig.isBluetoothMediaDeviceType(it.type) }
    }

    private fun formatDevice(device: AudioDeviceInfo?): String =
        if (device == null) "未定" else "${CarLifeAudioConfig.formatDeviceName(device.productName)}(type=${device.type})"

    private fun formatRouted(track: AudioTrack): String = formatDevice(track.routedDevice)

    private class TrackHandle(
        val track: AudioTrack,
        val useFloat: Boolean,
        val preRollSamples: Int,
        val routingListener: AudioRouting.OnRoutingChangedListener,
    ) {
        var started = false
        var preRolledSamples = 0
        var lastObservedUnderruns = 0
    }

    private inner class StreamSink(threadName: String, private val tts: Boolean) {
        private val lock = Any()
        private val queue = ArrayBlockingQueue<ByteArray>(32)
        private val wakeup = ByteArray(0)
        private var spec = CarLifeAudioConfig.resolveSpec(0, 0, 0, tts)
        private var device: AudioDeviceInfo? = null
        private var playing = false
        private var generation = 0L

        private val worker = Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            var handle: TrackHandle? = null
            var trackGeneration = -1L
            var loggedFirstWrite = false
            try {
                while (!closed.get()) {
                    val targetGeneration: Long
                    val targetDevice: AudioDeviceInfo?
                    val shouldPlay: Boolean
                    synchronized(lock) {
                        targetGeneration = generation
                        targetDevice = device
                        shouldPlay = playing
                    }
                    if (handle != null && (trackGeneration != targetGeneration || !shouldPlay || targetDevice == null)) {
                        releaseTrack(handle)
                        handle = null
                        loggedFirstWrite = false
                        trackGeneration = targetGeneration
                    }
                    val pollTimeoutMs = if (handle != null && !handle.started && handle.preRolledSamples > 0) 80L else 200L
                    val chunk = queue.poll(pollTimeoutMs, TimeUnit.MILLISECONDS)
                    if (chunk == null) {
                        if (handle != null && !handle.started && handle.preRolledSamples > 0) {
                            runCatching { handle.track.play() }
                            handle.started = true
                        }
                        continue
                    }
                    if (chunk.isEmpty()) continue
                    val writeGeneration: Long
                    val writeSpec: CarLifeAudioSpec
                    val writeDevice: AudioDeviceInfo?
                    val writePlay: Boolean
                    synchronized(lock) {
                        writeGeneration = generation
                        writeSpec = spec
                        writeDevice = device
                        writePlay = playing
                    }
                    if (!writePlay || writeDevice == null) continue
                    if (handle == null || trackGeneration != writeGeneration) {
                        releaseTrack(handle)
                        handle = createTrack(writeSpec, writeDevice)
                        loggedFirstWrite = false
                        trackGeneration = writeGeneration
                        if (handle == null) continue
                    }
                    val activeHandle = handle
                    val written = runCatching {
                        if (activeHandle.useFloat) {
                            val floats = CarLifeAudioConfig.pcm16LeToFloat(chunk)
                            if (floats.isEmpty()) 0 else activeHandle.track.write(floats, 0, floats.size, AudioTrack.WRITE_BLOCKING)
                        } else {
                            activeHandle.track.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING)
                        }
                    }.getOrDefault(-1)
                    if (written > 0) {
                        activeHandle.preRolledSamples += written
                        if (!activeHandle.started && activeHandle.preRolledSamples >= activeHandle.preRollSamples) {
                            runCatching { activeHandle.track.play() }
                            activeHandle.started = true
                        }
                        val currentUnderruns = activeHandle.track.underrunCount
                        if (currentUnderruns > activeHandle.lastObservedUnderruns) {
                            underrunCount.addAndGet((currentUnderruns - activeHandle.lastObservedUnderruns).toLong())
                            activeHandle.lastObservedUnderruns = currentUnderruns
                        }
                        (if (tts) ttsWrittenPackets else mediaWrittenPackets).incrementAndGet()
                        if (!loggedFirstWrite) {
                            loggedFirstWrite = true
                            onLog("蓝牙音频首包写入成功 · ${if (tts) "TTS" else "MEDIA"} · ${chunk.size}B · 实际路由 ${formatRouted(activeHandle.track)}")
                        }
                    } else if (written < 0) {
                        writeErrors.incrementAndGet()
                        onLog("蓝牙音频写入失败 · ${if (tts) "TTS" else "MEDIA"} · code=$written")
                        releaseTrack(activeHandle)
                        handle = null
                        loggedFirstWrite = false
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                releaseTrack(handle)
            }
        }, threadName).apply {
            isDaemon = true
            start()
        }

        fun configure(nextSpec: CarLifeAudioSpec) {
            synchronized(lock) {
                if (!CarLifeAudioConfig.shouldResetStreamForSpec(playing, spec, nextSpec)) return
                spec = nextSpec
                playing = true
                generation++
                queue.clear()
                queue.offer(wakeup)
            }
        }

        fun enqueue(pcm: ByteArray) {
            synchronized(lock) {
                if (device == null) return
                if (!playing) playing = true
            }
            if (!queue.offer(pcm)) {
                if (droppedQueuePackets.incrementAndGet() == 1L) {
                    onLog("蓝牙音频队列溢出，已丢弃旧包 · ${if (tts) "TTS" else "MEDIA"}")
                }
                queue.poll()
                queue.offer(pcm)
            }
        }

        fun stop() {
            synchronized(lock) {
                playing = false
                generation++
                queue.clear()
                queue.offer(wakeup)
            }
        }

        fun setDevice(nextDevice: AudioDeviceInfo?) {
            synchronized(lock) {
                if (device?.id == nextDevice?.id) return
                device = nextDevice
                generation++
                if (nextDevice == null) queue.clear()
                queue.offer(wakeup)
            }
        }

        fun shutdown() {
            stop()
            worker.interrupt()
        }

        private fun createTrack(spec: CarLifeAudioSpec, targetDevice: AudioDeviceInfo): TrackHandle? {
            val channelMask = if (spec.channelCount == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val useFloat = CarLifeAudioConfig.usesFloatPcm(spec)
            val encoding = if (useFloat) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_8BIT
            val outputBytesPerSample = if (useFloat) 4 else 1
            val minBuffer = AudioTrack.getMinBufferSize(spec.sampleRate, channelMask, encoding)
            val bufferBytes = CarLifeAudioConfig.computeTrackBufferBytes(spec, minBuffer, tts)
            val preRollSamples = CarLifeAudioConfig.computePreRollSamples(spec, bufferBytes, tts)
            val bufferMs = (bufferBytes.toLong() * 1000L / (spec.sampleRate.toLong() * spec.channelCount * outputBytesPerSample)).toInt().coerceAtLeast(1)
            val attributes = AudioAttributes.Builder()
                .setUsage(if (tts) AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE else AudioAttributes.USAGE_MEDIA)
                .setContentType(if (tts) AudioAttributes.CONTENT_TYPE_SPEECH else AudioAttributes.CONTENT_TYPE_MUSIC)
                .apply {
                    if (Build.VERSION.SDK_INT >= 29) setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
                    if (Build.VERSION.SDK_INT >= 32) setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_NEVER)
                }
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(spec.sampleRate)
                .setChannelMask(channelMask)
                .setEncoding(encoding)
                .build()
            return runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track.preferredDevice = targetDevice
                var lastRoutedId = track.routedDevice?.id ?: -1
                val listener = AudioRouting.OnRoutingChangedListener { routing ->
                    val routed = routing.routedDevice
                    val routedId = routed?.id ?: -1
                    if (routedId != lastRoutedId) {
                        lastRoutedId = routedId
                        onLog("蓝牙音频路由变更 · ${if (tts) "TTS" else "MEDIA"} · 实际路由 ${formatDevice(routed)}")
                    }
                }
                track.addOnRoutingChangedListener(listener, mainHandler)
                onLog(
                    "蓝牙音频轨就绪 · ${if (tts) "TTS" else "MEDIA"} · ${spec.sampleRate}Hz/${spec.channelCount}ch/" +
                        "${if (useFloat) "float" else "${spec.bitsPerSample}bit"} · 缓冲 ${bufferMs}ms · 目标 ${formatDevice(targetDevice)} · 实际路由 ${formatRouted(track)}",
                )
                TrackHandle(track, useFloat, preRollSamples, listener)
            }.onFailure { error ->
                onLog("蓝牙音频初始化失败 · ${error.javaClass.simpleName}")
            }.getOrNull()
        }

        private fun releaseTrack(handle: TrackHandle?) {
            if (handle == null) return
            val currentUnderruns = runCatching { handle.track.underrunCount }.getOrDefault(handle.lastObservedUnderruns)
            if (currentUnderruns > handle.lastObservedUnderruns) {
                underrunCount.addAndGet((currentUnderruns - handle.lastObservedUnderruns).toLong())
                handle.lastObservedUnderruns = currentUnderruns
            }
            runCatching { handle.track.removeOnRoutingChangedListener(handle.routingListener) }
            runCatching { handle.track.pause() }
            runCatching { handle.track.flush() }
            runCatching { handle.track.release() }
        }
    }
}
