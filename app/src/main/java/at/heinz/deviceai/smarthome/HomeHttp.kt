package at.heinz.deviceai.smarthome

import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.net.SocketTimeoutException

/** One HTTP answer of a device in the home network, already bounded. */
internal data class HomeHttpResponse(val status: Int, val headers: Map<String, String>, val body: String) {
    val ok: Boolean get() = status in 200..299
}

/**
 * A small HTTP/1.1 client over a raw socket for devices in the home network (board 030: the app keeps
 * `usesCleartextTraffic="false"` for the open internet; plain HTTP is spoken only here, only to the private addresses
 * of [LocalIpv4]). It never resolves a name, never follows a redirect (a 3xx is handed back as it is), sends no
 * credentials and logs nothing of what it sends. Every answer is untrusted: the status line, at most [MAX_HEADERS]
 * header lines of at most [MAX_LINE] bytes, a body of at most [MAX_BODY] bytes, a fixed deadline for the whole answer.
 */
internal object HomeHttp {
    const val MAX_BODY = 256 * 1024
    const val MAX_HEADERS = 64
    const val MAX_LINE = 8_192
    val METHODS = setOf("GET", "POST", "PUT")

    private val STATUS = Regex("HTTP/1\\.[01] ([1-5][0-9][0-9])(?: .{0,200})?")

    const val JSON = "application/json; charset=utf-8"

    /**
     * The request bytes. [host] is the `Host` field (`a.b.c.d:port`); [path] is checked to be a plain origin path.
     * [contentType] names the body (JSON unless a device asks for another, e.g. DIAL's plain text).
     */
    fun request(method: String, host: String, path: String, body: String? = null, contentType: String = JSON): ByteArray {
        require(method in METHODS) { "Method not allowed." }
        require(path.length in 1..1_024 && path[0] == '/' && path.all { it in '!'..'~' }) { "Not a plain path." }
        require(host.length in 1..64 && host.all { it in '0'..'9' || it == '.' || it == ':' || it in 'a'..'z' }) { "Not a host." }
        require(contentType.length in 1..100 && contentType.all { it in ' '..'~' }) { "Not a content type." }
        val content = body?.toByteArray(Charsets.UTF_8)
        require(content == null || content.size <= MAX_BODY) { "Body too large." }
        val head = StringBuilder()
            .append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            .append("Host: ").append(host).append("\r\n")
            .append("User-Agent: Continuum\r\n")
            .append("Accept: application/json, text/xml, */*\r\n")
            .append("Connection: close\r\n")
        if (content != null) head.append("Content-Type: ").append(contentType).append("\r\n")
        if (content != null || method != "GET") head.append("Content-Length: ").append(content?.size ?: 0).append("\r\n")
        head.append("\r\n")
        return head.toString().toByteArray(Charsets.US_ASCII) + (content ?: ByteArray(0))
    }

    /**
     * Sends one request on the connected [socket] and reads the answer before [timeoutMillis] ends. The socket is
     * closed afterwards in every case.
     */
    fun exchange(socket: Socket, method: String, host: String, path: String, body: String?, timeoutMillis: Int,
                 contentType: String = JSON): HomeHttpResponse =
        socket.use {
            val deadline = System.nanoTime() + timeoutMillis.coerceIn(100, 30_000) * 1_000_000L
            it.soTimeout = timeoutMillis.coerceIn(100, 30_000)
            it.getOutputStream().apply { write(request(method, host, path, body, contentType)); flush() }
            read(it.getInputStream()) {
                val left = (deadline - System.nanoTime()) / 1_000_000L
                if (left <= 0) throw SocketTimeoutException("Zeit abgelaufen")
                it.soTimeout = left.toInt().coerceAtLeast(1)
            }
        }

    /**
     * Reads one answer from [input]. [beforeRead] is called before every blocking read (it enforces the deadline).
     * Throws [IOException] for everything that is not a well-formed, bounded answer.
     */
    fun read(input: InputStream, beforeRead: () -> Unit = {}): HomeHttpResponse {
        val reader = Bounded(input, beforeRead)
        val status = STATUS.matchEntire(reader.line() ?: throw IOException("keine Antwort"))
            ?.groupValues?.get(1)?.toInt() ?: throw IOException("keine HTTP-Antwort")
        val headers = HashMap<String, String>()
        var count = 0
        while (true) {
            val line = reader.line() ?: throw IOException("Kopf unvollständig")
            if (line.isEmpty()) break
            if (++count > MAX_HEADERS) throw IOException("zu viele Kopfzeilen")
            val colon = line.indexOf(':')
            if (colon <= 0) throw IOException("Kopfzeile ohne Namen")
            val name = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            if (name.isEmpty() || name.any { it <= ' ' || it > '~' }) throw IOException("Kopfzeile unlesbar")
            // The same length or coding twice with different values is ambiguous; nothing is picked.
            val earlier = headers.put(name, value)
            if (earlier != null && earlier != value && (name == "content-length" || name == "transfer-encoding")) {
                throw IOException("widersprüchliche Kopfzeilen")
            }
        }
        val chunked = headers["transfer-encoding"]?.let {
            if (!it.equals("chunked", ignoreCase = true)) throw IOException("unbekannte Übertragung")
            true
        } ?: false
        val length = headers["content-length"]?.let {
            if (chunked) throw IOException("Länge und Stückelung zugleich")
            if (it.isEmpty() || it.length > 9 || it.any { c -> c !in '0'..'9' }) throw IOException("falsche Länge")
            it.toInt().also { n -> if (n > MAX_BODY) throw IOException("Antwort zu groß") }
        }
        val body = when {
            status in 100..199 || status == 204 || status == 304 -> ByteArray(0)
            chunked -> reader.chunked()
            length != null -> reader.exactly(length)
            else -> reader.untilEnd()
        }
        return HomeHttpResponse(status, headers, String(body, Charsets.UTF_8))
    }

    private class Bounded(private val input: InputStream, private val beforeRead: () -> Unit) {
        private val buffer = ByteArray(8_192)
        private var position = 0
        private var limit = 0
        private var total = 0

        private fun fill(): Boolean {
            if (position < limit) return true
            beforeRead()
            val read = input.read(buffer)
            if (read <= 0) return false
            position = 0
            limit = read
            return true
        }

        private fun next(): Int {
            if (!fill()) return -1
            total++
            if (total > MAX_BODY + MAX_HEADERS * MAX_LINE + MAX_LINE) throw IOException("Antwort zu groß")
            return buffer[position++].toInt() and 0xFF
        }

        /** One line ending in CRLF (or LF); null at the end of the stream before any byte. */
        fun line(): String? {
            val line = StringBuilder()
            while (true) {
                val value = next()
                if (value < 0) return if (line.isEmpty()) null else throw IOException("Zeile unvollständig")
                if (value == '\n'.code) return line.toString().removeSuffix("\r")
                if (line.length >= MAX_LINE) throw IOException("Zeile zu lang")
                if (value != '\r'.code && value != '\t'.code && (value < 0x20 || value == 0x7F)) throw IOException("Steuerzeichen")
                line.append(value.toChar())
            }
        }

        fun exactly(count: Int): ByteArray {
            val out = ByteArray(count)
            for (index in 0 until count) {
                val value = next()
                if (value < 0) throw IOException("Antwort kürzer als angekündigt")
                out[index] = value.toByte()
            }
            return out
        }

        fun untilEnd(): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            while (true) {
                val value = next()
                if (value < 0) return out.toByteArray()
                if (out.size() >= MAX_BODY) throw IOException("Antwort zu groß")
                out.write(value)
            }
        }

        fun chunked(): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            while (true) {
                val sizeLine = line() ?: throw IOException("Stück fehlt")
                val digits = sizeLine.substringBefore(';').trim()
                if (digits.isEmpty() || digits.length > 6 || digits.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
                    throw IOException("falsche Stückgröße")
                }
                val size = digits.toInt(16)
                if (size == 0) {
                    // Trailer lines, then the empty line; bounded like the header.
                    var trailers = 0
                    while (true) {
                        val trailer = line() ?: return out.toByteArray()
                        if (trailer.isEmpty()) return out.toByteArray()
                        if (++trailers > MAX_HEADERS) throw IOException("zu viele Kopfzeilen")
                    }
                }
                if (out.size() + size > MAX_BODY) throw IOException("Antwort zu groß")
                out.write(exactly(size))
                if (line() != "") throw IOException("Stück ohne Abschluss")
            }
        }
    }
}
