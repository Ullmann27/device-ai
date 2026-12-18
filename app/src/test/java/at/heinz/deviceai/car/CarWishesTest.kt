package at.heinz.deviceai.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The recogniser of the car lane: it takes the sentences of this area and nothing else. Every example is made up;
 * the names in the neighbours' sentences are invented.
 */
class CarWishesTest {
    private fun wish(text: String): CarWish? = CarWishes.parse(text)

    @Test fun theSentencesOfTheTaskAreTaken() {
        assertEquals(CarWish.Faults, wish("Lies die Fehler vom Auto aus"))
        assertEquals(CarWish.Report, wish("Wie ist der Zustand vom Auto?"))
        assertEquals(CarWish.Live(null), wish("Zeig die Livewerte"))
        assertEquals(CarWish.Vin(false), wish("Welche Fahrgestellnummer"))
        assertEquals(CarWish.Connect, wish("Verbinde dich mit dem Auto"))
    }

    @Test fun faultsInOtherWords() {
        for (text in listOf("Hat das Auto Fehler?", "Was steht im Fehlerspeicher?", "Gibt es Fehlercodes?",
                "Welche Fehlercodes hat das Auto", "Lies den Fehlerspeicher aus", "Den Fehlerspeicher auslesen",
                "Fehler vom Auto", "Leuchtet die Motorkontrollleuchte?", "Leuchtet die Motorkontroll-Leuchte?",
                "Zeig mir die Fehler im Auto", "Bitte lies die Fehlercodes vom Wagen aus", "Hat mein Fahrzeug Störungen?")) {
            assertEquals(text, CarWish.Faults, wish(text))
        }
    }

    @Test fun theWholeStateInOtherWords() {
        for (text in listOf("Lies das Auto aus", "Auto auslesen", "Prüf das Auto", "Check mal das Auto",
                "Ist alles in Ordnung mit dem Auto?", "Ist mit dem Auto alles okay?", "Wie geht es dem Auto?",
                "Mach eine Diagnose vom Auto", "Wie ist der Status vom Wagen?", "Zeig die Fehler und Livewerte vom Auto")) {
            assertEquals(text, CarWish.Report, wish(text))
        }
    }

    @Test fun liveValuesAndTheValueAskedFor() {
        assertEquals(CarWish.Live(null), wish("Livewerte bitte"))
        assertEquals(CarWish.Live(null), wish("Zeig mir die aktuellen Livewerte vom Auto"))
        assertEquals(CarWish.Live(CarLiveFocus.COOLANT), wish("Wie warm ist der Motor?"))
        assertEquals(CarWish.Live(CarLiveFocus.COOLANT), wish("Wie hoch ist die Kühlmitteltemperatur?"))
        assertEquals(CarWish.Live(CarLiveFocus.OIL), wish("Wie ist die Öltemperatur im Auto?"))
        assertEquals(CarWish.Live(CarLiveFocus.ENGINE_SPEED), wish("Wie hoch ist die Drehzahl?"))
        assertEquals(CarWish.Live(CarLiveFocus.VOLTAGE), wish("Wie ist die Batteriespannung im Auto?"))
        assertEquals(CarWish.Live(CarLiveFocus.VOLTAGE), wish("Zeig die Bordspannung"))
        assertEquals(CarWish.Live(CarLiveFocus.FUEL), wish("Wie voll ist der Tank vom Auto?"))
        assertEquals(CarWish.Live(CarLiveFocus.FUEL), wish("Wie viel Sprit habe ich noch?"))
        assertEquals(CarWish.Live(CarLiveFocus.FUEL), wish("Wie viel Sprit hat das Auto"))
        assertEquals(CarWish.Live(CarLiveFocus.FUEL), wish("Zeig den Tankfüllstand"))
    }

    @Test fun theVehicleNumberShortenedUnlessTheWholeIsAskedFor() {
        assertEquals(CarWish.Vin(false), wish("Welche Fahrgestellnummer hat das Auto?"))
        assertEquals(CarWish.Vin(false), wish("Welche FIN hat das Auto?"))
        assertEquals(CarWish.Vin(false), wish("Fahrgestellnummer"))
        assertEquals(CarWish.Vin(true), wish("Wie lautet die ganze Fahrgestellnummer vom Auto?"))
        assertEquals(CarWish.Vin(true), wish("Sag mir die vollständige Fahrgestellnummer"))
        // Without the car named, „FIN“ or „VIN“ alone can be anything.
        assertNull(wish("Welche FIN?"))
    }

    @Test fun connecting() {
        assertEquals(CarWish.Connect, wish("Kannst du dich mit dem Auto verbinden?"))
        assertEquals(CarWish.Connect, wish("Stell eine Verbindung zum Auto her"))
        assertEquals(CarWish.Connect, wish("Verbinde dich mit dem OBD-Stecker"))
    }

    @Test fun clearingIsRecognisedSoThatItCanBeRefused() {
        assertEquals(CarWish.ClearFaults, wish("Lösch die Fehler im Auto"))
        assertEquals(CarWish.ClearFaults, wish("Lösche den Fehlerspeicher"))
        assertEquals(CarWish.ClearFaults, wish("Setz die Motorkontrollleuchte zurück"))
        assertEquals(CarWish.ClearFaults, wish("Mach die Motorkontrollleuchte aus"))
        // Clearing what is no fault is not this lane's.
        assertNull(wish("Lösch die Livewerte"))
        assertNull(wish("Lösch das Auto"))
    }

    @Test fun theSentencesOfTheNeighboursStayWithThem() {
        for (text in listOf(
                // Telefon, Nachrichten
                "Ruf Anna an", "Schreib Anna auf WhatsApp, dass das Auto Fehler hat", "Fass mir die Nachrichten zusammen",
                "Wer hat mich angerufen?", "Schick Anna die Fehler vom Auto", "Koppel das Handy mit dem Auto",
                "Verbinde mein Handy mit dem Auto", "Wie ist der Akkustand vom Handy?",
                // Zuhause, Fernseher
                "Schalte den Fernseher ein", "Mach das Licht im Auto an", "Wie ist der Status vom Drucker?",
                "Verbinde dich mit dem Fernseher", "Verbinde dich mit dem WLAN", "Zeig die Livewerte der Wärmepumpe",
                "Wie heiß ist der Motor vom Rasenmäher?",
                // Musik, YouTube
                "Spiel im Auto Musik von Spotify", "Spiel das neueste Video von YouTube", "Spiel Musik im Auto",
                // Navigation, Welt-Blick
                "Navigiere nach Hause", "Navigiere mit dem Auto nach Testdorf", "Wo ist das Auto?", "Wo ist Lima",
                "Wo habe ich das Auto geparkt?", "Wo ist die nächste Tankstelle?", "Wie ist der Verkehr?",
                "Wie komme ich mit dem Auto zum Bahnhof?", "Bring mich mit dem Auto nach Hause",
                // Akte, Dokumente, Coding, Avatar
                "Zeig mir die Akte", "Öffne das PDF Testbericht", "Erstelle ein Dokument über das Auto",
                "Schreib mir eine Funktion in Kotlin", "Lies mir die Fehler im Code vor", "Welche Fehler hat die App?",
                "Starte die Figur", "Zeig die Figur im Auto",
                // Wetter, Kalender
                "Wie wird das Wetter morgen?", "Welche Termine habe ich heute?", "Wann ist der Termin für das Auto?",
                // Wissen und Rat: the model
                "Wie funktioniert ein Auto?", "Was bedeutet der Fehlercode P0401?", "Was ist ein Steuergerät?",
                "Erklär mir die Relativitätstheorie", "Ist 90 Grad Kühlmitteltemperatur normal?",
                "Was kostet ein neues Auto?", "Kauf mir ein Auto", "Muss ich mit dem Auto in die Werkstatt?",
                "Warum leuchtet die Motorkontrollleuchte?", "Wie viel PS hat der Motor?",
                "Zeig mir den Motor eines Flugzeugs", "Wie schnell fährt das Auto?",
                // What OBD does not report here, or what this lane does not do
                "Wie viel Akku hat das Auto", "Wie ist der Reifendruck vom Auto?", "Hat das Auto Android Auto?",
                "Wann muss das Auto zum Service?", "Starte das Auto", "Ich fahre jetzt los",
                "Lies die Fehler vom Auto aus und schick sie Anna",
                // Statements, vague or bare words
                "Das Auto hat Fehler gemacht", "Die Verbindung zum Auto ist weg", "Fehler", "Mach eine Diagnose",
                "Zeig den Status", "Wie ist die Batteriespannung?", "Wie voll ist der Tank?", "Wie sieht es beim Motor aus",
                "Wie viel Benzin ist im Kanister?", "Was sagt das Auto?")) {
            assertNull(text, wish(text))
        }
    }

    /**
     * How-to and rule questions („man“, „Wie lese ich …?“, „Wie oft …?“) are knowledge for the model, not a read of
     * this car. Asked of Continuum itself, the same words stay a request.
     */
    @Test fun questionsOfHowToStayWithTheModel() {
        for (text in listOf("Kann man die Fehler vom Auto auslesen?", "Wie liest man die Fehler vom Auto aus?",
                "Wie lese ich die Fehler vom Auto aus?", "Wie kann ich den Fehlerspeicher auslesen?",
                "Kann man die Livewerte vom Auto sehen?", "Was kann man mit dem OBD-Stecker auslesen?",
                "Wie oft soll ich die Fehler vom Auto auslesen?", "Wie verbinde ich mich mit dem Auto?",
                "Wie prüft man den Zustand vom Auto?")) {
            assertNull(text, wish(text))
        }
        assertEquals(CarWish.Faults, wish("Kannst du die Fehler vom Auto auslesen?"))
        assertEquals(CarWish.Live(null), wish("Kann ich die Livewerte vom Auto sehen?"))
        assertEquals(CarWish.Live(CarLiveFocus.FUEL), wish("Wie viel Sprit habe ich noch?"))
        assertEquals(CarWish.Report, wish("Wie ist der Zustand vom Auto?"))
    }

    @Test fun boundsAndForms() {
        assertNull(wish(""))
        assertNull(wish("   "))
        val long = "Lies die Fehler vom Auto aus " + "bitte ".repeat(20)
        assertTrue(long.length > CarWishes.MAX_CHARS)
        assertNull(wish(long))
        assertEquals("motorkontroll leuchte", CarWishes.normalize("Motorkontroll-Leuchte!"))
        assertEquals("kuehlmitteltemperatur fuer gruesse", CarWishes.normalize("  Kühlmitteltemperatur für Grüße? "))
        // The same sentence twice gives the same wish: the recogniser keeps no state.
        assertEquals(wish("Zeig die Livewerte"), wish("Zeig die Livewerte"))
    }

    @Test fun plugNamesAreRecognised() {
        for (name in listOf("OBDII", "OBD2", "OBD-II", "OBDLink MX+", "ELM327", "ELM 327", "V-LINK", "Android-Vlink",
                "vLinker FS", "Vgate iCar Pro", "V Gate", "KONNWEI KW902", "Veepeak OBDCheck BLE")) {
            assertTrue(name, CarAdapterNames.matches(name))
        }
        for (name in listOf("Kopfhörer", "Lautsprecher Küche", "Smartwatch", "Elmo Spielzeug", "Volvo", "Autoradio", "")) {
            assertFalse(name, CarAdapterNames.matches(name))
        }
    }

    @Test fun theOwnersChoiceAmongSeveralPlugs() {
        val names = listOf("OBDII", "V-LINK")
        assertEquals(0, CarAdapterNames.pick("den ersten", names))
        assertEquals(1, CarAdapterNames.pick("Den zweiten bitte", names))
        assertEquals(1, CarAdapterNames.pick("Nummer 2", names))
        assertEquals(1, CarAdapterNames.pick("den letzten", names))
        assertEquals(1, CarAdapterNames.pick("Nimm den V-Link", names))
        assertEquals(0, CarAdapterNames.pick("den OBDII", names))
        assertNull("no", CarAdapterNames.pick("Nein", names))
        assertNull("negated", CarAdapterNames.pick("nicht den ersten", names))
        assertNull("two ordinals", CarAdapterNames.pick("den ersten oder den zweiten", names))
        assertNull("out of range", CarAdapterNames.pick("den dritten", names))
        assertNull("an other sentence", CarAdapterNames.pick("Wie wird das Wetter morgen?", names))
        assertNull("ambiguous name", CarAdapterNames.pick("den OBDII Pro", listOf("OBDII", "OBDII Pro")))
        assertEquals(1, CarAdapterNames.pick("den zweiten", listOf("OBDII", "OBDII Pro")))
    }
}
