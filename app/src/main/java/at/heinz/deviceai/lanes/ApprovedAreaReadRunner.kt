package at.heinz.deviceai.lanes

import at.heinz.deviceai.ToolCallRequest
import at.heinz.deviceai.ToolRunner
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.HttpReadOnlyResearchProvider
import at.heinz.deviceai.cognitive.ResearchProvider
import at.heinz.deviceai.cognitive.ResearchProviderPolicy
import at.heinz.deviceai.cognitive.ResearchRequest
import at.heinz.deviceai.cognitive.WebToolRequest

/**
 * One bounded web read of an area lane under ONE consumed owner web grant, the same way the weather of the briefing
 * reads ([at.heinz.deviceai.briefing.ApprovedWeatherToolRunner]): the grant is narrowed to the area's hosts, GET only,
 * no redirects, bounded bytes and time, through the pinned research transport, run by the common ToolGate.
 */
internal class ApprovedAreaReadRunner<T>(
    private val session: ApprovedWebResearchSession,
    provider: ResearchProvider,
    private val read: (fetch: (String, String) -> String) -> T
) : ToolRunner {
    private class Box<T>(val value: T)

    private val guarded = session.provider(provider)
    @Volatile private var completed: Box<T>? = null

    /** The value as read; null until the tool finished or once the grant is no longer current. */
    private val result: Box<T>? get() = completed?.takeIf { session.isAuthorized() }

    /** The value, or an exception when nothing was read or the grant is gone. */
    fun value(): T = checkNotNull(result) { "Internetfreigabe widerrufen" }.value

    override fun execute(request: ToolCallRequest): String {
        val call = WebToolRequest.fromTool(request.name, request.arguments)
        val value = session.execute(call) { read(::fetch) }
        session.checkAuthorized()
        completed = Box(value)
        return "gelesen"
    }

    private fun fetch(label: String, url: String): String {
        session.checkActive()
        return guarded.retrieve(ResearchRequest(label.ifBlank { "Abruf" }.take(200), url, maxBytes = MAX_BYTES,
            timeoutMillis = TIMEOUT_MILLIS, maxRedirects = 0)).documents.firstOrNull()?.content
            ?: throw java.io.IOException("leere Antwort")
    }

    companion object {
        const val MAX_BYTES = 256_000
        const val TIMEOUT_MILLIS = 12_000

        fun policy(hosts: Set<String>) = ResearchProviderPolicy(allowedHosts = hosts.map { it.lowercase() }.toSet(),
            totalTimeoutMillis = TIMEOUT_MILLIS, maxBytes = MAX_BYTES, maxRedirects = 0, maxContentCharacters = 100_000)

        fun transport(hosts: Set<String>, accessCheck: () -> Unit): HttpReadOnlyResearchProvider =
            HttpReadOnlyResearchProvider(policy(hosts), accessCheck = accessCheck)
    }
}
