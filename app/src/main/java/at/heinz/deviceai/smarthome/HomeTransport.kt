package at.heinz.deviceai.smarthome

import java.io.Closeable
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

/** What arrives on a device's WebSocket. */
internal sealed interface HomeSocketEvent {
    data class Text(val text: String) : HomeSocketEvent
    /** Nothing arrived in the given time. */
    data object Quiet : HomeSocketEvent
    /** The device closed the connection or it broke; [reason] is shown in the work log, never interpreted. */
    data class Closed(val reason: String) : HomeSocketEvent
}

/** An open WebSocket to one device in the home network. */
internal interface HomeSocket : Closeable {
    /** The SHA-256 of the certificate the device presented on this connection (hex), null before it is known. */
    val certificatePin: String?
    fun send(text: String): Boolean
    fun receive(timeoutMillis: Long): HomeSocketEvent
}

/** An open TCP connection to one device in the home network. */
internal interface HomeStream : Closeable {
    fun write(bytes: ByteArray)
    /** Exactly [count] bytes, or null when the device closed the connection or [timeoutMillis] ran out. */
    fun read(count: Int, timeoutMillis: Int): ByteArray?
}

/** The certificate a device presented is not the one recorded at pairing. */
internal class CertificateChangedException : IOException("Zertifikat des Geräts hat sich geändert")

/** The phone is not in a WLAN right now. */
internal class NoWlanException : IOException("kein WLAN")

/**
 * Everything the home lane does in the network, behind one interface so that the lane's logic runs in JVM tests with
 * a scripted fake. Every call blocks and is made on the single work lane (OwnerAreaHost.runJob), never on the main
 * thread. Every address is a [LocalIpv4]: nothing here can reach the internet.
 */
internal interface HomeTransport {
    /** One SSDP search for [targets] in the WLAN; answers that arrive within [windowMillis]. */
    fun search(targets: List<String>, windowMillis: Long): List<SsdpAnswer>

    /**
     * One HTTP exchange with a device ([HomeHttp]); throws IOException when it does not answer. [body] is sent as
     * [contentType] (JSON when null).
     */
    fun http(address: LocalIpv4, port: Int, method: String, path: String, timeoutMillis: Int, body: String? = null,
             contentType: String? = null): HomeHttpResponse

    /**
     * Opens the WebSocket [url] to exactly [address]. TLS is accepted only for that address and only with the
     * certificate whose SHA-256 is [pin]; with [pin] null (first pairing) the presented certificate is recorded in
     * [HomeSocket.certificatePin]. Throws [CertificateChangedException] when the pin does not match.
     */
    fun openSocket(url: String, address: LocalIpv4, pin: String?, timeoutMillis: Int): HomeSocket

    fun openStream(address: LocalIpv4, port: Int, timeoutMillis: Int): HomeStream

    /** Sends a Wake-on-LAN [packet] as a broadcast in the WLAN and to [address]. */
    fun wake(packet: ByteArray, address: LocalIpv4)

    /** Waits on the work lane (between key presses, while a television wakes up). */
    fun pause(millis: Long)
}

/**
 * Trust for exactly one device's self-signed certificate (trust on first use, like LG's own SDK does it with
 * `setExpectedCertificate`): with [expected] null the first presented certificate is accepted and recorded; with a
 * recorded pin only the identical certificate is. Used for ONE connection to ONE address, never installed globally.
 */
internal class HomeCertificatePin(private val expected: String?) : X509TrustManager {
    @Volatile var seen: String? = null
        private set
    /** true once a certificate other than the recorded one was presented. */
    @Volatile var mismatched: Boolean = false
        private set

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("Kein Zertifikat")
        val pin = sha256(leaf.encoded)
        if (expected != null && !MessageDigest.isEqual(pin.toByteArray(), expected.toByteArray())) {
            mismatched = true
            throw CertificateException("Zertifikat des Geräts hat sich geändert")
        }
        seen = pin
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("Keine Client-Verbindung")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        private val PIN = Regex("[0-9a-f]{64}")
        fun valid(pin: String?): Boolean = pin != null && PIN.matches(pin)
        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
