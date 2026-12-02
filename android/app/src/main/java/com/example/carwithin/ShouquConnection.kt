package com.example.carwithin

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Android port of App/ShouquConnection.swift and App/ShouquProtocol.swift from v1.0.6. */
internal class ShouquConnection(
    private val context: Context,
    private val route: InstrumentWifiRoute,
    private val listener: MirrorSession.Listener,
) : Closeable {
    private val lock = Any()
    private val resources = mutableSetOf<Closeable>()
    private val workers = Executors.newFixedThreadPool(12)
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val ready = CountDownLatch(4)
    private val sequence = AtomicInteger()
    private val identityReady = CountDownLatch(1)
    @Volatile private var closed = false
    @Volatile private var failure: IOException? = null
    @Volatile private var huid: String? = null
    private lateinit var identity: Identity
    private var control: Socket? = null
    private var view: Socket? = null
    private var image: Socket? = null
    private var pending: ByteArray? = null
    private var lastFrame: ByteArray? = null
    private var imagePolls = 0
    private var imageFrames = 0

    fun start() {
        identity = loadIdentity()
        for (port in intArrayOf(CONTROL_PORT, VIEW_PORT, IMAGE_PORT)) {
            val server = track(ServerSocket())
            server.reuseAddress = true
            server.bind(InetSocketAddress(route.local(), port))
            workers.execute { accept(server, port) }
        }
        listener.stats("首驱 · 正在协商投屏会话")
        val probe = track(Socket())
        try {
            route.network().bindSocket(probe)
            probe.bind(InetSocketAddress(route.local(), 0))
            probe.connect(InetSocketAddress(route.remote(), 10930), 4000)
            probe.soTimeout = 4000
            sendControl(probe, 0x70000010, JSONObject().put("packageName", PACKAGE).put("phoneType", "iOS"), 0)
            val reply = TailingProtocol.read(probe.getInputStream(), true)
            if (reply.command() != 0x70000011 || !objectOf(reply).optBoolean("status")) {
                throw IOException("首驱仪表未接受连接，请检查热点和仪表互联页面")
            }
        } finally {
            release(probe)
        }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!ready.await(100, TimeUnit.MILLISECONDS)) {
            checkHealth()
            if (System.nanoTime() >= deadline) throw SocketTimeoutException("首驱投屏握手超时")
        }
        checkHealth()
        listener.log("首驱 480×208 会话已就绪，等待 JPEG 轮询")
    }

    private fun accept(server: ServerSocket, port: Int) {
        try {
            while (!closed) {
                val incoming = server.accept()
                if (incoming.inetAddress != route.remote()) {
                    incoming.close()
                    continue
                }
                val socket = track(incoming)
                socket.tcpNoDelay = true
                socket.soTimeout = 15_000
                val duplicate = synchronized(lock) {
                    when (port) {
                        IMAGE_PORT -> if (image != null) true else { image = socket; ready.countDown(); false }
                        VIEW_PORT -> if (view != null) true else { view = socket; false }
                        else -> false
                    }
                }
                if (duplicate) release(socket) else workers.execute { handle(socket, port) }
            }
        } catch (error: Exception) {
            fail(error)
        }
    }

    private fun handle(socket: Socket, port: Int) {
        try {
            when (port) {
                CONTROL_PORT -> control(socket)
                VIEW_PORT -> view(socket)
                IMAGE_PORT -> image(socket)
            }
        } catch (error: Exception) {
            if (port != CONTROL_PORT || synchronized(lock) { control === socket }) fail(error)
        } finally {
            release(socket)
        }
    }

    private fun control(socket: Socket) {
        var sentCapabilities = false
        val input = socket.getInputStream()
        while (!closed) {
            val request = TailingProtocol.read(input, true)
            val command = request.command()
            val identifier = request.identifier()
            when (command) {
                0x10000, 0x10040, 0x70000000, 0x20110, 0x201e0 ->
                    sendControl(socket, command + 1, identifier = identifier)
                0x10010 -> {
                    val peer = objectOf(request).optString("HUID")
                    if (peer.isEmpty() || peer.toByteArray().size > 128) throw IOException("首驱仪表身份无效")
                    val first = synchronized(lock) {
                        if (huid != null && huid != peer) throw IOException("首驱仪表身份发生变化")
                        (huid == null).also { huid = peer }
                    }
                    if (first) {
                        identityReady.countDown()
                        sendControl(socket, 0x70000020, identifier = identifier)
                    }
                    if (!sentCapabilities) {
                        sendControl(socket, 0x10011, capabilities(peer), identifier)
                        sentCapabilities = true
                    }
                }
                0x10450 -> sendControl(socket, 0x10451, timeResponse(), identifier)
                0x20000 -> {
                    sendControl(socket, 0x20001, identifier = identifier)
                    val first = synchronized(lock) {
                        (control == null).also { if (it) control = socket }
                    }
                    if (first) {
                        ready.countDown()
                        initializeSession(socket)
                    }
                }
                0x80000010.toInt(), 0x70000001 -> Unit
                else -> if (command ushr 16 == 2) sendControl(socket, 0x80000010.toInt(), identifier = identifier)
            }
        }
    }

    private fun capabilities(peer: String): JSONObject {
        val proof = Signature.getInstance("NONEwithRSA").apply {
            initSign(identity.entry.privateKey)
            update(peer.toByteArray())
        }.sign()
        // These fields select the same wire profile as upstream; the UUID and RSA key are local.
        return JSONObject().put("bluetoothAddress", "").put("pxcVersion", "1.0.2")
            .put("bluetoothName", "iPhone").put("supportFunctionEx", 0).put("phoneBrand", "iPhone")
            .put("currentHUTime", System.currentTimeMillis()).put("phoneUUID", identity.id)
            .put("supportH264IFrame", true).put("token", 0).put("versionCode", 204)
            .put("pubkey", Base64.encodeToString(identity.entry.certificate.publicKey.encoded, Base64.NO_WRAP))
            .put("phoneOs", "iOS").put("package", PACKAGE).put("supportFunction", 128)
            .put("phoneModel", "iPhone12,1").put("encryptedHUID", Base64.encodeToString(proof, Base64.NO_WRAP))
            .put("phoneOsVersion", "16.2").put("mirrorRequestReconnect", true)
    }

    private fun timeResponse(): JSONObject {
        val now = Date()
        val zone = TimeZone.getTimeZone("Asia/Shanghai")
        val format = SimpleDateFormat("dd.MM.yyyy HH:mm:ss:SSS", Locale.US).apply { timeZone = zone }
        return JSONObject().put("currentTimeZone", zone.id).put("dateTime", format.format(now))
            .put("time", now.time).put("currentTime", now.time + zone.getOffset(now.time))
    }

    private fun initializeSession(socket: Socket) {
        val steps = listOf(
            Triple(0L, 0x204c0, """{"state":0,"msg":""}"""),
            Triple(500L, 0x20490, """{"status":0}"""),
            Triple(1300L, 0x20020, """{"height":896,"width":414,"mode":2,"displayRotation":0}"""),
            Triple(1900L, 0x20210, """{"sendPlayEvent":false}"""),
            Triple(1900L, 0x201e0, """{"status":true}"""),
            Triple(2900L, 0x200e0, """{"type":1}"""),
        )
        for ((delay, command, body) in steps) {
            scheduler.schedule({ sendScheduled(socket, command, JSONObject(body)) }, delay, TimeUnit.MILLISECONDS)
        }
        scheduler.scheduleAtFixedRate({ sendScheduled(socket, 0x70000000, null) }, 1, 1, TimeUnit.SECONDS)
    }

    private fun sendScheduled(socket: Socket, command: Int, body: JSONObject?) {
        if (closed) return
        try {
            sendControl(socket, command, body)
        } catch (error: IOException) {
            fail(error)
        }
    }

    private fun view(socket: Socket) {
        var identified = false
        var configured = false
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        while (!closed) {
            val request = TailingProtocol.readAuxiliary(input)
            val body = request.payload()
            if (body.size > 4096) throw IOException("首驱视区报文过长")
            when (request.command()) {
                0x10 -> {
                    if (body.size < 376 || !identityReady.await(4, TimeUnit.SECONDS)) {
                        throw IOException("首驱视区通道缺少身份回显")
                    }
                    val proof = Base64.decode(body.copyOfRange(32, 376), Base64.NO_WRAP)
                    val verified = Signature.getInstance("NONEwithRSA").run {
                        initVerify(identity.entry.certificate.publicKey)
                        update(checkNotNull(huid).toByteArray())
                        verify(proof)
                    }
                    if (!verified) throw IOException("首驱视区身份回显校验失败")
                    val echo = byteArrayOf(1, 0, 0, 0) + body.copyOf(4) + byteArrayOf(1, 0, 0, 0)
                    output.write(TailingProtocol.auxiliary(0x11, request.token(), echo))
                    if (!identified) ready.countDown()
                    identified = true
                }
                0x60 -> {
                    val area = JSONObject(body.toString(Charsets.UTF_8)).optJSONObject("viewAreaConfig")
                        ?.optJSONArray("viewAreas")?.optJSONObject(0)
                    if (!identified || area?.optInt("width") != 480 || area.optInt("height") != 208) {
                        throw IOException("首驱视区配置与 480×208 预设不符")
                    }
                    val response = """{"viewAreaConfig":{"state":0}}""".toByteArray()
                    output.write(TailingProtocol.auxiliary(0x61, request.token(), response))
                    if (!configured) ready.countDown()
                    configured = true
                }
                0x40, 0x70 -> output.write(TailingProtocol.auxiliary(request.command() + 1, request.token(), null))
            }
        }
    }

    private fun image(socket: Socket) {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val emptyFrame = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0).array()
        while (!closed) {
            val request = TailingProtocol.readAuxiliary(input)
            if (request.command() != 0x72 || request.payload().isNotEmpty()) throw IOException("首驱 JPEG 轮询报文无效")
            val frame = synchronized(lock) { pending.also { pending = null } }
            if (frame == null) output.write(emptyFrame) else TailingProtocol.writeJpeg(output, frame)
            if (frame != null) imageFrames++
            imagePolls++
            if (imagePolls == 1 || imagePolls % 125 == 0) {
                listener.stats("首驱 JPEG · 仪表轮询 $imagePolls 次 · 已发送 $imageFrames 帧")
            }
        }
    }

    fun send(jpeg: ByteArray) {
        checkHealth()
        if (jpeg.size > MAXIMUM_JPEG_BYTES) throw IOException("首驱 JPEG 帧超过 40 KiB")
        synchronized(lock) {
            if (!jpeg.contentEquals(lastFrame)) {
                lastFrame = jpeg
                pending = jpeg
            }
        }
    }

    fun checkHealth() {
        failure?.let { throw it }
        if (closed) throw IOException("首驱会话已停止")
    }

    private fun sendControl(socket: Socket, command: Int, body: JSONObject? = null, identifier: Int = sequence.incrementAndGet()) {
        synchronized(socket) {
            socket.getOutputStream().write(TailingProtocol.message(command, identifier, body?.toString()))
        }
    }

    private fun objectOf(message: TailingProtocol.Message) = JSONObject(message.payload().toString(Charsets.UTF_8))

    private fun <T : Closeable> track(resource: T): T = synchronized(lock) {
        if (closed || resources.size >= 12) {
            resource.close()
            throw IOException("首驱会话已停止或连接数超过上限")
        }
        resources.add(resource)
        resource
    }

    private fun release(resource: Closeable) {
        synchronized(lock) { resources.remove(resource) }
        runCatching { resource.close() }
    }

    private fun fail(error: Exception) {
        synchronized(lock) {
            if (closed) return
            failure = error as? IOException ?: IOException(error)
        }
        close()
    }

    override fun close() {
        val sockets = synchronized(lock) {
            if (closed) return
            closed = true
            pending = null
            lastFrame = null
            resources.toList().also { resources.clear() }
        }
        scheduler.shutdownNow()
        sockets.forEach { runCatching { it.close() } }
        workers.shutdownNow()
    }

    private data class Identity(val entry: KeyStore.PrivateKeyEntry, val id: String)

    private fun loadIdentity(): Identity = synchronized(ShouquConnection::class.java) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "shouqu-projection-rsa"
        if (!store.containsAlias(alias)) {
            val params = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_NONE)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build()
            KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply { initialize(params) }.generateKeyPair()
        }
        val prefs = context.getSharedPreferences("shouqu_identity", Context.MODE_PRIVATE)
        val id = prefs.getString("id", null) ?: UUID.randomUUID().toString().also {
            if (!prefs.edit().putString("id", it).commit()) throw IOException("无法保存首驱本机身份")
        }
        Identity(store.getEntry(alias, null) as KeyStore.PrivateKeyEntry, id)
    }

    companion object {
        const val MAXIMUM_JPEG_BYTES = 40 * 1024
        private const val PACKAGE = "com.skymotor.wujie"
        private const val CONTROL_PORT = 10922
        private const val VIEW_PORT = 10711
        private const val IMAGE_PORT = 10710
    }
}
