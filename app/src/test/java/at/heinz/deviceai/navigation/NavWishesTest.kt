package at.heinz.deviceai.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavWishesTest {
    private fun read(text: String, guiding: Boolean = false) = NavWishes.read(text, null, guiding)

    @Test fun destinationsByVoice() {
        assertEquals(NavWish.Drive("Graz", null, RouteWishes(), false), read("Navigiere nach Graz"))
        assertEquals(NavWish.Drive("Graz", null, RouteWishes(), false), read("Bitte navigiere mich nach Graz."))
        assertEquals(NavWish.Drive("Hauptbahnhof", null, RouteWishes(), false), read("Bring mich zum Hauptbahnhof"))
        assertEquals(NavWish.Drive("Musterstraße 5, Graz", null, RouteWishes(), false), read("Fahr mich zur Musterstraße 5, Graz"))
        assertEquals(NavWish.Drive("Innenstadt", null, RouteWishes(), false), read("Bring mich in die Innenstadt"))
        assertEquals(NavWish.Drive("Linz", null, RouteWishes(), false), read("Kannst du mich nach Linz bringen?"))
        assertEquals(NavWish.Drive("Wien", null, RouteWishes(), false), read("Ich möchte nach Wien fahren"))
        assertEquals(NavWish.Drive("Wien", null, RouteWishes(), false), read("Zeig mir den Weg nach Wien"))
        assertEquals(NavWish.Drive("Wien", null, RouteWishes(), false), read("Starte die Navigation nach Wien"))
        assertEquals(NavWish.Drive("Salzburg", "Österreich", RouteWishes(), false), read("Navigiere nach Salzburg in Österreich"))
        assertEquals(NavWish.Drive("St. Pölten, Niederösterreich", null, RouteWishes(), false),
            read("Navigiere nach St. Pölten in Niederösterreich"))
    }

    @Test fun routeWishesAreTakenOffTheDestination() {
        val shortest = read("Navigiere nach Graz auf der kürzesten Route") as NavWish.Drive
        assertEquals("Graz", shortest.destination)
        assertEquals(RouteProfile.SHORTEST, shortest.wishes.profile)
        val avoid = read("Bring mich nach Wien ohne Autobahn und ohne Maut") as NavWish.Drive
        assertEquals("Wien", avoid.destination)
        assertTrue(avoid.wishes.avoidHighways && avoid.wishes.avoidTolls)
        val economy = read("Navigiere am sparsamsten nach Linz") as NavWish.Drive
        assertEquals("Linz", economy.destination)
        assertTrue(economy.wishes.economy)
        assertEquals(RouteProfile.SHORTEST, economy.wishes.profile)
        assertEquals("Linz", (read("Navigiere nach Linz bitte") as NavWish.Drive).destination)
        // "ohne Maut" alone does not avoid the motorway that was asked for.
        val toll = NavWishes.wishesIn("Nimm die Autobahn ohne Maut")
        assertTrue(toll.avoidTolls && !toll.avoidHighways)
    }

    @Test fun theNearestPlaceOfAKind() {
        assertEquals(NavWish.Nearest(PoiKind.FUEL, RouteWishes(), false), read("Bring mich zur nächsten Tankstelle"))
        assertEquals(NavWish.Nearest(PoiKind.FUEL, RouteWishes(), false), read("Navigiere zu einer Tankstelle in der Nähe"))
        assertEquals(NavWish.Nearest(PoiKind.CHARGING, RouteWishes(), false), read("Navigiere zur nächsten Ladesäule"))
        assertEquals(NavWish.Nearest(PoiKind.PARKING, RouteWishes(), false), read("Bring mich zum nächsten Parkhaus"))
        assertEquals(NavWish.Nearest(PoiKind.FUEL, RouteWishes(), true), read("Wie komme ich zur nächsten Tankstelle?"))
        // An unknown kind is no destination at all.
        assertNull(read("Bring mich zum nächsten Freund"))
    }

    @Test fun questionsOfTheArea() {
        assertEquals(NavWish.Drive("Graz", null, RouteWishes(), true), read("Wie komme ich nach Graz?"))
        assertEquals(NavWish.Drive("Graz", null, RouteWishes(), true), read("Wie komme ich am schnellsten nach Graz?"))
        assertEquals(NavWish.HowFar("Wien", null, null), read("Wie weit ist es nach Wien?"))
        assertEquals(NavWish.HowFar("Linz", null, null), read("Wie lange brauche ich bis Linz?"))
        assertEquals(NavWish.Traffic, read("Gibt es Staus auf meiner Strecke?"))
        assertEquals(NavWish.Traffic, read("Ö3 Verkehrsmeldungen"))
        assertEquals(NavWish.Home, read("Bring mich nach Hause"))
    }

    @Test fun startAndStop() {
        assertEquals(NavWish.Start, read("Starte die Navigation"))
        assertEquals(NavWish.Start, read("Navigation starten"))
        assertEquals(NavWish.Stop, read("Navigation beenden"))
        assertEquals(NavWish.Stop, read("Beende die Navigation."))
        assertEquals(NavWish.Stop, read("Navi aus"))
    }

    @Test fun driveQuestionsOnlyWhileGuiding() {
        for (text in listOf("Wie lange noch?", "Wann sind wir da?", "Gibt es eine andere Route?", "Wiederhole die Ansage",
            "Nimm die kürzeste Route", "Fahr ohne Autobahn", "Wo muss ich abbiegen?")) {
            assertNull(text, read(text, guiding = false))
        }
        assertEquals(NavWish.Remaining, read("Wie lange noch?", guiding = true))
        assertEquals(NavWish.Remaining, read("Wann bin ich da?", guiding = true))
        assertEquals(NavWish.Alternatives, read("Gibt es eine andere Route?", guiding = true))
        assertEquals(NavWish.Repeat, read("Wiederhole die Ansage", guiding = true))
        assertEquals(NavWish.Repeat, read("Wo muss ich abbiegen?", guiding = true))
        assertEquals(RouteProfile.SHORTEST, (read("Nimm die kürzeste Route", guiding = true) as NavWish.Change).wishes.profile)
        assertTrue((read("Fahr ohne Autobahn", guiding = true) as NavWish.Change).wishes.avoidHighways)
    }

    @Test fun neighbourAreasAreLeftAlone() {
        val others = listOf(
            // Welt-Blick: "Wo ist …" stays there, also for shops, the car and the own position.
            "Wo ist Graz?", "Wo ist die nächste Tankstelle?", "Wo ist der nächste Supermarkt?", "Wo ist das Auto?",
            "Wo habe ich geparkt?", "Wo bin ich?", "Wo ist der Stau?", "Zeig mir Graz auf der Karte",
            // Telefon, Senden, Nachrichten
            "Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Fass mir die Nachrichten zusammen",
            // Zuhause / Fernseher
            "Schalte den Fernseher ein", "Mach das Licht im Wohnzimmer an",
            // Auto
            "Wie voll ist der Tank?", "Fahrmodus an", "Ich fahre jetzt los", "Ich bin angekommen",
            // Musik / YouTube
            "Spiel Ö3", "Spiel Musik von Queen", "Bring mich zu YouTube", "Spiel das Video auf YouTube",
            // Akte, Dokumente, Coding
            "Öffne die Akte", "Navigiere zu Seite 3", "Navigiere zur Funktion main", "Navigiere im Code zur Klasse Test",
            "Öffne das PDF Testbericht",
            // Avatar-Figur
            "Avatar, zeig dich", "Bring mich zum Lachen",
            // Wetter, Kalender
            "Wie wird das Wetter in Graz?", "Was steht heute im Kalender?", "Wie lange brauche ich bis zum Termin?",
            // the cockpit's own screens
            "Navigiere zur Startseite", "Bring mich zum Gedächtnis", "Navigiere zum Chat",
            // talk that only sounds like it
            "Wie komme ich auf die Idee?", "Bring mich auf den neuesten Stand", "Bring mich in Stimmung",
            "Erklär mir die Relativitätstheorie", "Wie geht es weiter?", "Wie lange noch?")
        for (text in others) assertNull(text, read(text))
    }

    @Test fun timeQuestionsAndTalkStartNoPlaceSearch() {
        // "Wie lange ist es noch bis …" mostly asks for time; such questions must not go to the map service.
        for (text in listOf("Wie lange ist es noch bis Mitternacht?", "Wie lange ist es noch bis zum Geburtstag von Anna?",
            "Wie lange ist es bis zur Prüfung?", "Wie lange sind es noch bis zum Ende des Monats?",
            "Wie lange ist es noch bis 18 Uhr?", "Wie lange ist es noch bis Dezember?", "Wie weit ist es bis zum Mond?",
            "Wie komme ich ins Internet?", "Bring mich zum Lächeln", "Bring mich zum Einschlafen")) {
            assertNull(text, read(text))
            assertNull(text, read(text, guiding = true))
        }
        // Route questions stay route questions.
        assertEquals(NavWish.HowFar("Graz", null, null), read("Wie lange ist es noch nach Graz?"))
        assertEquals(NavWish.HowFar("Graz", null, null), read("Wie lange ist es noch bis Graz?"))
        assertEquals(NavWish.HowFar(null, null, PoiKind.FUEL), read("Wie lange ist es bis zur nächsten Tankstelle?"))
        assertEquals(NavWish.HowFar("Hauptbahnhof", null, null), read("Wie weit ist es bis zum Hauptbahnhof?"))
        assertEquals(NavWish.HowFar("Linz", null, null), read("Wie lange fahre ich bis Linz?"))
    }

    @Test fun answersToWhereTo() {
        assertEquals(NavWish.Drive("Graz", null, RouteWishes(), false), NavWishes.destinationAnswer("Graz"))
        assertEquals(NavWish.Drive("Wien", null, RouteWishes(), false), NavWishes.destinationAnswer("Nach Wien."))
        assertEquals(NavWish.Nearest(PoiKind.FUEL, RouteWishes(), false), NavWishes.destinationAnswer("Zur nächsten Tankstelle"))
        assertNull(NavWishes.destinationAnswer("Ruf Anna an"))
        assertNull(NavWishes.destinationAnswer("Wie spät ist es?"))
        assertNull(NavWishes.destinationAnswer("Öffne die Einstellungen"))
        assertTrue(NavWishes.cancels("Abbrechen."))
        assertTrue(NavWishes.cancels("Doch nicht"))
    }

    @Test fun theCameraViewByVoiceOnlyWhileADriveRuns() {
        val on = listOf("Kamera an", "Kamera-Ansicht", "Kameraansicht einschalten", "Zeig die Straße mit der Kamera",
            "Zeig die Strasse mit der Kamera", "Kamera statt Karte", "Kamera an, bitte.", "Bitte Kamera an",
            "Kamera einschalten", "Schalte die Kamera ein", "Mach die Kameraansicht an", "Kamerabild an",
            "Zeig mir das Kamerabild", "Wechsle zur Kameraansicht", "Kamerabild statt der Karte", "Kameramodus an")
        val off = listOf("Kamera aus", "Karte statt Kamera", "Zurück zur Karte", "Zurueck zur Karte",
            "Kamera-Ansicht aus", "Schalte die Kamera aus", "Kameraansicht ausschalten", "Zeig wieder die Karte",
            "Wieder zur Karte", "Karte statt Kamerabild")
        for (text in on + off) {
            // Without a running guidance the sentence is not navigation's and keeps its route.
            assertNull(text, read(text))
            assertNotNull(text, read(text, guiding = true))
        }
        for (text in on) assertEquals(text, NavWish.Camera(on = true), read(text, guiding = true))
        for (text in off) assertEquals(text, NavWish.Camera(on = false), read(text, guiding = true))
    }

    @Test fun cameraSentencesOfOtherAreasStayThereEvenDuringADrive() {
        for (text in listOf(
            // Welt-Blick: a public camera somewhere
            "Zeig mir die Kamera am Stephansplatz", "Zeig mir die Webcam am Hauptplatz", "Zeig mir eine öffentliche Webcam",
            "Öffentliche Webcam", "Zeig mir die Kamera", "Kamera",
            // the phone's camera app and photos
            "Öffne die Kamera", "Kamera öffnen", "Starte die Kamera", "Mach ein Foto", "Mach ein Bild mit der Kamera",
            // a camera at home
            "Mach die Kamera in der Küche an", "Kamera im Wohnzimmer an", "Schalte die Kamera an der Haustür ein",
            // questions and negations
            "Hat das Auto eine Kamera?", "Ist die Kamera an?", "Kamera an?", "Wie funktioniert eine Kamera?",
            "Kamera nicht an", "Keine Kamera", "Schalte die Kamera nicht ein", "Mach die Kamera nicht aus",
            // the map elsewhere
            "Karte", "Zeig mir Graz auf der Karte", "Zurück zur Startseite")) {
            assertNull(text, read(text, guiding = true))
        }
    }

    @Test fun theCameraViewAlsoByEverydayWordsDuringADrive() {
        // Field words of the cross-check (18.12.2026): before, all of them went to the model.
        val on = listOf("Kamera bitte an", "Bitte die Kamera an", "Die Kamera an", "Mach mal die Kamera an",
            "Mach bitte die Kamera an", "Kamera wieder an", "Kamera jetzt an", "Schalte auf Kamera um", "Kamera bitte",
            "Kamera, bitte!", "Schalt bitte auf die Kameraansicht um",
            // The negation belongs to the other view: the order is the camera.
            "Kamera an, nicht die Karte", "Kamera an und nicht die Karte")
        val off = listOf("Zeig die Karte", "Zeig mir die Karte", "Zeig mir wieder die Karte", "Karte bitte",
            "Die Karte bitte", "Kamera zu", "Kamera wieder aus", "Kamera bitte aus", "Mach die Kamera wieder aus",
            "Schalte wieder auf die Karte um", "Zurück zur Karte, nicht die Kamera")
        for (text in on + off) assertNull(text, read(text))
        for (text in on) assertEquals(text, NavWish.Camera(on = true), read(text, guiding = true))
        for (text in off) assertEquals(text, NavWish.Camera(on = false), read(text, guiding = true))
    }

    @Test fun aPoliteRequestForTheCameraIsAnOrderARealQuestionIsNot() {
        // As the case file takes "Kannst du mir bitte dieses Zitat prüfen?" as an order: "Kannst du …" with the
        // switching verb asks Continuum to do it, with or without the question mark.
        for (text in listOf("Kannst du die Kamera einschalten", "Kannst du die Kamera einschalten?",
            "Könntest du bitte die Kameraansicht einschalten?", "Kannst du mir die Kameraansicht zeigen?",
            "Würdest du die Kamera anmachen?"))
            assertEquals(text, NavWish.Camera(on = true), read(text, guiding = true))
        for (text in listOf("Kannst du die Kamera ausschalten?", "Kannst du mir wieder die Karte zeigen?"))
            assertEquals(text, NavWish.Camera(on = false), read(text, guiding = true))
        // A question about the camera or its abilities stays a question; and without a drive nothing is taken.
        for (text in listOf("Kann die Kamera die Spur erkennen?", "Kannst du die Kamera sehen?", "Kannst du mir die Kamera zeigen?",
            "Kannst du die Kamera im Wohnzimmer einschalten?", "Kannst du die Kamera nicht einschalten?",
            "Ist die Kamera an?", "Kamera an?", "Kamera bitte?"))
            assertNull(text, read(text, guiding = true))
        assertNull(read("Kannst du die Kamera einschalten?"))
    }

    @Test fun theWiderCameraWordsLeaveTheOtherAreasTheirSentences() {
        for (text in listOf("Zeig mir die Kamera", "Kamera", "Die Kamera", "Die Karte", "Karte", "Zeig mir die Kamera, nicht die Karte",
            "Zeig mir die Karte von Graz", "Zeig mir die Karte von Österreich", "Öffne die Kamera bitte", "Starte die Kamera bitte",
            "Kamera bitte im Wohnzimmer an", "Mach bitte die Kamera in der Küche an", "Schalte auf die Kamera im Garten um",
            "Kamera bitte nicht an", "Keine Kamera bitte", "Kamera nicht wieder an", "Mach die Kamera bitte nicht aus",
            "Kannst du die Kamera einschalten, die im Wohnzimmer?", "Mach mal ein Foto mit der Kamera")) {
            assertNull(text, read(text, guiding = true))
        }
    }

    @Test fun viewWordsAreNeverADestination() {
        // Before, "Kameraansicht" and "Karte" went to the place search as destinations, with and without a drive.
        for (text in listOf("Navigiere zur Kameraansicht", "Navigiere zur Kamera-Ansicht", "Bring mich zur Karte",
            "Navigiere zur Karte", "Wie komme ich zur Karte?", "Bring mich zur Kartenansicht")) {
            assertNull(text, read(text))
        }
        for (text in listOf("Zur Karte", "Kameraansicht", "Zur Kamera-Ansicht", "Karte"))
            assertNull(text, NavWishes.destinationAnswer(text))
        // During a drive they switch the view.
        assertEquals(NavWish.Camera(on = true), read("Navigiere zur Kameraansicht", guiding = true))
        assertEquals(NavWish.Camera(on = true), read("Navigiere zur Kamera-Ansicht", guiding = true))
        assertEquals(NavWish.Camera(on = false), read("Bring mich zur Karte", guiding = true))
        assertEquals(NavWish.Camera(on = false), read("Navigiere zur Karte", guiding = true))
        // A real destination stays one.
        assertEquals(NavWish.Drive("Kartenhaus", null, RouteWishes(), false), read("Navigiere zum Kartenhaus"))
    }

    @Test fun aRecalculationByVoiceOnlyWhileADriveRuns() {
        for (text in listOf("Route neu berechnen", "Berechne die Route neu", "Berechne die Route bitte neu",
            "Die Route neu berechnen", "Rechne die Route neu")) {
            assertNull(text, read(text))
            assertEquals(text, NavWish.Recalculate, read(text, guiding = true))
        }
    }

    @Test fun kindsCheckTheMapTags() {
        assertTrue(PoiKind.FUEL.matches("amenity", "fuel"))
        assertTrue(!PoiKind.FUEL.matches("shop", "convenience"))
        assertEquals(PoiKind.CAR_WASH, PoiKind.of("Waschstraße"))
        assertEquals(PoiKind.CHARGING, PoiKind.of("E-Tankstelle"))
        assertNull(PoiKind.of("Freund"))
    }
}
