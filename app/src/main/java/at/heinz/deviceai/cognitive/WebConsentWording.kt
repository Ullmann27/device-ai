package at.heinz.deviceai.cognitive

/**
 * The words of the app's web question (AgentActivity.confirmWebRequest): the dialog's message and the question in the
 * chat ("Im Chat antworten"). Pure, so that a test pins them.
 *
 * Without a scope every question keeps the words it always had: its yes holds for this one request. A lane whose yes
 * holds longer (the drive's route and live map, navigation/OwnerNavigationLane.MAP_SCOPE) passes a scope sentence; the
 * dialog and the chat then show that sentence instead, and the chat shows the same explanation as the dialog.
 */
internal object WebConsentWording {
    /** What a yes holds for when the asking lane names nothing longer. */
    const val ONE_REQUEST = "Gilt nur für diese Anfrage, ohne Gerätefreigabe oder automatische Folgeaufträge."
    private const val SEARCH = "Diese Suchfrage wird an öffentliche Suchanbieter übertragen. Externe Webquellen werden " +
        "unabhängig geprüft. "
    private const val READ = "Diese eine HTTPS-Quelle wird gelesen; sichere öffentliche Weiterleitungen sind begrenzt erlaubt. "

    private fun explanation(call: WebToolRequest, explanation: String?): String =
        explanation ?: if (call is WebToolRequest.Search) SEARCH else READ

    /** The dialog's message. */
    fun dialog(call: WebToolRequest, explanation: String?, scope: String?): String =
        explanation(call, explanation) + (scope ?: ONE_REQUEST) + "\n\n" + call.question

    /** The question in the chat. */
    fun chat(call: WebToolRequest, explanation: String?, scope: String?): String =
        if (scope == null) "Soll ich diese Recherche einmal ausführen?\n\n${call.question}\n\n" +
            "Antworte mit „Ja, mach“ oder „Nein“. Die Freigabe gilt nur für diese Anfrage."
        else "Soll ich das freigeben?\n\n${call.question}\n\n" + explanation(call, explanation) + scope +
            "\n\nAntworte mit „Ja, mach“ oder „Nein“."
}
