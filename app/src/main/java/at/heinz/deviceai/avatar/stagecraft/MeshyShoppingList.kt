package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Way

/**
 * The clips the figure still lacks, as an order list with Meshy's prices. It orders nothing: it is the list the
 * owner approves before anything is bought.
 *
 * Prices in credits as the Meshy API lists them (docs.meshy.ai/en/api/pricing, read 2026-12-18): a preset of the
 * animation library 3 per action, at most 10 actions in one request; Text to Motion 3 (swift) or 10 (prime) per
 * request, prime not being offered in the European Union, the United Kingdom and South Korea; rigging 5. Applying
 * a generated motion to the figure is an Animation task and is counted here like one action (3) – the price page
 * does not say so in as many words.
 */
object MeshyShoppingList {
    const val CREDITS_LIBRARY_ACTION = 3
    const val CREDITS_RIGGING = 5
    const val CREDITS_MOTION_SWIFT = 3
    const val CREDITS_MOTION_PRIME = 10
    const val CREDITS_APPLY_MOTION = CREDITS_LIBRARY_ACTION
    const val MAX_ACTIONS_PER_REQUEST = 10

    enum class MotionMode(val credits: Int) { SWIFT(CREDITS_MOTION_SWIFT), PRIME(CREDITS_MOTION_PRIME) }

    /** One missing clip: the occasion, the preferred way to it and its price; [alternatives] are other presets. */
    data class Item(val occasion: Occasion, val way: Way, val credits: Int, val alternatives: List<Way.Library>) {
        val required: Boolean get() = occasion.required
    }

    /**
     * [rigCredits]: rigging the figure again, when Meshy has deleted the rig the clips are applied to.
     * [libraryRequests]: the `action_ids` of the Animation requests, each with at most ten ids – one request returns
     * one file with all its clips. [alternativesCredits]: buying every other preset too, to choose on the figure.
     */
    data class Plan(val items: List<Item>, val rigCredits: Int, val libraryRequests: List<List<Int>>,
                    val alternativesCredits: Int) {
        val requiredCredits: Int get() = rigCredits + items.filter { it.required }.sumOf { it.credits }
        val optionalCredits: Int get() = items.filterNot { it.required }.sumOf { it.credits }
        val totalCredits: Int get() = requiredCredits + optionalCredits

        /** The list in the owner's language, one line per clip, then the sums. */
        fun lines(): List<String> {
            val lines = ArrayList<String>()
            items.forEach { item ->
                val how = when (val way = item.way) {
                    is Way.Library -> "Bibliothek Nr. ${way.action.id} „${way.action.name}“"
                    is Way.Generate -> "von Meshy aus Text erzeugen und auf die Figur übertragen"
                }
                lines.add("${item.occasion.label}: $how – ${item.credits} Credits" + if (item.required) "" else " (Zugabe)")
            }
            if (rigCredits > 0) lines.add("Figur erneut mit Skelett versehen (das alte ist bei Meshy gelöscht) – $rigCredits Credits")
            lines.add("Nötig: $requiredCredits Credits · Zugaben: $optionalCredits Credits · zusammen: $totalCredits Credits")
            if (alternativesCredits > 0) lines.add("Alle Auswahl-Clips zum Vergleichen dazu: $alternativesCredits Credits")
            return lines
        }
    }

    /** Meshy keeps the files of a rigging task until [expiresAtEpochMillis]; after that the figure is rigged anew. */
    fun rigAlive(expiresAtEpochMillis: Long, nowEpochMillis: Long): Boolean = nowEpochMillis < expiresAtEpochMillis

    /**
     * The order list for every occasion that has no clip yet. [covered]: the occasions that have one (bought or
     * installed). [rigAlive]: the rig the clips are applied to still exists at Meshy.
     */
    fun plan(covered: Set<Occasion>, rigAlive: Boolean, mode: MotionMode = MotionMode.SWIFT): Plan {
        val items = ArrayList<Item>()
        var alternatives = 0
        for (occasion in Occasion.entries) {
            if (occasion in covered) continue
            val ways = MeshyClipCatalog.WAYS[occasion].orEmpty()
            val way = ways.firstOrNull() ?: continue
            val others = ways.drop(1).filterIsInstance<Way.Library>()
            alternatives += others.size * CREDITS_LIBRARY_ACTION
            items.add(Item(occasion, way, when (way) {
                is Way.Library -> CREDITS_LIBRARY_ACTION
                is Way.Generate -> mode.credits + CREDITS_APPLY_MOTION
            }, others))
        }
        val ids = items.mapNotNull { (it.way as? Way.Library)?.action?.id }.distinct()
        return Plan(items, if (items.isNotEmpty() && !rigAlive) CREDITS_RIGGING else 0,
            ids.chunked(MAX_ACTIONS_PER_REQUEST), alternatives)
    }

    /** The occasions that have a clip today: those bought, and those [shelf] has installed. */
    fun covered(shelf: FigureShelf = FigureShelf.EMPTY): Set<Occasion> =
        MeshyClipCatalog.BOUGHT.mapNotNull { it.occasion }.toSet() + shelf.occasions
}
