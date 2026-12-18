package at.heinz.deviceai.car

import java.io.Closeable
import java.io.IOException

/**
 * One open serial connection to a plug: text in both directions. Used from one work thread only, never from the UI
 * thread. Closing it twice is harmless.
 */
internal interface CarLink : Closeable {
    /** Writes [text] completely. @throws IOException when the connection is gone. */
    @Throws(IOException::class)
    fun write(text: String)

    /**
     * What arrived, as soon as anything is there, waiting at most [waitMs]; "" when nothing came in that time.
     * @throws IOException when the connection is gone.
     */
    @Throws(IOException::class)
    fun read(waitMs: Long): String
}

internal enum class CarRadio {
    /** The device has no Bluetooth at all. */
    NONE,
    /** Bluetooth is switched off. This lane never switches it on. */
    OFF,
    ON,
}

/** A device paired with the phone. [classic]: it can speak Bluetooth Classic (SPP); false for Low Energy only. */
internal data class CarAdapterCandidate(val name: String, val address: String, val classic: Boolean)

/**
 * The phone's side of the car lane. [permissions], [radio] and [paired] are quick and may run on the UI thread;
 * [open] blocks up to its own time limit and runs on the lane's work thread only. Nothing here searches for devices,
 * pairs, or switches Bluetooth on.
 */
internal interface CarAdapterPort {
    /** The runtime permissions the port needs on this Android version (none before Android 12). */
    fun permissions(): List<String>

    fun radio(): CarRadio

    /** The devices already paired in Android's Bluetooth settings. */
    fun paired(): List<CarAdapterCandidate>

    /** Opens the serial connection to [candidate]. @throws IOException when it cannot be reached in time. */
    @Throws(IOException::class)
    fun open(candidate: CarAdapterCandidate): CarLink

    /**
     * Like [open]; a [CarReadStop.stop] while the connection is being made ends it at once (the port hands what it is
     * connecting to [stop]). @throws IOException also when it was stopped.
     */
    @Throws(IOException::class)
    fun open(candidate: CarAdapterCandidate, stop: CarReadStop): CarLink = open(candidate)
}

/**
 * The owner's STOP for one read. [stop] may come from any thread (the lane calls it on the UI thread): it marks the
 * read as stopped and closes what the read holds open right then – the connection being made, later the open link –
 * so a blocking connect or read ends at once. The read looks at [stopped] between its steps and asks nothing more.
 */
internal class CarReadStop {
    private val lock = Any()
    private var held: Closeable? = null

    @Volatile
    var stopped: Boolean = false
        private set

    fun stop() {
        val open = synchronized(lock) {
            stopped = true
            held.also { held = null }
        }
        runCatching { open?.close() }
    }

    /**
     * From now on a [stop] closes [what]. False when the read was stopped already – [what] is then closed right away
     * and must not be used.
     */
    fun hold(what: Closeable): Boolean {
        synchronized(lock) {
            if (!stopped) {
                held = what
                return true
            }
        }
        runCatching { what.close() }
        return false
    }

    /** [what] is closed by its owner; a later [stop] leaves it alone. */
    fun release(what: Closeable) {
        synchronized(lock) { if (held === what) held = null }
    }
}

/** Recognises OBD plugs by the names they are sold under, and the owner's choice among several. */
internal object CarAdapterNames {
    /** For the owner: the names a plug is recognised by. */
    const val EXAMPLES = "OBD, OBDII, ELM327, V-LINK, Vgate, Konnwei oder Veepeak"
    const val MAX_CHOICES = 5

    private val PREFIXES = listOf("obd", "elm3", "vlink", "vgate", "konnwei", "veepeak")
    private val ORDINALS: List<Set<String>> = listOf(
        setOf("erste", "erster", "ersten", "erstes", "1", "eins"),
        setOf("zweite", "zweiter", "zweiten", "zweites", "2", "zwei"),
        setOf("dritte", "dritter", "dritten", "drittes", "3", "drei"),
        setOf("vierte", "vierter", "vierten", "viertes", "4", "vier"),
        setOf("fuenfte", "fuenfter", "fuenften", "fuenftes", "5", "fuenf"))
    private val LAST = setOf("letzte", "letzter", "letzten", "letztes")
    private val NEGATIONS = setOf("nicht", "kein", "keinen", "keine", "keiner", "nein")

    /** True for "OBDII", "OBD2", "OBDLink MX", "ELM327", "V-LINK", "Android-Vlink", "vLinker FS", "Vgate iCar", … */
    fun matches(name: String): Boolean {
        val tokens = tokens(name)
        if (tokens.any { token -> token == "elm" || PREFIXES.any { token.startsWith(it) } }) return true
        return tokens.zipWithNext().any { (first, second) -> first == "v" && (second.startsWith("link") || second == "gate") }
    }

    /**
     * Which of [names] the owner's [answer] picks: an ordinal („den zweiten“, „Nummer 2“, „den letzten“) or a name
     * that only one of them carries („den V-Link“). Null when the answer picks none or is ambiguous.
     */
    fun pick(answer: String, names: List<String>): Int? {
        val words = tokens(answer)
        if (words.isEmpty() || words.size > 12 || names.isEmpty() || words.any { it in NEGATIONS }) return null
        val ordinals = ORDINALS.indices.filter { index -> words.any { it in ORDINALS[index] } }.toMutableSet()
        if (words.any { it in LAST }) ordinals += names.lastIndex
        if (ordinals.size > 1) return null
        ordinals.singleOrNull()?.let { return it.takeIf { index -> index < names.size } }
        val spoken = words.joinToString("")
        val hits = names.indices.filter { index ->
            val name = tokens(names[index]).joinToString("")
            name.length >= 3 && spoken.contains(name)
        }
        return hits.singleOrNull()
    }

    private fun tokens(text: String): List<String> = CarWishes.normalize(text).split(' ').filter { it.isNotEmpty() }
}
