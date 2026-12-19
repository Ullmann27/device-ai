package at.heinz.deviceai.vision

import java.util.Locale

/**
 * Owner sentences that ask the app to look at a picture or a video the owner chooses: „Schau dir dieses Bild an“,
 * „Was ist auf dem Foto?“, „Werte dieses Video aus“ – and „Bildeingang wieder einschalten“. Fail closed: a sentence
 * that makes, sends, plays, deletes or searches media, or that negates the request, is not taken and keeps its
 * route. Pure; JVM-testable.
 */
data class OwnerImageIntent(val kind: Kind, val question: String) {
    /** [IDENTIFY_PERSON]: „Wer ist auf dem Foto?“ – answered with the honest refusal, no picker is opened. */
    enum class Kind { PHOTO, VIDEO, REENABLE_VISION, IDENTIFY_PERSON }

    companion object {
        private const val MAX_SENTENCE = 300

        private val PHOTO_NOUN = Regex("\\b(bild|bilder|bildes|foto|fotos|photo|photos|screenshot|screenshots|" +
            "bildschirmfoto|schnappschuss)\\b")
        private val VIDEO_NOUN = Regex("\\b(video|videos|videoclip|clip|handyvideo)\\b")
        private val LOOK = Regex("\\b(schau|schaue|schaust|sieh|siehst|guck|gucke|betrachte|betrachten|analysiere|" +
            "analysier|analysieren|werte|auswerten|beschreibe|beschreib|beschreiben|erklaer|erklaere|erklaeren|" +
            "pruefe|pruef|pruefen|interpretiere|interpretier|lies|ansehen|anschauen|angucken|bewerte|bewerten)\\b")
        private val QUESTION = Regex("\\b(was|worum|wo|wie)\\b.*\\b(ist|sind|siehst|steht|passiert|geschieht|zeigt|" +
            "erkennst|geht|findest|wirkt|sieht|aussieht)\\b")
        /** Asking who a person is: the app does not identify people, so no picture is even requested. */
        private val IDENTIFY = Regex("\\b(wer|wen|wem|wessen)\\b|\\bgesichtserkenn\\w*\\b|\\bidentifizier\\w*\\b")
        /** „Wie heißt …“ is a question about a person only together with a person word („Wie heißt das Video?“ is not). */
        private val NAME_QUESTION = Regex("\\bwie heiss\\w*\\b")
        private val PERSON = Regex("\\b(person|personen|frau|frauen|mann|maenner|kind|kinder|junge|maedchen|typ|mensch|" +
            "menschen|leute|gesicht|gesichter)\\b")
        /** Pictures of another source (video platform, internet, TV, a camera feed) belong to that source's lane. */
        private val OTHER_SOURCE = Regex("\\b(youtube|internet|web|online|google|netflix|fernseher|fernsehen|tv|" +
            "livestream|stream|kamera|webcam|livecam|ueberwachungskamera)\\b")
        /** Making, sending, playing, deleting, editing or searching media is another lane's order. */
        private val OTHER_ORDER = Regex("\\b(mach|mache|machen|nimm|nehme|nehmen|aufnehmen|erstell\\w*|generier\\w*|" +
            "zeichne\\w*|spiel\\w*|abspielen|loesch\\w*|schick\\w*|send\\w*|verschick\\w*|teile|teilen|" +
            "speicher\\w*|such\\w*|zeig\\w*|bearbeite\\w*|schneide\\w*|hochlad\\w*|lad|lade)\\b")
        private val NEGATION = Regex("\\b(nicht|kein|keine|keinen|keinem|nie|niemals)\\b")
        private val REENABLE = Regex("\\bbildeingang\\b.*\\b(einschalten|anschalten|aktivieren|freischalten|an)\\b")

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
            if (IDENTIFY.containsMatchIn(text) || (NAME_QUESTION.containsMatchIn(text) && PERSON.containsMatchIn(text)))
                return OwnerImageIntent(Kind.IDENTIFY_PERSON, raw)
            if (NEGATION.containsMatchIn(text)) return null
            if (!LOOK.containsMatchIn(text) && !QUESTION.containsMatchIn(text)) return null
            // „Bilder aus dem Video“ is about the video.
            return OwnerImageIntent(if (video) Kind.VIDEO else Kind.PHOTO, raw)
        }

        /** Lower case, umlauts and ß spelled out, punctuation to blanks – so typed and dictated forms match. */
        fun normalize(value: String): String = value.lowercase(Locale.GERMAN)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
