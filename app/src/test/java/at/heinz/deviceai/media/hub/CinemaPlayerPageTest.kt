package at.heinz.deviceai.media.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaPlayerPageTest {
    private val video = MediaReference.YouTubeVideo("AbCdEfGhI_-", 42)
    private val request = YouTubeEmbed.request(video, "org.example.app", autoplay = true)!!

    @Test fun thePageHoldsExactlyTheEmbeddedPlayerAndYouTubesApi() {
        val page = CinemaPlayerPage.html(request)
        assertEquals(1, Regex("<iframe\\b").findAll(page).count())
        assertTrue(page.contains("src=\"https://www.youtube.com/embed/AbCdEfGhI_-?enablejsapi=1&amp;origin=" +
            "https%3A%2F%2Forg.example.app&amp;autoplay=1&amp;start=42\""))
        assertTrue(page.contains("referrerpolicy=\"strict-origin-when-cross-origin\""))
        assertTrue(page.contains("<script src=\"https://www.youtube.com/iframe_api\"></script>"))
        // The only addresses in the page: the player, its API, and the page's own event address.
        val addresses = Regex("[a-z-]+://[^\\s\"'<)]+").findAll(page).map { it.value }.toList()
        assertTrue(addresses.toString(), addresses.all {
            it.startsWith("https://www.youtube.com/") || it.startsWith("${CinemaPlayerPage.SCHEME}://")
        })
        // Nothing lies over the player and the page talks to Android without a JavaScript interface.
        assertFalse(page.contains("Android."))
        assertFalse(page.contains("addJavascriptInterface"))
        assertEquals(2, Regex("<script\\b").findAll(page).count())
        assertTrue(page.contains("window.location.assign"))
    }

    @Test fun everyValueInThePageIsEscaped() {
        val hostile = YouTubeEmbed.Request("https://www.youtube.com/embed/x\"><script>alert(1)</script>&'", "https://org.example.app")
        val page = CinemaPlayerPage.html(hostile)
        assertFalse(page.contains("<script>alert(1)"))
        assertTrue(page.contains("x&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;&amp;&#39;"))
    }

    @Test fun readsOnlyItsOwnEventAddresses() {
        assertEquals(CinemaScreen.Event.PlayerReady, CinemaPlayerPage.event("continuum-cinema", "event", "/ready", "0"))
        assertEquals(CinemaScreen.Event.PlayerState(1), CinemaPlayerPage.event("continuum-cinema", "event", "/state", "1"))
        assertEquals(CinemaScreen.Event.PlayerState(-1), CinemaPlayerPage.event("continuum-cinema", "event", "/state", "-1"))
        assertEquals(CinemaScreen.Event.PlayerError(150), CinemaPlayerPage.event("continuum-cinema", "event", "/error", "150"))
        listOf(
            listOf("https", "event", "/ready", "0"), listOf("continuum-cinema", "evil", "/ready", "0"),
            listOf("continuum-cinema", "event", "/other", "0"), listOf("continuum-cinema", "event", "/state", "x"),
            listOf("continuum-cinema", "event", "/state", "12345678"), listOf("continuum-cinema", "event", "/state", null),
            listOf("continuum-cinema", "event", null, "1"), listOf(null, null, null, null),
            listOf("continuum-native", "action", "/state", "1")).forEach { (scheme, host, path, code) ->
            assertNull("$scheme $host $path $code", CinemaPlayerPage.event(scheme, host, path, code))
        }
    }
}
