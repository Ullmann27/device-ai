package at.heinz.deviceai.vision

import java.util.Locale

/**
 * Owner sentences that ask the app to look at a picture or a video the owner chooses: „Schau dir dieses Bild an“,
 * „Was ist auf dem Foto?“, „Was zeigt das Video?“, „Werte dieses Video aus“ – and „Bildeingang wieder einschalten“.
 *
 * A sentence is taken only when one of its clauses names one particular picture or video („das/dieses/mein Foto“,
 * „auf dem Bild“, „im Video“) and asks to look at it or about what it shows. Sentences that merely contain such a word
 * keep their route: knowledge and chat questions name no particular picture („Was ist ein Screenshot?“, „Wo sind meine
 * Fotos?“, „Wie geht ein Screenshot auf dem Samsung?“, „das beste Foto-Handy“, „die Foto-App“).
 * Fail closed: a sentence that makes, sends, plays, deletes, searches or shows media, that negates the request or that is
 * about the owner's own doing („Wie kann ich mir das Video ansehen?“) is not taken either. Pure; JVM-testable.
 */
data class OwnerImageIntent(val kind: Kind, val question: String) {
    /** [IDENTIFY_PERSON]: „Wer ist auf dem Foto?“ – answered with the honest refusal, no picker is opened. */
    enum class Kind { PHOTO, VIDEO, REENABLE_VISION, IDENTIFY_PERSON }

    companion object {
        private const val MAX_SENTENCE = 300

        private const val PHOTO_WORDS = "bild|bilder|bildern|bildes|foto|fotos|photo|photos|screenshot|screenshots|" +
            "bildschirmfoto|bildschirmfotos|schnappschuss|schnappschuesse"
        private const val VIDEO_WORDS = "video|videos|videoclip|videoclips|clip|clips|handyvideo|handyvideos"
        private val PHOTO_NOUN = Regex("\\b($PHOTO_WORDS)\\b")
        private val VIDEO_NOUN = Regex("\\b($VIDEO_WORDS)\\b")

        /** A picture word that is not the first half of a split compound („Foto-App“, „Foto-Ordner“, „Video-Call“). */
        private const val MEDIUM = "(?:$PHOTO_WORDS|$VIDEO_WORDS)\\b(?!\\s+(?:app|apps|ordner|handy|handys|galerie|album|" +
            "alben|buch|format|formate|qualitaet|aufloesung|groesse|einstellung|einstellungen|funktion|funktionen|modus|" +
            "editor|programm|player|datei|dateien|speicher|symbol|icon|filter|kurs|tipps|call|anruf|chat|konferenz|" +
            "telefonat|portal|plattform|kanal)\\b)"
        private const val DEFINITE = "(?:das|dies|dieses|diese|die|der|den|dem|diesen|diesem|dieser)"
        private const val OWN = "(?:mein|meine|meinen|meinem|meiner)"
        /** „das Foto“, „dieses Bild“, „die Bilder“, „im Video“: one particular picture or video. */
        private val THE_MEDIUM = Regex("\\b(?:$DEFINITE\\s+|im\\s+|ins\\s+)$MEDIUM")
        /** „auf dem Foto“, „in diesem Video“, „aus dem Clip“, „auf meinem Bild“, „beim Video“: what is inside it. */
        private val IN_THE_MEDIUM = Regex("\\b(?:(?:auf|in|aus|bei)\\s+(?:$DEFINITE|$OWN)\\s+|(?:im|beim)\\s+)$MEDIUM")
        /** „mein Foto“, „meine Videos“. */
        private val OWN_MEDIUM = Regex("\\b$OWN\\s+$MEDIUM")
        /** „ein Foto“ names a picture only for „schau dir … an“ and its kin („Kannst du dir ein Video ansehen?“). */
        private val SOME_MEDIUM = Regex("\\b(?:ein|eine|einen)\\s+$MEDIUM")
        private val LOOK_AT_IT = Regex("\\bdir\\b.*\\b(schau|schaue|sieh|guck|gucke|betrachte|betrachten|ansehen|" +
            "anschauen|angucken|ansiehst|anschaust|anguckst)\\b|\\b(schau|schaue|sieh|guck|gucke|betrachte)\\s+dir\\b")
        /** „Was ist das für ein Foto?“, „Was für ein Bild ist das?“. */
        private val KIND_OF = Regex("\\bwas\\s+(?:ist|sind)\\s+das\\s+fuer\\s+(?:ein|eine|einen)\\s+$MEDIUM|" +
            "\\bwas\\s+fuer\\s+(?:ein|eine)\\s+$MEDIUM\\s+(?:ist|sind)\\s+das\\b")

        private val LOOK = Regex("\\b(schau|schaue|schaust|sieh|siehst|guck|gucke|guckst|betrachte|betrachten|" +
            "betrachtest|analysiere|analysier|analysieren|analysierst|werte|auswerten|wertest|beschreibe|beschreib|" +
            "beschreiben|beschreibst|erklaer|erklaere|erklaeren|erklaerst|pruefe|pruef|pruefen|pruefst|interpretiere|" +
            "interpretier|interpretieren|lies|lesen|liest|ansehen|anschauen|angucken|ansiehst|anschaust|anguckst|" +
            "bewerte|bewerten|bewertest|beurteile|beurteilen)\\b")
        /** A question word, or a yes/no question that starts with its verb („Ist auf dem Foto ein Hund?“). */
        private val QUESTION = Regex("\\b(was|wie|wo|worum|wovon|welche|welcher|welches|welchen|wieviel|wieviele)\\b|" +
            "^(ist|sind|steht|stehen|gibt|siehst|erkennst|zeigt|zeigen|kannst|koenntest)\\b")
        /** Verbs that ask about the content inside a picture („Was steht auf dem Screenshot?“). */
        private val CONTENT_VERB = Regex("\\b(ist|sind|siehst|sieht|sehen|steht|stehen|passiert|passieren|geschieht|" +
            "zeigt|zeigen|erkennst|erkennt|erkennen|gibt|geht|liest|lesen|hat|haben|findest|faellt|wirkt|abgebildet)\\b")
        /** Verbs with the picture itself as subject or object („Was zeigt das Foto?“, „Wie findest du das Bild?“). */
        private val PICTURE_VERB = Regex("\\b(zeigt|zeigen|darstellt|darstellen|dargestellt|aussieht|aussehen|wirkt|" +
            "wirken|bedeutet|bedeuten|enthaelt|enthalten|beinhaltet)\\b|\\bsieht\\b.*\\baus\\b|\\bstellt\\b.*\\bdar\\b|" +
            "\\bwie\\s+findest\\s+du\\b")

        /** Asking who a person is: the app does not identify people, so no picture is even requested. */
        private val IDENTIFY = Regex("\\b(wer|wen|wem|wessen)\\b|\\bgesichtserkenn\\w*\\b|\\bidentifizier\\w*\\b")
        /** „Wie heißt …“ is a question about a person only together with a person word („Wie heißt das Video?“ is not). */
        private val NAME_QUESTION = Regex("\\bwie heiss\\w*\\b")
        private val PERSON = Regex("\\b(person|personen|frau|frauen|mann|maenner|kind|kinder|junge|maedchen|typ|mensch|" +
            "menschen|leute|gesicht|gesichter)\\b")
        /** Pictures of another source (video platform, internet, TV, a camera feed) belong to that source's lane. */
        private val OTHER_SOURCE = Regex("\\b(youtube|internet|web|online|google|netflix|fernseher|fernsehen|tv|" +
            "livestream|stream|kamera|webcam|livecam|ueberwachungskamera)\\b")
        /**
         * Making, sending, playing, deleting, editing, searching or showing media is another lane's order. „zeigt“ asks
         * what a picture shows, and „zeigen“ followed by its picture („Was zeigen die Bilder?“) too.
         */
        private val OTHER_ORDER = Regex("\\b(mach|mache|machen|nimm|nehme|nehmen|aufnehmen|erstell\\w*|generier\\w*|" +
            "zeichne\\w*|spiel\\w*|abspielen|loesch\\w*|schick\\w*|send\\w*|verschick\\w*|teile|teilen|speicher\\w*|" +
            "such\\w*|zeig|zeige|zeigst|zeigen\\b(?!\\s+(?:$DEFINITE|$OWN)\\s+$MEDIUM)|bearbeite\\w*|schneide\\w*|" +
            "hochlad\\w*|lad|lade)\\b")
        private val NEGATION = Regex("\\b(nicht|kein|keine|keinen|keinem|nie|niemals)\\b")
        /** The owner's own doing: „Wie kann ich mir das Video ansehen?“, „Ich schaue mir das Foto an“. */
        private val OWN_DOING = Regex("\\b(wie|wo|womit|wann|warum|wieso|weshalb)\\s+(kann|koennte|muss|soll|sollte|darf)\\s+" +
            "(ich|man)\\b|\\b(ich|man)\\b.*\\b(mir|sich)\\b.*\\b(ansehen|anschauen|angucken)\\b|" +
            "\\bich\\s+(schau|schaue|seh|sehe|guck|gucke)\\s+mir\\b")
        private val REENABLE = Regex("\\bbildeingang\\b.*\\b(einschalten|anschalten|aktivieren|freischalten|an)\\b")
        private val CLAUSE_END = Regex("[.!?;]+")

        fun parse(sentence: String): OwnerImageIntent? {
            val raw = sentence.trim()
            if (raw.isEmpty() || raw.length > MAX_SENTENCE) return null
            val text = normalize(raw)
            if (REENABLE.containsMatchIn(text) && !NEGATION.containsMatchIn(text))
                return OwnerImageIntent(Kind.REENABLE_VISION, raw)
            val video = VIDEO_NOUN.containsMatchIn(text)
            val photo = PHOTO_NOUN.containsMatchIn(text)
            if (!video && !photo) return null
            if (OTHER_ORDER.containsMatchIn(text) || OTHER_SOURCE.containsMatchIn(text)) return null
            // Clause by clause: a question of one clause never joins the picture word of another („Wie geht es dir? …“).
            val clauses = raw.split(CLAUSE_END).map(::normalize).filter(String::isNotEmpty)
            if (clauses.none(::namesOnePicture)) return null
            if (IDENTIFY.containsMatchIn(text) || (NAME_QUESTION.containsMatchIn(text) && PERSON.containsMatchIn(text)))
                return OwnerImageIntent(Kind.IDENTIFY_PERSON, raw)
            if (NEGATION.containsMatchIn(text) || OWN_DOING.containsMatchIn(text)) return null
            if (clauses.none { namesOnePicture(it) && asksAboutIt(it) }) return null
            // „Bilder aus dem Video“ is about the video.
            return OwnerImageIntent(if (video) Kind.VIDEO else Kind.PHOTO, raw)
        }

        private fun namesOnePicture(clause: String): Boolean = THE_MEDIUM.containsMatchIn(clause) ||
            IN_THE_MEDIUM.containsMatchIn(clause) || OWN_MEDIUM.containsMatchIn(clause) || KIND_OF.containsMatchIn(clause) ||
            (SOME_MEDIUM.containsMatchIn(clause) && LOOK_AT_IT.containsMatchIn(clause))

        /** Look at it („Beschreib mir das Foto“), or a question about what is in it or what it shows. */
        private fun asksAboutIt(clause: String): Boolean = LOOK.containsMatchIn(clause) ||
            (QUESTION.containsMatchIn(clause) && (KIND_OF.containsMatchIn(clause) ||
                (CONTENT_VERB.containsMatchIn(clause) && IN_THE_MEDIUM.containsMatchIn(clause)) ||
                (PICTURE_VERB.containsMatchIn(clause) && THE_MEDIUM.containsMatchIn(clause))))

        /** Lower case, umlauts and ß spelled out, punctuation to blanks – so typed and dictated forms match. */
        fun normalize(value: String): String = value.lowercase(Locale.GERMAN)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
