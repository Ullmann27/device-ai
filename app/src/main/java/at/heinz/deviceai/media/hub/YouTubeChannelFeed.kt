package at.heinz.deviceai.media.hub

import at.heinz.deviceai.cognitive.NewsFeedParser

/** One video of a channel feed. Everything in it is untrusted external data, bounded and reduced to plain text. */
data class ChannelVideo(
    val video: MediaReference.YouTubeVideo,
    val channelId: String,
    val title: String,
    val channelTitle: String,
    val publishedAtMillis: Long?,
    val updatedAtMillis: Long?
)

/** [channelId] and [channelTitle] are empty when the feed's videos do not agree on them or it does not say them. */
data class ChannelFeed(val channelId: String, val channelTitle: String, val videos: List<ChannelVideo>) {
    /**
     * The video published last. Only the publishing time decides, never the order of the feed; with no readable
     * time in the whole feed there is no answer (null) instead of a guess. Two videos of the same instant: the one
     * the feed lists first.
     */
    fun newest(includeShorts: Boolean = true): ChannelVideo? {
        var best: ChannelVideo? = null
        for (video in videos) {
            val time = video.publishedAtMillis ?: continue
            if (!includeShorts && video.video.short) continue
            if (best == null || time > best.publishedAtMillis!!) best = video
        }
        return best
    }
}

/**
 * Reads YouTube's Atom format for the videos of a channel – the format the YouTube Data API guide "Subscribe to Push
 * Notifications" documents (`<entry>` with `<yt:videoId>`, `<yt:channelId>`, `<title>`, `<link rel="alternate">`,
 * `<author><name>`, `<published>`, `<updated>`); a feed read on 2026-12-18 had the same structure with 15 entries.
 *
 * This object only reads text that was handed to it. How the text is obtained is a separate decision: YouTube
 * documents delivery by push (PubSubHubbub), while its robots.txt disallows `/feeds/videos.xml` and its terms forbid
 * automated access outside such permission. Nothing in here fetches anything.
 *
 * Like [NewsFeedParser] it is deliberately not an XML parser: it scans for entry blocks and reads a handful of
 * fields as text, so there are no entities to expand, no DTDs and no external references. Every bound is fixed.
 * An entry counts only with a well-formed video id; where `<yt:videoId>` and `<id>yt:video:…</id>` disagree the
 * entry is dropped. A feed that was cut off still yields its complete entries.
 */
object YouTubeChannelFeed {
    const val MAX_INPUT_CHARACTERS = 600_000
    const val MAX_VIDEOS = 50
    const val MAX_TITLE = 200
    const val MAX_CHANNEL_TITLE = 100
    private const val MAX_BLOCK = 40_000
    private const val MAX_FIELD = 4_000

    private val feedOpen = Regex("<feed(?=[\\s>])")
    private val entryOpen = Regex("<entry(?=[\\s>])")
    private val linkTag = Regex("<link(?=[\\s/])([^<>]{0,1000})>")
    private val relation = Regex("(?:^|\\s)rel\\s*=\\s*(?:\"([^\"]{0,40})\"|'([^']{0,40})')")
    private val address = Regex("(?:^|\\s)href\\s*=\\s*(?:\"([^\"]{0,600})\"|'([^']{0,600})')")
    private val videoTag = Regex("yt:video:([A-Za-z0-9_-]{11})")

    /** Null when [raw] is not an Atom feed at all; a feed without usable entries has no videos. */
    fun parse(raw: String): ChannelFeed? {
        val text = if (raw.length > MAX_INPUT_CHARACTERS) raw.substring(0, MAX_INPUT_CHARACTERS) else raw
        val root = feedOpen.find(text) ?: return null
        val firstEntry = entryOpen.find(text, root.range.last)?.range?.first ?: text.length
        val head = text.substring(root.range.last, minOf(firstEntry, root.range.last + MAX_BLOCK))
        val videos = ArrayList<ChannelVideo>()
        val seen = HashSet<String>()
        var position = firstEntry
        // Every found block is looked at once; a feed made of thousands of broken entries ends at the limit too.
        var blocks = 0
        while (videos.size < MAX_VIDEOS && blocks < MAX_VIDEOS * 4) {
            val open = entryOpen.find(text, position) ?: break
            val tagEnd = text.indexOf('>', open.range.last)
            if (tagEnd < 0) break
            val close = text.indexOf("</entry>", tagEnd)
            if (close < 0) break // cut-off tail: the incomplete last entry is ignored
            position = close + "</entry>".length
            blocks++
            if (close - tagEnd > MAX_BLOCK) continue
            val video = entry(text.substring(tagEnd + 1, close)) ?: continue
            if (seen.add(video.video.videoId)) videos += video
        }
        val channels = videos.map { it.channelId }.distinct()
        val channelId = channels.singleOrNull()
            ?: element(head, "yt:channelId")?.let(::field)?.takeIf(MediaIds::isYouTubeChannelId).takeIf { channels.isEmpty() }
            ?: ""
        // The feed's own <title> is not the channel's name in the documented format ("YouTube video feed").
        val titles = videos.map { it.channelTitle }.distinct()
        val channelTitle = if (videos.isNotEmpty()) titles.singleOrNull().orEmpty() else author(head)
        return ChannelFeed(channelId, channelTitle, videos)
    }

    private fun author(block: String): String = element(block, "author")?.let { element(it, "name") }
        ?.let { MediaText.plain(NewsFeedParser.plain(it, MAX_CHANNEL_TITLE), MAX_CHANNEL_TITLE) }.orEmpty()

    private fun entry(block: String): ChannelVideo? {
        val named = element(block, "yt:videoId")?.let(::field)
        val tagged = element(block, "id")?.let(::field)?.let { videoTag.matchEntire(it)?.groupValues?.get(1) }
        val videoId = when {
            named != null && tagged != null && named != tagged -> return null
            else -> named ?: tagged
        }?.takeIf(MediaIds::isYouTubeVideoId) ?: return null
        val channelId = element(block, "yt:channelId")?.let(::field)?.takeIf(MediaIds::isYouTubeChannelId) ?: return null
        val title = MediaText.plain(NewsFeedParser.plain(element(block, "title") ?: return null, MAX_TITLE), MAX_TITLE)
        if (title.isEmpty()) return null
        return ChannelVideo(MediaReference.YouTubeVideo(videoId, short = short(block, videoId)), channelId, title,
            author(block), date(block, "published"), date(block, "updated"))
    }

    /** A Shorts video carries `…/shorts/VIDEO_ID` as its alternate link (observed 2026-12-18, not documented). */
    private fun short(block: String, videoId: String): Boolean = linkTag.findAll(block).take(6).any { tag ->
        val attributes = tag.groupValues[1]
        val rel = relation.find(attributes)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        val href = address.find(attributes)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        (rel == null || rel == "alternate") && href != null &&
            (MediaReferences.parse(href) as? MediaReference.YouTubeVideo)?.let { it.short && it.videoId == videoId } == true
    }

    private fun date(block: String, name: String): Long? =
        element(block, name)?.let(::field)?.let(NewsFeedParser::parseDate)?.takeIf { it in 0..MAX_TIME_MILLIS }

    /** Trimmed text of a field that must be a bare value: anything with markup or an entity in it is not one. */
    private fun field(inner: String): String? = inner.trim().takeIf { it.length in 1..64 && it.none { c -> c == '<' || c == '&' || c.isISOControl() } }

    /** Inner text of the first `<name …>…</name>` of [block] with exactly this name; null when absent or unclosed. */
    private fun element(block: String, name: String): String? {
        var from = 0
        repeat(4) {
            val open = block.indexOf("<$name", from)
            if (open < 0) return null
            val after = open + name.length + 1
            if (after >= block.length) return null
            val next = block[after]
            if (next != '>' && !next.isWhitespace()) { from = after; return@repeat }
            val tagEnd = block.indexOf('>', after)
            if (tagEnd < 0) return null
            if (block[tagEnd - 1] == '/') { from = tagEnd + 1; return@repeat }
            val close = block.indexOf("</$name>", tagEnd)
            if (close < 0) return null
            return block.substring(tagEnd + 1, minOf(close, tagEnd + 1 + MAX_FIELD))
        }
        return null
    }

    /** 1 January 2100: a later time in a feed is not a publishing time. */
    private const val MAX_TIME_MILLIS = 4_102_444_800_000L
}
