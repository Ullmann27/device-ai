package at.heinz.deviceai.vision

import at.heinz.deviceai.cognitive.NetworkTurnConstraint

/**
 * The owner's open picture question as the activity keeps it in its saved state while Android's photo picker is in
 * front. Android may rebuild the activity meanwhile (Fold7 unfolded: density, theme, font) or end the process under
 * memory pressure; without the saved question the returned picture found nothing to answer and was dropped without a
 * word (Gegenprüfung Paket 8; the PDF picker has the same protection since Field P0 Code54). Only the owner's words,
 * the chat id, photo or video, the cloud-voice permission and the picker's request code are kept – no picture.
 * Pure; JVM-testable.
 */
data class SavedImageQuestion(
    val session: String,
    val request: String,
    val video: Boolean,
    val allowMaya: Boolean,
    val requestCode: Int
) {
    companion object {
        const val STATE_KEY = "continuum_image_selection_v1"

        /**
         * [saved] as the rebuilt activity may continue it, or null: only into the same chat ([session]), only when the
         * owner's words are still that picture question (photo or video, as [OwnerImageIntent] recognises it) and the
         * code is that picker's ([photoCode]/[videoCode]). Whether the cloud voice may speak is decided again from the
         * owner's words, as for a restored PDF question.
         */
        fun restore(saved: SavedImageQuestion, session: String, photoCode: Int, videoCode: Int): SavedImageQuestion? {
            if (saved.session != session) return null
            val kind = OwnerImageIntent.parse(saved.request)?.kind ?: return null
            if (kind != (if (saved.video) OwnerImageIntent.Kind.VIDEO else OwnerImageIntent.Kind.PHOTO)) return null
            if (saved.requestCode != (if (saved.video) videoCode else photoCode)) return null
            return saved.copy(allowMaya = saved.allowMaya && !NetworkTurnConstraint.forbidsExternalSpeech(saved.request))
        }
    }
}
