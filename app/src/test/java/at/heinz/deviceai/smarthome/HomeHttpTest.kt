package at.heinz.deviceai.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** The home lane's small HTTP client against well-formed and hostile answers (board 030). */
class HomeHttpTest {
    private fun read(text: String) = HomeHttp.read(ByteArrayInputStream(text.toByteArray(Charsets.ISO_8859_1)))
    private fun fails(text: String) = runCatching { read(text) }.exceptionOrNull() is IOException

    @Test fun theRequestIsMinimalAndCarriesNoCredentials() {
        val get = String(HomeHttp.request("GET", "192.168.1.20:8001", "/api/v2/"), Charsets.US_ASCII)
        assertEquals("GET /api/v2/ HTTP/1.1\r\nHost: 192.168.1.20:8001\r\nUser-Agent: Continuum\r\n" +
            "Accept: application/json, text/xml, */*\r\nConnection: close\r\n\r\n", get)
        assertFalse(get.contains("Authorization", ignoreCase = true) || get.contains("Cookie", ignoreCase = true))
        val post = String(HomeHttp.request("POST", "192.168.1.20:8001", "/x", "{}"), Charsets.UTF_8)
        assertTrue(post.contains("Content-Length: 2\r\n") && post.endsWith("\r\n\r\n{}"))
        // Other methods, paths with spaces or line breaks, a host that is a name with odd characters: refused.
        listOf({ HomeHttp.request("DELETE", "192.168.1.20", "/") }, { HomeHttp.request("GET", "192.168.1.20", "/a b") },
            { HomeHttp.request("GET", "192.168.1.20", "/a\r\nX: y") }, { HomeHttp.request("GET", "192.168.1.20", "api") },
            { HomeHttp.request("GET", "evil.example/@", "/") }).forEach { assertTrue(runCatching(it).isFailure) }
    }

    @Test fun wellFormedAnswersAreRead() {
        val plain = read("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 11\r\n\r\n{\"a\":\"bc\"}x")
        assertEquals(200, plain.status)
        assertEquals("{\"a\":\"bc\"}x", plain.body)
        assertTrue(plain.ok)
        val chunked = read("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\nabcd\r\n3;x=y\r\nefg\r\n0\r\nTrailer: 1\r\n\r\n")
        assertEquals("abcdefg", chunked.body)
        assertEquals("bis zum Ende", read("HTTP/1.0 200 OK\r\n\r\nbis zum Ende").body)
        assertEquals("", read("HTTP/1.1 204 No Content\r\nContent-Length: 5\r\n\r\n").body)
        // A redirect is handed back as it is, never followed – also not to a public address.
        val redirect = read("HTTP/1.1 302 Found\r\nLocation: http://8.8.8.8/\r\nContent-Length: 0\r\n\r\n")
        assertEquals(302, redirect.status)
        assertFalse(redirect.ok)
        assertEquals("http://8.8.8.8/", redirect.headers["location"])
    }

    @Test fun hostileAnswersAreRefused() {
        assertTrue(fails(""))
        assertTrue(fails("SSH-2.0-OpenSSH\r\n\r\n"))
        assertTrue(fails("HTTP/1.1 200 OK\r\n" + "X-Many: 1\r\n".repeat(HomeHttp.MAX_HEADERS + 1) + "\r\n"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nX-Long: " + "a".repeat(HomeHttp.MAX_LINE + 1) + "\r\n\r\n"))
        // Endless header without an end.
        assertTrue(fails("HTTP/1.1 200 OK\r\nX: 1\r\n"))
        // Announced longer than sent, too large, not a number, contradictory, length and chunks at once.
        assertTrue(fails("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\nshort"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nContent-Length: ${HomeHttp.MAX_BODY + 1}\r\n\r\n"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nContent-Length: -1\r\n\r\n"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nab"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nContent-Length: 4\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nTransfer-Encoding: gzip\r\n\r\nxx"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\nab\r\n0\r\n\r\n"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\nabcdEXTRA\r\n0\r\n\r\n"))
        assertTrue(fails("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nFFFFFF\r\n"))
        // Control characters in the header, a header line without a name.
        assertTrue(fails("HTTP/1.1 200 OK\r\nX: a\u0000b\r\n\r\n"))
        assertTrue(fails("HTTP/1.1 200 OK\r\n: nameless\r\n\r\n"))
        // A body without length that never ends is cut at the limit.
        val endless = object : InputStream() { override fun read(): Int = 'a'.code }
        val head = ByteArrayInputStream("HTTP/1.1 200 OK\r\n\r\n".toByteArray())
        val stream = java.io.SequenceInputStream(head, endless)
        assertTrue(runCatching { HomeHttp.read(stream) }.exceptionOrNull() is IOException)
    }

    @Test fun oneExchangeOverALocalSocketEndsByTheDeadline() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val served = thread {
                server.accept().use { peer ->
                    val request = peer.getInputStream().bufferedReader().readLine()
                    val body = "{\"seen\":\"$request\"}"
                    peer.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                    peer.getOutputStream().flush()
                }
            }
            val socket = Socket(InetAddress.getLoopbackAddress(), server.localPort)
            val answer = HomeHttp.exchange(socket, "GET", "192.168.1.20:8001", "/api/v2/", null, 2_000)
            served.join(2_000)
            assertEquals("{\"seen\":\"GET /api/v2/ HTTP/1.1\"}", answer.body)
            assertTrue(socket.isClosed)
        }
        // A device that accepts and then says nothing does not hold the work lane beyond the deadline.
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val silent = thread { runCatching { server.accept().use { Thread.sleep(3_000) } } }
            val started = System.nanoTime()
            val result = runCatching {
                HomeHttp.exchange(Socket(InetAddress.getLoopbackAddress(), server.localPort), "GET", "192.168.1.20:8001", "/", null, 300)
            }
            assertTrue(result.exceptionOrNull() is IOException)
            assertTrue((System.nanoTime() - started) / 1_000_000L < 2_500)
            silent.interrupt()
        }
    }
}
