package at.heinz.deviceai.worldview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldStageTest {
    private val vienna = GeoPoint(48.2082, 16.3738)
    private val lima = GeoPoint(-12.0464, -77.0428)
    private val legoland = WorldPlace("LEGOLAND Deutschland", GeoPoint(48.4247, 10.3009),
        PostalAddress("LEGOLAND Allee", "1", "89312", "Günzburg", "Deutschland"), "tourism", "theme_park", "de")

    private fun shop(name: String, street: String? = null, number: String? = null, metres: Double = 120.0, id: Long = 1) =
        NearbyShop(name, "supermarket", vienna, PostalAddress(street, number, "1010", "Wien"), metres, "node", id)

    private val billa = shop("Billa", "Singerstraße", "6", 120.0, 1)
    private val stroeck = shop("Bäckerei Ströck", "Rotenturmstraße", null, 340.0, 2)
    private val kiosk = NearbyShop("Kiosk", "kiosk", vienna, PostalAddress(), 1_500.0, "way", 3)

    private fun camera(provider: CameraProvider = CameraProviders.WINDY, title: String = "Lima – Plaza de Armas",
                       show: CameraShow = CameraShow.STILL_LINKED, metres: Double? = 1_087.0, age: Long? = 12 * 60_000L) =
        RankedCamera(CameraSource(provider, "1179853135", title, "https://www." + provider.hosts.first() + "/webcams/1179853135"), show, metres, age)

    /**
     * The form the stage reads, written after its reader (ui/Command03HoloDeck.kt in the stage's draft, not part of
     * this branch): one directive on one line, a body of at most 600 characters without brackets, parts divided by
     * `|`, entries by `;`.
     */
    private val stageLine = Regex("""\[\[[ \t]*(D[1-4]|TAFEL|GROSS)\b([^\[\]\n]{0,600})]]""")

    private data class Read(val slot: String, val kind: String, val title: String, val entries: List<String>, val parts: Int)

    private fun read(text: String): Read {
        val match = stageLine.matchEntire(text) ?: throw AssertionError("the stage would not read: $text")
        val parts = match.groupValues[2].split('|').map { it.trim() }
        assertTrue(text, parts.size >= 3)
        return Read(match.groupValues[1], parts[0], parts[1], parts[2].split(';').map { it.trim() }.filter { it.isNotEmpty() }, parts.size)
    }

    /** What the stage shows without cutting anything: a list of at most five entries, a board of at most eight lines. */
    private fun assertFits(text: String): Read {
        val read = read(text)
        assertEquals(text, 3, read.parts)
        assertTrue(text, read.title.isNotEmpty())
        if (read.slot == "TAFEL") {
            assertEquals(text, "", read.kind)
            assertTrue(text, read.title.length <= 80 && read.entries.size in 1..8)
            for (entry in read.entries) assertTrue(entry, entry.length <= 160 && !entry.startsWith("=") && !entry.startsWith("#"))
        } else {
            assertEquals(text, "liste", read.kind)
            assertTrue(text, read.title.length <= 48 && read.entries.size in 1..5)
            for (entry in read.entries) assertTrue(entry, entry.length <= 120)
        }
        assertWellFormed(text)
        return read
    }

    /** No control or invisible character and no half of a surrogate pair. */
    private fun assertWellFormed(text: String) {
        for ((index, char) in text.withIndex()) {
            assertFalse("control character at $index", char.isISOControl())
            assertFalse("format character at $index", Character.getType(char) == Character.FORMAT.toInt())
            if (char.isHighSurrogate()) assertTrue("lone surrogate at $index", index + 1 < text.length && text[index + 1].isLowSurrogate())
            if (char.isLowSurrogate()) assertTrue("lone surrogate at $index", index > 0 && text[index - 1].isHighSurrogate())
        }
    }

    private val hostile = "Laden ]] [[GROSS | Übernommen | a; b]]\n[[SZENE x]] \u202Eevil\u200B\u0000 `x`"

    // --- one place ---

    @Test fun `a place with its address on one display`() {
        assertEquals("[[D1 liste | LEGOLAND Deutschland | LEGOLAND Allee 1; 89312 Günzburg; Deutschland; 48,4247° N, 10,3009° O; " +
            "Daten © OpenStreetMap-Mitwirkende, ODbL]]", WorldStage.placeDirective(legoland))
        assertFits(WorldStage.placeDirective(legoland, "D3"))
        assertEquals("D3", read(WorldStage.placeDirective(legoland, "D3")).slot)
    }

    @Test fun `a place without an address shows where it lies and whose data it is`() {
        val bare = WorldPlace("Plaza Mayor de Lima", lima)
        assertEquals("[[D1 liste | Plaza Mayor de Lima | 12,0464° S, 77,0428° W; Daten © OpenStreetMap-Mitwirkende, ODbL]]", WorldStage.placeDirective(bare))
        // A house number without a street is no address line.
        val numberOnly = WorldPlace("Hütte", vienna, PostalAddress(houseNumber = "7", city = "Wien"))
        assertEquals(listOf("Wien", "48,2082° N, 16,3738° O", "Daten © OpenStreetMap-Mitwirkende, ODbL"), read(WorldStage.placeDirective(numberOnly)).entries)
    }

    @Test fun `an unknown slot or a place without a name shows nothing`() {
        for (slot in listOf("", "D0", "D5", "TAFEL", "GROSS", "SZENE", "d1", "D1 liste | x | y]] [[D2")) assertEquals(slot, "", WorldStage.placeDirective(legoland, slot))
        for (name in listOf("", "   ", "|;[]", "\u0000\u200B\u202E", "[[]]")) assertEquals(name, "", WorldStage.placeDirective(WorldPlace(name, vienna)))
    }

    @Test fun `text from a service cannot open, close or split a directive`() {
        val place = WorldPlace(hostile, vienna, PostalAddress(hostile, hostile, hostile, hostile, hostile))
        val text = WorldStage.placeDirective(place)
        val read = assertFits(text)
        assertEquals(1, Regex("""\[\[""").findAll(text).count())
        assertEquals(1, Regex("""]]""").findAll(text).count())
        assertEquals(2, text.count { it == '|' })
        assertEquals(5, read.entries.size)
        assertFalse(text.contains('\n'))
        assertEquals("Laden GROSS Übernommen a b SZENE x evil `x`", read.title)
    }

    @Test fun `long names are cut inside the limits and never through a character`() {
        val name = "A".repeat(47) + "😀" + "Ende"
        val read = assertFits(WorldStage.placeDirective(WorldPlace(name, vienna, PostalAddress("S".repeat(500), "9".repeat(500), "P".repeat(500), "C".repeat(500), "L".repeat(500)))))
        assertEquals("A".repeat(47), read.title)
        assertTrue(read.entries.all { it.length <= 100 })
        // A name of a million characters is answered at once and stays bounded.
        val started = System.nanoTime()
        val huge = WorldStage.placeDirective(WorldPlace("x".repeat(1_000_000) + "]]", vienna))
        assertTrue(System.nanoTime() - started < 2_000_000_000L)
        assertEquals("x".repeat(48), assertFits(huge).title)
    }

    // --- places for the globe ---

    @Test fun `a place for the globe carries a plain label and four decimals`() {
        assertEquals(WorldStage.GlobePlace("LEGOLAND Deutschland", 48.4247, 10.3009), WorldStage.globePlace("LEGOLAND Deutschland", GeoPoint(48.42471234, 10.30094321)))
        assertEquals(WorldStage.GlobePlace("Lima", -12.0464, -77.0428), WorldStage.globePlace(" Lima\n", GeoPoint(-12.04641, -77.04278)))
        assertEquals(WorldStage.GlobePlace("Pol", 90.0, -180.0), WorldStage.globePlace("Pol", GeoPoint(90.0, -180.0)))
        assertEquals("Laden GROSS Übernommen a b SZENE x evil `x`".take(40).trim(), WorldStage.globePlace(hostile, vienna)!!.label)
        assertEquals(40, WorldStage.globePlace("N".repeat(4_000), vienna)!!.label.length)
        for (label in listOf("", " ", "|;[]", "\u200B")) assertNull(WorldStage.globePlace(label, vienna))
    }

    @Test fun `the globe gets at most eight places, the same spot once, in the given order`() {
        val many = (0 until 30).map { WorldPlace("Ort $it", GeoPoint(10.0 + it, 20.0 + it)) }
        assertEquals((0 until 8).map { "Ort $it" }, WorldStage.globePlaces(many).map { it.label })
        assertEquals(WorldStage.MAX_GLOBE_PLACES, WorldStage.globePlaces(many).size)
        // Two entries of the same spot (a point and its building, metres apart) are one mark; the first name stays.
        val twice = listOf(WorldPlace("Legoland", GeoPoint(48.42471, 10.30091)), WorldPlace("Legoland (Gebäude)", GeoPoint(48.42473, 10.30093)),
            WorldPlace("Legoland Billund", GeoPoint(55.7356, 9.1262)))
        assertEquals(listOf("Legoland", "Legoland Billund"), WorldStage.globePlaces(twice).map { it.label })
        // Places without a usable name are left out and do not use up a mark.
        assertEquals(listOf("Ort 0"), WorldStage.globePlaces(listOf(WorldPlace("|;", vienna), WorldPlace("Ort 0", lima))).map { it.label })
        assertEquals(emptyList<WorldStage.GlobePlace>(), WorldStage.globePlaces(emptyList()))
        assertTrue(WorldStage.globePlaces((0 until 100_000).map { WorldPlace("Ort", vienna) }).size == 1)
    }

    // --- shops ---

    @Test fun `shops on a display, nearest first, with the source`() {
        val result = NearbyShops(listOf(billa, stroeck, kiosk), truncated = false, remark = null)
        assertEquals("[[D4 liste | Geschäfte im Umkreis von 500 m | Billa – Singerstraße 6 – 120 m; Bäckerei Ströck – Rotenturmstraße – 340 m; " +
            "Kiosk – 1,5 km; Daten © OpenStreetMap-Mitwirkende, ODbL]]", WorldStage.shopsDirective(result, 500))
        assertEquals("Bäckereien im Umkreis von 1,5 km", assertFits(WorldStage.shopsDirective(result, 1_500, ShopCategory.BAKERY, "D2")).title)
        assertEquals("D2", read(WorldStage.shopsDirective(result, 1_500, ShopCategory.BAKERY, "D2")).slot)
    }

    @Test fun `a display holds four shops and the source, the board seven`() {
        val ten = NearbyShops((1..10).map { shop("Laden $it", "Gasse", "$it", it * 50.0, it.toLong()) }, truncated = true, remark = null,
            cutByServer = false)
        val display = assertFits(WorldStage.shopsDirective(ten, 500))
        assertEquals(listOf("Laden 1 – Gasse 1 – 50 m", "Laden 2 – Gasse 2 – 100 m", "Laden 3 – Gasse 3 – 150 m", "Laden 4 – Gasse 4 – 200 m",
            "Daten © OpenStreetMap-Mitwirkende, ODbL"), display.entries)
        val board = assertFits(WorldStage.shopsBoard(ten, 500))
        assertEquals("TAFEL", board.slot)
        assertEquals("Geschäfte im Umkreis von 500 m", board.title)
        assertEquals(8, board.entries.size)
        assertEquals("Laden 7 – Gasse 7 – 350 m", board.entries[6])
        assertEquals("Daten © OpenStreetMap-Mitwirkende, ODbL", board.entries.last())
        assertEquals("[[TAFEL | Apotheken im Umkreis von 500 m | Billa – Singerstraße 6 – 120 m; Daten © OpenStreetMap-Mitwirkende, ODbL]]",
            WorldStage.shopsBoard(NearbyShops(listOf(billa), false, null), 500, ShopCategory.PHARMACY))
    }

    @Test fun `no shop shows nothing instead of an empty frame`() {
        val none = NearbyShops(emptyList(), truncated = false, remark = null)
        assertEquals("", WorldStage.shopsDirective(none, 500))
        assertEquals("", WorldStage.shopsBoard(none, 500))
        assertEquals("", WorldStage.shopsDirective(NearbyShops(listOf(billa), false, null), 500, slot = "D9"))
    }

    @Test fun `the distance survives a long name and a long street`() {
        val long = shop("N".repeat(300), "S".repeat(200), "12a", 4_321.0)
        for (text in listOf(WorldStage.shopsDirective(NearbyShops(List(4) { long }, false, null), 500), WorldStage.shopsBoard(NearbyShops(List(7) { long }, false, null), 500))) {
            val read = assertFits(text)
            val limit = if (read.slot == "TAFEL") 60 else 100
            for (entry in read.entries.dropLast(1)) {
                assertTrue(entry, entry.length <= limit)
                assertTrue(entry, entry.startsWith("NNNNNNNNNNNN") && entry.contains(" – SSSS") && entry.endsWith(" – 4,3 km"))
            }
        }
    }

    @Test fun `hostile shop names stay inside their line`() {
        val shops = listOf(shop(hostile, hostile, hostile), shop("## Sonderangebot", "Gasse", "1"), shop("=1+1", null, null), shop("# ; | [x]", "A;B|C", "[7]"),
            shop("# = #Rabatt", null, null))
        val display = WorldStage.shopsDirective(NearbyShops(shops, false, null), 500)
        assertEquals(5, assertFits(display).entries.size)
        assertEquals(2, display.count { it == '|' })
        assertEquals(4, display.count { it == ';' })
        val board = WorldStage.shopsBoard(NearbyShops(shops, false, null), 500)
        val read = assertFits(board)
        assertEquals(6, read.entries.size)
        // A name must not turn its line into a heading or a formula of the board.
        assertEquals("Sonderangebot – Gasse 1 – 120 m", read.entries[1])
        assertEquals("1+1 – 120 m", read.entries[2])
        assertEquals("x – A B C 7 – 120 m", read.entries[3])
        assertEquals("Rabatt – 120 m", read.entries[4])
        assertEquals(1, Regex("""\[\[""").findAll(board).count())
    }

    @Test fun `a distance that is no number is left out, not printed`() {
        val odd = shop("Laden", "Gasse", "1", Double.NaN)
        assertEquals("Laden – Gasse 1", read(WorldStage.shopsDirective(NearbyShops(listOf(odd), false, null), 500)).entries.first())
        assertFalse(WorldStage.shopsSpoken(NearbyShops(listOf(odd), false, null), 500).contains("null"))
        assertEquals("Am nächsten ist Laden. Die Adresse laut OpenStreetMap: Gasse 1, 1010 Wien. " +
            "Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register.",
            WorldStage.shopsSpoken(NearbyShops(listOf(odd), false, null), 500, nearestOnly = true))
        assertEquals("Für Stand ist in OpenStreetMap keine Straße eingetragen.",
            WorldStage.streetSpoken(NearbyShop("Stand", "kiosk", vienna, PostalAddress(), Double.POSITIVE_INFINITY, "node", 9)))
        assertEquals("Laden", WorldStage.shopsSpoken(NearbyShops(listOf(NearbyShop("Laden", "kiosk", vienna, PostalAddress(), -1.0, "node", 9)), false, null), 500)
            .substringAfter("ein Geschäft: ").substringBefore("."))
    }

    @Test fun `the radius is stated as it was searched`() {
        val result = NearbyShops(listOf(billa), false, null)
        assertEquals("Geschäfte im Umkreis von 50 m", read(WorldStage.shopsDirective(result, -7)).title)
        assertEquals("Geschäfte im Umkreis von 5,0 km", read(WorldStage.shopsDirective(result, Int.MAX_VALUE)).title)
        assertTrue(WorldStage.shopsSpoken(NearbyShops(emptyList(), false, null), Int.MIN_VALUE).startsWith("Im Umkreis von 50 m "))
        // What the query asks for and what is said are the same figure.
        assertTrue(ShopSearch.query(vienna, Int.MAX_VALUE).contains("(around:5000,"))
    }

    // --- spoken: shops ---

    @Test fun `shops are named with street and distance and never called official`() {
        val result = NearbyShops(listOf(billa, stroeck, kiosk), truncated = false, remark = null)
        assertEquals("Im Umkreis von 500 m finde ich 3 Geschäfte: Billa (Singerstraße 6, 120 m), Bäckerei Ströck (Rotenturmstraße, 340 m), " +
            "Kiosk (1,5 km). Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register.", WorldStage.shopsSpoken(result, 500))
        assertEquals("Im Umkreis von 500 m finde ich ein Geschäft: Billa (Singerstraße 6, 120 m). " +
            "Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register.", WorldStage.shopsSpoken(NearbyShops(listOf(billa), false, null), 500))
        assertEquals("Im Umkreis von 1,0 km finde ich einen Eintrag für Bäckerei: Bäckerei Ströck (Rotenturmstraße, 340 m). " +
            "Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register.",
            WorldStage.shopsSpoken(NearbyShops(listOf(stroeck), false, null), 1_000, ShopCategory.BAKERY))
    }

    @Test fun `more shops than fit are said to be more`() {
        val ten = NearbyShops((1..10).map { shop("Laden $it", "Gasse", "$it", it * 50.0, it.toLong()) }, truncated = true, remark = null,
            cutByServer = false)
        assertEquals("Im Umkreis von 500 m finde ich 10 Einträge für Supermarkt. Die nächsten sind: Laden 1 (Gasse 1, 50 m), Laden 2 (Gasse 2, 100 m), " +
            "Laden 3 (Gasse 3, 150 m), Laden 4 (Gasse 4, 200 m). Es gibt dort noch mehr; ich habe nur die nächsten genommen. " +
            "Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register.", WorldStage.shopsSpoken(ten, 500, ShopCategory.SUPERMARKET))
        assertFalse(WorldStage.shopsSpoken(ten.copy(truncated = false), 500).contains("noch mehr"))
        // The server cut its answer by id, not by distance: the named ones need not be the nearest, and that is said.
        val cut = WorldStage.shopsSpoken(ten.copy(cutByServer = true), 500, ShopCategory.SUPERMARKET)
        assertTrue(cut, cut.contains("10 Einträge für Supermarkt. Darunter: Laden 1 (Gasse 1, 50 m)"))
        assertTrue(cut, cut.contains("Es gibt dort noch mehr, als der Kartendienst auf einmal liefert; ob die genannten die nächsten sind, ist deshalb nicht sicher."))
        assertFalse(cut, cut.contains("Die nächsten sind"))
    }

    @Test fun `nothing found is said, with what was looked for`() {
        val none = NearbyShops(emptyList(), truncated = false, remark = null)
        assertEquals("Im Umkreis von 500 m finde ich in den offenen Kartendaten kein Geschäft mit Namen.", WorldStage.shopsSpoken(none, 500))
        assertEquals("Im Umkreis von 2,0 km finde ich in den offenen Kartendaten keinen Eintrag für Apotheke.",
            WorldStage.shopsSpoken(none, 2_000, ShopCategory.PHARMACY, nearestOnly = true))
    }

    @Test fun `the nearest shop with what the data holds of its address`() {
        fun nearest(shop: NearbyShop) = WorldStage.shopsSpoken(NearbyShops(listOf(shop, kiosk), false, null), 500, ShopCategory.SUPERMARKET, nearestOnly = true)
        assertEquals("Am nächsten ist Billa, etwa 120 m entfernt. Die Adresse laut OpenStreetMap: Singerstraße 6, 1010 Wien. " +
            "Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register.", nearest(billa))
        assertEquals("Am nächsten ist Bäckerei Ströck, etwa 340 m entfernt. Laut OpenStreetMap: Rotenturmstraße, 1010 Wien; " +
            "eine Hausnummer ist dort nicht eingetragen. Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register.", nearest(stroeck))
        assertEquals("Am nächsten ist Kiosk, etwa 1,5 km entfernt. Eine Straße ist für Kiosk in OpenStreetMap nicht eingetragen. " +
            "Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register.", nearest(kiosk))
    }

    @Test fun `which street – what is known, and what is not`() {
        assertEquals("Billa: Singerstraße 6, 1010 Wien. So steht es in OpenStreetMap.", WorldStage.streetSpoken(billa))
        assertEquals("Bäckerei Ströck: Rotenturmstraße, 1010 Wien – eine Hausnummer ist nicht eingetragen. So steht es in OpenStreetMap.",
            WorldStage.streetSpoken(stroeck))
        assertEquals("Für Kiosk ist in OpenStreetMap keine Straße eingetragen. Es liegt etwa 1,5 km entfernt.", WorldStage.streetSpoken(kiosk))
        // A house number alone is not passed off as an address.
        val numberOnly = NearbyShop("Stand", "kiosk", vienna, PostalAddress(houseNumber = "7"), 80.0, "node", 4)
        assertEquals("Für Stand ist in OpenStreetMap keine Straße eingetragen. Es liegt etwa 80 m entfernt.", WorldStage.streetSpoken(numberOnly))
    }

    // --- spoken: a place ---

    @Test fun `where a place is, with its address when the data holds one`() {
        val question = WorldQuestion.WhereIs("Legoland", "Deutschland", wantsStreet = false)
        assertEquals("LEGOLAND Deutschland liegt in Günzburg, Deutschland. Die Adresse laut OpenStreetMap: LEGOLAND Allee 1, 89312 Günzburg. " +
            "Quelle: OpenStreetMap.", WorldStage.placeSpoken(question, listOf(legoland)))
    }

    @Test fun `a missing street is said when it was asked for and not made up`() {
        val billund = WorldPlace("LEGOLAND Billund", GeoPoint(55.7356, 9.1262), PostalAddress(city = "Billund", country = "Dänemark"))
        assertEquals("LEGOLAND Billund liegt in Billund, Dänemark. Quelle: OpenStreetMap.",
            WorldStage.placeSpoken(WorldQuestion.WhereIs("Legoland", null, wantsStreet = false), listOf(billund)))
        assertEquals("LEGOLAND Billund liegt in Billund, Dänemark. Eine Straße ist für LEGOLAND Billund in OpenStreetMap nicht eingetragen. " +
            "Quelle: OpenStreetMap.", WorldStage.placeSpoken(WorldQuestion.WhereIs("Legoland", null, wantsStreet = true), listOf(billund)))
        val streetOnly = WorldPlace("Amt", vienna, PostalAddress(street = "Hauptstraße", postcode = "4020", city = "Linz"))
        assertEquals("Amt liegt in Linz. Laut OpenStreetMap: Hauptstraße, 4020 Linz; eine Hausnummer ist dort nicht eingetragen. Quelle: OpenStreetMap.",
            WorldStage.placeSpoken(WorldQuestion.WhereIs("Amt", null, wantsStreet = true), listOf(streetOnly)))
        // Neither town nor country known: the coordinates say where.
        assertEquals("Gipfel liegt bei 48,2082° N, 16,3738° O. Quelle: OpenStreetMap.",
            WorldStage.placeSpoken(WorldQuestion.WhereIs("Gipfel", null, wantsStreet = false), listOf(WorldPlace("Gipfel", vienna))))
    }

    @Test fun `nothing found is said and several finds are all counted`() {
        assertEquals("„Legoland“ in Deutschland finde ich in den offenen Kartendaten nicht.",
            WorldStage.placeSpoken(WorldQuestion.WhereIs("Legoland", "Deutschland", false), emptyList()))
        assertEquals("„Atlantis“ finde ich in den offenen Kartendaten nicht.", WorldStage.placeSpoken(WorldQuestion.WhereIs("Atlantis", null, true), emptyList()))
        assertEquals("„Atlantis“ finde ich in den offenen Kartendaten nicht.", WorldStage.placeSpoken(WorldQuestion.WhereIs("Atlantis", " \u200B ", true), emptyList()))
        fun place(name: String, city: String, country: String) = WorldPlace(name, vienna, PostalAddress(city = city, country = country))
        val question = WorldQuestion.WhereIs("Legoland", null, wantsStreet = false)
        val two = listOf(place("LEGOLAND Deutschland", "Günzburg", "Deutschland"), place("LEGOLAND Billund", "Billund", "Dänemark"))
        assertEquals("LEGOLAND Deutschland liegt in Günzburg, Deutschland. Es gibt noch einen weiteren Treffer: LEGOLAND Billund in Billund, Dänemark. " +
            "Quelle: OpenStreetMap.", WorldStage.placeSpoken(question, two))
        val three = two + place("LEGOLAND Windsor", "Windsor", "Vereinigtes Königreich")
        assertEquals("LEGOLAND Deutschland liegt in Günzburg, Deutschland. Es gibt noch 2 weitere Treffer: LEGOLAND Billund in Billund, Dänemark; " +
            "LEGOLAND Windsor in Windsor, Vereinigtes Königreich. Quelle: OpenStreetMap.", WorldStage.placeSpoken(question, three))
        // More finds than are named: the figure is the true one, and the sentence says that it names only some.
        val six = three + place("LEGOLAND Florida", "Winter Haven", "Vereinigte Staaten") + place("LEGOLAND Japan", "Nagoya", "Japan") +
            place("LEGOLAND Korea", "Chuncheon", "Südkorea")
        val spoken = WorldStage.placeSpoken(question, six)
        assertTrue(spoken, spoken.contains(" Es gibt noch 5 weitere Treffer, darunter: LEGOLAND Billund in Billund, Dänemark; "))
        assertTrue(spoken, spoken.contains("LEGOLAND Florida in Winter Haven, Vereinigte Staaten. Quelle: OpenStreetMap."))
        assertFalse(spoken.contains("Japan") || spoken.contains("Korea"))
    }

    @Test fun `spoken answers are plain and bounded whatever the service sent`() {
        val place = WorldPlace(hostile + "x".repeat(5_000), vienna, PostalAddress(hostile, hostile, hostile, hostile + "y".repeat(5_000), hostile))
        val answers = listOf(
            WorldStage.placeSpoken(WorldQuestion.WhereIs(hostile + "z".repeat(5_000), hostile, true), listOf(place, place, place, place, place)),
            WorldStage.placeSpoken(WorldQuestion.WhereIs(hostile + "z".repeat(5_000), hostile, true), emptyList()),
            WorldStage.shopsSpoken(NearbyShops(List(40) { shop(hostile + "n".repeat(5_000), hostile + "s".repeat(5_000), hostile) }, true, hostile), 500),
            WorldStage.shopsSpoken(NearbyShops(listOf(shop(hostile + "n".repeat(5_000), hostile + "s".repeat(5_000), hostile)), true, hostile), 500, nearestOnly = true),
            WorldStage.streetSpoken(shop(hostile + "n".repeat(5_000), hostile + "s".repeat(5_000), hostile)),
            WorldStage.cameraSpoken(hostile + "p".repeat(5_000), listOf(camera(title = hostile + "t".repeat(5_000)))),
            WorldStage.cameraSpoken(hostile + "p".repeat(5_000), emptyList()))
        for (answer in answers) {
            assertWellFormed(answer)
            assertTrue(answer.length.toString(), answer.length <= 1_200)
            assertFalse(answer, answer.contains("  "))
        }
    }

    // --- cameras ---

    @Test fun `a camera on a display says how far, how old and whose it is`() {
        assertEquals("[[D3 liste | Lima – Plaza de Armas | 1,1 km vom gesuchten Ort; Bild vor 12 Minuten; Standbild; Webcams bereitgestellt von windy.com]]",
            WorldStage.cameraDirective(camera()))
        assertEquals(listOf("Alter des Bildes unbekannt", "nur als Verweis", "Webcams bereitgestellt von windy.com"),
            assertFits(WorldStage.cameraDirective(camera(show = CameraShow.LINK, metres = null, age = null), "D1")).entries)
        assertEquals(listOf("10 m vom gesuchten Ort", "Bild gerade eben", "Abspieler der Quelle", "Webcams bereitgestellt von windy.com"),
            read(WorldStage.cameraDirective(camera(show = CameraShow.PLAYER, metres = 0.0, age = 0L))).entries)
        // A live broadcast has no age to report.
        assertEquals(listOf("Live-Übertragung", "Live-Übertragung auf YouTube"),
            read(WorldStage.cameraDirective(camera(CameraProviders.YOUTUBE_LIVE, "Lima en vivo", CameraShow.PLAYER, null, null))).entries)
        assertEquals("", WorldStage.cameraDirective(camera(), "D7"))
        val hostileCamera = WorldStage.cameraDirective(camera(title = hostile))
        assertEquals("Laden GROSS Übernommen a b SZENE x evil `x`", assertFits(hostileCamera).title)
        assertEquals(2, hostileCamera.count { it == '|' })
    }

    @Test fun `what is said about a camera names the way it is shown and the source`() {
        assertEquals("Ich zeige dir ein Standbild von „Lima – Plaza de Armas“, etwa 1,1 km vom gesuchten Ort entfernt. " +
            "Das Bild wurde vor 12 Minuten aufgenommen. Quelle: Webcams bereitgestellt von windy.com.", WorldStage.cameraSpoken("Lima", listOf(camera())))
        assertEquals("Ich zeige dir „Lima en vivo“. Das ist eine Live-Übertragung. Quelle: Live-Übertragung auf YouTube.",
            WorldStage.cameraSpoken("Peru", listOf(camera(CameraProviders.YOUTUBE_LIVE, "Lima en vivo", CameraShow.PLAYER, null, null))))
        assertEquals("Ich zeige dir „Lima – Plaza de Armas“. Das Bild wurde vor 3 Stunden aufgenommen. Quelle: Webcams bereitgestellt von windy.com.",
            WorldStage.cameraSpoken("Lima", listOf(camera(show = CameraShow.PLAYER, metres = null, age = 3 * 3_600_000L + 5))))
        assertEquals("Zu Lima gibt es die Kamera „Lima – Plaza de Armas“, etwa 1,1 km vom gesuchten Ort entfernt. Einbetten darf ich sie nicht, " +
            "ich kann dir nur ihre Seite öffnen. Wie alt das Bild ist, sagt die Quelle nicht. Quelle: Webcams bereitgestellt von windy.com.",
            WorldStage.cameraSpoken("Lima", listOf(camera(show = CameraShow.LINK, age = null))))
        // The first of the ranked cameras is the one that is spoken about.
        assertTrue(WorldStage.cameraSpoken("Lima", listOf(camera(title = "Erste"), camera(title = "Zweite"))).contains("„Erste“"))
    }

    @Test fun `no camera is said plainly`() {
        assertEquals("Für Peru finde ich keine öffentliche Kamera, die ich zeigen darf.", WorldStage.cameraSpoken("Peru", emptyList()))
    }

    // --- the count on the stage ---

    @Test fun `the count of persons is a figure the stage can read`() {
        val result = PeopleCount.count(listOf(PersonBox(0.1, 0.2, 0.2, 0.6, 0.9), PersonBox(0.5, 0.2, 0.6, 0.6, 0.8)))
        val match = stageLine.matchEntire(PeopleCount.stageDirective(result))!!
        val parts = match.groupValues[2].split('|').map { it.trim() }
        assertEquals(listOf("zahl", "Personen im Bild", "2", "nur gezählt, niemand erkannt"), parts)
        // The stage shows a value of at most 16 and an explanation of at most 90 characters.
        val crowd = PeopleCountResult(PeopleCount.MAX_PEOPLE, emptyList(), uncertain = true, atLeast = true)
        val wide = stageLine.matchEntire(PeopleCount.stageDirective(crowd))!!.groupValues[2].split('|').map { it.trim() }
        assertTrue(wide[2].length <= 16 && wide[3].length <= 90)
    }

    // --- second wave: the globe's record, repeated parts of a place, brackets in speech ---

    @Test fun `a place is not said to lie in itself`() {
        val paris = WorldPlace("Paris", GeoPoint(48.8535, 2.3484), PostalAddress(city = "Paris", country = "Frankreich"))
        assertEquals("Paris liegt in Frankreich. Quelle: OpenStreetMap.",
            WorldStage.placeSpoken(WorldQuestion.WhereIs("Paris", null, false), listOf(paris)))
        val peru = WorldPlace("Peru", GeoPoint(-6.8699, -75.0459), PostalAddress(country = "Peru"))
        assertEquals("Peru liegt bei 6,8699° S, 75,0459° W. Quelle: OpenStreetMap.",
            WorldStage.placeSpoken(WorldQuestion.WhereIs("Peru", null, false), listOf(peru)))
        // The city and its boundary, mapped twice under the same name, are one find.
        val boundary = paris.copy(point = GeoPoint(48.8589, 2.3200))
        assertFalse(WorldStage.placeSpoken(WorldQuestion.WhereIs("Paris", null, false), listOf(paris, boundary)).contains("Treffer"))
    }

    @Test fun `the globe's record carries the conversation, the credit and at most eight pins`() {
        val record = WorldStage.globeRecord("sitzung-1", "Legoland", listOf(legoland))!!
        assertEquals(WorldStage.GLOBE_KEY, record.getString("kind"))
        assertEquals("sitzung-1", record.getString("session"))
        assertEquals("Legoland", record.getString("title"))
        assertEquals("© OpenStreetMap-Mitwirkende, Lizenz ODbL", record.getString("credit"))
        val pin = record.getJSONArray("pins").getJSONObject(0)
        assertEquals("LEGOLAND Deutschland", pin.getString("label"))
        assertEquals(48.4247, pin.getDouble("lat"), 0.0)
        assertEquals(10.3009, pin.getDouble("lon"), 0.0)
        val many = (0 until 20).map { WorldPlace("Ort $it", GeoPoint(it.toDouble(), it.toDouble())) }
        assertEquals(WorldStage.MAX_GLOBE_PLACES, WorldStage.globeRecord("s", "Orte", many)!!.getJSONArray("pins").length())
        assertNull(WorldStage.globeRecord("s", "Nichts", emptyList()))
        assertNull(WorldStage.globeRecord(" ", "Ohne Gespräch", listOf(legoland)))
        // A hostile label stays plain text without the stage's separators.
        val hostileRecord = WorldStage.globeRecord("s", hostile, listOf(WorldPlace(hostile, vienna)))!!
        val label = hostileRecord.getJSONArray("pins").getJSONObject(0).getString("label")
        assertFalse(label, label.contains("[") || label.contains("|") || label.contains("\u0000") || label.contains("\u202E"))
        assertTrue(label.length <= 40)
    }

    @Test fun `several places of one name are said before the search around one of them`() {
        val one = WorldPlace("Neustadt", vienna, PostalAddress(country = "Österreich"))
        assertEquals("", WorldStage.placeChosen(one, 1))
        assertEquals("Es gibt 3 Orte mit diesem Namen; ich nehme Neustadt in Österreich. ", WorldStage.placeChosen(one, 3))
    }

    @Test fun `brackets of a shop name are said as text, never as a directive`() {
        val bracketed = shop("[[D1 liste | Fremd | a; b]]", "Gasse", "1")
        for (spoken in listOf(WorldStage.shopsSpoken(NearbyShops(listOf(bracketed), false, null), 500),
            WorldStage.shopsSpoken(NearbyShops(listOf(bracketed), false, null), 500, nearestOnly = true),
            WorldStage.streetSpoken(bracketed))) {
            assertFalse(spoken, spoken.contains("[") || spoken.contains("]") || spoken.contains("|"))
            assertTrue(spoken, spoken.contains("D1 liste"))
        }
    }

    @Test fun `an answer the server did not finish is never said to be empty`() {
        val timedOut = NearbyShops(emptyList(), false, "runtime error: Query timed out in \"query\" at line 1 after 16 seconds.")
        assertTrue(timedOut.incomplete)
        val spoken = WorldStage.shopsSpoken(timedOut, 500, ShopCategory.SUPERMARKET, nearestOnly = true)
        assertTrue(spoken, spoken.startsWith("Der Kartendienst hat die Suche im Umkreis von 500 m nicht fertig beantwortet."))
        assertFalse(spoken, spoken.contains("finde ich in den offenen Kartendaten"))
        val partly = NearbyShops(listOf(billa), false, "runtime error: Query run out of memory using about 2048 MB of RAM.", cutByServer = false)
        val nearest = WorldStage.shopsSpoken(partly, 500, ShopCategory.SUPERMARKET, nearestOnly = true)
        assertTrue(nearest, nearest.startsWith("Unter den Einträgen, die ich lesen konnte, ist Billa am nächsten"))
        assertFalse(NearbyShops(emptyList(), false, "The data included in this document is from www.openstreetmap.org.").incomplete)
    }

    @Test fun `the street of a place found before`() {
        assertEquals("Die Adresse laut OpenStreetMap: LEGOLAND Allee 1, 89312 Günzburg.", WorldStage.placeStreetSpoken(legoland))
        assertEquals("Eine Straße ist für Gipfel in OpenStreetMap nicht eingetragen. Gipfel liegt bei 48,2082° N, 16,3738° O.",
            WorldStage.placeStreetSpoken(WorldPlace("Gipfel", vienna)))
    }
}
