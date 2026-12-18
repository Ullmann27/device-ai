package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.documents.studio.StudioBlock.Bullets
import at.heinz.deviceai.documents.studio.StudioBlock.Heading
import at.heinz.deviceai.documents.studio.StudioBlock.KeyFigures
import at.heinz.deviceai.documents.studio.StudioBlock.Paragraph
import at.heinz.deviceai.documents.studio.StudioBlock.Sources
import at.heinz.deviceai.documents.studio.StudioBlock.Table
import at.heinz.deviceai.documents.studio.StudioChart.Kind
import at.heinz.deviceai.documents.studio.StudioChart.Series
import at.heinz.deviceai.documents.studio.StudioText.Emphasis
import at.heinz.deviceai.documents.studio.StudioText.Run
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * One sample document per template, used by the tests and printed to PDF on the desk to judge the look. Every
 * name, number and case in here is made up („Muster“); none of it describes a real person, house or dispute.
 */
internal object StudioSamples {
    private val day: LocalDate = LocalDate.of(2026, 12, 18)

    private fun text(vararg runs: Run) = StudioText(runs.toList())
    private fun plain(value: String) = Run(value)
    private fun strong(value: String) = Run(value, Emphasis.STRONG)
    private fun italic(value: String) = Run(value, Emphasis.ITALIC)
    private fun items(vararg values: String) = values.map { StudioText.of(it) }

    private val months = listOf("Jän", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez")

    /**
     * A drawn picture (no photograph): a quiet architectural motif in the given two colours (0xRRGGBB). It is
     * computed pixel by pixel and packed as PNG here, because the unit tests of an Android module are compiled
     * without the desktop drawing classes.
     */
    fun picture(width: Int, height: Int, top: Int, bottom: Int, seed: Int): ByteArray {
        // The seed only shifts the roof lines, so two pictures differ.
        val shift = seed * 37 % 90
        val ridge = doubleArrayOf(width * 0.08, height * 0.72, width * (0.38 + shift / 900.0), height * 0.30, width * 0.70, height * 0.72)
        val second = doubleArrayOf(width * 0.46, height * 0.72, width * (0.72 - shift / 1200.0), height * 0.42, width * 0.96, height * 0.72)
        val half = maxOf(2.0, width / 400.0) / 2
        val ground = (height * 0.72).toInt()
        val windowTop = (height * 0.78).toInt()
        val windowBottom = windowTop + (height * 0.09).toInt()
        val windowWidth = (width * 0.05).toInt()
        val windowLeft = IntArray(9) { (width * (0.12 + it * 0.095)).toInt() }
        val samples = 3
        val raw = ByteArray(height * (1 + width * 3))
        var at = 0
        val colour = DoubleArray(3)
        for (y in 0 until height) {
            raw[at++] = 0 // filter type "none" for this row
            for (x in 0 until width) {
                var red = 0.0; var green = 0.0; var blue = 0.0
                for (sy in 0 until samples) for (sx in 0 until samples) {
                    val px = x + (sx + 0.5) / samples
                    val py = y + (sy + 0.5) / samples
                    val t = py / height
                    for (channel in 0..2) {
                        val from = (top shr (16 - 8 * channel)) and 0xFF
                        val to = (bottom shr (16 - 8 * channel)) and 0xFF
                        colour[channel] = from + (to - from) * t
                    }
                    fun over(value: Int, alpha: Int) { for (channel in 0..2) colour[channel] += (value - colour[channel]) * alpha / 255.0 }
                    if (inside(ridge, px, py)) over(255, 46)
                    if (inside(second, px, py)) over(255, 30)
                    if (nearEdge(ridge, px, py, half)) over(255, 120)
                    if (nearEdge(second, px, py, half)) over(255, 120)
                    if (py >= ground) over(0, 40)
                    if (py >= windowTop && py < windowBottom && windowLeft.any { px >= it && px < it + windowWidth }) over(255, 70)
                    red += colour[0]; green += colour[1]; blue += colour[2]
                }
                val count = samples * samples
                raw[at++] = Math.round(red / count).toInt().coerceIn(0, 255).toByte()
                raw[at++] = Math.round(green / count).toInt().coerceIn(0, 255).toByte()
                raw[at++] = Math.round(blue / count).toInt().coerceIn(0, 255).toByte()
            }
        }
        return png(width, height, raw)
    }

    private fun inside(triangle: DoubleArray, x: Double, y: Double): Boolean {
        fun side(index: Int): Double {
            val ax = triangle[index * 2]; val ay = triangle[index * 2 + 1]
            val bx = triangle[(index * 2 + 2) % 6]; val by = triangle[(index * 2 + 3) % 6]
            return (bx - ax) * (y - ay) - (by - ay) * (x - ax)
        }
        val a = side(0); val b = side(1); val c = side(2)
        return (a >= 0 && b >= 0 && c >= 0) || (a <= 0 && b <= 0 && c <= 0)
    }

    private fun nearEdge(triangle: DoubleArray, x: Double, y: Double, half: Double): Boolean = (0..2).any { index ->
        val ax = triangle[index * 2]; val ay = triangle[index * 2 + 1]
        val bx = triangle[(index * 2 + 2) % 6]; val by = triangle[(index * 2 + 3) % 6]
        val dx = bx - ax; val dy = by - ay
        val along = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        val ex = x - (ax + along * dx); val ey = y - (ay + along * dy)
        ex * ex + ey * ey <= half * half
    }

    /** Packs 8-bit RGB rows (each led by its filter byte) as a PNG file: signature, IHDR, one IDAT, IEND. */
    private fun png(width: Int, height: Int, rows: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        fun number(value: Int) = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())
        fun chunk(type: String, data: ByteArray) {
            val name = type.toByteArray(Charsets.US_ASCII)
            val sum = CRC32().apply { update(name); update(data) }
            out.write(number(data.size)); out.write(name); out.write(data); out.write(number(sum.value.toInt()))
        }
        chunk("IHDR", number(width) + number(height) + byteArrayOf(8, 2, 0, 0, 0))
        val packer = Deflater(Deflater.BEST_COMPRESSION)
        packer.setInput(rows)
        packer.finish()
        val packed = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (!packer.finished()) packed.write(buffer, 0, packer.deflate(buffer))
        packer.end()
        chunk("IDAT", packed.toByteArray())
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun image(seed: Int, description: String, top: Int, bottom: Int, width: Int = 1200, height: Int = 750) =
        StudioImage(StudioImage.Format.PNG, picture(width, height, top, bottom, seed), description)

    // ── Bericht ──────────────────────────────────────────────────────────────────────────────────────────────────

    val report: StudioDocument by lazy {
        val use2025 = listOf(1480.0, 1310.0, 1090.0, 760.0, 420.0, 310.0, 290.0, 300.0, 390.0, 780.0, 1150.0, 1420.0)
        val use2026 = listOf(1210.0, 1080.0, 870.0, 610.0, 350.0, 280.0, 265.0, 270.0, 330.0, 640.0, 930.0, 1160.0)
        StudioDocument(StudioTemplate.REPORT, "Energiebericht Musterhaus 2026", day, listOf(
            KeyFigures(listOf(
                KeyFigures.Figure("7.995 kWh", "Jahresverbrauch 2026", "2025: 9.700 kWh"),
                KeyFigures.Figure("\u221217,6 %", "gegenüber dem Vorjahr", "nach Tausch der Heizungspumpe"),
                KeyFigures.Figure("2.444 €", "Energiekosten", "alle Träger, brutto"),
                KeyFigures.Figure("41 %", "Eigenstrom", "vom Dach, übers Jahr"))),
            Heading("Zusammenfassung"),
            Paragraph(text(plain("Das Musterhaus hat 2026 "), strong("7.995 kWh"), plain(" Energie bezogen, um 17,6 % weniger als im Jahr davor. Der Rückgang kommt fast zur Gänze aus der Heizperiode: Die neue Umwälzpumpe und der hydraulische Abgleich senken den Bedarf in den kalten Monaten, im Sommer bleibt der Verbrauch praktisch gleich. Alle Zahlen dieses Berichts sind "), italic("erfundene Musterdaten"), plain(" und zeigen nur, wie ein Bericht aus dem Dokument-Studio aussieht."))),
            Paragraph(text(plain("Die Auswertung folgt den monatlichen Zählerständen. Wo ein Wert fehlt, bleibt er im Diagramm leer und wird nicht geschätzt. Näheres zur Methode steht unter "), Run("example.org/methode", link = "https://example.org/methode"), plain("."))),
            Heading("Verbrauch im Jahresverlauf", 2),
            StudioBlock.Chart(StudioChart(Kind.COLUMN, "Energiebezug je Monat", months,
                listOf(Series("2025", use2025), Series("2026", use2026)), unit = "kWh",
                note = "Musterdaten. Bezug aus dem Netz, alle Energieträger zusammen.")),
            Paragraph("Der Abstand zwischen den beiden Jahren ist von Jänner bis April und ab Oktober am größten. In den Monaten ohne Heizung liegen die Säulen fast gleichauf – ein Hinweis darauf, dass Warmwasser und Haushaltsstrom von den Maßnahmen unberührt blieben."),
            Heading("Raumtemperatur und Außentemperatur", 2),
            StudioBlock.Chart(StudioChart(Kind.LINE, "Monatsmittel der Temperatur", months, listOf(
                Series("Wohnraum", listOf(21.4, 21.2, 21.5, 21.9, 22.6, 23.8, 24.9, 24.6, 23.1, 21.8, 21.3, 21.2)),
                Series("Keller", listOf(14.2, 14.0, 14.6, 15.4, 16.8, null, null, 19.1, 18.2, 16.5, 15.1, 14.4)),
                Series("Außen", listOf(-1.2, 0.8, 5.4, 10.9, 15.6, 19.2, 21.3, 20.7, 15.8, 10.1, 4.6, 0.3))),
                unit = "°C", note = "Musterdaten. Der Fühler im Keller war im Juni und Juli ausgefallen; die Lücke ist nicht ergänzt.")),
            Heading("Wofür die Energie gebraucht wird", 2),
            StudioBlock.Chart(StudioChart(Kind.SHARE, "Anteile am Jahresverbrauch 2026",
                listOf("Heizung", "Warmwasser", "Haushaltsstrom", "Lüftung", "Sonstiges"),
                listOf(Series("", listOf(4610.0, 1420.0, 1530.0, 310.0, 125.0))), unit = "kWh")),
            StudioBlock.Chart(StudioChart(Kind.BAR, "Die größten Stromverbraucher im Haushalt",
                listOf("Umwälzpumpen und Regelung", "Kühl- und Gefriergeräte", "Kochen und Backen", "Waschen und Trocknen", "Beleuchtung", "Unterhaltung und Büro"),
                listOf(Series("", listOf(412.0, 338.5, 281.0, 236.0, 142.5, 120.0))), unit = "kWh")),
            Heading("Kosten", 2),
            Table(listOf(Table.Column("Energieträger"), Table.Column("Menge", true), Table.Column("Preis je Einheit", true), Table.Column("Kosten 2026", true), Table.Column("Veränderung", true)), listOf(
                listOf("Strom aus dem Netz", "3.385 kWh", "0,284 €", "961,34 €", "\u22126,1 %"),
                listOf("Fernwärme", "4.610 kWh", "0,118 €", "543,98 €", "\u221224,3 %"),
                listOf("Grundgebühren und Messung", "12 Monate", "38,40 €", "460,80 €", "+2,0 %"),
                listOf("Wartung der Anlage", "1 Termin", "478,00 €", "478,00 €", "±0 %"),
                listOf("Summe", "", "", "2.444,12 €", "\u221211,8 %")),
                "Tabelle 1: Kosten nach Energieträger, brutto. Musterdaten."),
            StudioBlock.Quote("Was man misst, kann man verbessern – was man nicht misst, bleibt eine Vermutung.", "Leitsatz der Auswertung"),
            Heading("Empfehlungen"),
            Bullets(listOf(
                text(strong("Heizkurve nachstellen: "), plain("Die Vorlauftemperatur liegt an milden Tagen um rund zwei Grad zu hoch.")),
                text(strong("Kellerfühler ersetzen: "), plain("Ohne ihn fehlen die Werte für zwei Sommermonate.")),
                text(strong("Kühlgerät im Keller prüfen: "), plain("Es braucht mehr als doppelt so viel wie ein neues Gerät gleicher Größe."))),
                Bullets.Marker.NUMBER),
            Sources(listOf(
                Sources.Entry("Zählerstände", "Monatliche Ablesung Strom und Wärme, Musterhaus, Jänner bis Dezember 2026"),
                Sources.Entry("Methode", "Erläuterung der Auswertung (Musteradresse)", "https://example.org/methode"),
                Sources.Entry("Tarife", "Preisblatt des Musterversorgers, Stand Oktober 2026", "https://example.org/preisblatt-2026.pdf")))),
            subtitle = "Verbrauch, Kosten und was sich gegenüber dem Vorjahr geändert hat",
            author = "Musterbüro für Gebäudetechnik", reference = "Bericht 2026-12")
    }

    // ── Präsentation ─────────────────────────────────────────────────────────────────────────────────────────────

    val presentation: StudioDocument by lazy {
        StudioDocument(StudioTemplate.PRESENTATION, "Sanierung Musterhaus: Stand und nächste Schritte", day, listOf(
            Heading("Worum es heute geht"),
            Bullets(items(
                "Wo das Projekt nach neun Monaten steht",
                "Was die Maßnahmen beim Verbrauch gebracht haben",
                "Wofür das restliche Budget reicht",
                "Welche drei Entscheidungen bis Jänner anstehen")),
            Heading("Der Verbrauch ist um ein Sechstel gesunken"),
            Bullets(listOf(
                text(strong("\u221217,6 %"), plain(" Energiebezug gegenüber 2025")),
                text(plain("Der Effekt kommt aus der Heizperiode")),
                text(plain("Sommermonate praktisch unverändert")))),
            StudioBlock.Chart(StudioChart(Kind.COLUMN, "Energiebezug je Quartal", listOf("Q1", "Q2", "Q3", "Q4"),
                listOf(Series("2025", listOf(3880.0, 1490.0, 980.0, 3350.0)), Series("2026", listOf(3160.0, 1240.0, 865.0, 2730.0))), unit = "kWh",
                note = "Musterdaten")),
            Heading("Drei Zahlen zum Projekt"),
            KeyFigures(listOf(
                KeyFigures.Figure("71 %", "des Budgets verbraucht", "Plan zum Stichtag: 73 %"),
                KeyFigures.Figure("9 von 12", "Arbeitspaketen fertig", "offen: Fassade, Lüftung, Abnahme"),
                KeyFigures.Figure("3 Wochen", "Vorsprung auf den Terminplan", "durch den milden Herbst"))),
            Paragraph("Kosten und Termine liegen im Plan. Der Vorsprung ist Puffer für die Fassade, die vom Wetter abhängt."),
            Heading("Budget nach Gewerken"),
            Table(listOf(Table.Column("Gewerk"), Table.Column("Plan", true), Table.Column("Ist", true), Table.Column("Rest", true), Table.Column("Stand")), listOf(
                listOf("Dach und Dämmung", "48.000 €", "46.350 €", "1.650 €", "fertig"),
                listOf("Heizung und Hydraulik", "31.500 €", "32.120 €", "\u2212620 €", "fertig"),
                listOf("Fenster", "27.000 €", "26.400 €", "600 €", "fertig"),
                listOf("Fassade", "39.000 €", "8.900 €", "30.100 €", "läuft"),
                listOf("Lüftung", "14.500 €", "0 €", "14.500 €", "beauftragt")),
                "Musterdaten, netto"),
            Heading("Temperatur im Haus bleibt stabil"),
            StudioBlock.Chart(StudioChart(Kind.LINE, "Monatsmittel der Raumtemperatur", months, listOf(
                Series("Wohnraum", listOf(21.4, 21.2, 21.5, 21.9, 22.6, 23.8, 24.9, 24.6, 23.1, 21.8, 21.3, 21.2)),
                Series("Außen", listOf(-1.2, 0.8, 5.4, 10.9, 15.6, 19.2, 21.3, 20.7, 15.8, 10.1, 4.6, 0.3))), unit = "°C", note = "Musterdaten")),
            Heading("So sieht das Dach nach dem Umbau aus"),
            Paragraph("Die Gauben sind gesetzt, die Eindeckung ist dicht. Innen folgen im Jänner Trockenbau und Elektrik."),
            Bullets(items("Dämmung: 24 cm Zellulose", "Drei neue Dachflächenfenster", "Blower-Door-Messung bestanden")),
            StudioBlock.Image(image(3, "Gezeichnete Ansicht eines Dachs mit zwei Giebeln", 0x1d4e89, 0x0d1a2e), "Gezeichnetes Musterbild, kein Foto"),
            Heading("Was als Nächstes entschieden werden muss"),
            Bullets(listOf(
                text(strong("Fassade: "), plain("Putz oder Holzschalung – Angebot gilt bis 15. Jänner")),
                text(strong("Lüftung: "), plain("zentrales Gerät im Keller oder zwei dezentrale")),
                text(strong("Abnahme: "), plain("Termin mit dem Prüfer im März fixieren"))), Bullets.Marker.NUMBER),
            StudioBlock.Quote("Lieber eine Entscheidung im Jänner als eine Baustelle im Frost.", "aus der Baubesprechung")),
            subtitle = "Zwischenbericht für die Eigentümer", author = "Musterbüro für Gebäudetechnik", reference = "Projekt M-2026")
    }

    // ── Juristischer Schriftsatz ─────────────────────────────────────────────────────────────────────────────────

    val legal: StudioDocument by lazy {
        StudioDocument(StudioTemplate.LEGAL_BRIEF, "Klage wegen EUR 4.850,00 s.A.", day, listOf(
            StudioBlock.LegalCaption(
                court = "An das\nBezirksgericht Musterstadt\nGerichtsplatz 1\n1010 Musterstadt",
                parties = listOf(
                    StudioBlock.LegalCaption.Party("Klagende Partei", "Max Mustermann", "Musterweg 1, 1010 Musterstadt", "Angestellter", "geb. 1. Jänner 1980"),
                    StudioBlock.LegalCaption.Party("Beklagte Partei", "Musterbau Gesellschaft m.b.H.", "Beispielstraße 12, 1020 Musterstadt", null, "FN 000000 x",
                        "Dr. Erika Musterfrau, Rechtsanwältin\nKanzleigasse 3, 1010 Musterstadt")),
                subject = "EUR 4.850,00 samt Anhang (Werklohn, Mängelbehebung)",
                documentTitle = "Klage",
                filingNote = "2-fach\n3 Beilagen"),
            Heading("I. Sachverhalt"),
            Paragraph("Die klagende Partei beauftragte die beklagte Partei am 3. März 2026 mit der Erneuerung der Eindeckung ihres Wohnhauses zu einem Pauschalpreis von EUR\u00A018.400,00. Die Arbeiten wurden am 22. Mai 2026 als abgeschlossen gemeldet und zur Gänze bezahlt."),
            Paragraph(text(plain("Bereits beim ersten stärkeren Regen am 14. Juni 2026 trat im Bereich der nordseitigen Kehle Wasser in den Dachraum ein. Die klagende Partei rügte den Mangel am selben Tag schriftlich und forderte die beklagte Partei zur Verbesserung "), italic("binnen 14 Tagen"), plain(" auf. Die beklagte Partei kam dieser Aufforderung nicht nach."))),
            Paragraph("Die klagende Partei ließ den Mangel daher durch ein anderes Unternehmen beheben. Dafür wurden ihr EUR\u00A04.850,00 in Rechnung gestellt, die sie am 30. Juli 2026 bezahlte."),
            Heading("II. Beweis"),
            Bullets(items(
                "Werkvertrag vom 3. März 2026 (Beilage ./A)",
                "Mängelrüge vom 14. Juni 2026 samt Lichtbildern (Beilage ./B)",
                "Rechnung über die Mängelbehebung vom 24. Juli 2026 (Beilage ./C)",
                "Einvernahme der klagenden Partei")),
            Heading("III. Rechtliche Beurteilung"),
            Paragraph("Die beklagte Partei schuldet ein mangelfreies Werk. Da sie die Verbesserung trotz Aufforderung und angemessener Frist unterließ, hat sie der klagenden Partei die Kosten der Ersatzvornahme zu ersetzen. Dieser Absatz ist – wie der gesamte Schriftsatz – ein frei erfundenes Muster für das Erscheinungsbild der Vorlage und keine rechtliche Aussage zu einem wirklichen Fall."),
            StudioBlock.LegalRequests("IV. Urteilsbegehren", listOf(
                StudioText.of("Die beklagte Partei ist schuldig, der klagenden Partei EUR\u00A04.850,00 samt 4 % Zinsen seit 31. Juli 2026 binnen 14 Tagen zu bezahlen."),
                StudioText.of("Die beklagte Partei ist schuldig, der klagenden Partei die Kosten dieses Verfahrens binnen 14 Tagen zu ersetzen.")),
                "Die klagende Partei stellt daher den Antrag auf Erlassung des folgenden Urteils:"),
            StudioBlock.LegalEnclosures(listOf(
                StudioBlock.LegalEnclosures.Enclosure("./A", "Werkvertrag vom 3. März 2026", false),
                StudioBlock.LegalEnclosures.Enclosure("./B", "Mängelrüge vom 14. Juni 2026 samt sechs Lichtbildern", false),
                StudioBlock.LegalEnclosures.Enclosure("./C", "Rechnung über die Mängelbehebung vom 24. Juli 2026", false))),
            StudioBlock.LegalSignature("Musterstadt", "Max Mustermann", "Klagende Partei")),
            reference = "Muster")
    }

    // ── Projektmappe ─────────────────────────────────────────────────────────────────────────────────────────────

    val project: StudioDocument by lazy {
        StudioDocument(StudioTemplate.PROJECT_FOLDER, "Dachausbau Musterweg 1", day, listOf(
            StudioBlock.Image(image(1, "Gezeichnete Ansicht eines Hauses mit ausgebautem Dach", 0x0b7a68, 0x072f2a, 1600, 1150), "Titelbild: gezeichnetes Muster, kein Foto"),
            Heading("Das Projekt auf einen Blick"),
            Paragraph("Aus dem ungenutzten Dachboden des Musterhauses werden zwei Zimmer und ein Bad. Diese Mappe fasst Umfang, Zeitplan, Kosten und offene Punkte zusammen. Sie ist ein Muster: Adresse, Beträge und Termine sind erfunden."),
            KeyFigures(listOf(
                KeyFigures.Figure("62 m²", "neue Wohnfläche"),
                KeyFigures.Figure("160.000 €", "Budget", "netto, ohne Einrichtung"),
                KeyFigures.Figure("11 Monate", "Bauzeit", "März 2026 bis Jänner 2027"))),
            Heading("Umfang", 2),
            Bullets(listOf(
                text(strong("Dach: "), plain("neue Eindeckung, 24 cm Dämmung, drei Dachflächenfenster und zwei Gauben")),
                text(strong("Ausbau: "), plain("zwei Zimmer mit je rund 20 m², ein Bad, Abstellraum unter der Schräge")),
                text(strong("Technik: "), plain("Heizkreis fürs Dachgeschoß, Lüftung mit Wärmerückgewinnung, Elektrik neu")),
                text(strong("Außen: "), plain("Fassade im Giebelbereich, Blechanschlüsse, Schneefang")))),
            Heading("Zeitplan", 2),
            Table(listOf(Table.Column("Abschnitt"), Table.Column("Beginn"), Table.Column("Ende"), Table.Column("Stand")), listOf(
                listOf("Planung und Einreichung", "März 2026", "April 2026", "abgeschlossen"),
                listOf("Dach und Dämmung", "Mai 2026", "Juli 2026", "abgeschlossen"),
                listOf("Fenster und Gauben", "Juli 2026", "August 2026", "abgeschlossen"),
                listOf("Heizung, Lüftung, Elektrik", "September 2026", "Dezember 2026", "läuft"),
                listOf("Trockenbau und Böden", "Dezember 2026", "Jänner 2027", "geplant"),
                listOf("Abnahme und Übergabe", "Jänner 2027", "Jänner 2027", "geplant"))),
            Heading("Kosten"),
            StudioBlock.Chart(StudioChart(Kind.SHARE, "Verteilung des Budgets", listOf("Dach und Dämmung", "Fassade", "Heizung", "Fenster", "Lüftung"),
                listOf(Series("", listOf(48000.0, 39000.0, 31500.0, 27000.0, 14500.0))), unit = "€", note = "Musterdaten, netto.")),
            StudioBlock.Chart(StudioChart(Kind.BAR, "Bisher abgerechnet je Gewerk", listOf("Dach und Dämmung", "Heizung", "Fenster", "Fassade", "Lüftung"),
                listOf(Series("", listOf(46350.0, 32120.0, 26400.0, 8900.0, 0.0))), unit = "€")),
            Paragraph("Dach, Heizung und Fenster sind abgerechnet und liegen zusammen um 1.630 € unter dem Plan. Für Fassade und Lüftung sind noch 44.600 € vorgesehen."),
            Heading("Ansichten", 2),
            StudioBlock.Image(image(5, "Gezeichnete Ansicht von Süden", 0x3a7ca5, 0x16324f), "Ansicht Süd (Zeichnung)", wide = false),
            StudioBlock.Image(image(8, "Gezeichnete Ansicht von Norden", 0x7a8f3c, 0x2c3a1c), "Ansicht Nord (Zeichnung)", wide = false),
            Heading("Offene Punkte", 2),
            Bullets(items(
                "Fassade: Entscheidung zwischen Putz und Holzschalung bis 15. Jänner 2027",
                "Lüftung: Standort des Geräts mit dem Installateur festlegen",
                "Bad: Fliesenmuster freigeben",
                "Abnahme: Termin mit dem Prüfer im Jänner vereinbaren"), Bullets.Marker.NUMBER),
            Sources(listOf(
                Sources.Entry("Plan", "Einreichplan Dachausbau, Musterplanung, Fassung vom April 2026"),
                Sources.Entry("Kosten", "Angebote und Rechnungen der Gewerke, Stand Dezember 2026")), "Unterlagen")),
            subtitle = "Umfang, Zeitplan und Kosten", author = "Musterbüro für Gebäudetechnik", reference = "Projekt M-2026")
    }

    val all: List<StudioDocument> get() = listOf(presentation, report, legal, project)
}
