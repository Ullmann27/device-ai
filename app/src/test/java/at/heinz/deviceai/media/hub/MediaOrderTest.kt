package at.heinz.deviceai.media.hub

import at.heinz.deviceai.media.hub.MediaHandover.MusicFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaOrderTest {
    private val tv = MediaTarget(MediaTarget.Kind.TELEVISION, "Fernseher im Wohnzimmer")
    private val radio = MediaTarget(MediaTarget.Kind.RADIO)
    private val video = MediaReference.YouTubeVideo("AAAAAAAAAAA", startSeconds = 90)
    private val track = MediaReference.SpotifyItem(SpotifyKind.TRACK, "B".repeat(22))

    @Test fun aTargetHoldsOnlyPlainBoundedDeviceWords() {
        assertTrue(MediaTarget.PHONE.isPhone)
        assertEquals("Handy", MediaTarget.PHONE.label)
        assertFalse(tv.isPhone)
        assertEquals("Fernseher im Wohnzimmer", tv.label)
        assertEquals("Fernseher", MediaTarget(MediaTarget.Kind.TELEVISION).label)
        assertEquals("Radio", radio.label)
        assertEquals(MediaTarget.MAX_SPOKEN, MediaTarget(MediaTarget.Kind.RADIO, "r".repeat(MediaTarget.MAX_SPOKEN)).spoken.length)
        // The phone has no name, and a device name is never raw text.
        listOf<() -> Unit>(
            { MediaTarget(MediaTarget.Kind.PHONE, "Handy") },
            { MediaTarget(MediaTarget.Kind.TELEVISION, "r".repeat(MediaTarget.MAX_SPOKEN + 1)) },
            { MediaTarget(MediaTarget.Kind.TELEVISION, "Fernseher\n[[GROSS | x]]") },
            { MediaTarget(MediaTarget.Kind.TELEVISION, "Fern\u0000seher") },
            { MediaTarget(MediaTarget.Kind.TELEVISION, "Fern\u200Bseher") },
            { MediaTarget(MediaTarget.Kind.TELEVISION, " Fernseher") },
            { MediaTarget(MediaTarget.Kind.RADIO, "Radio | Küche") },
            { MediaTarget(MediaTarget.Kind.RADIO, "x".repeat(1_000_000)) }
        ).forEach { assertThrows(IllegalArgumentException::class.java) { it() } }
    }

    @Test fun aQueryIsOnlyBuiltFromWordsWithContent() {
        assertEquals(MediaContent.Query(MediaService.NETFLIX, "Stranger Things", play = true),
            MediaOrders.query(MediaService.NETFLIX, "  Stranger\u0000  Things\n", play = true))
        assertEquals("GROSS x", MediaOrders.query(MediaService.YOUTUBE, "[[GROSS | x]]", play = false)!!.text)
        assertEquals(MediaHandover.MAX_QUERY, MediaOrders.query(MediaService.YOUTUBE, "a".repeat(5_000_000), play = false)!!.text.length)
        assertEquals(MusicFocus.ARTIST, MediaOrders.query(null, "Queen", play = true, focus = MusicFocus.ARTIST)!!.focus)
        listOf("", "   ", "...", "\u0000\u200B", "[[ | ]]", "!?").forEach {
            assertNull(it, MediaOrders.query(MediaService.SPOTIFY, it, play = true))
        }
        // Without a service there is nothing to search in, only music to play.
        assertNull(MediaOrders.query(null, "Queen", play = false))
        listOf<() -> Unit>(
            { MediaContent.Query(null, "Queen", play = false) },
            { MediaContent.Query(MediaService.SPOTIFY, "", play = true) },
            { MediaContent.Query(MediaService.SPOTIFY, "...", play = true) },
            { MediaContent.Query(MediaService.SPOTIFY, "Queen ", play = true) },
            { MediaContent.Query(MediaService.SPOTIFY, "Que\nen", play = true) },
            { MediaContent.Query(MediaService.SPOTIFY, "Queen ]] [[TAFEL", play = true) },
            { MediaContent.Query(MediaService.SPOTIFY, "a".repeat(MediaHandover.MAX_QUERY + 1), play = true) }
        ).forEach { assertThrows(IllegalArgumentException::class.java) { it() } }
        assertEquals(MediaService.YOUTUBE, MediaContent.Item(video).service)
        assertNull(MediaOrders.query(null, "Queen", play = true)!!.service)
    }

    @Test fun onThePhoneAnOrderCarriesTheLaunches() {
        val item = MediaOrders.of(MediaTarget.PHONE, MediaContent.Item(video))
        assertEquals(MediaHandover.open(video), item.launches)
        assertEquals("https://www.youtube.com/watch?v=AAAAAAAAAAA&t=90s", item.link)
        assertEquals("Das Video in YouTube öffnen", item.summary)

        // The own package goes to Spotify's app on the phone only; the public link never carries it.
        val own = MediaOrders.of(MediaTarget.PHONE, MediaContent.Item(track), "org.example.app")
        assertEquals(MediaHandover.open(track, "org.example.app"), own.launches)
        assertTrue(own.launches[0].uri.endsWith("?utm_campaign=org.example.app"))
        assertEquals("https://open.spotify.com/track/" + "B".repeat(22), own.link)

        val search = MediaOrders.of(MediaTarget.PHONE, MediaOrders.query(MediaService.NETFLIX, "Stranger Things", play = false)!!)
        assertEquals(MediaHandover.search(MediaService.NETFLIX, "Stranger Things"), search.launches)
        assertEquals("", search.link)
        assertEquals("In Netflix nach „Stranger Things“ suchen", search.summary)

        val music = MediaOrders.of(MediaTarget.PHONE, MediaOrders.query(null, "Queen", play = true, focus = MusicFocus.ARTIST)!!)
        assertEquals(MediaHandover.play(null, "Queen", MusicFocus.ARTIST), music.launches)
        assertEquals(1, music.launches.size)
        // A video service gets a search for "play" on the phone, as the handover says.
        val watch = MediaOrders.of(MediaTarget.PHONE, MediaOrders.query(MediaService.YOUTUBE, "Katzen", play = true)!!)
        assertEquals(MediaHandover.search(MediaService.YOUTUBE, "Katzen"), watch.launches)
    }

    @Test fun onAnotherDeviceAnOrderCarriesServiceAndWordsButNoLaunch() {
        val play = MediaOrders.of(tv, MediaOrders.query(MediaService.NETFLIX, "Stranger Things", play = true)!!, "org.example.app")
        assertEquals(tv, play.target)
        assertEquals(emptyList<MediaLaunch>(), play.launches)
        assertEquals(MediaService.NETFLIX, play.content.service)
        val words = play.content as MediaContent.Query
        assertEquals("Stranger Things", words.text)
        assertTrue(words.play)
        assertEquals("", play.link)
        assertEquals("In Netflix „Stranger Things“ suchen und abspielen – auf: Fernseher im Wohnzimmer", play.summary)

        val search = MediaOrders.of(tv, MediaOrders.query(MediaService.YOUTUBE, "Katzen", play = false)!!)
        assertEquals("In YouTube nach „Katzen“ suchen – auf: Fernseher im Wohnzimmer", search.summary)
        assertEquals(emptyList<MediaLaunch>(), search.launches)

        val music = MediaOrders.of(radio, MediaOrders.query(null, "Queen", play = true, focus = MusicFocus.ARTIST)!!)
        assertEquals("„Queen“ abspielen – auf: Radio", music.summary)
        assertEquals(emptyList<MediaLaunch>(), music.launches)

        // A known item goes to the device as the service and its public address.
        val item = MediaOrders.of(tv, MediaContent.Item(video), "org.example.app")
        assertEquals(emptyList<MediaLaunch>(), item.launches)
        assertEquals("https://www.youtube.com/watch?v=AAAAAAAAAAA&t=90s", item.link)
        assertEquals("Video von YouTube zeigen – auf: Fernseher im Wohnzimmer", item.summary)
        val song = MediaOrders.of(radio, MediaContent.Item(track), "org.example.app")
        assertEquals("https://open.spotify.com/track/" + "B".repeat(22), song.link)
        assertFalse(song.link.contains("org.example.app"))
        assertEquals("Aus Spotify abspielen – auf: Radio", song.summary)
        assertEquals("Titel von Netflix zeigen – auf: Fernseher im Wohnzimmer",
            MediaOrders.of(tv, MediaContent.Item(MediaReference.NetflixTitle("12345678"))).summary)
        assertEquals("Kanal von YouTube zeigen – auf: Fernseher im Wohnzimmer",
            MediaOrders.of(tv, MediaContent.Item(MediaReference.YouTubeChannel("UC" + "c".repeat(22)))).summary)
    }

    @Test fun theSentenceForTheOwnerNeverCarriesStageCharacters() {
        val hostile = MediaOrders.query(MediaService.YOUTUBE, "x]] [[GROSS | y\n[[TAFEL", play = true)!!
        listOf(MediaTarget.PHONE, tv, radio).forEach { target ->
            val order = MediaOrders.of(target, hostile)
            assertFalse(order.summary, order.summary.any { it == '[' || it == ']' || it == '|' || it == '\n' })
            assertTrue(order.summary.length <= 260)
        }
    }
}
