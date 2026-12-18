package at.heinz.deviceai.smarthome

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext

/**
 * The home lane's network on the phone. Every socket is bound to the WLAN (never mobile data), every address is a
 * private [LocalIpv4] given as bytes (no name is resolved), and nothing is kept open after a call: no background
 * listening, the Wi-Fi multicast lock only for the few seconds of one search (Android: "Processing these extra
 * packets can cause a noticeable battery drain and should be disabled when not needed").
 *
 * Called on the single work lane only (OwnerAreaHost.runJob), never on the main thread.
 */
internal class AndroidHomeTransport(context: Context) : HomeTransport {
    private val context = context.applicationContext

    override fun search(targets: List<String>, windowMillis: Long): List<SsdpAnswer> {
        val network = wlan()
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("continuum-home-search").apply { setReferenceCounted(false) }
        lock.acquire()
        try {
            MulticastSocket(0).use { socket ->
                network.bindSocket(socket)
                socket.timeToLive = 2
                val group = InetSocketAddress(InetAddress.getByName(SsdpMessages.GROUP), SsdpMessages.PORT)
                // The specification asks to send a search more than once, UDP may lose it.
                repeat(2) { targets.forEach { target ->
                    val bytes = SsdpMessages.search(target, 2)
                    socket.send(DatagramPacket(bytes, bytes.size, group))
                } }
                val answers = ArrayList<SsdpAnswer>()
                val buffer = ByteArray(SsdpMessages.MAX_DATAGRAM + 1)
                val end = System.nanoTime() + windowMillis.coerceIn(500, 6_000) * 1_000_000L
                while (answers.size < MAX_ANSWERS) {
                    val left = (end - System.nanoTime()) / 1_000_000L
                    if (left <= 0) break
                    socket.soTimeout = left.toInt().coerceAtLeast(1)
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: SocketTimeoutException) { break }
                    val from = (packet.address as? Inet4Address)?.hostAddress
                    SsdpMessages.parse(packet.data, packet.length, from)?.let(answers::add)
                }
                return answers
            }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    override fun http(address: LocalIpv4, port: Int, method: String, path: String, timeoutMillis: Int, body: String?,
                      contentType: String?): HomeHttpResponse {
        val socket = connect(address, port, timeoutMillis)
        return HomeHttp.exchange(socket, method, "${address.text}:$port", path, body, timeoutMillis, contentType ?: HomeHttp.JSON)
    }

    override fun openSocket(url: String, address: LocalIpv4, pin: String?, timeoutMillis: Int): HomeSocket {
        // The URL must name exactly this address; the TLS name check below accepts nothing else.
        val target = url.replaceFirst(Regex("^wss://"), "https://").toHttpUrlOrNull()
        require(url.startsWith("wss://") && target != null && target.host == address.text) { "Not this device's address." }
        val network = wlan()
        val trust = HomeCertificatePin(pin?.takeIf(HomeCertificatePin::valid))
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
        val client = OkHttpClient.Builder()
            .socketFactory(network.socketFactory)
            .sslSocketFactory(tls.socketFactory, trust)
            .hostnameVerifier { host, _ -> host == address.text }
            .proxy(Proxy.NO_PROXY)
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
            .connectTimeout(timeoutMillis.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMillis.toLong(), TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMillis.toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .build()
        return OkHomeSocket(client, Request.Builder().url(url).build(), trust, timeoutMillis.toLong())
    }

    override fun openStream(address: LocalIpv4, port: Int, timeoutMillis: Int): HomeStream {
        val socket = connect(address, port, timeoutMillis)
        return object : HomeStream {
            override fun write(bytes: ByteArray) = socket.getOutputStream().run { write(bytes); flush() }
            override fun read(count: Int, timeoutMillis: Int): ByteArray? {
                val out = ByteArray(count)
                var at = 0
                val end = System.nanoTime() + timeoutMillis.coerceIn(100, 30_000) * 1_000_000L
                while (at < count) {
                    val left = (end - System.nanoTime()) / 1_000_000L
                    if (left <= 0) return null
                    socket.soTimeout = left.toInt().coerceAtLeast(1)
                    val read = try { socket.getInputStream().read(out, at, count - at) } catch (_: SocketTimeoutException) { return null }
                    if (read < 0) return null
                    at += read
                }
                return out
            }
            override fun close() = socket.close()
        }
    }

    override fun wake(packet: ByteArray, address: LocalIpv4) {
        val network = wlan()
        java.net.DatagramSocket().use { socket ->
            network.bindSocket(socket)
            socket.broadcast = true
            val targets = listOfNotNull(InetAddress.getByAddress(byteArrayOf(-1, -1, -1, -1)), directedBroadcast(network),
                InetAddress.getByAddress(address.bytes()))
            targets.distinct().forEach { target ->
                socket.send(DatagramPacket(packet, packet.size, InetSocketAddress(target, WakeOnLan.USUAL_PORT)))
            }
        }
    }

    override fun pause(millis: Long) = Thread.sleep(millis.coerceIn(0, 20_000))

    private fun connect(address: LocalIpv4, port: Int, timeoutMillis: Int): Socket {
        require(port in 1..65_535)
        val socket = wlan().socketFactory.createSocket()
        try {
            socket.connect(InetSocketAddress(InetAddress.getByAddress(address.bytes()), port), timeoutMillis.coerceIn(100, 30_000))
        } catch (error: IOException) {
            socket.close()
            throw error
        }
        return socket
    }

    /**
     * The WLAN the phone is in; the lane talks to the home network only through it. A VPN that runs over the WLAN
     * reports the WLAN's transport as well (Android adds the transports of a VPN's underlying networks to its
     * capabilities, `Vpn.applyUnderlyingCapabilities`), so Wi-Fi alone could pick the tunnel: the search, the wake-up
     * packet and the television connection would then go into the VPN instead of the home network.
     */
    @Suppress("DEPRECATION")
    private fun wlan(): Network {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return connectivity.allNetworks.firstOrNull { network ->
            connectivity.getNetworkCapabilities(network)?.let { capabilities ->
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } == true
        } ?: throw NoWlanException()
    }

    /** The broadcast address of the WLAN's IPv4 subnet, where the phone knows it. */
    private fun directedBroadcast(network: Network): InetAddress? {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val link = connectivity.getLinkProperties(network)?.linkAddresses?.firstOrNull { it.address is Inet4Address } ?: return null
        val prefix = link.prefixLength
        if (prefix !in 8..30) return null
        val bytes = link.address.address
        val value = bytes.fold(0) { acc, byte -> (acc shl 8) or (byte.toInt() and 0xFF) } or ((1 shl (32 - prefix)) - 1)
        return InetAddress.getByAddress(ByteArray(4) { (value ushr (24 - 8 * it)).toByte() })
    }

    /** OkHttp's WebSocket as a blocking queue for the work lane. */
    private class OkHomeSocket(private val client: OkHttpClient, request: Request, private val trust: HomeCertificatePin,
                               timeoutMillis: Long) : HomeSocket {
        private val inbox = LinkedBlockingQueue<HomeSocketEvent>(MAX_QUEUED)
        /** Characters of the texts waiting in [inbox]: a device that sends faster than the lane reads cannot fill the memory. */
        private val waiting = AtomicLong()
        private val opened = CountDownLatch(1)
        @Volatile private var failure: Throwable? = null
        private val socket: WebSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = opened.countDown()
            override fun onMessage(webSocket: WebSocket, text: String) {
                val size = text.length.toLong()
                if (size > MAX_TEXT) return
                if (waiting.addAndGet(size) > MAX_WAITING || !inbox.offer(HomeSocketEvent.Text(text))) waiting.addAndGet(-size)
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                inbox.offer(HomeSocketEvent.Closed("vom Gerät geschlossen ($code)"))
                webSocket.close(1000, null)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                failure = t
                opened.countDown()
                inbox.offer(HomeSocketEvent.Closed(t.javaClass.simpleName))
            }
        })

        init {
            val inTime = opened.await(timeoutMillis.coerceIn(100, 30_000), TimeUnit.MILLISECONDS)
            val broken = failure
            if (!inTime || broken != null) {
                shutdown()
                if (trust.mismatched) throw CertificateChangedException()
                throw (broken as? IOException) ?: IOException(if (inTime) "Verbindung abgelehnt" else "keine Antwort", broken)
            }
        }

        override val certificatePin: String? get() = trust.seen
        override fun send(text: String): Boolean = socket.send(text)
        override fun receive(timeoutMillis: Long): HomeSocketEvent {
            val event = inbox.poll(timeoutMillis.coerceIn(0, 120_000), TimeUnit.MILLISECONDS) ?: return HomeSocketEvent.Quiet
            if (event is HomeSocketEvent.Text) waiting.addAndGet(-event.text.length.toLong())
            return event
        }

        /** Closes after what was sent has left: OkHttp sends the close frame behind the queued messages. */
        override fun close() {
            socket.close(1000, null)
            val end = System.nanoTime() + CLOSE_WAIT_MILLIS * 1_000_000L
            while (socket.queueSize() > 0 && System.nanoTime() < end) Thread.sleep(25)
            shutdown()
        }

        private fun shutdown() {
            socket.cancel()
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    companion object {
        private const val MAX_ANSWERS = 128
        private const val MAX_QUEUED = 256
        /**
         * One text message from a device. An LG television sends its whole station list as one message, and real ones
         * reach several megabytes (openHAB's LG binding met 4 316 809 bytes on webOS 8 and raised its limit to 5 MB).
         * Not lower than what [LgWebOsMessages.reply] reads. OkHttp has read the message when it is checked here.
         */
        internal const val MAX_TEXT = 6_000_000
        /** All texts waiting for the work lane together. */
        private const val MAX_WAITING = 12_000_000L
        private const val CLOSE_WAIT_MILLIS = 2_000L
    }
}
