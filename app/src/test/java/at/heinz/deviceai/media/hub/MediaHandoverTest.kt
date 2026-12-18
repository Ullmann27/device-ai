package at.heinz.deviceai.media.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaHandoverTest {
    private val id = "AbCdEfGhI_-"
    private val spotify = "6rqhFgbbKwnb9MLmUQDhG6"
    private val own = "org.example.app"
    /** Only these characters may follow a parameter name in an address built from the owner's words. */
    private val encodedOnly = Regex("[A-Za-z0-9._~%-]*")

    @Suppress("DEPRECATION")
    @Test fun namesAreAndroidsOwnConstants() {
        assertEquals(android.content.Intent.ACTION_VIEW, MediaHandover.ACTION_VIEW)
        assertEquals(android.content.Intent.EXTRA_REFERRER, MediaHandover.EXTRA_REFERRER)
        assertEquals(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH, MediaHandover.ACTION_PLAY_FROM_SEARCH)
        assertEquals(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, MediaHandover.EXTRA_FOCUS)
        assertEquals(android.provider.MediaStore.EXTRA_MEDIA_ARTIST, MediaHandover.EXTRA_ARTIST)
        assertEquals(android.provider.MediaStore.EXTRA_MEDIA_ALBUM, MediaHandover.EXTRA_ALBUM)
        assertEquals(android.provider.MediaStore.EXTRA_MEDIA_TITLE, MediaHandover.EXTRA_TITLE)
        assertEquals(android.provider.MediaStore.EXTRA_MEDIA_PLAYLIST, MediaHandover.EXTRA_PLAYLIST)
        assertEquals(android.app.SearchManager.QUERY, MediaHandover.EXTRA_QUERY)
        assertEquals(android.provider.MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE, MediaHandover.FOCUS_ARTIST)
        assertEquals(android.provider.MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE, MediaHandover.FOCUS_ALBUM)
        assertEquals(android.provider.MediaStore.Audio.Media.ENTRY_CONTENT_TYPE, MediaHandover.FOCUS_TITLE)
        assertEquals(android.provider.MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE, MediaHandover.FOCUS_PLAYLIST)
        assertEquals(android.view.KeyEvent.KEYCODE_MEDIA_PLAY, MediaWish.Command.PLAY.keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, MediaWish.Command.PAUSE.keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_MEDIA_NEXT, MediaWish.Command.NEXT.keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS, MediaWish.Command.PREVIOUS.keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_MEDIA_STOP, MediaWish.Command.STOP.keyCode)
        assertEquals(android.content.Intent.ACTION_MAIN, MediaHandover.ACTION_MAIN)
    }

    @Test fun servicesCarryTheAppsNamedByTheirAssetLinks() {
        assertEquals("com.google.android.youtube", MediaService.YOUTUBE.packageName)
        assertEquals("com.spotify.music", MediaService.SPOTIFY.packageName)
        assertEquals("com.netflix.mediaclient", MediaService.NETFLIX.packageName)
        assertEquals("com.google.android.apps.youtube.music", MediaService.YOUTUBE_MUSIC.packageName)
        assertEquals("at.orf.android.oe3", RadioStation.OE3.appPackage)
        assertTrue(MediaText.isAppId(RadioStation.OE3.appPackage))
        MediaService.entries.forEach { assertTrue(it.packageName, MediaText.isAppId(it.packageName)) }
    }

    @Test fun opensAVideoInTheAppFirstAndInAnyAppSecond() {
        val launches = MediaHandover.open(MediaReference.YouTubeVideo(id))
        assertEquals(2, launches.size)
        assertEquals(MediaLaunch(MediaService.YOUTUBE, MediaHandover.ACTION_VIEW, "https://www.youtube.com/watch?v=$id",
            "com.google.android.youtube", emptyMap(), MediaBasis.APP_LINK, "Das Video in YouTube öffnen"), launches[0])
        assertEquals(launches[0].copy(packageName = ""), launches[1])
        assertEquals("https://www.youtube.com/watch?v=$id&t=90s", MediaHandover.open(MediaReference.YouTubeVideo(id, 90))[0].uri)
        // A Shorts video opens by the same address.
        assertEquals("https://www.youtube.com/watch?v=$id", MediaHandover.open(MediaReference.YouTubeVideo(id, short = true))[0].uri)
    }

    @Test fun opensChannelsAndHandles() {
        val channel = "UC" + "a1B2c3D4e5F6g7H8i9J0_-"
        val byId = MediaHandover.open(MediaReference.YouTubeChannel(channel))
        assertEquals("https://www.youtube.com/channel/$channel", byId[0].uri)
        assertEquals(MediaBasis.APP_LINK, byId[0].basis)
        val byHandle = MediaHandover.open(MediaReference.YouTubeHandle("müller.tv"))
        assertEquals("https://www.youtube.com/@m%C3%BCller.tv", byHandle[0].uri)
        assertEquals(MediaBasis.UNCONFIRMED, byHandle[0].basis)
        assertEquals("Den Kanal @müller.tv in YouTube öffnen", byHandle[0].summary)
    }

    @Test fun opensSpotifyContentAsTheContentLinkingGuideDescribes() {
        val item = MediaReference.SpotifyItem(SpotifyKind.ALBUM, spotify)
        val launches = MediaHandover.open(item, own)
        assertEquals(2, launches.size)
        assertEquals("https://open.spotify.com/album/$spotify?utm_campaign=$own", launches[0].uri)
        assertEquals("com.spotify.music", launches[0].packageName)
        assertEquals(mapOf(MediaHandover.EXTRA_REFERRER to "android-app://$own"), launches[0].extras)
        assertEquals(MediaBasis.DOCUMENTED, launches[0].basis)
        assertEquals("", launches[1].packageName)
        assertTrue(launches[1].extras.isEmpty())
        // Without this app's id, and with anything that is not an application id, nothing about this app is sent.
        listOf("", "evil app", "a&b=c", "single", "org.example.app?x=1", "org..app", "1org.example", "org.1example").forEach { bad ->
            val plain = MediaHandover.open(item, bad)
            assertEquals(bad, "https://open.spotify.com/album/$spotify", plain[0].uri)
            assertTrue(bad, plain[0].extras.isEmpty())
        }
    }

    @Test fun opensANetflixTitleByItsWebAddress() {
        val launches = MediaHandover.open(MediaReference.NetflixTitle("80057281"))
        assertEquals("https://www.netflix.com/title/80057281", launches[0].uri)
        assertEquals("com.netflix.mediaclient", launches[0].packageName)
        assertEquals(MediaBasis.APP_LINK, launches[0].basis)
        assertEquals("", launches[1].packageName)
    }

    @Test fun searchAddressesCarryTheOwnersWordsOnlyEncoded() {
        val youTube = MediaHandover.search(MediaService.YOUTUBE, "Käse & Wein / 100%")
        assertEquals("https://www.youtube.com/results?search_query=K%C3%A4se%20%26%20Wein%20%2F%20100%25", youTube[0].uri)
        assertEquals("In YouTube nach „Käse & Wein / 100%“ suchen", youTube[0].summary)
        assertEquals(MediaBasis.UNCONFIRMED, youTube[0].basis)
        assertEquals("https://open.spotify.com/search/Bohemian%20Rhapsody", MediaHandover.search(MediaService.SPOTIFY, "Bohemian Rhapsody")[0].uri)
        assertEquals("https://www.netflix.com/search?q=Stranger%20Things", MediaHandover.search(MediaService.NETFLIX, "Stranger Things")[0].uri)
        val hostile = listOf("x&v=AbCdEfGhI_-#frag?y=1", "a/../../b", "x\r\nHost: evil.example", "\"><script>alert(1)</script>",
            "x y\tz\u0000\u0007", "%00%0d%0a", "a+b=c;d", "🙂 Musik", "\uD83D ohne Partner", "x\u202Eevil\u200B", "日本語 の 歌")
        for (query in hostile) for (service in MediaService.entries) {
            val launch = MediaHandover.search(service, query)[0]
            val tail = launch.uri.substringAfter(if (service == MediaService.SPOTIFY) "/search/" else "=")
            assertTrue("$service $query -> ${launch.uri}", encodedOnly.matches(tail))
            assertTrue(launch.uri, launch.uri.all { it.code in 0x21..0x7E })
            assertFalse(launch.summary, launch.summary.any { it == '[' || it == ']' || it == '|' || it.isISOControl() })
        }
        assertEquals("https://www.youtube.com/results?search_query=%F0%9F%99%82%20Musik", MediaHandover.search(MediaService.YOUTUBE, "🙂 Musik")[0].uri)
        // A lone surrogate, a direction override and a zero-width character are dropped, not sent.
        assertEquals("https://www.youtube.com/results?search_query=ohne%20Partner", MediaHandover.search(MediaService.YOUTUBE, "\uD83D ohne Partner")[0].uri)
        assertEquals("https://www.youtube.com/results?search_query=xevil", MediaHandover.search(MediaService.YOUTUBE, "x\u202Eevil\u200B")[0].uri)
    }

    @Test fun searchRefusesEmptyAndBoundsOversizedWords() {
        listOf("", "   ", "...", "?!", "\u0000\u0001", "[[ ]] |").forEach { assertTrue(it, MediaHandover.search(MediaService.YOUTUBE, it).isEmpty()) }
        listOf("", "---").forEach { assertTrue(it, MediaHandover.play(MediaService.SPOTIFY, it).isEmpty()) }
        val long = MediaHandover.search(MediaService.YOUTUBE, "wort ".repeat(100_000))[0]
        assertTrue(long.uri.length <= "https://www.youtube.com/results?search_query=".length + MediaHandover.MAX_QUERY * 3)
        assertTrue(long.summary.length <= MediaHandover.MAX_QUERY + 40)
        val emoji = MediaHandover.search(MediaService.YOUTUBE, "🙂".repeat(5_000))
        assertTrue(emoji.isEmpty()) // nothing to search for: no letter and no digit
        val cut = MediaText.plain("a".repeat(119) + "🙂" + "b", 120)
        assertEquals("a".repeat(119), cut) // a pair is never cut in half
    }

    @Test fun playUsesTheCommonIntentForMusic() {
        val any = MediaHandover.play(null, "Queen", MediaHandover.MusicFocus.ARTIST)
        assertEquals(1, any.size)
        assertEquals(MediaLaunch(null, MediaHandover.ACTION_PLAY_FROM_SEARCH, "", "", linkedMapOf(
            MediaHandover.EXTRA_FOCUS to "vnd.android.cursor.item/artist", MediaHandover.EXTRA_ARTIST to "Queen",
            MediaHandover.EXTRA_QUERY to "Queen"), MediaBasis.DOCUMENTED, "„Queen“ in der Musik-App des Handys abspielen"), any[0])
        val unstructured = MediaHandover.play(null, "Bohemian Rhapsody Queen")[0]
        assertEquals(mapOf(MediaHandover.EXTRA_FOCUS to "vnd.android.cursor.item/*", MediaHandover.EXTRA_QUERY to "Bohemian Rhapsody Queen"),
            unstructured.extras)
        assertEquals("A Night at the Opera", MediaHandover.play(null, "A Night at the Opera", MediaHandover.MusicFocus.ALBUM)[0].extras[MediaHandover.EXTRA_ALBUM])
        assertEquals("Radio Ga Ga", MediaHandover.play(null, "Radio Ga Ga", MediaHandover.MusicFocus.TITLE)[0].extras[MediaHandover.EXTRA_TITLE])
        assertEquals("Laufen", MediaHandover.play(null, "Laufen", MediaHandover.MusicFocus.PLAYLIST)[0].extras[MediaHandover.EXTRA_PLAYLIST])
        MediaHandover.MusicFocus.entries.forEach { focus ->
            // The query is always there, as the guide requires for apps that do not know search modes.
            assertEquals("x1", MediaHandover.play(null, "x1", focus)[0].extras[MediaHandover.EXTRA_QUERY])
        }
    }

    @Test fun playAtAServiceIsHonestAboutWhatIsConfirmed() {
        val spotifyPlay = MediaHandover.play(MediaService.SPOTIFY, "Queen")
        assertEquals(3, spotifyPlay.size)
        assertEquals(MediaHandover.ACTION_PLAY_FROM_SEARCH, spotifyPlay[0].action)
        assertEquals("com.spotify.music", spotifyPlay[0].packageName)
        assertEquals(MediaBasis.UNCONFIRMED, spotifyPlay[0].basis)
        assertEquals("„Queen“ in Spotify abspielen", spotifyPlay[0].summary)
        assertEquals("https://open.spotify.com/search/Queen", spotifyPlay[1].uri)
        // The video services get no music intent.
        for (service in listOf(MediaService.YOUTUBE, MediaService.NETFLIX)) {
            val launches = MediaHandover.play(service, "Stranger Things")
            assertTrue(launches.isNotEmpty())
            assertTrue(launches.all { it.action == MediaHandover.ACTION_VIEW })
        }
    }

    @Test fun youTubeMusicPlaysLikeSpotifyAndSearchesOnItsOwnSite() {
        val search = MediaHandover.search(MediaService.YOUTUBE_MUSIC, "Radio Ga Ga")
        assertEquals("https://music.youtube.com/search?q=Radio%20Ga%20Ga", search[0].uri)
        assertEquals("com.google.android.apps.youtube.music", search[0].packageName)
        assertEquals("", search[1].packageName)
        val play = MediaHandover.play(MediaService.YOUTUBE_MUSIC, "Queen")
        assertEquals(3, play.size)
        assertEquals(MediaHandover.ACTION_PLAY_FROM_SEARCH, play[0].action)
        assertEquals("com.google.android.apps.youtube.music", play[0].packageName)
        assertEquals(MediaBasis.UNCONFIRMED, play[0].basis)
        assertEquals("„Queen“ in YouTube Music abspielen", play[0].summary)
        assertEquals("https://music.youtube.com/search?q=Queen", play[1].uri)
    }

    @Test fun theRadioIsItsOwnAppOrItsOwnWebsiteAndNoStreamAddress() {
        val launches = MediaHandover.radio(RadioStation.OE3)
        assertEquals(2, launches.size)
        assertEquals(MediaHandover.ACTION_MAIN, launches[0].action)
        assertEquals("", launches[0].uri)
        assertEquals("at.orf.android.oe3", launches[0].packageName)
        assertEquals("Die Ö3-App öffnen", launches[0].summary)
        assertEquals(MediaHandover.ACTION_VIEW, launches[1].action)
        assertEquals("https://oe3.orf.at/", launches[1].uri)
        assertEquals("", launches[1].packageName)
        assertEquals("oe3.orf.at öffnen", launches[1].summary)
        // Nothing of it is a stream: no audio address, no extras for a player.
        launches.forEach { launch ->
            assertTrue(launch.extras.isEmpty())
            assertFalse(launch.uri, Regex("\\.(?:mp3|aac|m3u8?|pls)|shoutcast|icecast", RegexOption.IGNORE_CASE).containsMatchIn(launch.uri))
        }
    }

    @Test fun everyLaunchIsAnHttpsAddressOrADatalessIntent() {
        val all = MediaHandover.open(MediaReference.YouTubeVideo(id)) + MediaHandover.open(MediaReference.NetflixTitle("1")) +
            MediaHandover.open(MediaReference.SpotifyItem(SpotifyKind.TRACK, spotify), own) +
            MediaService.entries.flatMap { MediaHandover.search(it, "x y") + MediaHandover.play(it, "x y") } + MediaHandover.play(null, "x y") +
            MediaHandover.radio(RadioStation.OE3)
        assertTrue(all.size >= 15)
        all.forEach { launch ->
            when (launch.action) {
                MediaHandover.ACTION_VIEW -> assertTrue(launch.uri, launch.uri.startsWith("https://"))
                MediaHandover.ACTION_PLAY_FROM_SEARCH, MediaHandover.ACTION_MAIN -> assertEquals("", launch.uri)
                else -> throw AssertionError(launch.action)
            }
            assertTrue(launch.packageName.isEmpty() || launch.packageName == launch.service?.packageName ||
                (launch.action == MediaHandover.ACTION_MAIN && RadioStation.entries.any { it.appPackage == launch.packageName }))
            assertTrue(launch.summary.isNotBlank())
        }
    }

    @Test fun embeddedPlayerCarriesTheRequiredIdentification() {
        val request = YouTubeEmbed.request(MediaReference.YouTubeVideo(id), own, autoplay = false)!!
        assertEquals("https://www.youtube.com/embed/$id?enablejsapi=1&origin=https%3A%2F%2Forg.example.app", request.url)
        assertEquals("https://org.example.app", request.referer)
        val started = YouTubeEmbed.request(MediaReference.YouTubeVideo(id, 42), "Org.Example.APP", autoplay = true)!!
        assertEquals("https://www.youtube.com/embed/$id?enablejsapi=1&origin=https%3A%2F%2Forg.example.app&autoplay=1&start=42", started.url)
        assertEquals("https://org.example.app", started.referer)
        listOf("", "single", "org.example.app/evil", "org.example.app\r\nX: y", "https://org.example.app", "org example app",
            "a".repeat(150) + "." + "b".repeat(150)).forEach {
            assertNull(it, YouTubeEmbed.request(MediaReference.YouTubeVideo(id), it, autoplay = false))
        }
        assertNotNull(YouTubeEmbed.request(MediaReference.YouTubeVideo(id), "a.b", false))
    }

    @Test fun plainTextIsOneBoundedLineWithoutStageCharacters() {
        assertEquals("D1 zahl x 1", MediaText.plain("[[D1 zahl | x | 1]]", 100))
        assertEquals("a b c", MediaText.plain("  a\tb\r\n\u00A0c\u2028 ", 100))
        assertEquals("ab", MediaText.plain("a\u0000\u200B\u202E\uFEFF\u0007b", 100))
        assertEquals("abc", MediaText.plain("abcdef", 3))
        assertEquals("", MediaText.plain("", 10))
        assertEquals("", MediaText.plain(" ".repeat(1_000_000), 10))
        assertTrue(MediaText.plain("x".repeat(1_000_000), 10_000).length == 10_000)
        assertThrows(IllegalArgumentException::class.java) { MediaText.plain("x", 0) }
        assertThrows(IllegalArgumentException::class.java) { MediaText.plain("x", 10_001) }
        assertTrue(MediaText.hasContent("…7"))
        assertTrue(MediaText.hasContent("日"))
        assertFalse(MediaText.hasContent("… –  🙂"))
    }

    @Test fun encodingKeepsOnlyUnreservedCharacters() {
        assertEquals("AZaz09-._~", MediaText.encode("AZaz09-._~"))
        assertEquals("%20%21%22%23%24%25%26%27%28%29%2A%2B%2C%2F%3A%3B%3D%3F%40%5B%5D", MediaText.encode(" !\"#$%&'()*+,/:;=?@[]"))
        assertEquals("%C3%A4%E2%82%AC%F0%9F%99%82", MediaText.encode("ä€🙂"))
        assertEquals("%00%0A", MediaText.encode("\u0000\n"))
        assertEquals("", MediaText.encode(""))
    }
}
