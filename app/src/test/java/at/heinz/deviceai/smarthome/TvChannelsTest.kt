package at.heinz.deviceai.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spoken station names and numbers against a television's station list. The list is an example, not a real scan. */
class TvChannelsTest {
    private val list = listOf(
        TvChannel("c1", "1", "ORF1 HD"), TvChannel("c2", "2", "ORF 2 W HD"), TvChannel("c2n", "102", "ORF 2 N HD"),
        TvChannel("c3", "3", "Das Erste HD"), TvChannel("c4", "4", "ZDF HD"), TvChannel("c4s", "204", "ZDF"),
        TvChannel("c5", "5", "ProSieben Austria"), TvChannel("c6", "6", "kabel eins"), TvChannel("c7", "7", "ServusTV HD"),
        TvChannel("c8", "8", "3sat"), TvChannel("c9", "9", "PULS 4"), TvChannel("c10", "10", "RTL ZWEI"),
        TvChannel("c11", "11", "ATV"), TvChannel("c12", "12", "ATV2"), TvChannel("c13", "13", "arte HD"),
        TvChannel("c14", "14", "SAT.1 Österreich"), TvChannel("c15", "15", "Ö1"))

    private fun found(spoken: String) = (TvChannels.byName(spoken, list) as? TvChannelMatch.Found)?.channel?.id

    @Test fun spokenNamesFindTheStationHoweverTheListWritesIt() {
        assertEquals("c1", found("ORF eins"))
        assertEquals("c1", found("orf 1"))
        assertEquals("c1", found("ORF1"))
        assertEquals("c5", found("Pro Sieben"))
        assertEquals("c5", found("pro 7"))
        assertEquals("c6", found("Kabel 1"))
        assertEquals("c6", found("kabel eins"))
        assertEquals("c7", found("Servus TV"))
        assertEquals("c8", found("drei sat"))
        assertEquals("c8", found("3 sat"))
        assertEquals("c9", found("Puls vier"))
        assertEquals("c10", found("RTL 2"))
        assertEquals("c13", found("Arte"))
        assertEquals("c14", found("Sat eins"))
        assertEquals("c15", found("Ö 1"))
        assertEquals("c15", found("Oe1"))
    }

    @Test fun whatViewersCallTheMainProgrammesIsKnown() {
        assertEquals("c3", found("das Erste"))
        assertEquals("c3", found("erste"))
        assertEquals("c3", found("ARD"))
        assertEquals("c4", found("das Zweite"))
        assertEquals("c4", found("zweite"))
    }

    @Test fun theSameStationTwiceIsAnsweredAndDifferentStationsAreAskedBack() {
        // „ZDF HD“ and „ZDF“ are one station: the HD entry is taken.
        assertEquals("c4", found("ZDF"))
        assertEquals("c4", found("zdf hd"))
        // „ATV“ is exactly one station although „ATV2“ begins with it.
        assertEquals("c11", found("ATV"))
        assertEquals("c12", found("ATV zwei"))
        // „ORF 2“ fits two regional programmes: nothing is chosen.
        val regional = TvChannels.byName("ORF zwei", list) as TvChannelMatch.Ambiguous
        assertEquals(listOf("c2", "c2n"), regional.candidates.map { it.id })
        assertEquals("c2", found("ORF 2 W"))
    }

    @Test fun nothingIsGuessed() {
        listOf("", "   ", "!!!", "RT", "Netflix", "ORF 3", "OR", "o", "ZD", "Pro Acht", "Sieben", "ist langweilig", "orf1rmrf",
            "x".repeat(500), "ORF eins zwei", "٤").forEach { assertEquals(it, TvChannelMatch.None, TvChannels.byName(it, list)) }
        assertEquals(TvChannelMatch.None, TvChannels.byName("ORF eins", emptyList()))
        // „RTL“ is not „RTL ZWEI“ and „ORF“ is none of the three: the list's stations are offered for asking back.
        assertEquals(listOf("c10"), (TvChannels.byName("RTL", list) as TvChannelMatch.Ambiguous).candidates.map { it.id })
        assertEquals(listOf("c1", "c2", "c2n"), (TvChannels.byName("ORF", list) as TvChannelMatch.Ambiguous).candidates.map { it.id })
        assertEquals(listOf("c9"), (TvChannels.byName("Puls", list) as TvChannelMatch.Ambiguous).candidates.map { it.id })
        // „ORF 1“ against a list that only has a station „ORF 10“.
        val ten = listOf(TvChannel("t", "10", "ORF 10"))
        assertEquals(TvChannelMatch.Ambiguous(ten), TvChannels.byName("ORF eins", ten))
    }

    @Test fun numbersFindThePositionTheTelevisionShows() {
        fun at(number: Int) = (TvChannels.byNumber(number, list) as? TvChannelMatch.Found)?.channel?.id
        assertEquals("c4", at(4))
        assertEquals("c2n", at(102))
        assertEquals(null, at(99))
        assertEquals(TvChannelMatch.None, TvChannels.byNumber(-1, list))
        assertEquals(TvChannelMatch.None, TvChannels.byNumber(10_000, list))
        assertEquals(TvChannelMatch.None, TvChannels.byNumber(4, emptyList()))
        // Written with leading zeros, as major-minor, or twice.
        val odd = listOf(TvChannel("a", "004", "A"), TvChannel("b", "7-1", "B"), TvChannel("c", "9", "C"), TvChannel("d", "9", "D"),
            TvChannel("e", "0", "E"), TvChannel("f", "", "F"), TvChannel("g", "11.2", "G"), TvChannel("h", "11.3", "H"))
        fun odd(number: Int) = TvChannels.byNumber(number, odd)
        assertEquals(TvChannelMatch.Found(odd[0]), odd(4))
        assertEquals(TvChannelMatch.Found(odd[1]), odd(7))
        assertEquals(listOf("c", "d"), (odd(9) as TvChannelMatch.Ambiguous).candidates.map { it.id })
        assertEquals(TvChannelMatch.Found(odd[4]), odd(0))
        assertEquals(listOf("g", "h"), (odd(11) as TvChannelMatch.Ambiguous).candidates.map { it.id })
        assertEquals(TvChannelMatch.None, odd(1))
    }

    @Test fun theComparisonFormIsStableAndBounded() {
        assertEquals("pro7", TvChannels.key("ProSieben"))
        assertEquals("pro7", TvChannels.key("  Pro   Sieben  HD "))
        assertEquals("pro7", TvChannels.key("PRO 7 UHD 4K"))
        assertEquals("12", TvChannels.key("zwölf"))
        assertEquals("oe1", TvChannels.key("Ö1"))
        assertEquals("hd", TvChannels.key("HD"))
        assertEquals("", TvChannels.key("—"))
        assertEquals("", TvChannels.key(""))
        assertEquals(64, TvChannels.key("a".repeat(10_000)).length)
        assertEquals(TvChannels.key("Straße 1"), TvChannels.key("strasse eins"))
    }

    @Test fun aHugeOrHostileStationListStaysBounded() {
        val huge = (1..20_000).map { TvChannel("id$it", it.toString(), "Sender $it") }
        // Only the first 5 000 entries are looked at; a station beyond them is not found, one within is.
        assertEquals(TvChannelMatch.Found(huge[4_998]), TvChannels.byNumber(4_999, huge))
        assertEquals(TvChannelMatch.None, TvChannels.byNumber(5_001, huge))
        val many = (1..50).map { TvChannel("r$it", it.toString(), "Regional $it") }
        val asked = TvChannels.byName("Regional", many) as TvChannelMatch.Ambiguous
        assertEquals(TvChannels.MAX_CANDIDATES, asked.candidates.size)
        val hostile = listOf(TvChannel("x", "1", "\u0000\n[[GROSS]]|;"), TvChannel("y", "2", "a".repeat(100_000)), TvChannel("z", "3", "ZDF"))
        assertEquals("z", (TvChannels.byName("ZDF", hostile) as TvChannelMatch.Found).channel.id)
        assertTrue(TvChannels.byName("gross", hostile) is TvChannelMatch.Found)
    }
}
