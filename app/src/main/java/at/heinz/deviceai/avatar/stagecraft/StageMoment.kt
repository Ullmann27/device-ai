package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.AvatarState
import org.json.JSONObject

/**
 * What the Command03 stage reports at one moment, reduced to what the figure's presentation depends on: is the
 * Holo-Deck open, what stands in the room, is something being explained, how warm is the device.
 *
 * Nothing here measures or guesses. Every field is read from a value the stage already publishes (the snapshot of
 * `AgentActivity.syncCommand03HtmlState`: `holo`, `presence`, `quality`, `busy`, `cloudBrain`, `scene`). A value that
 * cannot be read makes the moment [readable] = false, and an unreadable moment never shows the body: the head is
 * the presentation that needs no reason.
 */
data class StageMoment(
    /** False when a mandatory value was missing or unknown. [AvatarPresentationDirector] then keeps the head. */
    val readable: Boolean,
    /** The owner's Holo-Deck switch. The body has no place on the stage outside the room. */
    val deckOpen: Boolean,
    val room: Room,
    /** Where the voice is right now, or null. Never the board: the stage does not report it as a focus. */
    val focus: Place?,
    /** How many of the four displays show something (0..4). */
    val displays: Int,
    val board: Boolean,
    val presence: AvatarState,
    val quality: Quality,
    /**
     * Nothing on the stage may move: the device itself computes (the page's effects tier "rest"), or the stage's rest
     * level of the Wärme area is not "awake" ([fromSnapshot], board 050).
     */
    val resting: Boolean,
    /** A work scene (computer, mail, cleaning …) owns the middle of the stage. */
    val workScene: Boolean,
    /** The stage is laid out for a narrow screen: the middle cell is small and the displays stand below it. */
    val narrow: Boolean,
    val wish: OwnerWish
) {
    /** The `mode` of the Holo-Deck snapshot. */
    enum class Room(val token: String) {
        TALK("talk"), BIG("big"), SCENE("scene"), CINEMA("cinema");

        companion object {
            fun of(token: String?): Room? = entries.firstOrNull { it.token == token }
        }
    }

    /** A place the voice can be at: one of the four displays, the large screen or the hologram. */
    enum class Place(val token: String) {
        D1("D1"), D2("D2"), D3("D3"), D4("D4"), BIG("GROSS"), SCENE("SZENE");

        companion object {
            fun of(token: String?): Place? = entries.firstOrNull { it.token == token }
        }
    }

    /** The quality tier of `Command03StageSignals.quality`; it already holds the owner's performance profile. */
    enum class Quality {
        FULL, BALANCED, REDUCED;

        companion object {
            fun of(token: String?): Quality? = entries.firstOrNull { it.name == token }
        }
    }

    /** What the owner asked for by word. AUTO: the system decides by itself. */
    enum class OwnerWish { AUTO, HEAD, BODY }

    /** Something stands in the room that an answer can point at or explain. */
    val hasExhibit: Boolean get() = room == Room.BIG || room == Room.SCENE || displays > 0 || board

    companion object {
        /** The moment of a stage that has no Holo-Deck at all or shows nothing: readable, and nothing to explain. */
        val QUIET = StageMoment(readable = true, deckOpen = false, room = Room.TALK, focus = null, displays = 0,
            board = false, presence = AvatarState.IDLE, quality = Quality.FULL, resting = false, workScene = false,
            narrow = false, wish = OwnerWish.AUTO)

        /** The presences during which the model computes (native-bridge.js `computing`). */
        private val COMPUTING = setOf(AvatarState.THINKING, AvatarState.RESEARCHING, AvatarState.LEARNING)
        private val DISPLAY_SLOTS = setOf("D1", "D2", "D3", "D4")
        /** No token of the stage is longer; anything longer is not looked at. */
        private const val MAX_TOKEN = 24
        /** The one rest level at which the stage may move (heat/StageRestPolicy.Level.AWAKE). */
        private const val REST_AWAKE = "awake"
        /** More entries than the room has places are not walked. */
        private const val MAX_DISPLAY_ENTRIES = 16

        /**
         * Builds a moment from single values. `null` for [mode], [presence] or [quality], an unknown token, or a
         * [displays] count outside 0..4 make the moment unreadable. An unknown [focus] only means "no place": a
         * place this code does not know is not pointed at.
         */
        fun read(deckOpen: Boolean, mode: String?, focus: String?, displays: Int, board: Boolean, presence: String?,
                 quality: String?, busy: Boolean, cloudBrain: Boolean, workScene: Boolean, narrow: Boolean,
                 wish: OwnerWish = OwnerWish.AUTO): StageMoment {
            val room = Room.of(bounded(mode))
            val state = bounded(presence)?.let { name -> AvatarState.entries.firstOrNull { it.name == name } }
            val tier = Quality.of(bounded(quality))
            val count = displays.takeIf { it in 0..DISPLAY_SLOTS.size }
            val readable = room != null && state != null && tier != null && count != null
            val safeState = state ?: AvatarState.IDLE
            return StageMoment(
                readable = readable,
                deckOpen = deckOpen,
                room = room ?: Room.TALK,
                focus = Place.of(bounded(focus)),
                displays = count ?: 0,
                board = board,
                presence = safeState,
                // An unreadable tier is never taken for a cool device.
                quality = tier ?: Quality.REDUCED,
                // The same rule as the page (native-bridge.js renderMotionGate): rest while the device computes.
                resting = !cloudBrain && (busy || safeState in COMPUTING),
                workScene = workScene,
                narrow = narrow,
                wish = wish
            )
        }

        /**
         * Reads the moment from the stage snapshot. A snapshot without a `holo` field is a stage without the
         * Holo-Deck: readable, deck closed. [narrow] is not part of the snapshot; the caller knows the stage's width.
         * The Wärme area's record `rest` ({level: "awake" | "calm" | "still", …}), once the stage carries it, rests the
         * moment at every level but "awake" – also when it cannot be read; without the record nothing changes.
         */
        fun fromSnapshot(snapshot: JSONObject?, narrow: Boolean, wish: OwnerWish = OwnerWish.AUTO): StageMoment {
            if (snapshot == null) return QUIET.copy(readable = false, quality = Quality.REDUCED, narrow = narrow, wish = wish)
            val rest = snapshot.opt("rest")
            val restLevelQuiet = rest != null && rest != JSONObject.NULL && (rest as? JSONObject)?.opt("level") != REST_AWAKE
            val moment = fromStage(snapshot, narrow, wish)
            return if (restLevelQuiet) moment.copy(resting = true) else moment
        }

        private fun fromStage(snapshot: JSONObject, narrow: Boolean, wish: OwnerWish): StageMoment {
            val holo = snapshot.optJSONObject("holo")
            var count = 0
            holo?.optJSONArray("displays")?.let { list ->
                val seen = HashSet<String>()
                for (index in 0 until minOf(list.length(), MAX_DISPLAY_ENTRIES)) {
                    val display = list.optJSONObject(index) ?: continue
                    val slot = display.opt("slot") as? String ?: continue
                    if (slot in DISPLAY_SLOTS && display.opt("live") == true) seen.add(slot)
                }
                count = seen.size
            }
            return read(
                deckOpen = holo?.opt("open") == true,
                mode = if (holo == null) Room.TALK.token else holo.opt("mode") as? String,
                focus = holo?.opt("focus") as? String,
                displays = count,
                board = holo?.opt("board") is JSONObject,
                presence = snapshot.opt("presence") as? String,
                quality = snapshot.opt("quality") as? String,
                busy = snapshot.opt("busy") == true,
                cloudBrain = snapshot.opt("cloudBrain") == true,
                workScene = (snapshot.opt("scene") as? JSONObject)?.let { (it.opt("kind") as? String)?.isNotEmpty() } == true,
                narrow = narrow,
                wish = wish
            )
        }

        private fun bounded(token: String?): String? = token?.takeIf { it.length <= MAX_TOKEN }
    }
}
