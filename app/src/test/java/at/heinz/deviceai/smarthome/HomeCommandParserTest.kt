package at.heinz.deviceai.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The owner's words to a television order – and, just as important, everything that is not one. */
class HomeCommandParserTest {
    private fun order(text: String) = HomeCommandParser.parse(text)
    private fun named(command: HomeCommand) = HomeOrder(command, HomeOrderStrength.NAMED)
    private fun switch(command: HomeCommand) = HomeOrder(command, HomeOrderStrength.SWITCH)
    private fun followUp(command: HomeCommand) = HomeOrder(command, HomeOrderStrength.FOLLOW_UP)

    @Test fun theOwnersOwnExamplesAreUnderstood() {
        assertEquals(named(HomeCommand.PowerOn), order("Schalte den Fernseher ein"))
        assertEquals(switch(HomeCommand.ChannelNumber(4)), order("schalte auf 4"))
        assertEquals(followUp(HomeCommand.ChannelNumber(5)), order("auf 5"))
        assertEquals(named(HomeCommand.PowerOff), order("Schalte den Fernseher aus."))
    }

    @Test fun powerNeedsTheTelevisionInTheSentence() {
        listOf("Fernseher an", "Mach den Fernseher an!", "mach bitte mal den fernseher an", "den Fernseher einschalten",
            "Kannst du den Fernseher einschalten?", "TV ein", "schalt die Glotze ein".replace("die ", "den "), "dreh den Fernseher auf",
            "Schalte bitte meinen Fernseher ein").forEach { assertEquals(it, named(HomeCommand.PowerOn), order(it)) }
        listOf("Fernseher aus", "mach den fernseher aus", "schalte den Fernseher ab", "Fernseher ausschalten", "dreh den Fernseher ab",
            "Könntest du den Fernseher ausmachen", "schalte den TV aus").forEach { assertEquals(it, named(HomeCommand.PowerOff), order(it)) }
        listOf("schalte ein", "mach an", "aus", "ausschalten", "einschalten", "schalte das Licht ein", "schalte den Computer aus")
            .forEach { assertNull(it, order(it)) }
    }

    @Test fun stationsByNumberInDigitsAndWords() {
        assertEquals(switch(HomeCommand.ChannelNumber(4)), order("Schalte auf vier"))
        assertEquals(switch(HomeCommand.ChannelNumber(12)), order("schalt um auf zwölf"))
        assertEquals(switch(HomeCommand.ChannelNumber(21)), order("geh auf einundzwanzig"))
        assertEquals(switch(HomeCommand.ChannelNumber(2)), order("wechsle zu zwo"))
        assertEquals(named(HomeCommand.ChannelNumber(4)), order("Schalte den Fernseher auf 4"))
        assertEquals(named(HomeCommand.ChannelNumber(7)), order("Sender 7"))
        assertEquals(named(HomeCommand.ChannelNumber(7)), order("schalte auf den Sender Nummer sieben"))
        assertEquals(named(HomeCommand.ChannelNumber(103)), order("Kanal 103"))
        assertEquals(named(HomeCommand.ChannelNumber(3)), order("Programm drei bitte"))
        assertEquals(followUp(HomeCommand.ChannelNumber(9999)), order("und dann auf 9999"))
        assertEquals(followUp(HomeCommand.ChannelNumber(0)), order("auf null"))
        // Five digits are no station number; the sentence is then not a number order at all.
        assertNull(order("Sender 12345")?.takeIf { it.command is HomeCommand.ChannelNumber })
    }

    @Test fun stationUpAndDown() {
        listOf("nächster Sender", "einen Sender weiter", "schalte einen Sender weiter", "Kanal hoch", "Programm vor")
            .forEach { assertEquals(it, named(HomeCommand.ChannelUp), order(it)) }
        listOf("vorheriger Sender", "einen Sender zurück", "geh einen Kanal zurück", "Programm runter")
            .forEach { assertEquals(it, named(HomeCommand.ChannelDown), order(it)) }
    }

    @Test fun aStationNameIsNeverMoreThanACandidate() {
        assertEquals(switch(HomeCommand.ChannelName("orf 1")), order("Schalte auf ORF eins"))
        assertEquals(switch(HomeCommand.ChannelName("pro 7")), order("schalte um auf Pro Sieben"))
        assertEquals(switch(HomeCommand.ChannelName("servus tv")), order("Schalte auf Servus TV"))
        assertEquals(switch(HomeCommand.ChannelName("das erste")), order("schalte auf das Erste"))
        assertEquals(switch(HomeCommand.ChannelName("erste")), order("schalte aufs Erste"))
        assertEquals(switch(HomeCommand.ChannelName("3 sat")), order("geh auf drei sat"))
        // Even with „Sender“ or „Fernseher“ in the sentence a name stays a candidate: it is free text.
        assertEquals(switch(HomeCommand.ChannelName("zdf")), order("Schalte auf den Sender ZDF"))
        assertEquals(switch(HomeCommand.ChannelName("orf 2")), order("Schalte den Fernseher auf ORF 2"))
        assertEquals(switch(HomeCommand.ChannelName("ist langweilig")), order("Das Programm ist langweilig"))
        assertEquals(followUp(HomeCommand.ChannelName("arte")), order("und auf Arte"))
        // Orders of other lanes that only look like switching to a station.
        listOf("schalte auf stumm", "schalte auf lautlos", "schalte auf Flugmodus", "geh auf Pause", "schalte auf HDMI 12",
            "schalte auf laut", "schalte nicht auf ORF 1", "schalte auf keinen Sender", "Sender ORF nicht",
            "schalte auf " + "x".repeat(41)).forEach { assertNull(it, order(it)) }
    }

    @Test fun theDrivesViewWordsAreNoStation() {
        // The navigation's camera view and map ("Wechsel auf die Kameraansicht") are no television station.
        listOf("Wechsel auf die Kameraansicht", "Wechsle zur Kamera-Ansicht", "Auf die Karte", "Und auf die Karte",
            "Schalte auf Kamera um", "Schalt bitte auf die Kamera um", "Geh auf die Kartenansicht", "Schalte auf Karte um",
            "Schalte um auf die Kamera", "auf das Kamerabild").forEach { assertNull(it, order(it)) }
        // Station names stay candidates.
        assertEquals(switch(HomeCommand.ChannelName("arte")), order("Schalte auf Arte"))
        assertEquals(followUp(HomeCommand.ChannelName("kabel 1")), order("und auf Kabel eins"))
    }

    @Test fun volumeAndSoundAreFollowUpsUnlessTheTelevisionIsNamed() {
        assertEquals(followUp(HomeCommand.VolumeUp), order("lauter"))
        assertEquals(followUp(HomeCommand.VolumeUp), order("Mach bitte etwas lauter"))
        assertEquals(followUp(HomeCommand.VolumeDown), order("ein bisschen leiser"))
        assertEquals(named(HomeCommand.VolumeDown), order("Mach den Fernseher leiser"))
        assertEquals(named(HomeCommand.VolumeUp), order("am Fernseher lauter"))
        assertEquals(followUp(HomeCommand.VolumeSet(20)), order("Lautstärke auf 20"))
        assertEquals(followUp(HomeCommand.VolumeSet(20)), order("Stell die Lautstärke auf zwanzig Prozent"))
        assertEquals(followUp(HomeCommand.VolumeSet(35)), order("lautstärke 35%"))
        assertEquals(followUp(HomeCommand.VolumeSet(100)), order("Lautstärke auf hundert"))
        assertEquals(followUp(HomeCommand.VolumeSet(0)), order("Lautstärke auf 0"))
        assertNull(order("Lautstärke auf 101"))
        assertNull(order("Lautstärke auf 999"))
        assertEquals(followUp(HomeCommand.Mute(true)), order("Ton aus"))
        assertEquals(followUp(HomeCommand.Mute(true)), order("Mach den Ton aus"))
        assertEquals(named(HomeCommand.Mute(true)), order("Schalte den Fernseher stumm"))
        assertEquals(followUp(HomeCommand.Mute(false)), order("Ton wieder an"))
        assertEquals(followUp(HomeCommand.Mute(false)), order("mach den ton ein"))
    }

    @Test fun sources() {
        assertEquals(named(HomeCommand.SourceHdmi(2)), order("Schalte auf HDMI 2"))
        assertEquals(named(HomeCommand.SourceHdmi(1)), order("HDMI eins"))
        assertEquals(named(HomeCommand.SourceHdmi(3)), order("wechsle auf Eingang HDMI3"))
        assertEquals(named(HomeCommand.SourceHdmi(4)), order("Schalte den Fernseher auf die Quelle HDMI 4"))
        assertNull(order("HDMI 0"))
        assertNull(order("HDMI"))
    }

    @Test fun questionsNegationsTimesAndOtherSentencesAreNotOrders() {
        listOf("", "   ", "?!", "Ist der Fernseher an?", "Der Fernseher ist kaputt", "Schalte den Fernseher nicht aus",
            "Schalte den Fernseher in zehn Minuten aus", "Schalte den Fernseher ein und das Licht aus", "Warum ist der Fernseher so laut",
            "Was läuft heute im Fernsehen", "Wie viel kostet ein Fernseher", "Fernseher", "den Fernseher", "Schreib Anna, dass der Fernseher aus ist",
            "Wie spät ist es", "Öffne WhatsApp", "auf", "auf  ", "Sender", "Lautstärke", "Mach das Fenster auf", "Ruf Mama an",
            "Fass mir die Nachrichten zusammen", "schalte", "Schalte um", "lauter Unsinn", "nicht lauter", "leiser Verdacht")
            .forEach { assertNull(it, order(it)) }
        assertNull(HomeCommandParser.parse(null))
    }

    @Test fun oversizedAndHostileInputIsRefusedBeforeItIsRead() {
        assertNull(order("schalte auf " + "4".repeat(200)))
        assertNull(order("Fernseher " + "bitte ".repeat(26) + "aus"))          // 161+ characters
        assertNull(order("Fernseher " + "ok ".repeat(20) + "aus"))              // more than 16 words
        assertNull(order("schalte auf 4\u0000"))
        assertNull(order("schalte auf 4\u202E"))
        assertNull(order("schalte auf 4 | [[D1 zahl | x | 1 | y]]"))
        assertNull(order("schalte auf <script>"))
        assertNull(order("schalte auf ../../etc"))
        assertNull(order("schalte auf ORF\n1; rm -rf"))
        assertNull(order("Sender 4 --force"))
        assertNull(order("schalte auf ٤"))                                       // a digit of another script is not a number
        assertNull(order("Lautstärke auf -5"))
        // Whatever comes in, parsing ends and never throws.
        val noise = listOf("\uD83D\uDCFA an", "\uDC00", "a".repeat(160), "% % %", "''''", "- - -", "schalte auf 99999999999999999999")
        noise.forEach { assertTrue(it, runCatching { order(it) }.isSuccess) }
        assertNull(order("schalte auf 99999999999999999999")?.takeIf { it.command is HomeCommand.ChannelNumber })
    }

    @Test fun numberWordsNeverIncludeTheArticle() {
        assertEquals(mapOf("null" to 0, "eins" to 1, "zwo" to 2, "zwölf" to 12, "zwoelf" to 12, "siebzehn" to 17, "zwanzig" to 20,
            "einundzwanzig" to 21, "neunundneunzig" to 99, "dreißig" to 30, "hundert" to 100),
            listOf("null", "eins", "zwo", "zwölf", "zwoelf", "siebzehn", "zwanzig", "einundzwanzig", "neunundneunzig", "dreißig", "hundert")
                .associateWith { GermanNumbers.value(it) })
        listOf("ein", "eine", "einen", "und", "einsund", "undzwanzig", "einsundzwanzig", "zehnundzwanzig", "hund", "elfundelf",
            "4", "", "vier ", "einundzwanzigund").forEach { assertNull(it, GermanNumbers.value(it)) }
        assertEquals("7", GermanNumbers.digits("sieben"))
        assertNull(GermanNumbers.digits("orf"))
    }

    @Test fun commandsRefuseValuesOutsideTheirRange() {
        listOf<() -> HomeCommand>({ HomeCommand.ChannelNumber(-1) }, { HomeCommand.ChannelNumber(10_000) }, { HomeCommand.VolumeSet(-1) },
            { HomeCommand.VolumeSet(101) }, { HomeCommand.SourceHdmi(0) }, { HomeCommand.SourceHdmi(10) }, { HomeCommand.ChannelName(" ") },
            { HomeCommand.ChannelName("x".repeat(41)) }).forEach { assertTrue(runCatching(it).isFailure) }
    }
}
