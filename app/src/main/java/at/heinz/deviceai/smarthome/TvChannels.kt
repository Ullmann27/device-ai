package at.heinz.deviceai.smarthome

import java.util.Locale

/** One station as the television itself lists it. */
internal data class TvChannel(
    /** The television's own identifier, sent back unchanged to tune to the station. */
    val id: String,
    /** The position as the television shows it: `4`, or major-minor like `4-1`. */
    val number: String,
    val name: String
)

internal sealed interface TvChannelMatch {
    data class Found(val channel: TvChannel) : TvChannelMatch
    /**
     * Several different stations fit, or one whose name merely begins like the spoken one before a number; the owner
     * is asked which one he means, nothing is chosen for him.
     */
    data class Ambiguous(val candidates: List<TvChannel>) : TvChannelMatch
    data object None : TvChannelMatch
}

/**
 * Finds the station the owner meant in the television's own station list – by its number („schalte auf 4“) or by
 * its name as spoken („ORF eins“, „Pro Sieben“, „das Erste“).
 *
 * No station is ever guessed: a name fits only when its normalised form equals a station's or is the beginning of
 * exactly one and no digit follows that beginning; there is no „closest“ match. The station list is data from the television and therefore untrusted:
 * it is bounded and its names are never interpreted, only compared.
 */
internal object TvChannels {
    const val MAX_CHANNELS = 5_000
    const val MAX_CANDIDATES = 5
    private const val MAX_KEY = 64

    /** Picture quality marks at the end of a list name; „ZDF HD“ and „ZDF“ are the same station to the owner. */
    private val quality = setOf("hd", "uhd", "sd", "fhd", "4k")
    /** Longest first, so that „zwoelf“ is read before the „elf“ inside it. */
    private val numberWords = listOf("zwoelf" to "12", "sieben" to "7", "sechs" to "6", "fuenf" to "5", "eins" to "1",
        "zwei" to "2", "drei" to "3", "vier" to "4", "acht" to "8", "neun" to "9", "zehn" to "10", "null" to "0", "elf" to "11")
    /**
     * What German viewers call the two public main programmes; both forms are tried against the list. Built lazily
     * in comparison form, because [key] writes the „zwei“ in „das Zweite“ as a digit like everywhere else.
     */
    private val spokenAliases: Map<String, List<String>> by lazy {
        mapOf("das erste" to listOf("ard"), "erste" to listOf("das erste", "ard"), "ersten" to listOf("das erste", "ard"),
            "ard" to listOf("das erste"), "das zweite" to listOf("zdf"), "zweite" to listOf("zdf"),
            "zweiten" to listOf("zdf")).entries.associate { (spoken, names) -> key(spoken) to names.map(::key) }
    }

    fun byNumber(number: Int, channels: List<TvChannel>): TvChannelMatch {
        if (number !in 0..9_999) return TvChannelMatch.None
        val wanted = number.toString()
        val list = channels.take(MAX_CHANNELS)
        val exact = list.filter { position(it.number) == wanted }
        // Without a plain position of that number, a single major-minor station of that major number is meant.
        val hits = exact.ifEmpty { list.filter { position(it.number.substringBefore('-').substringBefore('.')) == wanted } }
        return result(hits)
    }

    fun byName(spoken: String, channels: List<TvChannel>): TvChannelMatch {
        val wanted = key(spoken)
        if (wanted.isEmpty()) return TvChannelMatch.None
        val keyed = channels.take(MAX_CHANNELS).map { key(it.name) to it }.filter { it.first.isNotEmpty() }
        val forms = listOf(wanted) + spokenAliases[wanted].orEmpty()
        val exact = keyed.filter { it.first in forms }
        if (exact.isNotEmpty()) return result(exact.map { it.second }, sameStation = exact.map { it.first }.distinct().size == 1)
        // The beginning of a name („Pro Sieben“ for „ProSieben Austria“) counts only from three characters on.
        if (wanted.length < 3) return TvChannelMatch.None
        val begins = keyed.filter { it.first.startsWith(wanted) }
        // Where a digit follows the spoken beginning, the list's station is another one („RTL“ is not „RTL ZWEI“,
        // „ORF 1“ is not a station numbered 10): such a hit is only ever offered for asking back, never taken.
        if (begins.any { it.first[wanted.length].isDigit() }) return TvChannelMatch.Ambiguous(begins.take(MAX_CANDIDATES).map { it.second })
        return result(begins.map { it.second }, sameStation = begins.map { it.first }.distinct().size == 1)
    }

    /**
     * The comparison form of a station name: lower case, umlauts written out, picture quality marks at the end
     * dropped, everything but letters and digits removed, number words written as digits („Pro Sieben“, „ProSieben“
     * and „Pro 7“ are all `pro7`). Both the spoken name and the list's names go through it.
     */
    fun key(name: String): String {
        val folded = name.take(200).lowercase(Locale.ROOT)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        val words = folded.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toMutableList()
        while (words.size > 1 && words.last() in quality) words.removeAt(words.size - 1)
        var joined = words.joinToString("")
        numberWords.forEach { (word, digit) -> joined = joined.replace(word, digit) }
        return joined.take(MAX_KEY)
    }

    private fun position(raw: String): String = raw.trim().trimStart('0').ifEmpty { if (raw.trim().isEmpty()) "" else "0" }

    /**
     * One hit is the answer. Several hits that are the same station under the same name (the HD and the SD entry)
     * are answered with the first HD entry, else the first in the television's order; different stations are never
     * decided here.
     */
    private fun result(hits: List<TvChannel>, sameStation: Boolean = false): TvChannelMatch = when {
        hits.isEmpty() -> TvChannelMatch.None
        hits.size == 1 -> TvChannelMatch.Found(hits[0])
        sameStation -> TvChannelMatch.Found(hits.firstOrNull { channel ->
            channel.name.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+")).lastOrNull { it.isNotEmpty() } in quality - "sd"
        } ?: hits[0])
        else -> TvChannelMatch.Ambiguous(hits.take(MAX_CANDIDATES))
    }
}
