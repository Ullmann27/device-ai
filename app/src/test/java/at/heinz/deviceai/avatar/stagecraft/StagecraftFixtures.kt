package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.AvatarState
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals

/** Test data of the stagecraft package: manifests, shelves and moments. The files named here do not exist. */
internal object StagecraftFixtures {
    val HASH_A = "a".repeat(64)
    val HASH_B = "b".repeat(64)
    const val FIGURE_FILE = "probe-figur.glb"
    const val FIGURE_BYTES = 4_000_000L

    fun figureJson(file: String = FIGURE_FILE, bytes: Any? = FIGURE_BYTES, sha256: Any? = HASH_A,
                   origin: Any? = "meshy-rigging"): JSONObject =
        JSONObject().put("file", file).put("bytes", bytes).put("sha256", sha256).put("origin", origin)

    /** A well-formed clip entry for [occasion]; a pointing gesture or a transition is a generated motion. */
    fun clipJson(occasion: Occasion, seconds: Double = 3.0, file: String = FIGURE_FILE, bytes: Long = FIGURE_BYTES,
                 sha256: String = HASH_A): JSONObject {
        val library = occasion == Occasion.STAND || occasion == Occasion.LISTEN || occasion == Occasion.EXPLAIN
        val json = JSONObject().put("occasion", occasion.name).put("file", file).put("clip", "clip-" + occasion.name)
            .put("seconds", seconds).put("loop", occasion.loops).put("bytes", bytes).put("sha256", sha256)
            .put("origin", if (library) "meshy-library" else "meshy-text-to-motion")
        if (library) json.put("actionId", occasion.ordinal)
        return json
    }

    fun manifest(clips: List<JSONObject>, figure: Any? = figureJson(), schema: Any? = FigureShelf.SCHEMA): String =
        JSONObject().put("schema", schema).put("figure", figure).put("clips", JSONArray(clips)).toString()

    /** A shelf with the figure and one clip of [seconds] for each of [occasions]. */
    fun shelf(vararg occasions: Occasion, seconds: Double = 3.0): FigureShelf {
        val reading = FigureShelf.parse(manifest(occasions.map { clipJson(it, seconds) }))
        assertEquals(emptyList<String>(), reading.problems)
        return reading.shelf
    }

    val FULL_SHELF: FigureShelf get() = shelf(*Occasion.entries.toTypedArray())

    /** An answer is being spoken in the open room with two displays on a cool device. */
    fun explaining(focus: StageMoment.Place? = null, room: StageMoment.Room = StageMoment.Room.TALK, displays: Int = 2,
                   quality: StageMoment.Quality = StageMoment.Quality.FULL,
                   wish: StageMoment.OwnerWish = StageMoment.OwnerWish.AUTO, narrow: Boolean = false) =
        StageMoment(readable = true, deckOpen = true, room = room, focus = focus, displays = displays, board = false,
            presence = AvatarState.SPEAKING, quality = quality, resting = false, workScene = false, narrow = narrow,
            wish = wish)

    /** The same room, but the answer is over: the displays still stand, nobody speaks. */
    fun silent(presence: AvatarState = AvatarState.IDLE, quality: StageMoment.Quality = StageMoment.Quality.FULL,
               wish: StageMoment.OwnerWish = StageMoment.OwnerWish.AUTO) =
        explaining(quality = quality, wish = wish).copy(presence = presence)
}
