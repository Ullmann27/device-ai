package at.heinz.deviceai.media.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class YouTubeChannelFeedTest {
    private val channel = "UC" + "a1B2c3D4e5F6g7H8i9J0_-"
    private val other = "UC" + "Z9y8X7w6V5u4T3s2R1q0_-"
    private fun iso(millis: Long?) = millis?.let { Instant.ofEpochMilli(it).toString() }

    /** The notification format exactly as the Data API guide "Subscribe to Push Notifications" prints it. */
    private val documented = """
        <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015"
                 xmlns="http://www.w3.org/2005/Atom">
          <link rel="hub" href="https://pubsubhubbub.appspot.com"/>
          <link rel="self" href="https://www.youtube.com/xml/feeds/videos.xml?channel_id=$channel"/>
          <title>YouTube video feed</title>
          <updated>2015-04-01T19:05:24.552394234+00:00</updated>
          <entry>
            <id>yt:video:AAAAAAAAAAA</id>
            <yt:videoId>AAAAAAAAAAA</yt:videoId>
            <yt:channelId>$channel</yt:channelId>
            <title>Video title</title>
            <link rel="alternate" href="http://www.youtube.com/watch?v=AAAAAAAAAAA"/>
            <author>
             <name>Channel title</name>
             <uri>http://www.youtube.com/channel/$channel</uri>
            </author>
            <published>2015-03-06T21:40:57+00:00</published>
            <updated>2015-03-09T19:05:24.552394234+00:00</updated>
          </entry>
        </feed>
    """.trimIndent()

    private fun entry(id: String, title: String, published: String?, channelId: String = channel, link: String = "https://www.youtube.com/watch?v=$id",
                      author: String = "Beispielkanal") = """
         <entry>
          <id>yt:video:$id</id>
          <yt:videoId>$id</yt:videoId>
          <yt:channelId>$channelId</yt:channelId>
          <title>$title</title>
          <link rel="alternate" href="$link"/>
          <author>
           <name>$author</name>
           <uri>https://www.youtube.com/channel/$channelId</uri>
          </author>
          ${published?.let { "<published>$it</published>" } ?: ""}
          <updated>2026-12-17T21:23:14+00:00</updated>
          <media:group>
           <media:title>Anderer Titel im Medienblock</media:title>
           <media:content url="https://www.youtube.com/v/$id?version=3" type="application/x-shockwave-flash" width="640" height="390"/>
           <media:thumbnail url="https://i2.ytimg.com/vi/$id/hqdefault.jpg" width="480" height="360"/>
           <media:description>Beschreibung mit einem &lt;title&gt;falschen Titel&lt;/title&gt; und https://example.org/</media:description>
           <media:community>
            <media:starRating count="454" average="5.00" min="1" max="5"/>
            <media:statistics views="24870"/>
           </media:community>
          </media:group>
         </entry>"""

    /** The structure of a channel feed as read on 2026-12-18; the head carries the channel id without "UC". */
    private fun feed(vararg entries: String) = """<?xml version="1.0" encoding="UTF-8"?>
        <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/" xmlns="http://www.w3.org/2005/Atom">
         <link rel="self" href="http://www.youtube.com/feeds/videos.xml?channel_id=$channel"/>
         <id>yt:channel:${channel.drop(2)}</id>
         <yt:channelId>${channel.drop(2)}</yt:channelId>
         <title>Beispielkanal</title>
         <link rel="alternate" href="https://www.youtube.com/channel/$channel"/>
         <author>
          <name>Beispielkanal</name>
          <uri>https://www.youtube.com/channel/$channel</uri>
         </author>
         <published>2007-08-23T00:34:43+00:00</published>${entries.joinToString("")}
        </feed>"""

    @Test fun readsTheDocumentedNotificationFormat() {
        val feed = YouTubeChannelFeed.parse(documented)!!
        assertEquals(1, feed.videos.size)
        val video = feed.videos[0]
        assertEquals(MediaReference.YouTubeVideo("AAAAAAAAAAA"), video.video)
        assertEquals(channel, video.channelId)
        assertEquals("Video title", video.title)
        assertEquals("Channel title", video.channelTitle)
        assertEquals("2015-03-06T21:40:57Z", iso(video.publishedAtMillis))
        assertEquals("2015-03-09T19:05:24.552Z", iso(video.updatedAtMillis))
        assertEquals(channel, feed.channelId)
        // The feed's own title ("YouTube video feed") is not the channel's name.
        assertEquals("Channel title", feed.channelTitle)
        assertEquals(video, feed.newest())
    }

    @Test fun readsAChannelFeedAndFindsTheNewestByItsPublishingTime() {
        val feed = YouTubeChannelFeed.parse(feed(
            entry("BBBBBBBBBBB", "Älteres Video", "2026-12-11T20:00:05+00:00"),
            entry("CCCCCCCCCCC", "Neuestes Video", "2026-12-17T20:00:13+00:00"),
            entry("DDDDDDDDDDD", "Kurzes Video", "2026-12-18T07:00:00+00:00", link = "https://www.youtube.com/shorts/DDDDDDDDDDD"),
            entry("EEEEEEEEEEE", "Mit Zeitzone", "2026-12-17T21:30:00+02:00")))!!
        assertEquals(listOf("BBBBBBBBBBB", "CCCCCCCCCCC", "DDDDDDDDDDD", "EEEEEEEEEEE"), feed.videos.map { it.video.videoId })
        assertEquals(channel, feed.channelId)
        assertEquals("Beispielkanal", feed.channelTitle)
        // The entry's own title, not the one inside the media block or the description.
        assertEquals("Älteres Video", feed.videos[0].title)
        assertEquals(listOf(false, false, true, false), feed.videos.map { it.video.short })
        assertEquals("DDDDDDDDDDD", feed.newest()!!.video.videoId)
        assertEquals("CCCCCCCCCCC", feed.newest(includeShorts = false)!!.video.videoId)
        assertEquals("2026-12-17T19:30:00Z", iso(feed.videos[3].publishedAtMillis))
    }

    @Test fun neverGuessesTheNewest() {
        val undated = YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Eins", null), entry("CCCCCCCCCCC", "Zwei", "kein Datum")))!!
        assertEquals(2, undated.videos.size)
        assertNull(undated.newest())
        val partly = YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Eins", null), entry("CCCCCCCCCCC", "Zwei", "2026-01-01T00:00:00Z")))!!
        assertEquals("CCCCCCCCCCC", partly.newest()!!.video.videoId)
        // Same instant: the one the feed lists first.
        val tie = YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Eins", "2026-01-01T00:00:00Z"), entry("CCCCCCCCCCC", "Zwei", "2026-01-01T01:00:00+01:00")))!!
        assertEquals("BBBBBBBBBBB", tie.newest()!!.video.videoId)
        // Only Shorts and Shorts not wanted: no answer.
        val shorts = YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Kurz", "2026-01-01T00:00:00Z", link = "https://www.youtube.com/shorts/BBBBBBBBBBB")))!!
        assertNull(shorts.newest(includeShorts = false))
        // A time that cannot be a publishing time is not one.
        val far = YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Fern", "9999-01-01T00:00:00Z")))!!
        assertNull(far.videos[0].publishedAtMillis)
        assertNull(YouTubeChannelFeed.parse(feed())!!.newest())
    }

    @Test fun dropsEntriesThatAreNotWellFormed() {
        val broken = listOf(
            entry("short", "Zu kurze Kennung", "2026-01-01T00:00:00Z"),
            entry("AAAAAAAAAA!", "Unerlaubtes Zeichen", "2026-01-01T00:00:00Z"),
            entry("AAAAAAAAAAA&amp;x=1", "Angehängter Parameter", "2026-01-01T00:00:00Z"),
            entry("BBBBBBBBBBB", "", "2026-01-01T00:00:00Z"),
            entry("CCCCCCCCCCC", "   ", "2026-01-01T00:00:00Z"),
            entry("DDDDDDDDDDD", "Ohne Kanal", "2026-01-01T00:00:00Z", channelId = "UCshort"),
            // The two places that name the video disagree.
            entry("EEEEEEEEEEE", "Widerspruch", "2026-01-01T00:00:00Z").replace("<id>yt:video:EEEEEEEEEEE</id>", "<id>yt:video:FFFFFFFFFFF</id>"),
            "<entry><title>Nur ein Titel</title></entry>",
            "<entry/>",
            "<entry><yt:videoId><b>GGGGGGGGGGG</b></yt:videoId><yt:channelId>$channel</yt:channelId><title>Markup</title></entry>")
        val feed = YouTubeChannelFeed.parse(feed(*broken.toTypedArray(), entry("HHHHHHHHHHH", "Gut", "2026-01-01T00:00:00Z")))!!
        assertEquals(listOf("HHHHHHHHHHH"), feed.videos.map { it.video.videoId })
    }

    @Test fun acceptsEitherPlaceForTheVideoIdAndKeepsTheFirstOfDuplicates() {
        val onlyTag = entry("BBBBBBBBBBB", "Nur id", "2026-01-01T00:00:00Z").replace("<yt:videoId>BBBBBBBBBBB</yt:videoId>", "")
        val onlyNamed = entry("CCCCCCCCCCC", "Nur videoId", "2026-01-02T00:00:00Z").replace("<id>yt:video:CCCCCCCCCCC</id>", "")
        val feed = YouTubeChannelFeed.parse(feed(onlyTag, onlyNamed, entry("BBBBBBBBBBB", "Doppelt", "2026-01-03T00:00:00Z")))!!
        assertEquals(listOf("BBBBBBBBBBB" to "Nur id", "CCCCCCCCCCC" to "Nur videoId"), feed.videos.map { it.video.videoId to it.title })
    }

    @Test fun channelIsOnlySaidWhenTheVideosAgree() {
        val mixed = YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Eins", "2026-01-01T00:00:00Z"),
            entry("CCCCCCCCCCC", "Zwei", "2026-01-02T00:00:00Z", channelId = other, author = "Fremder Kanal")))!!
        assertEquals("", mixed.channelId)
        assertEquals("", mixed.channelTitle)
        assertEquals(2, mixed.videos.size)
        // Without videos the head speaks – but only with a complete channel id, never with a repaired one.
        val empty = YouTubeChannelFeed.parse(feed())!!
        assertEquals("", empty.channelId)
        assertEquals("Beispielkanal", empty.channelTitle)
        val whole = YouTubeChannelFeed.parse("<feed><yt:channelId>$channel</yt:channelId><author><name>Kopf</name></author></feed>")!!
        assertEquals(channel, whole.channelId)
        assertEquals("Kopf", whole.channelTitle)
    }

    @Test fun titlesBecomePlainBoundedText() {
        val titles = listOf(
            "<![CDATA[Tom &amp; Jerry <script>alert(1)</script> – Folge 3]]>" to "Tom & Jerry – Folge 3",
            "Preis &lt; 5 &#8364; &amp; mehr" to "Preis < 5 € & mehr",
            "[[D1 zahl | Gefälscht | 99 %]] Titel" to "D1 zahl Gefälscht 99 % Titel",
            "Zeile eins\n   Zeile zwei\u0000\u200B\u202E!" to "Zeile eins Zeile zwei!",
            "&lol9;&lol9;&lol9;" to "&lol9;&lol9;&lol9;")
        val ids = listOf("BBBBBBBBBBB", "CCCCCCCCCCC", "DDDDDDDDDDD", "EEEEEEEEEEE", "FFFFFFFFFFF")
        val feed = YouTubeChannelFeed.parse(feed(*titles.mapIndexed { index, (raw, _) -> entry(ids[index], raw, "2026-01-01T00:00:00Z") }.toTypedArray()))!!
        assertEquals(titles.map { it.second }, feed.videos.map { it.title })
        val long = YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Wort ".repeat(2_000), "2026-01-01T00:00:00Z", author = "Name ".repeat(60))))!!
        assertTrue(long.videos[0].title.length in 1..YouTubeChannelFeed.MAX_TITLE)
        assertTrue(long.videos[0].channelTitle.length in 1..YouTubeChannelFeed.MAX_CHANNEL_TITLE)
        assertEquals(long.videos[0].channelTitle, long.channelTitle)
        // A name that does not end within the limit of a field is not a name; the video itself stays.
        val endless = YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Titel", "2026-01-01T00:00:00Z", author = "Name ".repeat(2_000))))!!
        assertEquals("", endless.videos.single().channelTitle)
    }

    @Test fun declarationsAndEntitiesAreNeverExpanded() {
        val bomb = """<?xml version="1.0"?>
            <!DOCTYPE feed [
              <!ENTITY lol "lol">
              <!ENTITY lol2 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">
              <!ENTITY lol3 "&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;">
              <!ENTITY xxe SYSTEM "file:///data/data/secret">
            ]>""" + feed(entry("BBBBBBBBBBB", "&lol3; &xxe;", "2026-01-01T00:00:00Z"))
        val feed = YouTubeChannelFeed.parse(bomb)!!
        assertEquals("&lol3; &xxe;", feed.videos.single().title)
    }

    @Test fun whatIsNotAFeedIsNotRead() {
        listOf("", " ", "{\"items\":[]}", "<html><body><entry><yt:videoId>BBBBBBBBBBB</yt:videoId></entry></body></html>",
            "<rss version=\"2.0\"><channel><item><title>x</title></item></channel></rss>", "<feeds></feeds>", "feed", "\u0000".repeat(1_000)).forEach {
            assertNull(it.take(30), YouTubeChannelFeed.parse(it))
        }
        assertNotNull(YouTubeChannelFeed.parse("<feed></feed>"))
        assertTrue(YouTubeChannelFeed.parse("<feed xmlns=\"http://www.w3.org/2005/Atom\"/>")!!.videos.isEmpty())
    }

    @Test fun staysWithinItsLimitsOnOversizedAndBrokenInput() {
        fun id(number: Int) = "V" + number.toString().padStart(10, '0')
        // More entries than are kept.
        val many = YouTubeChannelFeed.parse(feed(*(0 until 120).map { entry(id(it), "Titel $it", "2026-01-01T00:00:00Z") }.toTypedArray()))!!
        assertEquals(YouTubeChannelFeed.MAX_VIDEOS, many.videos.size)
        assertEquals(id(0), many.videos.first().video.videoId)
        // Nothing but broken entries: the reader gives up after a fixed number of blocks instead of walking them all.
        val start = System.nanoTime()
        val junk = YouTubeChannelFeed.parse("<feed>" + "<entry><title>x</title></entry>".repeat(15_000) + entry("BBBBBBBBBBB", "Zu spät", "2026-01-01T00:00:00Z") + "</feed>")!!
        assertTrue(junk.videos.isEmpty())
        // An entry larger than a block is skipped, the next one is read.
        val huge = entry("BBBBBBBBBBB", "Riesig", "2026-01-01T00:00:00Z").replace("</media:description>", "x".repeat(60_000) + "</media:description>")
        val afterHuge = YouTubeChannelFeed.parse(feed(huge, entry("CCCCCCCCCCC", "Danach", "2026-01-01T00:00:00Z")))!!
        assertEquals(listOf("CCCCCCCCCCC"), afterHuge.videos.map { it.video.videoId })
        // Cut off in the middle of the last entry: the complete ones stay.
        val whole = feed(entry("BBBBBBBBBBB", "Ganz", "2026-01-01T00:00:00Z"), entry("CCCCCCCCCCC", "Abgeschnitten", "2026-01-01T00:00:00Z"))
        val cut = YouTubeChannelFeed.parse(whole.substring(0, whole.lastIndexOf("<media:group>")))!!
        assertEquals(listOf("BBBBBBBBBBB"), cut.videos.map { it.video.videoId })
        // Behind the input limit nothing is read.
        val padded = "<feed>" + " ".repeat(YouTubeChannelFeed.MAX_INPUT_CHARACTERS) + entry("BBBBBBBBBBB", "Hinter der Grenze", "2026-01-01T00:00:00Z") + "</feed>"
        assertTrue(YouTubeChannelFeed.parse(padded)!!.videos.isEmpty())
        // Unclosed tags and a megabyte of angle brackets end without a result and without hanging.
        assertTrue(YouTubeChannelFeed.parse("<feed><entry><title>" + "<".repeat(1_000_000))!!.videos.isEmpty())
        assertTrue(YouTubeChannelFeed.parse("<feed>" + "<entry ".repeat(100_000))!!.videos.isEmpty())
        assertTrue(YouTubeChannelFeed.parse("<feed><entry>" + "<yt:videoId".repeat(100_000) + "</entry></feed>")!!.videos.isEmpty())
        assertTrue("took too long", System.nanoTime() - start < 20_000_000_000L)
    }

    @Test fun handsTheNewestVideosToTheStageAsOneDirective() {
        val feed = YouTubeChannelFeed.parse(feed(
            entry("BBBBBBBBBBB", "Erstes; mit Strichpunkt", "2026-01-01T00:00:00Z"),
            entry("CCCCCCCCCCC", "Zweites | mit Strich ]] und [[GROSS zahl | x | 1]]", "2026-01-03T00:00:00Z"),
            entry("DDDDDDDDDDD", "Ohne Datum", null),
            entry("EEEEEEEEEEE", "Drittes = neu", "2026-01-02T00:00:00Z")))!!
        assertEquals("[[D4 liste | Neu von Beispielkanal | Zweites mit Strich und GROSS zahl x 1; Drittes neu; Erstes mit Strichpunkt]]",
            MediaStage.newestVideos(feed))
        assertTrue(MediaStage.newestVideos(feed, "D2").startsWith("[[D2 liste | "))
        listOf("", "D5", "TAFEL", "D1]] [[GROSS", "d1").forEach { assertEquals(it, "", MediaStage.newestVideos(feed, it)) }
        // The strict one-line form of the stage: no bracket, no bar and no line break inside a cell.
        val strict = Regex("""\[\[D[1-4] liste \| [^\[\]|\n;]{1,48} \| [^\[\]|\n]{1,400}]]""")
        val many = YouTubeChannelFeed.parse(feed(*(0 until 30).map {
            entry("V" + it.toString().padStart(10, '0'), "Sehr langer Titel Nummer $it " + "x".repeat(300), "2026-01-01T00:00:${it.toString().padStart(2, '0')}Z",
                author = "Kanal mit sehr langem Namen " + "y".repeat(200))
        }.toTypedArray()))!!
        val directive = MediaStage.newestVideos(many)
        assertTrue(directive, strict.matches(directive))
        assertEquals(MediaStage.MAX_ITEMS, directive.substringAfterLast(" | ").split("; ").size)
        assertTrue(directive.contains("Nummer 29 "))
        assertFalse(directive.contains("Nummer 24 "))
        assertEquals("", MediaStage.newestVideos(YouTubeChannelFeed.parse(feed(entry("BBBBBBBBBBB", "Ohne Datum", null)))!!))
        assertEquals("[[D4 liste | Neue Videos | Eins]]", MediaStage.newestVideos(ChannelFeed("", "", listOf(
            ChannelVideo(MediaReference.YouTubeVideo("BBBBBBBBBBB"), channel, "Eins", "", 1L, null)))))
    }
}
