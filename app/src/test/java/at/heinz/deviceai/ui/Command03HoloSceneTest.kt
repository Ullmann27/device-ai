package at.heinz.deviceai.ui

import at.heinz.deviceai.ui.Command03HoloDeck.Change
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Holo-Werkstatt: the hologram an answer describes for itself – how it is read ([Command03HoloScene]), how it
 * leaves the text ([Command03HoloScript.parse]) and how the room holds it ([Command03HoloDeck]): where the large
 * screen stands, with its steps as cues of their own, and across the owner's next question.
 */
class Command03HoloSceneTest {
    private val answer = "Ein Auto setzt Kraftstoff in Bewegung um.\n" +
        "[[SZENE Antrieb eines Autos\n" +
        "karosserie = quader | 0 0.8 0 ; 1.8 0.8 4.3 | cyan | Karosserie | geist\n" +
        "motor = quader | 0 0.8 1.4 ; 0.9 0.6 0.7 | amber | Motor\n" +
        "kolben = zylinder | 0 0.95 1.4 ; 0.14 0.3 | rot | Kolben | pendelt=y:0.12:2\n" +
        "welle = rohr | 0 0.5 0.4 > 0 0.5 -1.4 ; 0.05 | grün | Kardanwelle | dreht=z\n" +
        "rad_hl = zylinder | -0.9 0.36 -1.5 ; 0.36 0.24 | weiss | Rad hinten links | achse=x dreht=x:1.5\n" +
        "rad_hr = zylinder | 0.9 0.36 -1.5 ; 0.36 0.24 | weiss | Rad hinten rechts | achse=x dreht=x:1.5\n" +
        "]]\n" +
        "Im Motor verbrennt der Kraftstoff und drückt die Kolben nach unten.\n" +
        "[[ZEIGE motor, kolben | Hier entsteht die Kraft]]\n" +
        "Die Kardanwelle bringt die Drehung nach hinten.\n" +
        "[[BLICK links]]\n" +
        "[[ZEIGE welle, rad_* | Kraft zu den Rädern]]\n" +
        "Welchen Teil möchtest du genauer sehen?"

    private fun parts(cue: Command03HoloScript.Cue): Map<String, JSONObject> {
        val list = JSONObject(cue.wire).getJSONArray("parts")
        return (0 until list.length()).associate { list.getJSONObject(it).let { part -> part.getString("id") to part } }
    }

    private fun numbers(array: JSONArray) = (0 until array.length()).map { array.getDouble(it) }

    @Test fun aSceneAndItsStepsLeaveTheTextAndBecomeCues() {
        val parsed = Command03HoloScript.parse(answer)
        assertFalse(parsed.text.contains("[["))
        assertFalse(parsed.text.contains("quader"))
        assertEquals("Ein Auto setzt Kraftstoff in Bewegung um.\n" +
            "Im Motor verbrennt der Kraftstoff und drückt die Kolben nach unten.\n" +
            "Die Kardanwelle bringt die Drehung nach hinten.\n" +
            "Welchen Teil möchtest du genauer sehen?", parsed.text)
        assertEquals(listOf("SZENE", "AKT", "AKT", "AKT"), parsed.cues.map { it.slot })
        // Every cue stands where its line stood: the scene before the second sentence, the first step before the third.
        assertTrue(parsed.cues[0].anchor.startsWith("Im Motor verbrennt"))
        assertTrue(parsed.cues[1].anchor.startsWith("Die Kardanwelle"))
        assertTrue(parsed.cues[2].anchor.startsWith("Welchen Teil"))
        assertTrue(parsed.cues.zipWithNext().all { (a, b) -> a.relative <= b.relative })
        val scene = JSONObject(parsed.cues[0].wire)
        assertEquals("scene", scene.getString("kind"))
        assertEquals("Antrieb eines Autos", scene.getString("title"))
        assertEquals(6, scene.getJSONArray("parts").length())
        val show = JSONObject(parsed.cues[1].wire)
        assertEquals("show", show.getString("op"))
        assertEquals(listOf("motor", "kolben"), (0 until 2).map { show.getJSONArray("parts").getString(it) })
        assertEquals("Hier entsteht die Kraft", show.getString("label"))
        assertEquals("left", JSONObject(parsed.cues[2].wire).getString("to"))
        assertEquals(listOf("welle", "rad_*"), JSONObject(parsed.cues[3].wire).getJSONArray("parts").let { list -> (0 until list.length()).map(list::getString) })
    }

    @Test fun aPartIsReadWithKindNumbersColourLabelAndOptions() {
        val read = parts(Command03HoloScript.parse(answer).cues[0])
        val body = read.getValue("karosserie")
        assertEquals("box", body.getString("shape"))
        assertEquals(listOf(0.0, 0.8, 0.0), numbers(body.getJSONArray("at")))
        assertEquals(listOf(1.8, 0.8, 4.3), numbers(body.getJSONArray("size")))
        assertEquals("ghost", body.getString("look"))
        assertEquals("cyan", body.getString("tone"))
        val piston = read.getValue("kolben")
        assertEquals("cylinder", piston.getString("shape"))
        assertEquals("red", piston.getString("tone"))
        assertEquals("y", piston.getJSONObject("swing").getString("axis"))
        assertEquals(0.12, piston.getJSONObject("swing").getDouble("span"), 1e-9)
        assertEquals(2.0, piston.getJSONObject("swing").getDouble("rate"), 1e-9)
        val shaft = read.getValue("welle")
        assertEquals("tube", shaft.getString("shape"))
        assertEquals(2, shaft.getJSONArray("path").length())
        assertEquals(listOf(0.0, 0.5, -1.4), numbers(shaft.getJSONArray("path").getJSONArray(1)))
        assertEquals(0.05, shaft.getDouble("radius"), 1e-9)
        assertEquals("green", shaft.getString("tone"))
        assertEquals("z", shaft.getJSONObject("spin").getString("axis"))
        val wheel = read.getValue("rad_hl")
        assertEquals("x", wheel.getString("axis"))
        assertEquals(1.5, wheel.getJSONObject("spin").getDouble("rate"), 1e-9)
        assertEquals("Rad hinten links", wheel.getString("label"))
    }

    @Test fun decimalCommasAndGermanWordsAreUnderstood() {
        val scene = Command03HoloScene.scene(" Würfel und Kugel\n" +
            "a = würfel | 0,5 0,8 0 ; 1,2 0,4 0,4 | gelb | Kante 1,2 m\n" +
            "b = kugel 1 2 3 ; 0,75 | lila\n" +
            "c = maß | 0 0 0 > 1,2 0 0 | weiß | 1,2 m")!!
        val list = JSONObject(scene.wire).getJSONArray("parts")
        assertEquals(listOf("a", "b", "c"), scene.ids)
        assertEquals(listOf(0.5, 0.8, 0.0), numbers(list.getJSONObject(0).getJSONArray("at")))
        assertEquals(listOf(1.2, 0.4, 0.4), numbers(list.getJSONObject(0).getJSONArray("size")))
        assertEquals("amber", list.getJSONObject(0).getString("tone"))
        assertEquals("Kante 1,2 m", list.getJSONObject(0).getString("label"))
        assertEquals("sphere", list.getJSONObject(1).getString("shape"))
        assertEquals(listOf(0.75), numbers(list.getJSONObject(1).getJSONArray("size")))
        assertEquals("violet", list.getJSONObject(1).getString("tone"))
        assertEquals("measure", list.getJSONObject(2).getString("shape"))
        assertEquals(listOf(1.2, 0.0, 0.0), numbers(list.getJSONObject(2).getJSONArray("path").getJSONArray(1)))
        // Where tight commas are the only thing between the numbers, they set them apart.
        val tight = JSONObject(Command03HoloScene.scene("d = quader | 1,2,3 ; 4,5,6")!!.wire).getJSONArray("parts").getJSONObject(0)
        assertEquals(listOf(1.0, 2.0, 3.0), numbers(tight.getJSONArray("at")))
        assertEquals(listOf(4.0, 5.0, 6.0), numbers(tight.getJSONArray("size")))
        val mixed = JSONObject(Command03HoloScene.scene("e = quader | 1, 2, 3 ; 0,5 1 1,5")!!.wire).getJSONArray("parts").getJSONObject(0)
        assertEquals(listOf(1.0, 2.0, 3.0), numbers(mixed.getJSONArray("at")))
        assertEquals(listOf(0.5, 1.0, 1.5), numbers(mixed.getJSONArray("size")))
    }

    @Test fun whatCannotBeReadIsLeftOutAndNeverGuessed() {
        val parsed = Command03HoloScript.parse("Vorher.\n[[ZEIGE motor | zu früh]]\n" +
            "[[SZENE Versuch\nglas = zylinder | 0 0.5 0 ; 0.4 1 | cyan | Glas | geist\n" +
            "unsinn = wolke | 0 0 0 ; 1\nohne gleich\nglas = kugel | 0 0 0 ; 1\n" +
            "x y = quader | 0 0 0 ; 1 1 1\n]]\n" +
            "[[ZEIGE flasche | gibt es nicht]]\n[[BLICK irgendwohin]]\n[[EFFEKT zauber | glas]]\n" +
            "[[WANDLE glas | nichts]]\n[[EFFEKT blasen | glas]]\nNachher.")
        assertEquals("Vorher.\nNachher.", parsed.text)
        assertEquals(listOf("SZENE", "AKT"), parsed.cues.map { it.slot })
        // One part only: the unknown kind, the line without a name, the repeated name and the name with a space are gone.
        assertEquals(listOf("glas"), parts(parsed.cues[0]).keys.toList())
        assertEquals("cylinder", parts(parsed.cues[0]).getValue("glas").getString("shape"))
        assertEquals("bubbles", JSONObject(parsed.cues[1].wire).getString("kind"))
        assertNull(Command03HoloScene.scene("Nur ein Titel\nund Text ohne Teile"))
        assertNull(Command03HoloScene.act("ZEIGE", "motor", emptyList()))
        assertNull(Command03HoloScene.act("TANZE", "motor", listOf("motor")))
    }

    @Test fun aChangeKeepsOnlyBoundedValues() {
        val ids = listOf("essig", "glas")
        val change = JSONObject(Command03HoloScene.act("WANDLE", "essig | hoch=1.8 farbe=weiss weg=0,0.5,0 blass=3 breit=99", ids)!!)
        assertEquals("change", change.getString("op"))
        assertEquals("essig", change.getString("part"))
        assertEquals("white", change.getString("tone"))
        assertEquals(listOf(8.0, 1.8, 1.0), numbers(change.getJSONArray("scale")))
        assertTrue(change.getBoolean("grounded"))
        assertEquals(listOf(0.0, 0.5, 0.0), numbers(change.getJSONArray("move")))
        assertEquals(1.0, change.getDouble("fade"), 1e-9)
        val near = JSONObject(Command03HoloScene.act("BLICK", "nah glas", ids)!!)
        assertEquals("near", near.getString("to"))
        assertEquals("glas", near.getString("part"))
        assertNull(Command03HoloScene.act("BLICK", "nah flasche", ids))
        assertEquals(false, JSONObject(Command03HoloScene.act("ZUSAMMEN", "", ids)!!).getBoolean("on"))
        assertEquals(0, JSONObject(Command03HoloScene.act("ZEIGE", "alles", ids)!!).getJSONArray("parts").length())
    }

    @Test fun anAnswerBringsNoMoreThanItsLimits() {
        val many = (1..60).joinToString("\n") { "t$it = kugel | $it 0 0 ; 0.4 | cyan | Teil $it" }
        val steps = (1..20).joinToString("\n") { "[[ZEIGE t$it | Schritt $it]]" }
        val parsed = Command03HoloScript.parse("Start.\n[[SZENE Viele\n$many\n]]\n$steps\n" +
            "[[SZENE Zweite\na = kugel | 0 0 0 ; 1\n]]\n[[SZENE Dritte\nb = kugel | 0 0 0 ; 1\n]]\nEnde.")
        assertEquals("Start.\nEnde.", parsed.text)
        assertEquals(Command03HoloScene.MAX_PARTS, parts(parsed.cues[0]).size)
        assertEquals(Command03HoloScene.MAX_ACTS, parsed.cues.count { it.slot == Command03HoloScene.ACT })
        assertEquals(Command03HoloScene.MAX_SCENES, parsed.cues.count { it.slot == Command03HoloScene.SCENE })
        // The limits of the hologram do not take anything from the displays.
        val mixed = Command03HoloScript.parse("[[SZENE A\na = kugel | 0 0 0 ; 1\n]]\n$steps\n" +
            (3..4).joinToString("\n") { "[[D$it zahl | Wert | $it kg | Masse]]" } + "\nText.")
        assertEquals(2, mixed.cues.count { it.slot.startsWith("D") })
    }

    @Test fun aRunningDraftNeverShowsAnUnfinishedHologramAsText() {
        val whole = "Ich zeige es dir.\n[[SZENE Auto\nmotor = quader | 0 0.8 1.4 ; 0.9 0.6 0.7 | amber | Motor\n]]\n[[ZEIGE motor | Hier]]\nWeiter."
        for (cut in 1..whole.length) {
            val shown = Command03HoloScript.strip(whole.substring(0, cut))
            assertFalse("cut=$cut: $shown", shown.contains("[") || shown.contains("quader") || shown.contains("ZEIGE") || shown.contains("]]"))
            assertTrue("cut=$cut: $shown", "Ich zeige es dir.\nWeiter.".startsWith(shown.trimEnd()) || shown.trimEnd() == "Ich zeige es dir.")
        }
        // Code with nested brackets is no directive.
        assertEquals("val m = [[1, 2], [3, 4]]", Command03HoloScript.strip("val m = [[1, 2], [3, 4]]"))
    }

    @Test fun aHologramStandsWhereTheLargeScreenStandsAndCollectsItsSteps() {
        val deck = Command03HoloDeck()
        val parsed = Command03HoloScript.parse(answer)
        deck.beginTurn("s1")
        assertTrue(deck.present("s1", "Wie funktioniert ein Auto?", parsed.cues, staged = true, finished = true))
        var snapshot = deck.snapshot("s1")
        assertEquals("talk", snapshot.getString("mode"))
        assertEquals(4, snapshot.getJSONArray("queue").length())
        assertEquals("scene", snapshot.getJSONArray("queue").getJSONObject(0).getString("kind"))
        assertEquals("AKT", snapshot.getJSONArray("queue").getJSONObject(1).getString("slot"))
        assertEquals("show", snapshot.getJSONArray("queue").getJSONObject(1).getJSONObject("act").getString("op"))

        assertEquals(Change.SHOWN, deck.advance(parsed.cues[0].relative))
        snapshot = deck.snapshot("s1")
        assertEquals("scene", snapshot.getString("mode"))
        assertEquals("SZENE", snapshot.getString("focus"))
        assertEquals("scene", snapshot.getJSONObject("big").getString("kind"))
        assertEquals("SZENE", snapshot.getJSONObject("big").getString("slot"))
        assertEquals(0, snapshot.getJSONObject("big").getJSONArray("acts").length())
        assertEquals(1, deck.live().getInt("shown"))

        assertEquals(Change.SHOWN, deck.advance(parsed.cues[1].relative))
        assertEquals("SZENE", deck.live().getString("focus"))
        assertEquals(Change.SHOWN, deck.advance(1.0))
        snapshot = deck.snapshot("s1")
        assertEquals(3, snapshot.getJSONObject("big").getJSONArray("acts").length())
        assertEquals("view", snapshot.getJSONObject("big").getJSONArray("acts").getJSONObject(1).getString("op"))
        assertEquals(0, snapshot.getJSONArray("queue").length())
        // Another conversation sees nothing of it.
        assertEquals("talk", deck.snapshot("s2").getString("mode"))
        assertTrue(deck.snapshot("s2").isNull("big"))
    }

    @Test fun theUpperDisplaysAndTheLargeScreenCloseAHologramTheLowerOnesAndTheBoardDoNot() {
        fun modeAfter(extra: String): String {
            val deck = Command03HoloDeck()
            deck.beginTurn("s1")
            deck.present("s1", "", Command03HoloScript.parse("[[SZENE A\na = kugel | 0 0 0 ; 1\n]]\nText dazu.\n$extra\nSchluss.").cues,
                staged = false, finished = true)
            return deck.snapshot("s1").getString("mode")
        }
        assertEquals("scene", modeAfter("[[D3 zahl | Masse | 5 kg | gewogen]]"))
        assertEquals("scene", modeAfter("[[D4 liste | Merke | eins; zwei]]"))
        assertEquals("scene", modeAfter("[[TAFEL | Rechnung | 2 + 3; =5]]"))
        assertEquals("talk", modeAfter("[[D1 zahl | Masse | 5 kg | gewogen]]"))
        assertEquals("talk", modeAfter("[[D2 zahl | Masse | 5 kg | gewogen]]"))
        assertEquals("big", modeAfter("[[GROSS verlauf | Verlauf | 1; 2; 3 | m]]"))
        // After the large screen took its place, a step has no hologram to act on.
        val parsed = Command03HoloScript.parse("[[SZENE A\na = kugel | 0 0 0 ; 1\n]]\n[[GROSS verlauf | V | 1; 2; 3 | m]]\n[[ZEIGE a]]\nText.")
        assertEquals(listOf("SZENE", "GROSS"), parsed.cues.map { it.slot })
    }

    @Test fun aHologramStaysForTheNextQuestionAndGoesWhenTheAnswerIsAboutSomethingElse() {
        val deck = Command03HoloDeck()
        deck.beginTurn("s1")
        deck.present("s1", "Wie funktioniert ein Auto?", Command03HoloScript.parse(answer).cues, staged = true, finished = true)
        deck.revealAll()
        assertEquals(3, deck.snapshot("s1").getJSONObject("big").getJSONArray("acts").length())
        assertTrue(deck.standingIds("s1").isEmpty())
        assertNull(deck.standingNote())

        // The owner asks again: the hologram stays as it was built, without the steps of the answer before.
        assertTrue(deck.beginTurn("s1"))
        var snapshot = deck.snapshot("s1")
        assertEquals("scene", snapshot.getString("mode"))
        assertEquals(0, snapshot.getJSONObject("big").getJSONArray("acts").length())
        assertEquals(6, snapshot.getJSONObject("big").getJSONArray("parts").length())
        assertEquals(listOf("karosserie", "motor", "kolben", "welle", "rad_hl", "rad_hr"), deck.standingIds("s1"))
        assertTrue(deck.standingIds("s2").isEmpty())
        val note = deck.standingNote()!!
        assertTrue(note, note.contains("„Antrieb eines Autos“") && note.contains("karosserie, motor, kolben, welle (Kardanwelle)") &&
            note.contains("rad_hl (Rad hinten links)"))

        // The next answer goes on with it: its steps are read against the standing parts.
        val next = Command03HoloScript.parse("Der Motor sitzt vorn.\n[[ZEIGE motor | Vierzylinder]]\n[[BLICK nah motor]]\nEr treibt die Hinterräder an.",
            deck.standingIds("s1"))
        assertEquals(listOf("AKT", "AKT"), next.cues.map { it.slot })
        // While the draft runs nothing is decided yet; the finished answer keeps it because it brings steps.
        deck.present("s1", "", next.cues.take(1), staged = false)
        assertEquals("scene", deck.snapshot("s1").getString("mode"))
        deck.present("s1", "Wo sitzt der Motor?", next.cues, staged = false, finished = true)
        snapshot = deck.snapshot("s1")
        assertEquals("scene", snapshot.getString("mode"))
        assertEquals(2, snapshot.getJSONObject("big").getJSONArray("acts").length())
        assertEquals("Antrieb eines Autos" to "Motor", deck.part("s1", "motor"))
        assertNull(deck.part("s1", "flasche"))
        assertNull(deck.part("s2", "motor"))

        // Without the standing parts the same steps are nothing.
        assertTrue(Command03HoloScript.parse("Text.\n[[ZEIGE motor | Vierzylinder]]\nMehr.").cues.isEmpty())

        // A question about something else: it stays while he asks and while the answer comes, then it goes.
        deck.beginTurn("s1")
        assertEquals("scene", deck.snapshot("s1").getString("mode"))
        deck.present("s1", "", emptyList(), staged = false)
        assertEquals("scene", deck.snapshot("s1").getString("mode"))
        assertTrue(deck.present("s1", "Wie spät ist es?", Command03HoloScript.parse("Es ist kurz nach drei.\n[[D3 zahl | Uhrzeit | 15:04 | jetzt]]\nMehr nicht.").cues,
            staged = false, finished = true))
        assertEquals("talk", deck.snapshot("s1").getString("mode"))
        assertTrue(deck.snapshot("s1").isNull("big"))
        assertTrue(deck.standingIds("s1").isEmpty())
        deck.beginTurn("s1")
        assertEquals("talk", deck.snapshot("s1").getString("mode"))
    }

    @Test fun aNewHologramTakesThePlaceOfTheStandingOneWhenTheVoiceReachesIt() {
        val deck = Command03HoloDeck()
        deck.beginTurn("s1")
        deck.present("s1", "", Command03HoloScript.parse(answer).cues, staged = false, finished = true)
        deck.beginTurn("s1")
        val next = Command03HoloScript.parse("Jetzt zum Motor im Einzelnen, das dauert einen Satz lang und noch einen.\n" +
            "[[SZENE Motor im Schnitt\nblock = quader | 0 0.5 0 ; 1 1 1 | amber | Motorblock\n]]\nSo sieht er innen aus.\n[[ZEIGE block]]\nFertig.",
            deck.standingIds("s1"))
        deck.present("s1", "Zeig mir den Motor", next.cues, staged = true, finished = true)
        // Until the voice reaches the new one, the old one is still there.
        assertEquals("Antrieb eines Autos", deck.snapshot("s1").getJSONObject("big").getString("title"))
        deck.advance(next.cues[0].relative)
        assertEquals("Motor im Schnitt", deck.snapshot("s1").getJSONObject("big").getString("title"))
        deck.advance(1.0)
        assertEquals(1, deck.snapshot("s1").getJSONObject("big").getJSONArray("acts").length())
        // The other conversation never gets it, and a new conversation starts empty.
        deck.beginTurn("s2")
        assertEquals("talk", deck.snapshot("s2").getString("mode"))
        assertTrue(deck.standingIds("s2").isEmpty())
    }

    @Test fun theOwnersTapOnAPartBecomesAQuestionInHisWords() {
        assertEquals("Erkläre mir im Hologramm „Antrieb eines Autos“ das Teil „Kardanwelle“ genauer.",
            Command03HoloScene.question("Antrieb eines Autos", "Kardanwelle"))
        assertEquals("Erkläre mir im Hologramm das Teil „Kolben“ genauer.", Command03HoloScene.question("", "Kolben"))
        assertNotNull(Command03HoloScene.INSTRUCTION.takeIf { it.contains("[[SZENE") && it.contains("[[ZEIGE") && it.contains("[[WANDLE") })
    }
}
