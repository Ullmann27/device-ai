package at.heinz.deviceai.documents.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Numbers as the owner says or types them: every value as said, or no list at all – never a guess. */
class StudioDataReaderTest {
    private fun read(text: String) = StudioDataReader.read(text)
    private fun pairs(text: String) = read(text)!!.entries.map { it.label to it.value }

    @Test fun labelledListsWithCommasSemicolonsAndUnd() {
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0, "März" to 4.0), pairs("Jänner 3, Februar 5 und März 4"))
        assertEquals(listOf("Wien" to 1.9, "Graz" to 0.3), pairs("Wien: 1,9; Graz: 0,3"))
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0), pairs("Jänner:3, Februar=5"))
        assertEquals(listOf("Forschung und Entwicklung" to 12.0, "Vertrieb" to 8.0), pairs("Forschung und Entwicklung 12, Vertrieb 8"))
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0, "März" to 4.0), pairs("Jänner 3 Februar 5, März 4"))
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0), pairs("jänner 3, februar 5"))
    }

    @Test fun germanFiguresAndNumberWords() {
        assertEquals(listOf(1234.5, 3.5, 12000.0, -3.0), read("A 1.234,5; B 3,5; C 12.000; D −3")!!.entries.map { it.value })
        assertEquals(listOf("" to 3.0, "" to 5.0, "" to 4.0), pairs("drei, fünf, vier"))
        assertEquals(listOf("" to 3.0, "" to 5.0, "" to 4.0, "" to 6.0), pairs("3 5 4 6"))
        assertEquals(listOf("Jänner" to 3.5, "Februar" to -2.0), pairs("Jänner drei komma fünf, Februar minus zwei"))
        assertEquals(25, StudioNumberWords.value("fünfundzwanzig"))
        assertEquals(2020, StudioNumberWords.value("zweitausendzwanzig"))
        assertEquals(112, StudioNumberWords.value("einhundertzwölf"))
        assertEquals(2, StudioNumberWords.value("zwo"))
        assertNull(StudioNumberWords.value("Kunden"))
        assertNull(StudioNumberWords.value("Hundertwasser"))
        assertNull(StudioNumberWords.value("Grundlagen"))
    }

    @Test fun unitsAreOneForTheWholeList() {
        assertEquals("kWh", read("Jänner 3 kWh, Februar 5 kWh")!!.unit)
        assertEquals("%", read("Wien 12%, Graz 7%")!!.unit)
        assertEquals("€", read("Miete €800, Essen €300")!!.unit)
        assertEquals("Mio. €", read("Wien 1,9 Mio. Euro, Graz 0,3 Mio. Euro")!!.unit)
        assertEquals("€", read("Miete 800, Essen 300, Freizeit 150 in Euro")!!.unit)
        assertEquals("Tsd. €", read("Wien 12, Graz 7 (Angaben in Tausend Euro)")!!.unit)
        assertEquals("Kisten", read("Äpfel 12 Kisten, Birnen 7 Kisten")!!.unit)
        // A known unit said once stands for the whole list.
        assertEquals("kWh", read("Jänner 3 kWh, Februar 5")!!.unit)
        // Two units, or a word that is a unit for one value only: not one list.
        assertNull(read("Jänner 3 kg, Februar 5 km"))
        assertNull(read("Äpfel 12 Kisten, Birnen 7"))
        // A scale at one value only would make the others millions: not one list either.
        assertNull(read("Wien 2 Mio., Graz 300.000"))
        // A list from an answer carries its unit at every value or at none.
        assertNull(StudioDataReader.read("Jänner 3 kWh, Februar 5", strict = true))
        assertEquals("kWh", StudioDataReader.read("Jänner 3 kWh, Februar 5 kWh", strict = true)!!.unit)
        assertEquals(listOf(3.0, 5.0), StudioDataReader.read("Jänner 3, Februar 5", strict = true)!!.entries.map { it.value })
    }

    @Test fun yearsQuartersAndOrdinalsAreNames() {
        assertEquals(listOf("2019" to 4.5, "2020" to 5.1), pairs("2019 4,5 2020 5,1"))
        assertEquals(listOf("2019" to 4.5, "2020" to 5.1), pairs("2019: 4,5; 2020: 5,1"))
        assertEquals(listOf("1. Quartal" to 5.0, "2. Quartal" to 7.0), pairs("1. Quartal 5, 2. Quartal 7"))
        assertEquals(listOf("Q1" to 3.0, "Q2" to 5.0), pairs("Q1 3, Q2 5"))
        assertEquals(listOf("Quartal 1" to 5.0, "Quartal 2" to 7.0), pairs("Quartal 1 5, Quartal 2 7"))
    }

    @Test fun boundsAndMixturesAreNotRead() {
        assertNull(read("Jänner über 3, Februar 5"))
        assertNull(read("Jänner mehr als 3, Februar 5"))
        assertNull(read("Jänner bis zu 7, Februar 3"))
        assertNull(read("3, Februar 5"))
        assertNull(read("Jänner 3"))
        assertNull(read("Jänner, Februar"))
        assertNull(read("A 1, B " + "9".repeat(17)))
        assertNull(read((1..121).joinToString(", ") { "W$it $it" }))
        assertEquals(120, read((1..120).joinToString(", ") { "W$it $it" })!!.entries.size)
        // „etwa 3“ is printed as 3, as the owner said it; the word does not become part of the name.
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0), pairs("Jänner etwa 3, Februar rund 5"))
        // A range in a name is a name.
        assertEquals(listOf("Jänner bis März" to 12.0, "April bis Juni" to 15.0), pairs("Jänner bis März 12, April bis Juni 15"))
    }
}
