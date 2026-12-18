package at.heinz.deviceai.duewatch

/** Every sentence and display of the area waechter. */
internal object DueText {
    private val STAGE_SEPARATORS = Regex("[|\\[\\];=\\r\\n\\t]")

    /** The owner's words without the stage's separators `| [ ] ; =` and without line breaks. */
    fun sanitize(words: String): String = words.replace(STAGE_SEPARATORS, " ").replace(Regex("\\s+"), " ").trim()
}
