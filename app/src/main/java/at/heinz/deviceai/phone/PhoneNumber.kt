package at.heinz.deviceai.phone

/** What the digits of a number say about where it leads. Decides which way a call or a text may take. */
enum class PhoneNumberKind {
    /** Full number with country code: `+43…`, also when it was written `0043…`. */
    INTERNATIONAL,
    /** National number with the trunk prefix 0 and at least seven digits. */
    NATIONAL,
    /** Seven or more digits without any prefix: a subscriber number the network completes itself. */
    LOCAL,
    /** Fewer than seven digits: emergency, directory, social and other short numbers. */
    SHORT
}

/** Why a text is not a number this app dials or texts. [sentence] is what the owner is told. */
enum class PhoneNumberProblem(val sentence: String) {
    EMPTY("Es ist keine Nummer angegeben."),
    TOO_LONG("Die Angabe ist zu lang für eine Rufnummer."),
    NOT_A_NUMBER("Die Angabe enthält Zeichen, die in keiner Rufnummer vorkommen."),
    SERVICE_CODE("Die Nummer enthält * oder #. Steuercodes des Netzes, zum Beispiel für eine Rufumleitung, wähle ich nicht."),
    POST_DIAL("Die Nummer enthält Pausen- oder Wartezeichen für eine Nachwahl. Das wähle ich nicht."),
    PLUS_MISPLACED("Das Pluszeichen steht nicht am Anfang der Nummer."),
    COUNTRY_CODE("Nach der internationalen Vorwahl fehlt eine gültige Ländervorwahl."),
    INCOMPLETE("Die Nummer ist unvollständig."),
    TOO_MANY_DIGITS("Die Nummer hat mehr als 15 Ziffern; so lang ist keine Rufnummer.")
}

/**
 * A number that passed [PhoneNumbers.parse]. [dial] holds digits only, with one leading `+` for an international
 * number – nothing else ever reaches a `tel:` or `smsto:` address. `toString()` is redacted: a number is personal data.
 */
class PhoneNumber internal constructor(val dial: String, val kind: PhoneNumberKind, val premium: Boolean) {
    val digits: Int get() = dial.count { it in '0'..'9' }

    /**
     * true = this number may be called or texted without the owner's own tap in the phone or SMS app (after his
     * confirmation). false for short numbers and for premium-rate ranges: those only ever open the dialer or a draft.
     * Android's direct call does not reach emergency numbers anyway, and a text to a short number can order a paid
     * service.
     */
    val direct: Boolean get() = !premium && kind != PhoneNumberKind.SHORT

    override fun equals(other: Any?): Boolean = other is PhoneNumber && other.dial == dial
    override fun hashCode(): Int = dial.hashCode()
    override fun toString(): String = "PhoneNumber(kind=$kind, digits=$digits)"
}

sealed interface PhoneNumberResult {
    data class Valid(val number: PhoneNumber) : PhoneNumberResult
    data class Refused(val problem: PhoneNumberProblem) : PhoneNumberResult
}

/**
 * Reads a phone number as the owner says or stores it and refuses everything that is not plainly one.
 *
 * Pure Kotlin. Nothing is repaired by guessing: a text is either a number in one of the accepted spellings or it is
 * refused with the reason. Refused on purpose:
 *  - `*` and `#`: network service codes. Android's reference for the CALL_PHONE permission notes that an app holding
 *    it "can also call carrier MMI codes to change settings such as call forwarding".
 *  - `,` and `;` (and the letters p and w, which are letters): pause and wait marks that send tones after the call
 *    connects.
 *  - letters and digits of other scripts.
 *
 * Accepted spellings: spaces, non-breaking spaces, `-`, `/`, `.`, `(` and `)` as separators; one leading `+`; `00` in
 * front as the international prefix; and `(0)` once, directly behind the country code ("+43 (0) 660 …"), which is the
 * national trunk digit written for readers and is not dialled. Anywhere else a bracketed zero is a digit like any other.
 *
 * Limits: at most 15 digits (ITU-T E.164); an international number has at least [MIN_INTERNATIONAL] digits and a
 * country code that does not start with 0; anything shorter than [SHORT_BELOW] digits without `+` is a short number.
 * These two lower bounds are this app's own, not a norm.
 *
 * Premium-rate ranges are the Austrian ones the regulator lists (RTR, number ranges, read 2026-12-18): (0)900,
 * (0)901, (0)930, (0)931, (0)939 and the directory services 118. Other countries' ranges are NOT known here.
 */
object PhoneNumbers {
    const val MAX_RAW = 40
    const val MAX_DIGITS = 15
    const val MIN_DIGITS = 3
    const val MIN_INTERNATIONAL = 7
    const val SHORT_BELOW = 7

    private const val SEPARATORS = " \u00a0\u202f\u2009-/.()"
    private val PREMIUM_NATIONAL = listOf("0900", "0901", "0930", "0931", "0939")
    private val PREMIUM_AUSTRIA = PREMIUM_NATIONAL.map { "43" + it.substring(1) }
    private const val DIRECTORY = "118"
    private const val TRUNK_FOR_READERS = "(0)"
    /** An international prefix, one to three digits of country code and then the bracketed zero. */
    private val TRUNK_BEHIND_COUNTRY_CODE = Regex("^(?:\\+|00)[ \u00a0\u202f\u2009./-]*[1-9][0-9]{0,2}[ \u00a0\u202f\u2009./-]*\\(0\\)")

    fun parse(raw: String): PhoneNumberResult {
        if (raw.length > MAX_RAW) return refused(PhoneNumberProblem.TOO_LONG)
        var text = raw.trim { it.isWhitespace() || it == '\u00a0' || it == '\u202f' }
        if (text.isEmpty()) return refused(PhoneNumberProblem.EMPTY)
        if (text.startsWith("+") || text.startsWith("00")) {
            val at = text.indexOf(TRUNK_FOR_READERS)
            val behindCountryCode = TRUNK_BEHIND_COUNTRY_CODE.find(text)?.range?.last == at + TRUNK_FOR_READERS.length - 1
            if (at >= 0 && at == text.lastIndexOf(TRUNK_FOR_READERS) && behindCountryCode)
                text = text.removeRange(at, at + TRUNK_FOR_READERS.length)
        }
        var plus = false
        val collected = StringBuilder()
        for (c in text) {
            when {
                c == '+' -> if (collected.isEmpty() && !plus) plus = true else return refused(PhoneNumberProblem.PLUS_MISPLACED)
                c in '0'..'9' -> collected.append(c)
                c == '*' || c == '#' -> return refused(PhoneNumberProblem.SERVICE_CODE)
                c == ',' || c == ';' -> return refused(PhoneNumberProblem.POST_DIAL)
                c in SEPARATORS -> Unit
                else -> return refused(PhoneNumberProblem.NOT_A_NUMBER)
            }
        }
        var digits = collected.toString()
        if (!plus && digits.startsWith("00")) {
            plus = true
            digits = digits.substring(2)
        }
        if (plus) {
            if (digits.isEmpty() || digits[0] == '0') return refused(PhoneNumberProblem.COUNTRY_CODE)
            if (digits.length > MAX_DIGITS) return refused(PhoneNumberProblem.TOO_MANY_DIGITS)
            if (digits.length < MIN_INTERNATIONAL) return refused(PhoneNumberProblem.INCOMPLETE)
            return PhoneNumberResult.Valid(PhoneNumber("+$digits", PhoneNumberKind.INTERNATIONAL,
                PREMIUM_AUSTRIA.any { digits.startsWith(it) }))
        }
        if (digits.length < MIN_DIGITS) return refused(PhoneNumberProblem.INCOMPLETE)
        if (digits.length > MAX_DIGITS) return refused(PhoneNumberProblem.TOO_MANY_DIGITS)
        val kind = when {
            digits.length < SHORT_BELOW -> PhoneNumberKind.SHORT
            digits[0] == '0' -> PhoneNumberKind.NATIONAL
            else -> PhoneNumberKind.LOCAL
        }
        val premium = when (kind) {
            PhoneNumberKind.NATIONAL -> PREMIUM_NATIONAL.any { digits.startsWith(it) }
            PhoneNumberKind.SHORT -> digits.startsWith(DIRECTORY)
            else -> false
        }
        return PhoneNumberResult.Valid(PhoneNumber(digits, kind, premium))
    }

    private fun refused(problem: PhoneNumberProblem) = PhoneNumberResult.Refused(problem)
}
