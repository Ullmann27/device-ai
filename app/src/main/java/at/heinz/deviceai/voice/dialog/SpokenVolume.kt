package at.heinz.deviceai.voice.dialog

/**
 * "Lauter"/"Leiser" on the stream the assistant speaks on: one step at a time, never down to silence, and a short
 * sentence that says truthfully what happened.
 *
 * Pure: the caller reads the current index and the maximum of the stream (in the app the media stream, which the
 * device voice uses by default and the assistant usage of the fixed voice follows), applies [next] and speaks
 * [sentence]. It needs no permission and reaches nothing outside the device.
 */
object SpokenVolume {
    /** Lowest index a "leiser" goes to: at 0 the owner would no longer hear the assistant at all. */
    const val FLOOR = 1

    /** The index after one step; [current] outside 0..[max] is clamped first. Equal to [current] when at the end. */
    fun next(current: Int, max: Int, louder: Boolean): Int {
        if (max <= 0) return 0
        val now = current.coerceIn(0, max)
        return if (louder) (now + 1).coerceAtMost(max)
        else if (now <= FLOOR) now else now - 1
    }

    /**
     * What the assistant says afterwards, in the new volume. [after] null: the volume could not be changed (the
     * device refused it).
     */
    fun sentence(louder: Boolean, before: Int, after: Int?): String = when {
        after == null -> "Die Lautstärke konnte ich gerade nicht ändern."
        louder && after > before -> "Okay, lauter."
        !louder && after < before -> "Okay, leiser."
        louder -> "Lauter geht es nicht mehr."
        else -> "Noch leiser geht nicht, sonst hörst du mich gar nicht mehr."
    }
}
