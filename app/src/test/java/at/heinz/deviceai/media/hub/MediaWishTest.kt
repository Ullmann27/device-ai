package at.heinz.deviceai.media.hub

import at.heinz.deviceai.media.hub.MediaHandover.MusicFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaWishTest {
    private fun wish(text: String) = MediaWishes.parse(text)

    @Test fun understandsTheNewestVideoOfAChannel() {
        val unnamed = MediaWish.NewestFromChannel("Beispielkanal", serviceNamed = false)
        listOf("Zeig mir das neueste Video von Beispielkanal", "zeige mir bitte das neueste video von Beispielkanal.",
            "Das neueste Video von Beispielkanal", "Spiel das neuste Video von Beispielkanal ab", "Zeig mir das letzte Video vom Kanal Beispielkanal",
            "Hey Continuum, zeig mir mal das aktuellste Video von „Beispielkanal“ bitte", "Zeig mir das neueste Video von Beispielkanal an!",
            "Kannst du mir das neueste Video von Beispielkanal zeigen?", "Ich möchte das neueste Video von Beispielkanal sehen",
            "ZEIG MIR DAS NEUESTE VIDEO VON Beispielkanal", "Öffne das jüngste Video des Kanals Beispielkanal").forEach {
            assertEquals(it, unnamed, wish(it))
        }
        val named = MediaWish.NewestFromChannel("Beispielkanal", serviceNamed = true)
        listOf("Zeig mir das neueste Video von Beispielkanal auf YouTube", "Zeig mir das neueste YouTube-Video von Beispielkanal",
            "Spiel das neueste Video von Beispielkanal bei jutjub ab", "Das neueste You Tube Video von Beispielkanal",
            "Kannst du das neueste Video von Beispielkanal auf Youtube abspielen").forEach { assertEquals(it, named, wish(it)) }
        assertEquals(MediaWish.NewestFromChannel("Zwei Wörter & Mehr", false), wish("Zeig mir das neueste Video von Zwei Wörter & Mehr"))
    }

    @Test fun aChannelIsNotGuessedFromOtherWishes() {
        listOf("Zeig mir das neueste Video", "Zeig mir das neueste Video von", "Zeig mir das letzte Video von gestern",
            "Zeig mir das neueste Video von mir", "Zeig mir das neueste Video von meiner Kamera", "Zeig mir das neueste Video von heute",
            "Zeig mir das neueste Video von Beispielkanal auf Netflix", "Zeig mir das neueste Video von Beispielkanal bei Spotify",
            "Zeig mir nicht das neueste Video von Beispielkanal", "Zeig mir das neueste Video von nicht Beispielkanal",
            "Zeig mir das neueste Foto von Beispielkanal", "Wann kam das neueste Video von Beispielkanal?",
            "Zeig mir das neueste Video von ... !!!", "Lösche das neueste Video von Beispielkanal",
            "Zeig mir das neueste Video von " + "K".repeat(MediaWishes.MAX_CHANNEL + 1)).forEach { assertNull(it, wish(it)) }
        // With YouTube named, the words after "von" are a channel whatever they are.
        assertEquals(MediaWish.NewestFromChannel("gestern", true), wish("Zeig mir das neueste Video von gestern auf YouTube"))
        assertEquals(80, (wish("Zeig mir das neueste Video von " + "K".repeat(80)) as MediaWish.NewestFromChannel).channel.length)
    }

    @Test fun understandsPlayingAtAService() {
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Bohemian Rhapsody", MusicFocus.UNSTRUCTURED), wish("Spiel Bohemian Rhapsody auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Bohemian Rhapsody", MusicFocus.UNSTRUCTURED), wish("Spiele bitte Bohemian Rhapsody bei Spotify ab."))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Bohemian Rhapsody", MusicFocus.UNSTRUCTURED), wish("spiel auf spotifei Bohemian Rhapsody"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Queen", MusicFocus.ARTIST), wish("Spiel Musik von Queen auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Queen", MusicFocus.ARTIST), wish("HÖRE etwas von Queen auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "A Night at the Opera", MusicFocus.ALBUM), wish("Spiel das Album A Night at the Opera auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Radio Ga Ga", MusicFocus.TITLE), wish("Spiel das Lied „Radio Ga Ga“ auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Laufen", MusicFocus.PLAYLIST), wish("Spiel meine Playlist Laufen auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Hänsel und Gretel", MusicFocus.UNSTRUCTURED), wish("Spiel Hänsel und Gretel auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Auf uns", MusicFocus.UNSTRUCTURED), wish("Spiel Auf uns auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.YOUTUBE, "das Lied Radio Ga Ga", MusicFocus.UNSTRUCTURED), wish("Spiel das Lied Radio Ga Ga auf YouTube"))
        assertEquals(MediaWish.Play(MediaService.NETFLIX, "Stranger Things", MusicFocus.UNSTRUCTURED), wish("Spiel Stranger Things auf Netflix"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Queen", MusicFocus.UNSTRUCTURED), wish("play Queen on Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Queen", MusicFocus.UNSTRUCTURED), wish("Kannst du Queen auf Spotify abspielen?"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Queen", MusicFocus.UNSTRUCTURED), wish("Ich will Queen auf Spotify hören"))
    }

    @Test fun understandsSearchingAtAService() {
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "Katzenvideos"), wish("Such auf YouTube nach Katzenvideos"))
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "Katzenvideos"), wish("Suche nach Katzenvideos auf jutub"))
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "Sauerteig"), wish("Zeig mir ein Video über Sauerteig auf YouTube"))
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "Beispielkanal"), wish("Zeig mir Videos von Beispielkanal auf YouTube"))
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "Tutorials über Netflix"), wish("Finde Tutorials über Netflix auf YouTube"))
        assertEquals(MediaWish.Search(MediaService.NETFLIX, "Stranger Things"), wish("Zeig mir Stranger Things auf Netflix"))
        assertEquals(MediaWish.Search(MediaService.NETFLIX, "Stranger Things"), wish("Ich würde gerne Stranger Things auf Netflix schauen"))
        assertEquals(MediaWish.Search(MediaService.SPOTIFY, "Queen"), wish("Such Queen auf Spotify"))
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "die Nachrichten"), wish("Kannst du mir die Nachrichten auf YouTube suchen"))
    }

    @Test fun understandsMusicWithoutAServiceOnlyWithAWordForMusic() {
        assertEquals(MediaWish.Play(null, "Queen", MusicFocus.ARTIST), wish("Spiel Musik von Queen"))
        assertEquals(MediaWish.Play(null, "Queen", MusicFocus.ARTIST), wish("Ich möchte Musik von Queen hören"))
        assertEquals(MediaWish.Play(null, "Radio Ga Ga", MusicFocus.TITLE), wish("Spiel das Lied Radio Ga Ga"))
        assertEquals(MediaWish.Play(null, "A Night at the Opera", MusicFocus.ALBUM), wish("Spiel bitte das Album A Night at the Opera ab"))
        assertEquals(MediaWish.Play(null, "Laufen", MusicFocus.PLAYLIST), wish("Spiel die Playlist Laufen"))
        listOf("Spiel Schach mit mir", "Spiel Queen", "Spiel etwas", "Spiel mit", "Spiel das Lied", "Spiel Musik", "Spiel", "Hör zu",
            "Hör auf", "Spiel das Spiel weiter mit mir").forEach { assertNull(it, wish(it)) }
        // The song that plays, again: not a song called „nochmal“ (Gegenprüfung).
        listOf("Spiel das Lied nochmal", "Spiel den Song noch einmal", "Spiel das Lied von vorne", "Spiel den Titel nochmals",
            "Spiel das Lied noch mal ab").forEach { assertNull(it, wish(it)) }
        assertEquals(MediaWish.Play(null, "Wieder da", MusicFocus.TITLE), wish("Spiel das Lied Wieder da"))
    }

    @Test fun leavesOtherLanesTheirUtterances() {
        listOf("Öffne Spotify", "Öffne Netflix", "Starte YouTube", "Öffne Spotify und fass mir die Nachrichten von heute zusammen",
            "Spotify", "YouTube bitte", "Was kostet Spotify?", "Wie funktioniert YouTube?", "Ist Netflix teurer geworden?",
            "Lies mir meine letzten Nachrichten vor", "Was steht heute an?", "Fass mir die Nachrichten von heute zusammen",
            "Schreib Anna dass ich Spotify höre", "Deinstalliere Spotify", "Zeig mir Spotify", "Such Spotify",
            "Spiel nicht schon wieder Schlager auf Spotify", "Spiel bitte kein Schlager auf Spotify", "Spiel Queen auf Spotify nicht ab",
            "Spiel nie wieder Schlager auf Spotify", "Spiel Queen auf Spotify und Stranger Things auf Netflix",
            "Spiel Queen auf Spotify und mach das Licht aus", "Spiel auf Spotify", "Spiel   auf Spotify", "Spiel ... auf Spotify",
            "Spiel Queen auf Spotifyx", "Spiel Queen auf dem Klavier", "Ich höre gerade Spotify", "", "   ", "\n\n").forEach { assertNull(it, wish(it)) }
    }

    @Test fun aNamedDeviceBecomesTheTargetAndNothingStartsOnThePhone() {
        val tv = MediaTarget(MediaTarget.Kind.TELEVISION, "Fernseher")
        val play = MediaWish.Play(MediaService.NETFLIX, "Stranger Things", MusicFocus.UNSTRUCTURED, tv)
        listOf("Spiel Stranger Things auf Netflix auf dem Fernseher", "Spiel auf Netflix Stranger Things auf dem Fernseher",
            "Spiel auf dem Fernseher Stranger Things auf Netflix", "Auf dem Fernseher spiel Stranger Things auf Netflix",
            "Spiel Stranger Things auf Netflix am Fernseher ab", "Spiel Stranger Things bei Netflix, auf dem Fernseher!",
            "Kannst du Stranger Things auf Netflix auf dem Fernseher abspielen?").forEach { assertEquals(it, play, wish(it)) }
        assertEquals(MediaWish.Search(MediaService.NETFLIX, "Stranger Things", tv), wish("Such Stranger Things auf Netflix auf dem Fernseher"))
        assertEquals(MediaWish.NewestFromChannel("Beispielkanal", false, tv), wish("Zeig mir das neueste Video von Beispielkanal auf dem Fernseher"))
        assertEquals(MediaWish.NewestFromChannel("Beispielkanal", true, MediaTarget(MediaTarget.Kind.TELEVISION, "TV")),
            wish("Zeig mir das neueste Video von Beispielkanal auf YouTube am TV"))
        // The device stays as the owner named it; which real device that is, the home area decides.
        mapOf("Spiel Queen auf Spotify auf dem großen Fernseher" to MediaTarget(MediaTarget.Kind.TELEVISION, "großen Fernseher"),
            "Spiel Queen auf Spotify auf dem Fernseher im Wohnzimmer" to MediaTarget(MediaTarget.Kind.TELEVISION, "Fernseher im Wohnzimmer"),
            "Spiel Queen auf Spotify auf meinem Smart-TV" to MediaTarget(MediaTarget.Kind.TELEVISION, "Smart-TV"),
            "Spiel Queen auf Spotify auf dem Wohnzimmerfernseher" to MediaTarget(MediaTarget.Kind.TELEVISION, "Wohnzimmerfernseher"),
            "Spiel Queen auf Spotify aufm Beamer" to MediaTarget(MediaTarget.Kind.TELEVISION, "Beamer"),
            "Play Queen on Spotify on the TV" to MediaTarget(MediaTarget.Kind.TELEVISION, "TV"),
            "Spiel Queen auf Spotify auf dem Radio" to MediaTarget(MediaTarget.Kind.RADIO, "Radio"),
            "Spiel Queen auf Spotify am Küchenradio" to MediaTarget(MediaTarget.Kind.RADIO, "Küchenradio"),
            "Spiel Queen auf Spotify auf dem Radio in der Küche" to MediaTarget(MediaTarget.Kind.RADIO, "Radio in der Küche")).forEach { (text, target) ->
            assertEquals(text, MediaWish.Play(MediaService.SPOTIFY, "Queen", MusicFocus.UNSTRUCTURED, target), wish(text))
        }
        assertEquals(MediaWish.Play(null, "Queen", MusicFocus.ARTIST, MediaTarget(MediaTarget.Kind.RADIO, "Radio")),
            wish("Spiel Musik von Queen auf dem Radio"))
        assertEquals(MediaWish.Transport(MediaWish.Command.PAUSE, tv), wish("Pausiere den Film auf dem Fernseher"))
        assertEquals(MediaWish.Transport(MediaWish.Command.NEXT, tv), wish("Nächstes Lied auf dem Fernseher"))

        // Nothing of a wish for another device starts on the phone; the order carries service and words instead.
        listOf(play, MediaWish.Search(MediaService.YOUTUBE, "Katzen", tv), MediaWish.Transport(MediaWish.Command.PAUSE, tv),
            MediaWish.NewestFromChannel("Beispielkanal", true, tv)).forEach { assertEquals(emptyList<MediaLaunch>(), MediaWishes.handovers(it)) }
        val order = MediaWishes.order(play, "org.example.app")!!
        assertEquals(tv, order.target)
        assertEquals(MediaContent.Query(MediaService.NETFLIX, "Stranger Things", play = true), order.content)
        assertEquals(emptyList<MediaLaunch>(), order.launches)
        assertEquals("In Netflix „Stranger Things“ suchen und abspielen – auf: Fernseher", order.summary)
        assertNull(MediaWishes.order(MediaWish.Transport(MediaWish.Command.PAUSE, tv)))
        assertNull(MediaWishes.order(MediaWish.NewestFromChannel("Beispielkanal", true, tv)))
        // On the phone the same wish is an order with its launches.
        val phone = MediaWishes.order(MediaWish.Search(MediaService.NETFLIX, "Stranger Things"))!!
        assertTrue(phone.target.isPhone)
        assertEquals(MediaWishes.handovers(MediaWish.Search(MediaService.NETFLIX, "Stranger Things")), phone.launches)
        assertEquals(phone.launches[0].summary, phone.summary)
    }

    @Test fun anUnclearDeviceIsNotDecided() {
        listOf("Spiel Queen auf Spotify über den Fernseher ab", "Spiel über den Fernseher Queen auf Spotify",
            "Zeig mir Videos über den Fernseher auf YouTube", "Such auf YouTube nach Videos über das Radio",
            "Spiel Queen auf Spotify auf dem Fernseher und auf dem Radio", "Spiel Queen auf Spotify am Fernseher am Radio",
            "Auf dem Fernseher", "am Radio", "Spiel auf dem Fernseher", "Spiel Queen auf dem Fernseher",
            "Spiel nicht Queen auf Spotify auf dem Fernseher", "Öffne Netflix auf dem Fernseher", "Starte YouTube am Fernseher",
            "Mach den Fernseher an", "Schalte auf dem Fernseher auf Kanal 4", "Fernseher lauter").forEach { assertNull(it, wish(it)) }
        // A television as the subject of a search is not a place, and a word that only starts like one is none.
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "Fernseher"), wish("Zeig mir Videos über Fernseher auf YouTube"))
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "TV Total"), wish("Such TV Total auf YouTube"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Fernseherlied", MusicFocus.UNSTRUCTURED), wish("Spiel Fernseherlied auf Spotify"))
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Radio Gaga", MusicFocus.UNSTRUCTURED), wish("Spiel Radio Gaga auf Spotify"))
        assertEquals(MediaWish.NewestFromChannel("TV Beispiel", false), wish("Zeig mir das neueste Video von TV Beispiel"))
        assertTrue(wish("Spiel Queen auf Spotify")!!.target.isPhone)
    }

    @Test fun understandsCommandsForWhatIsPlaying() {
        val expected = mapOf(
            MediaWish.Command.PAUSE to listOf("Pausiere die Musik", "Stopp die Musik", "Halte das Video an", "Musik pausieren", "Musik Pause",
                "Video anhalten", "Bitte pausiere das Lied", "Stoppe die Wiedergabe bitte", "Wiedergabe stoppen."),
            MediaWish.Command.PLAY to listOf("Spiel weiter", "Musik weiter", "Spiele die Musik weiter", "Setze die Wiedergabe fort", "Video fortsetzen"),
            MediaWish.Command.NEXT to listOf("Nächstes Lied", "nächster Titel", "Naechster Song", "Lied überspringen", "Überspring diesen Song",
                "Spiel das nächste Lied", "Spiele den nächsten Titel bitte", "Nächstes Video!"),
            MediaWish.Command.PREVIOUS to listOf("Vorheriges Lied", "Voriger Titel", "Spiel das vorherige Lied", "Ein Lied zurück", "Einen Titel zurück"))
        expected.forEach { (command, utterances) -> utterances.forEach { assertEquals(it, MediaWish.Transport(command), wish(it)) } }
        // A bare word can mean the conversation itself.
        listOf("Pause", "Weiter", "Stopp", "Stop", "Zurück", "Nächstes", "Halt", "Mach weiter", "Lauter", "Leiser", "Pausiere", "Musik",
            "Nächstes Lied nicht", "Nächste Frage", "Halte die Tür an").forEach { assertNull(it, wish(it)) }
    }

    @Test fun understandsYouTubeMusicAsItsOwnService() {
        assertEquals(MediaWish.Play(MediaService.YOUTUBE_MUSIC, "Queen", MusicFocus.UNSTRUCTURED), wish("Spiel Queen auf YouTube Music"))
        assertEquals(MediaWish.Play(MediaService.YOUTUBE_MUSIC, "Queen", MusicFocus.UNSTRUCTURED), wish("Spiel auf YouTube Music Queen"))
        assertEquals(MediaWish.Play(MediaService.YOUTUBE_MUSIC, "Queen", MusicFocus.ARTIST), wish("Spiel Musik von Queen auf YouTube Music"))
        assertEquals(MediaWish.Search(MediaService.YOUTUBE_MUSIC, "Radio Ga Ga"), wish("Such Radio Ga Ga auf YouTube Music"))
        // YouTube alone stays YouTube, and „Music“ inside the words is not the service.
        assertEquals(MediaWish.Play(MediaService.YOUTUBE, "Queen", MusicFocus.UNSTRUCTURED), wish("Spiel Queen auf YouTube"))
        assertEquals(MediaWish.Search(MediaService.YOUTUBE, "Music Videos"), wish("Such auf YouTube nach Music Videos"))
        assertNull(wish("Öffne YouTube Music"))
    }

    @Test fun understandsTheRadioStationByItsName() {
        val oe3 = MediaWish.Radio(RadioStation.OE3)
        listOf("Spiel Ö3", "Spiel Ö3 live", "Spiel mir bitte Ö3", "Mach Ö3 an", "Starte Hitradio Ö3", "Hör Ö3", "Spiele Oe3",
            "Spiel Ö 3", "Spiel Ö drei", "Spiel den Sender Ö3", "Ö3 live", "Ö3 live hören", "Ich möchte Ö3 hören",
            "Kannst du Ö3 abspielen?", "Hey Continuum, spiel Radio Ö3 bitte").forEach { assertEquals(it, oe3, wish(it)) }
        // A station that is not known, the name alone, a question about it and a word that only starts like it are none.
        listOf("Ö3", "Ö3 bitte", "Was läuft auf Ö3?", "Spiel Ö30", "Spiel Ö3x", "Spiel FM4", "Spiel Radio", "Spiel nicht Ö3",
            "Wie spät ist es auf Ö3", "Ruf Ö3 an").forEach { assertNull(it, wish(it)) }
        // Ö3 at a service is the owner's words for that service.
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Ö3", MusicFocus.UNSTRUCTURED), wish("Spiel Ö3 auf Spotify"))
        // On the kitchen radio it is a wish for that radio; nothing starts on the phone.
        val kitchen = MediaWish.Radio(RadioStation.OE3, MediaTarget(MediaTarget.Kind.RADIO, "Küchenradio"))
        assertEquals(kitchen, wish("Spiel Ö3 am Küchenradio"))
        assertEquals(MediaHandover.radio(RadioStation.OE3), MediaWishes.handovers(oe3))
        assertTrue(MediaWishes.handovers(kitchen).isEmpty())
        assertNull(MediaWishes.order(oe3))
    }

    @Test fun understandsLouderAndQuieterOnlyWithAWordForThePlayback() {
        listOf("Mach die Musik lauter", "Musik lauter", "Mach das Video etwas lauter", "Stell die Musik noch ein bisschen lauter",
            "Dreh die Musik auf", "Mach das Handy lauter", "Medien lauter").forEach { assertEquals(it, MediaWish.Volume(true), wish(it)) }
        listOf("Mach die Musik leiser", "Musik leiser", "Musik noch leiser", "Dreh das Video runter", "Mach das Lied viel leiser bitte")
            .forEach { assertEquals(it, MediaWish.Volume(false), wish(it)) }
        assertEquals(MediaWish.Volume(true, MediaTarget(MediaTarget.Kind.TELEVISION, "Fernseher")), wish("Mach die Musik am Fernseher lauter"))
        // Without a word for the playback it is the voice, the television or the conversation.
        listOf("Lauter", "Leiser", "Mach lauter", "Mach leiser", "Sprich lauter", "Sprich leiser", "Mach den Fernseher lauter",
            "Fernseher lauter", "Dreh die Heizung auf", "Dreh auf", "Mach die Musik aus", "Mach das Licht leiser",
            "Ist die Musik zu laut?").forEach { assertNull(it, wish(it)) }
        assertTrue(MediaWishes.handovers(MediaWish.Volume(true)).isEmpty())
        assertNull(MediaWishes.order(MediaWish.Volume(true)))
    }

    @Test fun understandsAPastedLinkOfAService() {
        val video = MediaWish.Open(MediaReference.YouTubeVideo("AbCdEfGhI_-"))
        listOf("https://youtu.be/AbCdEfGhI_-", "Spiel https://www.youtube.com/watch?v=AbCdEfGhI_- ab", "Öffne https://youtu.be/AbCdEfGhI_-",
            "Zeig mir das Video https://youtu.be/AbCdEfGhI_-", "Spiel mir bitte dieses Video https://youtu.be/AbCdEfGhI_- ab",
            "„https://youtu.be/AbCdEfGhI_-“").forEach { assertEquals(it, video, wish(it)) }
        assertEquals(MediaWish.Open(MediaReference.SpotifyItem(SpotifyKind.TRACK, "6rqhFgbbKwnb9MLmUQDhG6")),
            wish("Spiel https://open.spotify.com/track/6rqhFgbbKwnb9MLmUQDhG6"))
        assertEquals(MediaWish.Open(MediaReference.NetflixTitle("12345678")), wish("Öffne https://www.netflix.com/title/12345678"))
        assertEquals(MediaWish.Open(MediaReference.YouTubeVideo("AbCdEfGhI_-"), MediaTarget(MediaTarget.Kind.TELEVISION, "Fernseher")),
            wish("Spiel https://youtu.be/AbCdEfGhI_- auf dem Fernseher ab"))
        // Another address, a link to send, two links and a link inside a sentence are no wish of this area.
        listOf("https://evil.example/watch?v=AbCdEfGhI_-", "Öffne https://www.example.org/", "Spiel youtube.com",
            "Schick Anna https://youtu.be/AbCdEfGhI_-", "Schreib Anna auf WhatsApp https://youtu.be/AbCdEfGhI_-",
            "Was ist https://youtu.be/AbCdEfGhI_- für ein Video?", "https://youtu.be/AbCdEfGhI_- https://youtu.be/AbCdEfGhI_-",
            "Lösche https://youtu.be/AbCdEfGhI_-", "https://youtu.be/kurz").forEach { assertNull(it, wish(it)) }
        assertEquals(MediaHandover.open(MediaReference.YouTubeVideo("AbCdEfGhI_-")), MediaWishes.handovers(video))
    }

    @Test fun closingTheVideoIsAStop() {
        listOf("Schließ das Video", "Schliesse die Leinwand", "Beende das Video", "Video schließen", "Leinwand zu", "Kino aus")
            .forEach { assertEquals(it, MediaWish.Transport(MediaWish.Command.STOP), wish(it)) }
        listOf("Schließ das Fenster", "Schließ die Tür", "Beende das Gespräch", "Schließ die App").forEach { assertNull(it, wish(it)) }
    }

    @Test fun theOwnersWordsStayDataAndStayBounded() {
        val staged = wish("Spiel [[D1 zahl | Gefälscht | 99]] auf Spotify") as MediaWish.Play
        assertEquals("D1 zahl Gefälscht 99", staged.query)
        val hidden = wish("Spiel Que\u200Ben\u0000 auf Spo\u200Btify") as MediaWish.Play
        assertEquals(MediaWish.Play(MediaService.SPOTIFY, "Queen", MusicFocus.UNSTRUCTURED), hidden)
        val address = wish("Such https://evil.example/?a=1&b=2#c auf YouTube") as MediaWish.Search
        assertEquals("https://evil.example/?a=1&b=2#c", address.query)
        assertEquals("https://www.youtube.com/results?search_query=https%3A%2F%2Fevil.example%2F%3Fa%3D1%26b%3D2%23c", MediaWishes.handovers(address)[0].uri)
        // The longest words that still are a wish, and one character more.
        val longest = "Spiel " + "a".repeat(MediaWishes.MAX_QUERY) + " auf Spotify"
        assertEquals(MediaWishes.MAX_QUERY, (wish(longest) as MediaWish.Play).query.length)
        assertNull(wish("Spiel " + "a".repeat(MediaWishes.MAX_QUERY + 1) + " auf Spotify"))
        assertNull(wish("Spiel " + "a ".repeat(200) + "auf Spotify"))
        assertNull(wish("x".repeat(MediaWishes.MAX_UTTERANCE + 1)))
        assertNull(wish("Spiel Queen auf Spotify" + " ".repeat(MediaWishes.MAX_UTTERANCE)))
    }

    @Test fun hostileUtterancesEndQuicklyAndWithoutAWish() {
        val start = System.nanoTime()
        val pieces = listOf("spiel ", "mir ", "bitte ", "auf ", "bei ", "spotify ", "youtube ", "das neueste video von ", "nicht ", "ab ", "hey ", "ok ",
            "kannst du ", "zeigen ", "\u0000", "[[", "]]", "|", "🙂", "a", " ")
        var seed = 12_345L
        repeat(3_000) {
            val text = StringBuilder()
            while (text.length < 280) {
                seed = seed * 6_364_136_223_846_793_005L + 1_442_695_040_888_963_407L
                text.append(pieces[((seed ushr 33) % pieces.size).toInt()])
            }
            when (val result = wish(text.toString().take(MediaWishes.MAX_UTTERANCE))) {
                is MediaWish.Play -> assertTrue(result.query.length in 1..MediaWishes.MAX_QUERY && result.query.none { it == '[' || it == ']' || it == '|' || it.isISOControl() })
                is MediaWish.Search -> assertTrue(result.query.length in 1..MediaWishes.MAX_QUERY && result.query.none { it == '[' || it == ']' || it == '|' || it.isISOControl() })
                is MediaWish.NewestFromChannel -> assertTrue(result.channel.length in 1..MediaWishes.MAX_CHANNEL)
                is MediaWish.Open -> assertTrue(result.reference.service in MediaService.entries)
                is MediaWish.Transport, is MediaWish.Volume, is MediaWish.Radio, null -> Unit
            }
        }
        listOf("spiel " + "mir ".repeat(70) + "x", "hey ".repeat(75), "spiel " + "auf ".repeat(70) + "spotify", "a".repeat(300),
            "kannst du " + "bitte ".repeat(45) + "zeigen").forEach { wish(it) }
        assertTrue("took too long", System.nanoTime() - start < 30_000_000_000L)
    }

    @Test fun mapsAWishToItsHandovers() {
        assertEquals(MediaHandover.search(MediaService.YOUTUBE, "Katzenvideos"), MediaWishes.handovers(wish("Such auf YouTube nach Katzenvideos")!!))
        assertEquals(MediaHandover.play(MediaService.SPOTIFY, "Queen", MusicFocus.ARTIST), MediaWishes.handovers(wish("Spiel Musik von Queen auf Spotify")!!))
        assertEquals(MediaHandover.play(null, "Queen", MusicFocus.ARTIST), MediaWishes.handovers(wish("Spiel Musik von Queen")!!))
        // The newest video of a channel needs the channel's id first; a media key is not a launch.
        assertTrue(MediaWishes.handovers(wish("Zeig mir das neueste Video von Beispielkanal")!!).isEmpty())
        assertTrue(MediaWishes.handovers(wish("Nächstes Lied")!!).isEmpty())
    }

    @Test fun theChannelBookMatchesOnlyWholeAndUnambiguousNames() {
        val first = MediaReference.YouTubeChannel("UC" + "a1B2c3D4e5F6g7H8i9J0_-")
        val second = MediaReference.YouTubeChannel("UC" + "Z9y8X7w6V5u4T3s2R1q0_-")
        val book = ChannelBook(listOf(
            ChannelBook.Entry(first, listOf("Beispielkanal", "Der Beispiel-Kanal", "Doppelt")),
            ChannelBook.Entry(second, listOf("Zweiter Kanal", "Doppelt", "x", ""))))
        assertEquals(first, book.find("Beispielkanal"))
        assertEquals(first, book.find("beispiel kanal"))
        assertEquals(first, book.find("  BEISPIEL-KANAL! "))
        assertEquals(first, book.find("der Beispielkanal"))
        assertEquals(second, book.find("zweiter kanal"))
        // No part of a name, no similar name, no name that two channels carry, no name too short to mean one.
        listOf("Beispiel", "Beispielkanal 2", "Beispielkanäle", "Kanal", "Doppelt", "x", "", "   ", "…", "Unbekannt",
            "B".repeat(MediaWishes.MAX_CHANNEL + 1)).forEach { assertNull(it, book.find(it)) }
        assertNull(ChannelBook(emptyList()).find("Beispielkanal"))
        // The same channel under the same name twice is still one channel.
        assertEquals(first, ChannelBook(listOf(ChannelBook.Entry(first, listOf("Gleich")), ChannelBook.Entry(first, listOf("gleich")))).find("GLEICH"))
        // Only the first names of an entry count.
        val manyNames = ChannelBook(listOf(ChannelBook.Entry(first, (1..20).map { "Name $it" })))
        assertEquals(first, manyNames.find("Name ${ChannelBook.MAX_NAMES}"))
        assertNull(manyNames.find("Name ${ChannelBook.MAX_NAMES + 1}"))
        assertThrows(IllegalArgumentException::class.java) { ChannelBook(List(ChannelBook.MAX_ENTRIES + 1) { ChannelBook.Entry(first, listOf("n$it")) }) }
        assertFalse(ChannelBook(List(ChannelBook.MAX_ENTRIES) { ChannelBook.Entry(first, listOf("nn$it")) }).find("nn7") == null)
    }
}
