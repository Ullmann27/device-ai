package at.heinz.deviceai.media.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaReferenceTest {
    private val id = "AbCdEfGhI_-"
    private val channel = "UC" + "a1B2c3D4e5F6g7H8i9J0_-"
    private val spotify = "6rqhFgbbKwnb9MLmUQDhG6"
    private fun video(link: String) = MediaReferences.parse(link) as? MediaReference.YouTubeVideo

    @Test fun identifiersHaveExactlyTheServicesForms() {
        assertTrue(MediaIds.isYouTubeVideoId(id))
        // The IFrame API names both failures: not 11 characters, or characters such as "!" and "*".
        listOf("", "AbCdEfGhI_", "AbCdEfGhI_-x", "AbCdEfGhI!*", "AbCdEfGhI_ ", "AbCdEfGhI_\n", "ÄbCdEfGhI_-").forEach {
            assertFalse(it, MediaIds.isYouTubeVideoId(it))
        }
        assertEquals(24, channel.length)
        assertTrue(MediaIds.isYouTubeChannelId(channel))
        listOf(channel.drop(1), "XX" + channel.drop(2), channel + "a", channel.dropLast(1), "uc" + channel.drop(2)).forEach {
            assertFalse(it, MediaIds.isYouTubeChannelId(it))
        }
        assertTrue(MediaIds.isSpotifyId(spotify))
        listOf(spotify.dropLast(1), spotify + "a", spotify.dropLast(1) + "_", spotify.dropLast(1) + "-").forEach {
            assertFalse(it, MediaIds.isSpotifyId(it))
        }
        assertTrue(MediaIds.isNetflixTitleId("80057281"))
        listOf("", "0", "080057281", "8005728a", "1234567890123", "-1", "１２３").forEach { assertFalse(it, MediaIds.isNetflixTitleId(it)) }
    }

    @Test fun handlesFollowTheNamingGuidelines() {
        listOf("abc", "GoogleDevelopers", "a.b-c_d", "a·b·c", "x".repeat(30), "日", "한국", "müller").forEach {
            assertTrue(it, MediaIds.isYouTubeHandle(it))
        }
        // Too short for Latin letters, too long, a mark at an edge, a character that is no letter, digit or mark.
        listOf("", "ab", "x".repeat(31), ".abc", "abc.", "_abc", "abc-", "a b", "a/b", "a@b", "abc\u0000", "a\u200Bbc", "🙂🙂🙂").forEach {
            assertFalse(it, MediaIds.isYouTubeHandle(it))
        }
    }

    @Test fun referencesCannotHoldAnythingButAnIdentifier() {
        assertThrows(IllegalArgumentException::class.java) { MediaReference.YouTubeVideo("bad") }
        assertThrows(IllegalArgumentException::class.java) { MediaReference.YouTubeVideo("$id&autoplay=1") }
        assertThrows(IllegalArgumentException::class.java) { MediaReference.YouTubeVideo(id, startSeconds = -1) }
        assertThrows(IllegalArgumentException::class.java) { MediaReference.YouTubeVideo(id, MediaIds.MAX_START_SECONDS + 1) }
        assertThrows(IllegalArgumentException::class.java) { MediaReference.YouTubeChannel("UCshort") }
        assertThrows(IllegalArgumentException::class.java) { MediaReference.YouTubeHandle("a/b") }
        assertThrows(IllegalArgumentException::class.java) { MediaReference.SpotifyItem(SpotifyKind.TRACK, "../../x") }
        assertThrows(IllegalArgumentException::class.java) { MediaReference.NetflixTitle("1 OR 1=1") }
        assertEquals(MediaService.YOUTUBE, MediaReference.YouTubeVideo(id).service)
        assertEquals(MediaService.SPOTIFY, MediaReference.SpotifyItem(SpotifyKind.ALBUM, spotify).service)
        assertEquals(MediaService.NETFLIX, MediaReference.NetflixTitle("1").service)
    }

    @Test fun readsTheYouTubeVideoAddresses() {
        assertEquals(MediaReference.YouTubeVideo(id), video("https://www.youtube.com/watch?v=$id"))
        assertEquals(MediaReference.YouTubeVideo(id), video("  https://youtube.com/watch?v=$id&list=PLx&index=2  "))
        assertEquals(MediaReference.YouTubeVideo(id), video("https://m.youtube.com/watch?feature=share&v=$id"))
        assertEquals(MediaReference.YouTubeVideo(id), video("https://music.youtube.com/watch?v=$id"))
        assertEquals(MediaReference.YouTubeVideo(id), video("https://youtu.be/$id"))
        assertEquals(MediaReference.YouTubeVideo(id), video("https://www.youtube.com/embed/$id"))
        assertEquals(MediaReference.YouTubeVideo(id), video("https://www.youtube.com/live/$id?si=abc"))
        assertEquals(MediaReference.YouTubeVideo(id), video("https://www.youtube-nocookie.com/embed/$id"))
        assertEquals(MediaReference.YouTubeVideo(id, short = true), video("https://www.youtube.com/shorts/$id"))
        // The documented feed format carries an http address; it is read, and every address built later is https.
        assertEquals(MediaReference.YouTubeVideo(id), video("http://www.youtube.com/watch?v=$id"))
        assertEquals(MediaReference.YouTubeVideo(id), video("HTTPS://WWW.YOUTUBE.COM/watch?v=$id"))
        assertEquals(MediaReference.YouTubeVideo(id), video("https://www.youtube.com:443/watch?v=$id#t=5"))
    }

    @Test fun readsTheStartTimeOrStartsAtTheBeginning() {
        assertEquals(90, video("https://youtu.be/$id?t=90")!!.startSeconds)
        assertEquals(90, video("https://youtu.be/$id?t=90s")!!.startSeconds)
        assertEquals(90, video("https://youtu.be/$id?t=1m30s")!!.startSeconds)
        assertEquals(3_723, video("https://www.youtube.com/watch?v=$id&t=1h2m3s")!!.startSeconds)
        assertEquals(15, video("https://www.youtube.com/embed/$id?start=15")!!.startSeconds)
        assertEquals(MediaIds.MAX_START_SECONDS, video("https://youtu.be/$id?t=${MediaIds.MAX_START_SECONDS}")!!.startSeconds)
        listOf("t=${MediaIds.MAX_START_SECONDS + 1}", "t=99999999999999999999", "t=-5", "t=abc", "t=1.5", "t=", "t=30m1h", "t=%31%30x",
            "t=99h99m99999s").forEach { assertEquals(it, 0, video("https://youtu.be/$id?$it")!!.startSeconds) }
        assertEquals(10, video("https://youtu.be/$id?t=%31%30")!!.startSeconds)
        // The first value of a name counts.
        assertEquals(7, video("https://youtu.be/$id?t=7&t=9")!!.startSeconds)
    }

    @Test fun refusesEverythingThatIsNotExactlyAKnownAddress() {
        val refused = listOf(
            "", " ", id, "www.youtube.com/watch?v=$id", "//www.youtube.com/watch?v=$id",
            "https://www.youtube.com/watch", "https://www.youtube.com/watch?v=", "https://www.youtube.com/watch?v=short",
            "https://www.youtube.com/watch?v=$id%00", "https://www.youtube.com/watch?v=%ZZ", "https://www.youtube.com/watch?v=$id%",
            "https://www.youtube.com/watch?x=$id", "https://www.youtube.com/watch/$id", "https://www.youtube.com/v/$id",
            "https://www.youtube.com/embed/$id/extra", "https://www.youtube.com/embed/", "https://www.youtube.com/",
            "https://youtu.be/", "https://youtu.be/$id/x", "https://www.youtube-nocookie.com/watch?v=$id",
            // Other hosts, look-alikes, user information, foreign ports, other schemes.
            "https://evil.example/watch?v=$id", "https://www.youtube.com.evil.example/watch?v=$id",
            "https://evilyoutube.com/watch?v=$id", "https://www.youtube.com@evil.example/watch?v=$id",
            "https://user:pw@www.youtube.com/watch?v=$id", "https://www.youtube.com:8443/watch?v=$id",
            "http://www.youtube.com:443/watch?v=$id", "https://www.youtube.com%2Eevil.example/watch?v=$id",
            "ftp://www.youtube.com/watch?v=$id", "javascript:alert(1)", "intent://www.youtube.com/watch?v=$id#Intent;end",
            "vnd.youtube:$id", "file:///sdcard/watch?v=$id", "data:text/html,<script>1</script>",
            "https://www.youtube.com/watch?v=$id\nhttps://evil.example/", "https://www.youtube.com/watch?v=$id other",
            "https://www.youtube.com/watch?v=$id\u0000", "https://www.youtube.com/wa tch?v=$id",
            "https://www.youtübe.com/watch?v=$id", "https://[::1]/watch?v=$id", "https://127.0.0.1/watch?v=$id")
        refused.forEach { assertNull(it, MediaReferences.parse(it)) }
        // White space around a pasted link is not part of it.
        assertEquals(MediaReference.YouTubeVideo(id), video("\n https://www.youtube.com/watch?v=$id\n"))
        // The first "v" counts; a second one cannot replace it.
        assertEquals(MediaReference.YouTubeVideo(id), video("https://www.youtube.com/watch?v=$id&v=XXXXXXXXXXX"))
        assertNull(MediaReferences.parse("https://www.youtube.com/watch?v=bad&v=$id"))
    }

    @Test fun refusesOversizedInput() {
        val long = "https://www.youtube.com/watch?v=$id&x=" + "a".repeat(MediaReferences.MAX_LINK)
        assertNull(MediaReferences.parse(long))
        assertNull(MediaReferences.parse("https://www.youtube.com/" + "a/".repeat(20) + "watch?v=$id"))
        // More parameters than are looked at: the id behind the limit is not found.
        val many = "https://www.youtube.com/watch?" + (1..40).joinToString("&") { "p$it=1" } + "&v=$id"
        assertNull(MediaReferences.parse(many))
        assertNull(MediaReferences.parse("a".repeat(1_000_000)))
    }

    @Test fun readsChannelsAndHandles() {
        assertEquals(MediaReference.YouTubeChannel(channel), MediaReferences.parse("https://www.youtube.com/channel/$channel"))
        assertEquals(MediaReference.YouTubeChannel(channel), MediaReferences.parse("https://www.youtube.com/channel/$channel/videos"))
        assertNull(MediaReferences.parse("https://www.youtube.com/channel/${channel.dropLast(1)}"))
        assertNull(MediaReferences.parse("https://www.youtube.com/channel/$channel/a/b"))
        assertEquals(MediaReference.YouTubeHandle("GoogleDevelopers"), MediaReferences.parse("https://www.youtube.com/@GoogleDevelopers"))
        assertEquals(MediaReference.YouTubeHandle("a.b-c_d"), MediaReferences.parse("https://www.youtube.com/@a.b-c_d/videos"))
        assertEquals(MediaReference.YouTubeHandle("日"), MediaReferences.parse("https://www.youtube.com/@%E6%97%A5"))
        listOf("@ab", "@", "@.abc", "@a%2Fb", "@a%00b", "@%E6%97", "@${"x".repeat(31)}", "@abc/videos/more").forEach {
            assertNull(it, MediaReferences.parse("https://www.youtube.com/$it"))
        }
    }

    @Test fun readsSpotifyAddressesAndUris() {
        val track = MediaReference.SpotifyItem(SpotifyKind.TRACK, spotify)
        assertEquals(track, MediaReferences.parse("spotify:track:$spotify"))
        assertEquals(track, MediaReferences.parse("https://open.spotify.com/track/$spotify"))
        assertEquals(track, MediaReferences.parse("https://open.spotify.com/track/$spotify?si=0123456789abcdef&utm_source=copy"))
        assertEquals(track, MediaReferences.parse("https://open.spotify.com/intl-de/track/$spotify"))
        assertEquals(MediaReference.SpotifyItem(SpotifyKind.ALBUM, spotify), MediaReferences.parse("https://open.spotify.com/album/$spotify"))
        assertEquals(MediaReference.SpotifyItem(SpotifyKind.ARTIST, spotify), MediaReferences.parse("spotify:artist:$spotify"))
        assertEquals(MediaReference.SpotifyItem(SpotifyKind.PLAYLIST, spotify), MediaReferences.parse("spotify:playlist:$spotify"))
        listOf("spotify:user:wizzler", "spotify:track:short", "spotify:track:$spotify:extra", "SPOTIFY:track:$spotify",
            "spotify:track:${spotify.dropLast(1)}_", "https://open.spotify.com/track/", "https://open.spotify.com/user/$spotify",
            "https://open.spotify.com/track/$spotify/extra", "https://open.spotify.com/xx/track/$spotify",
            "https://open.spotify.com/track/../album/$spotify", "https://spotify.com/track/$spotify",
            "https://open.spotify.com.evil.example/track/$spotify", "https://open.spotify.com/search/queen").forEach {
            assertNull(it, MediaReferences.parse(it))
        }
    }

    @Test fun readsNetflixTitles() {
        val title = MediaReference.NetflixTitle("80057281")
        assertEquals(title, MediaReferences.parse("https://www.netflix.com/title/80057281"))
        assertEquals(title, MediaReferences.parse("https://www.netflix.com/watch/80057281?trackId=14170286"))
        assertEquals(title, MediaReferences.parse("https://www.netflix.com/at-en/title/80057281"))
        assertEquals(title, MediaReferences.parse("https://netflix.com/de/title/80057281"))
        listOf("https://www.netflix.com/title/0123", "https://www.netflix.com/title/abc", "https://www.netflix.com/title/1234567890123",
            "https://www.netflix.com/title/80057281/x", "https://www.netflix.com/browse", "https://www.netflix.com/search?q=x",
            "https://www.netflix.com/ATEN/title/80057281", "https://help.netflix.com/title/80057281",
            "nflx://www.netflix.com/title/80057281").forEach { assertNull(it, MediaReferences.parse(it)) }
    }

    @Test fun percentDecodingIsStrict() {
        assertEquals("a b", MediaReferences.decode("a%20b"))
        assertEquals("ä", MediaReferences.decode("%C3%A4"))
        assertEquals("plain", MediaReferences.decode("plain"))
        listOf("%", "%4", "%G0", "%E4", "%C3", "%C3%28", "%F8%80%80%80", "ä%20").forEach { assertNull(it, MediaReferences.decode(it)) }
    }
}
