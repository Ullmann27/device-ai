package at.heinz.deviceai.worldview

import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.routines.OwnerRoutineCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldQuestionsTest {
    private fun parse(text: String) = WorldQuestions.parse(text)

    // ── the owner's own sentences ───────────────────────────────────────────────────────────────────────────

    @Test fun `the owner's sentence about Peru asks for a look at Peru`() {
        assertEquals(WorldQuestion.LiveView("Peru", explicitCamera = false), parse("Wie schaut es derzeit in Peru aus"))
        assertEquals(WorldQuestion.LiveView("Peru", explicitCamera = false), parse("Wie schaut es derzeit in Peru aus?"))
        assertEquals(WorldQuestion.LiveView("Peru", explicitCamera = false), parse("  wie sieht es in Peru gerade aus ?  "))
        assertEquals(WorldQuestion.LiveView("Lima", explicitCamera = false), parse("Wie sieht es jetzt in Lima aus"))
    }

    @Test fun `the owner's sentence about counting asks for counting`() {
        assertEquals(WorldQuestion.CountPeople, parse("Zähle die Personen am Bild"))
        assertEquals(WorldQuestion.CountPeople, parse("Zähl die Personen am Bild."))
        assertEquals(WorldQuestion.CountPeople, parse("zaehle mal die Leute auf dem Bild"))
        assertEquals(WorldQuestion.CountPeople, parse("Wie viele Personen sind auf dem Bild?"))
        assertEquals(WorldQuestion.CountPeople, parse("Wie viele Menschen sind da zu sehen"))
        assertEquals(WorldQuestion.CountPeople, parse("Wie viele Leute siehst du"))
        assertEquals(WorldQuestion.CountPeople, parse("Markiere die Personen im Bild und zähle sie"))
        assertEquals(WorldQuestion.CountPeople, parse("Zähle alle Menschen"))
    }

    @Test fun `the owner's sentence about the shops around asks for shops around him`() {
        val around = WorldQuestion.NearbyShops(null, null, nearestOnly = false)
        assertEquals(around, parse("Welche Geschäfte gibt es in der Umgebung?"))
        assertEquals(around, parse("Welche Geschäfte gibt es hier in der Nähe"))
        assertEquals(around, parse("Nenn mir die Geschäfte der Umgebung"))
        assertEquals(around, parse("Zeig mir die Geschäfte in meiner Nähe"))
        assertEquals(around, parse("Geschäfte in der Nähe"))
        assertEquals(around, parse("Was gibt es hier für Läden"))
    }

    @Test fun `the owner's sentence about this shop asks for the street of what was shown`() {
        assertEquals(WorldQuestion.StreetOfShown, parse("Wo ist dieses Geschäft, welche Straße?"))
        assertEquals(WorldQuestion.StreetOfShown, parse("Wo ist dieses Geschäft"))
        assertEquals(WorldQuestion.StreetOfShown, parse("Welche Straße"))
        assertEquals(WorldQuestion.StreetOfShown, parse("In welcher Straße ist das?"))
        assertEquals(WorldQuestion.StreetOfShown, parse("Welche Adresse hat das Geschäft"))
        assertEquals(WorldQuestion.StreetOfShown, parse("Wie lautet die Adresse von diesem Geschäft"))
    }

    @Test fun `the owner's sentence about the Legoland asks where it is in Germany`() {
        assertEquals(WorldQuestion.WhereIs("Legoland", "Deutschland", wantsStreet = false), parse("Wo ist das Legoland in Deutschland?"))
        assertEquals(WorldQuestion.WhereIs("Legoland", null, wantsStreet = false), parse("Wo ist das Legoland"))
        assertEquals(WorldQuestion.WhereIs("Legoland", null, wantsStreet = false), parse("Sag mir, wo ist das Legoland?"))
    }

    // ── further forms ───────────────────────────────────────────────────────────────────────────────────────

    @Test fun `a named camera is an explicit wish`() {
        assertEquals(WorldQuestion.LiveView("Lima", explicitCamera = true), parse("Zeig mir eine Kamera aus Lima"))
        assertEquals(WorldQuestion.LiveView("Peru", explicitCamera = true), parse("Such mir eine Straßenkamera in Peru"))
        assertEquals(WorldQuestion.LiveView("Stephansplatz", explicitCamera = true), parse("Zeige mir die Webcam vom Stephansplatz"))
        assertEquals(WorldQuestion.LiveView("Lima", explicitCamera = true), parse("Öffne die Verkehrskamera in Lima"))
        assertEquals(WorldQuestion.LiveView("Linz", explicitCamera = true), parse("Gibt es eine Livekamera in Linz?"))
        assertEquals(WorldQuestion.LiveView("Rio de Janeiro", explicitCamera = true), parse("Zeig mir ein Livebild von Rio de Janeiro"))
    }

    @Test fun `a leading article is not part of the place but a name that looks like one stays`() {
        assertEquals(WorldQuestion.LiveView("Schweiz", explicitCamera = false), parse("Wie sieht es gerade in der Schweiz aus"))
        assertEquals(WorldQuestion.LiveView("USA", explicitCamera = false), parse("Wie schaut es in den USA aus"))
        assertEquals(WorldQuestion.WhereIs("Den Haag", null, wantsStreet = false), parse("Wo liegt Den Haag"))
        assertEquals(WorldQuestion.WhereIs("Hotel Sacher", "Wien", wantsStreet = false), parse("Wo ist das Hotel Sacher in Wien"))
        assertEquals(WorldQuestion.WhereIs("Frankfurt am Main", null, wantsStreet = false), parse("Wo liegt Frankfurt am Main"))
        assertEquals(WorldQuestion.WhereIs("St. Pölten", null, wantsStreet = false), parse("Wo ist St. Pölten?"))
        assertEquals(WorldQuestion.WhereIs("Zürich", "Schweiz", wantsStreet = false), parse("Wo liegt Zürich in der Schweiz"))
    }

    @Test fun `asking for street or address of a named place`() {
        assertEquals(WorldQuestion.WhereIs("Legoland", "Deutschland", wantsStreet = true), parse("In welcher Straße ist das Legoland in Deutschland?"))
        assertEquals(WorldQuestion.WhereIs("Hotel Sacher", null, wantsStreet = true), parse("Wie lautet die Adresse vom Hotel Sacher"))
        assertEquals(WorldQuestion.WhereIs("Legoland", null, wantsStreet = true), parse("Welche Adresse hat das Legoland"))
    }

    @Test fun `kinds of shops come from the table only`() {
        assertEquals(WorldQuestion.NearbyShops(ShopCategory.SUPERMARKET, null, nearestOnly = true), parse("Wo ist der nächste Supermarkt?"))
        assertEquals(WorldQuestion.NearbyShops(ShopCategory.PHARMACY, null, nearestOnly = true), parse("Wo ist die nächste Apotheke"))
        assertEquals(WorldQuestion.NearbyShops(ShopCategory.BAKERY, null, nearestOnly = true), parse("Gibt es hier einen Bäcker in der Nähe"))
        assertEquals(WorldQuestion.NearbyShops(ShopCategory.FUEL, null, nearestOnly = true), parse("Ich suche eine Tankstelle"))
        assertEquals(WorldQuestion.NearbyShops(ShopCategory.PHARMACY, null, nearestOnly = false), parse("Welche Apotheken gibt es in der Nähe"))
        assertEquals(WorldQuestion.NearbyShops(ShopCategory.ATM, null, nearestOnly = true), parse("Wo ist der nächste Bankomat"))
        // An unknown kind is no shop question – and no place either.
        assertNull(parse("Wo ist der nächste Flugzeugträger"))
        assertNull(parse("Wo ist die nächste Trafik"))
        assertNull(ShopCategory.ofWord("geschäft"))
        assertEquals(ShopCategory.BUTCHER, ShopCategory.ofWord(" Metzger "))
    }

    @Test fun `every category word maps back to its category and uses a listed tag`() {
        val listed = setOf("shop" to "supermarket", "shop" to "convenience", "shop" to "bakery", "shop" to "butcher",
            "amenity" to "pharmacy", "shop" to "chemist", "amenity" to "fuel", "amenity" to "bank", "amenity" to "atm",
            "amenity" to "post_office", "amenity" to "cafe", "amenity" to "restaurant", "shop" to "hairdresser",
            "shop" to "florist", "shop" to "books", "shop" to "doityourself", "shop" to "hardware", "shop" to "clothes",
            "shop" to "shoes", "shop" to "electronics", "shop" to "optician", "shop" to "bicycle")
        for (category in ShopCategory.entries) {
            assertTrue(category.name, category.tags.isNotEmpty() && category.tags.all { it in listed })
            assertTrue(category.name, category.words.isNotEmpty())
            for (word in category.words) assertEquals(word, category, ShopCategory.ofWord(word))
        }
        // No word belongs to two categories.
        val words = ShopCategory.entries.flatMap { it.words }
        assertEquals(words.size, words.toSet().size)
    }

    @Test fun `shops in a named place`() {
        assertEquals(WorldQuestion.NearbyShops(null, "Linz", nearestOnly = false), parse("Welche Geschäfte gibt es in Linz?"))
        assertEquals(WorldQuestion.NearbyShops(null, "Mariahilfer Straße", nearestOnly = false),
            parse("Zeig mir die Geschäfte in der Mariahilfer Straße"))
        assertNull(parse("Welche Geschäfte gibt es in der Umgebung von Linz"))
    }

    // ── what is no question for this area ───────────────────────────────────────────────────────────────────

    @Test fun `the owner's own things and the phone are no places`() {
        for (text in listOf("Wo ist mein Handy", "Wo ist meine Brille?", "Wo ist die Datei Argon4", "Wo ist das PDF",
            "Wo finde ich die Einstellungen", "Wo ist der Fehler", "Wo ist das Problem", "Wo ist der Unterschied zwischen A und B",
            "Wo ist das", "Wo ist er", "Wo ist es", "Wo bist du", "Wo ist hier", "Wo ist dein Problem",
            "Wie sieht es bei dir aus", "Wie sieht es in meinem Kalender aus", "Wie sieht es aus", "Wie schaut es mit dem Wetter in Wien aus",
            "Wie sieht es in Wien mit dem Verkehr aus", "Wie sieht ein Elefant aus", "Wie sieht das aus",
            "Zeig mir das Bild von gestern", "Zeig mir die Kamera", "Zähle bis zehn", "Zähle die Dateien im Ordner",
            "Wie viele Menschen leben in Peru", "Wie viele Personen sind eingeladen", "Welche Straße nehme ich nach Wien",
            "Geschäfte", "Welche Geschäfte", "Was ist in Peru los"))
            assertNull(text, parse(text))
    }

    /** Review of wave 3: everyday questions about the phone's own functions are no search in the map. */
    @Test fun `the phone's own functions and the sky are no places`() {
        for (text in listOf("Wo finde ich das Update", "Wo finde ich die Updates", "Wo ist die Taschenlampe", "Wo ist das Mikrofon",
            "Wo ist der Download", "Wo finde ich meine Downloads", "Wo finde ich den Verlauf", "Wo ist die Lautstärke",
            "Wo ist Bluetooth", "Wo finde ich den Hotspot", "Wo sind die Benachrichtigungen", "Wo ist der Wecker", "Wo ist der Timer",
            "Wo ist der Screenshot", "Wo ist der Papierkorb", "Wo ist das Ladegerät", "Wo ist die Galerie", "Wo ist die Sonne",
            "Wo ist der Mond", "Wo steht der Mond"))
            assertNull(text, parse(text))
        // Real places with these words stay places.
        assertEquals(WorldQuestion.WhereIs("Neue Galerie", "Graz", wantsStreet = false), parse("Wo ist die Neue Galerie in Graz"))
        assertEquals(WorldQuestion.WhereIs("Gasthof zur Sonne", null, wantsStreet = false), parse("Wo ist der Gasthof zur Sonne"))
        assertEquals(WorldQuestion.WhereIs("Mondsee", null, wantsStreet = false), parse("Wo liegt Mondsee"))
    }

    /**
     * Sentences of the neighbouring areas (board entry 029: no two recognisers may accept the same sentence). A wish for
     * media, the home, the phone, documents, a case, code, the car, the way, the voice or the avatar is never a
     * question about a place.
     */
    @Test fun `the sentences of the neighbouring areas are not taken`() {
        val theirs = listOf(
            // media
            "Spiel Green Mile auf Netflix", "Such Green Mile auf Netflix und spiel es ab", "Spiel das neueste Video von Rammstein",
            "Zeig mir Rammstein live", "Zeig mir Lima live", "Zeig mir den Livestream von Rammstein", "Zeig mir die Live-Übertragung aus Wien",
            "Öffne Netflix", "Was läuft gerade", "Wie sieht es auf Netflix aus", "Wo ist der Film Green Mile", "Wo ist die Serie",
            // home
            "Schalte den Fernseher ein", "Welche Geräte sind im WLAN", "Mach das Radio lauter", "Wo ist der Fernseher", "Wo ist die Fernbedienung",
            "Wie sieht es im Wohnzimmer aus", "Wie schaut es im Garten aus", "Zeig mir die Kamera im Wohnzimmer", "Zeig mir die Kamera an der Haustür",
            "Wie sieht es in der Küche aus", "Wie schaut es bei uns aus", "Wie sieht es zu Hause aus", "Wo ist das Haus",
            // phone
            "Ruf Mama an", "Schreib eine SMS an Peter", "Wer hat angerufen", "Lies mir die Nachrichten vor", "Wo ist Mama", "Wo ist mein Auto",
            "Öffne die Kamera", "Öffne die Kamera am Handy", "Wo ist WhatsApp",
            // documents, case, code, computer
            "Erstelle ein PDF", "Mach eine Präsentation über Peru", "Wo ist der Bericht", "Wo ist die Akte Müller", "Zeig mir die Akte",
            "Wie sieht es in der Akte aus", "Programmiere mir eine App", "Wie sieht es im Projekt aus", "Wo ist der Fehler im Code",
            "Wo ist der Browser", "Wie sieht es am Bildschirm aus",
            // car and way
            "Navigiere nach Wien", "Navigiere zur nächsten Tankstelle", "Wie komme ich nach Linz", "Wie weit ist es nach Wien", "Fahr mich zum Legoland",
            "Wo bin ich", "Wo ist das Auto", "Wo steht das Auto", "Wo ist der Stau", "Welche Fehlercodes hat das Auto", "Wie sieht es beim Motor aus",
            // voice, avatar, news
            "Sprich lauter", "Hör auf", "Wie siehst du aus", "Zeig dich ganz", "Wo ist der Avatar", "Wie sieht es in der Welt aus",
            "Wie sieht es in der Politik aus", "Wie schaut es in der Stadt aus")
        for (text in theirs) assertNull(text, parse(text))
    }

    @Test fun `words of the home stay usable inside real names`() {
        assertEquals(WorldQuestion.WhereIs("Bad Ischl", null, wantsStreet = false), parse("Wo ist Bad Ischl"))
        assertEquals(WorldQuestion.WhereIs("Englische Garten", "München", wantsStreet = false), parse("Wo ist der Englische Garten in München"))
        assertEquals(WorldQuestion.WhereIs("Weiße Haus", null, wantsStreet = false), parse("Wo steht das Weiße Haus"))
        assertEquals(WorldQuestion.LiveView("Stephansplatz", explicitCamera = false), parse("Wie schaut es am Stephansplatz aus"))
        assertEquals(WorldQuestion.LiveView("Hof an der Saale", explicitCamera = true), parse("Zeig mir eine Webcam in Hof an der Saale"))
        // The bare word alone is no place …
        for (text in listOf("Wo ist der Hof", "Wie sieht es im Park aus", "Wo ist der Bahnhof", "Zeig mir eine Webcam im Garten",
            "Welche Geschäfte gibt es in der Stadt", "Wo ist das Legoland in der Stadt"))
            assertNull(text, parse(text))
        // … but together with where it is, it is a question for the map.
        assertEquals(WorldQuestion.WhereIs("Bahnhof", "Linz", wantsStreet = false), parse("Wo ist der Bahnhof in Linz"))
        assertEquals(WorldQuestion.WhereIs("Kirche", "Hallstatt", wantsStreet = true), parse("In welcher Straße ist die Kirche in Hallstatt"))
    }

    @Test fun `the lanes of weather, briefing and routines stay theirs`() {
        val theirs = listOf("Wie ist das Wetter in Wien", "Wie wird das Wetter morgen", "Was steht heute an",
            "Wie sieht mein Tag heute aus", "Welche Termine habe ich heute", "Mach einen Systemcheck", "Mein Ort ist Linz")
        for (text in theirs) assertNull(text, parse(text))
        // And the sentences of this area are not taken by the briefing or by the routines.
        for (text in listOf("Wie schaut es derzeit in Peru aus", "Zähle die Personen am Bild", "Welche Geschäfte gibt es in der Umgebung",
            "Wo ist dieses Geschäft, welche Straße", "Wo ist das Legoland in Deutschland", "Wo ist der nächste Supermarkt")) {
            assertNotNull(text, parse(text))
            assertNull(text, ContinuumBriefingCommands.parse(text))
            assertNull(text, OwnerRoutineCommands.parse(text))
        }
    }

    @Test fun `more than one sentence, reported speech and quotations of length are refused`() {
        assertNull(parse("Wo ist das Legoland? Und wie komme ich hin?"))
        assertNull(parse("Wo ist das Legoland! Sofort"))
        assertNull(parse("Wo ist Wien. Und Graz"))
        assertNull(parse(""))
        assertNull(parse("   "))
        assertNull(parse("?"))
    }

    // ── hostile and oversized input ─────────────────────────────────────────────────────────────────────────

    @Test fun `control and format characters are refused`() {
        assertNull(parse("Wo ist das Legoland\u0000"))
        assertNull(parse("Wo ist das \u202Ednalogel"))
        assertNull(parse("Wo ist das Lego\u200Bland"))
        assertNull(parse("Wo ist das Legoland\u0007 in Deutschland"))
        // A line break inside is white space, nothing more.
        assertEquals(WorldQuestion.WhereIs("Legoland", null, wantsStreet = false), parse("Wo ist\ndas Legoland"))
    }

    @Test fun `oversized input is refused quickly`() {
        val long = "Wo ist " + "a".repeat(10_000)
        val started = System.nanoTime()
        assertNull(parse(long))
        assertNull(parse("Wo ist " + "Ort ".repeat(60)))
        assertNull(parse("Wie schaut es in " + "sehr ".repeat(40) + "Peru aus"))
        assertNull(parse("Wo ist " + "x".repeat(61)))
        assertNotNull(parse("Wo ist " + "x".repeat(60)))
        assertTrue("parser took too long", (System.nanoTime() - started) < 2_000_000_000L)
    }

    @Test fun `repetitive near-misses do not blow up the matcher`() {
        val started = System.nanoTime()
        val filler = "bitte mal kurz doch denn eigentlich ".repeat(4)
        assertNull(parse("Wie schaut es $filler in aus"))
        assertNull(parse("Zeig mir $filler eine Kamera von"))
        assertNull(parse("Wo ist " + "der die das ".repeat(12)))
        assertNull(parse("Welche Geschäfte gibt es " + "hier ".repeat(30)))
        assertTrue("matcher took too long", (System.nanoTime() - started) < 2_000_000_000L)
    }

    @Test fun `directive brackets and separators never get into a place`() {
        assertNull(parse("Wo ist [[D1 liste | x | y]]"))
        assertNull(parse("Wo ist Wien | Graz"))
        assertNull(parse("Wo ist Wien; DROP TABLE"))
        assertNull(parse("Wo ist <script>alert(1)</script>"))
        assertNull(parse("Wo ist ../../etc/passwd"))
    }

    @Test fun `names keep their spelling and stay within five words`() {
        assertEquals(WorldQuestion.WhereIs("Sankt Anton am Arlberg", null, wantsStreet = false), parse("Wo liegt Sankt Anton am Arlberg"))
        assertNull(parse("Wo liegt eins zwei drei vier fünf sechs"))
        assertEquals(WorldQuestion.WhereIs("McDonald's", "Linz", wantsStreet = false), parse("Wo ist der McDonald's in Linz"))
        assertEquals(WorldQuestion.WhereIs("C&A", "Wels", wantsStreet = false), parse("Wo ist C&A in Wels"))
    }

    // ── second wave ────────────────────────────────────────────────────────────────────────────────────────

    /** Sentences of review 069 that were wrongly taken as places, and more of their kind. */
    @Test fun `everyday sentences about a law, an advantage or help are no places`() {
        for (text in listOf("Wo steht das im Gesetz", "Wo liegt der Vorteil", "Wo finde ich Hilfe", "Wie sieht es im Verfahren aus",
            "Wie sieht es bei den Terminen aus", "Zeig mir die Kamera im Vorzimmer", "Öffne die Kamera im Porträtmodus",
            "Wo liegt das Problem", "Wo liegt der Unterschied", "Wo steht das in der Akte", "Wo ist der Haken an der Sache",
            "Wie sieht es mit dem Antrag aus", "Wie schaut es mit der Frist aus", "Wo liegt der Fehler", "Wo ist die Lösung",
            "Wie sieht es im Schlafzimmer aus", "Wo ist der Sinn", "Wo liegt der Grund", "Wie sieht es mit den Akten aus",
            "Wo finde ich die Antwort", "Wo steht das", "Wo steht das im Vertrag", "Wo ist der Zusammenhang",
            "Wie sieht es in der Angelegenheit aus", "Zeig mir die Kamera im Nachtmodus", "Wo ist der Ordner"))
            assertNull(text, parse(text))
    }

    @Test fun `the sentences named for the neighbouring areas of wave 3 are not taken`() {
        for (text in listOf("Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Fass mir die Nachrichten zusammen",
            "Schalte den Fernseher im Wohnzimmer ein", "Wie ist das Wetter morgen in Linz", "Was steht morgen im Kalender",
            "Spiel Musik von Rammstein", "Spiel das neueste Video von Rammstein auf YouTube", "Navigiere nach Linz",
            "Starte die Navigation zum Legoland", "Wie viel Sprit hat das Auto", "Öffne die Akte", "Erstelle ein Word-Dokument",
            "Schreib mir ein Programm in Kotlin", "Zeig den Avatar ganz", "Wie sieht es im Code aus", "Welche Termine habe ich morgen"))
            assertNull(text, parse(text))
    }

    @Test fun `real names that hold a joining word stay places`() {
        assertEquals(WorldQuestion.WhereIs("Los Angeles", null, false), parse("Wo liegt Los Angeles"))
        assertEquals(WorldQuestion.WhereIs("Frankfurt an der Oder", null, false), parse("Wo liegt Frankfurt an der Oder"))
        assertEquals(WorldQuestion.WhereIs("Rothenburg ob der Tauber", null, false), parse("Wo liegt Rothenburg ob der Tauber"))
        assertEquals(WorldQuestion.WhereIs("Bosnien und Herzegowina", null, false), parse("Wo liegt Bosnien und Herzegowina"))
        assertEquals(WorldQuestion.WhereIs("Weil am Rhein", null, false), parse("Wo liegt Weil am Rhein"))
        assertEquals(WorldQuestion.LiveView("Los Angeles", explicitCamera = true), parse("Zeig mir eine Webcam in Los Angeles"))
        // Written in lower case the same words join clauses, and the sentence is none of this area.
        for (text in listOf("Wo liegt los angeles", "Wo ist Wien und was ist dort los", "Wo ist das und warum",
            "Wo ist Wien oder Graz", "Wo liegt bosnien und herzegowina", "Wo ist Linz weil ich hin will"))
            assertNull(text, parse(text))
    }

    @Test fun `the answer to where to search is a place or nothing`() {
        assertEquals("Linz", WorldQuestions.placeAnswer("In Linz"))
        assertEquals("Linz", WorldQuestions.placeAnswer("Linz"))
        assertEquals("Linz", WorldQuestions.placeAnswer("Linz."))
        assertEquals("Graz", WorldQuestions.placeAnswer("Such in Graz"))
        assertEquals("Wels", WorldQuestions.placeAnswer("In der Nähe von Wels"))
        assertEquals("St. Pölten", WorldQuestions.placeAnswer("St. Pölten"))
        assertEquals("Frankfurt am Main", WorldQuestions.placeAnswer("Frankfurt am Main"))
        assertEquals("Stephansplatz", WorldQuestions.placeAnswer("Dann am Stephansplatz"))
        assertEquals("Mariahilfer Straße", WorldQuestions.placeAnswer("In der Mariahilfer Straße"))
        for (text in listOf("Ruf Anna an", "Wie spät ist es", "Nein", "Ja", "Egal", "linz", "Spiel Musik", "Lass es",
            "Zeig mir das Wetter", "Im Wohnzimmer", "In meiner Wohnung", "Danke", "Wo ist der nächste Supermarkt",
            "Erzähl mir was über Linz", "Ich weiß es nicht", "Wien ist schön im Winter und im Sommer", ""))
            assertNull(text, WorldQuestions.placeAnswer(text))
    }
}
