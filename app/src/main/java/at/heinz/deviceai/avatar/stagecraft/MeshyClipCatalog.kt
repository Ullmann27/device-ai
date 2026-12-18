package at.heinz.deviceai.avatar.stagecraft

/**
 * What the full-body figure can be asked to do on the stage, and which Meshy animation serves it.
 *
 * Figures and animations of this app come from Meshy only: nothing here describes a pose, a bone or a motion. The
 * catalog only names clips that exist at Meshy (animation library, `action_id`) or that Meshy has to generate from
 * a text ([Way.Generate], Text to Motion), and it keeps apart what is bought already ([BOUGHT]) from what is not.
 *
 * Sources, read on 2026-12-18: the animation library of the Meshy API (`GET /openapi/v1/animations/library`,
 * docs.meshy.ai/en/api/animation-library) for ids and names; the rigging result of the bought figure for [BOUGHT].
 */
object MeshyClipCatalog {
    /**
     * An occasion the stage can raise today. Directions are meant as the owner sees them on the screen.
     * [required]: the owner's order needs it (stand, explain, point). The others are niceties: without a clip the
     * occasion is served by a simpler one ([fallback]) or, for the two transitions, by fading between head and body.
     * Only [STAND] is indispensable for showing the body at all.
     */
    enum class Occasion(val label: String, val loops: Boolean, val required: Boolean) {
        STAND("Ruhig stehen", loops = true, required = true),
        LISTEN("Zuhören", loops = true, required = false),
        EXPLAIN("Erklären mit den Händen", loops = true, required = true),
        POINT_UP_LEFT("Zeigen nach links oben", loops = false, required = true),
        POINT_UP_RIGHT("Zeigen nach rechts oben", loops = false, required = true),
        POINT_DOWN_LEFT("Zeigen nach links unten", loops = false, required = true),
        POINT_DOWN_RIGHT("Zeigen nach rechts unten", loops = false, required = true),
        POINT_UP("Zeigen nach oben (Großbild, Hologramm)", loops = false, required = true),
        ENTER("Auftritt: vom Kopf zum ganzen Körper", loops = false, required = false),
        LEAVE("Abgang: vom ganzen Körper zum Kopf", loops = false, required = false);

        val pointing: Boolean get() = this in POINTING

        /** The simpler occasion whose clip is played when this one has none; null for [STAND] and the transitions. */
        val fallback: Occasion? get() = when (this) {
            STAND, ENTER, LEAVE -> null
            LISTEN, EXPLAIN -> STAND
            else -> EXPLAIN
        }

        companion object {
            private val POINTING = setOf(POINT_UP_LEFT, POINT_UP_RIGHT, POINT_DOWN_LEFT, POINT_DOWN_RIGHT, POINT_UP)
        }
    }

    /** One animation of Meshy's library for two-legged rigs: its `action_id`, its name and its key. */
    data class LibraryAction(val id: Int, val name: String, val key: String)

    /** How a clip for an occasion can be obtained from Meshy. */
    sealed interface Way {
        /** A preset of the animation library, applied to the rigged figure by an Animation task. */
        data class Library(val action: LibraryAction) : Way
        /**
         * No preset fits by its name: Meshy has to generate the motion from a text (Text to Motion) and apply it to
         * the figure (Animation task with `motion_task_id`). [motion] says what the clip has to show and [seconds]
         * how long it is (Text to Motion takes 2 to 10 seconds in steps of half a second); both are the order to
         * Meshy, not a motion made here.
         */
        data class Generate(val motion: String, val seconds: Double) : Way
    }

    /** A clip file that was bought and lies in the backup. It serves [occasion], or none of the stage (null). */
    data class BoughtClip(val file: String, val clip: String, val seconds: Double, val sha256: String, val bytes: Long,
                          val occasion: Occasion?)

    /**
     * The bought figure with its skeleton, as Meshy's rigging delivered it. [rigExpiresAtEpochMillis]: until then
     * Meshy keeps the rigging task that library presets and generated motions are applied to (`expires_at` of the
     * task); after that the figure has to be rigged again before a clip can be bought.
     */
    data class BoughtFigure(val file: String, val sha256: String, val bytes: Long, val joints: Int, val triangles: Int,
                            val morphTargets: Int, val heightMeters: Double, val rigExpiresAtEpochMillis: Long)

    /** The presets this catalog refers to. Ids, names and keys as the library lists them. */
    val LIBRARY: List<LibraryAction> = listOf(
        LibraryAction(0, "Idle", "Idle"),
        LibraryAction(11, "Idle 1", "Idle_02"),
        LibraryAction(243, "Idle 3", "Idle_3"),
        LibraryAction(336, "Long Breathe and Look Around", "Long_Breathe_and_Look_Around"),
        LibraryAction(47, "Listening Gesture", "Listening_Gesture"),
        LibraryAction(313, "Talk with Hands Open", "Talk_with_Hands_Open"),
        LibraryAction(314, "Talk with Right Hand Open", "Talk_with_Right_Hand_Open"),
        LibraryAction(310, "Talk with Left Hand Raised", "Talk_with_Left_Hand_Raised"),
        LibraryAction(56, "Stand and Chat", "Stand_and_Chat")
    )

    private fun action(id: Int): Way.Library = Way.Library(LIBRARY.first { it.id == id })

    /**
     * The ways to a clip for each occasion, the preferred one first. The library has no preset whose name is a
     * pointing gesture (searched on 2026-12-18 among its 677 presets for two-legged rigs; the only name with
     * "point" is 279, picking up a gun and aiming it), so the five directions can only be generated. Which preset
     * looks right on the figure is not decided here: that is judged on the rendered figure, by the owner.
     */
    val WAYS: Map<Occasion, List<Way>> = mapOf(
        Occasion.STAND to listOf(action(0), action(11), action(243), action(336)),
        Occasion.LISTEN to listOf(action(47)),
        Occasion.EXPLAIN to listOf(action(313), action(314), action(310), action(56)),
        Occasion.POINT_UP_LEFT to listOf(Way.Generate(
            "A person stands facing the viewer, raises the right arm and points with the index finger up and to their right, holds, then lowers the arm.", POINTING_SECONDS)),
        Occasion.POINT_UP_RIGHT to listOf(Way.Generate(
            "A person stands facing the viewer, raises the left arm and points with the index finger up and to their left, holds, then lowers the arm.", POINTING_SECONDS)),
        Occasion.POINT_DOWN_LEFT to listOf(Way.Generate(
            "A person stands facing the viewer and points with the right index finger down and to their right at hip height, holds, then lowers the arm.", POINTING_SECONDS)),
        Occasion.POINT_DOWN_RIGHT to listOf(Way.Generate(
            "A person stands facing the viewer and points with the left index finger down and to their left at hip height, holds, then lowers the arm.", POINTING_SECONDS)),
        Occasion.POINT_UP to listOf(Way.Generate(
            "A person stands facing the viewer, raises one arm and points with the index finger straight up above the head, holds, then lowers the arm.", POINTING_SECONDS)),
        Occasion.ENTER to listOf(Way.Generate(
            "A person takes one calm step forward toward the viewer and comes to a relaxed standing pose.", TRANSITION_SECONDS)),
        Occasion.LEAVE to listOf(Way.Generate(
            "A person standing relaxed takes one calm step backward away from the viewer and stands still.", TRANSITION_SECONDS))
    )

    /** The figure of 2026-12-18 after Meshy's rigging (with finger bones, 1.75 m). It has no mouth shapes. */
    val FIGURE = BoughtFigure(file = "continuum-figur-v1-rigged_character.glb",
        sha256 = "5b500917bd12a9ce63fabd53992ac46f37090c11146ce9700a599eb8327dca47", bytes = 4_891_972,
        joints = 77, triangles = 31_672, morphTargets = 0, heightMeters = 1.75,
        rigExpiresAtEpochMillis = 1_797_834_176_135L)

    /**
     * Every clip that is bought today: the two that Meshy's rigging adds by itself. Neither serves an occasion of
     * the stage – the figure neither walks nor runs there.
     */
    val BOUGHT: List<BoughtClip> = listOf(
        BoughtClip("continuum-figur-v1-walking.glb", "Armature|walking_man|baselayer", 1.033,
            "d419527a142a7c5fe3973f34f39cb418f509c7995ef1edf0c699af2b280c5cf7", 5_150_412, occasion = null),
        BoughtClip("continuum-figur-v1-running.glb", "Armature|running|baselayer", 0.633,
            "7813bdd5446584e8e6d7c72bd7f09a7eaf221c967870017c02c8581dae5e1170", 5_093_628, occasion = null)
    )

    /** Text to Motion takes a prompt of at most this many characters. */
    const val MAX_MOTION_PROMPT = 400
    /** Text to Motion makes clips of this length, in steps of [MOTION_STEP_SECONDS]. */
    const val MIN_MOTION_SECONDS = 2.0
    const val MAX_MOTION_SECONDS = 10.0
    const val MOTION_STEP_SECONDS = 0.5
    /** The lengths ordered: raising the arm, holding and lowering it; one step and coming to rest. A proposal. */
    const val POINTING_SECONDS = 4.0
    const val TRANSITION_SECONDS = 3.0

    /**
     * The direction a place lies in, seen from the figure in the middle of the room. Wide stage: D1 and D2 beside
     * the head above, D3 and D4 below (`"d1 core d2" "d3 core d4"`). Narrow stage: all four displays stand below
     * the middle cell, D1 and D3 left, D2 and D4 right. The large screen and the hologram stand above in both.
     */
    fun pointing(place: StageMoment.Place, narrow: Boolean): Occasion = when (place) {
        StageMoment.Place.BIG, StageMoment.Place.SCENE -> Occasion.POINT_UP
        StageMoment.Place.D1 -> if (narrow) Occasion.POINT_DOWN_LEFT else Occasion.POINT_UP_LEFT
        StageMoment.Place.D2 -> if (narrow) Occasion.POINT_DOWN_RIGHT else Occasion.POINT_UP_RIGHT
        StageMoment.Place.D3 -> Occasion.POINT_DOWN_LEFT
        StageMoment.Place.D4 -> Occasion.POINT_DOWN_RIGHT
    }
}
