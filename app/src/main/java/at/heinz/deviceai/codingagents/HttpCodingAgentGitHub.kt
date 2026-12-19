package at.heinz.deviceai.codingagents

import at.heinz.deviceai.localmodel.OwnerSecret
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The few read-only questions the app itself asks GitHub's REST API with the owner's token: the default branch for
 * the confirmation, and after a run what really exists (branch, pull request, difference, base branch). The token
 * goes only to [baseUrl] in the `Authorization` header; redirects are not followed, so it never reaches another
 * host. Failures are codes of [CodingAgentFailure]; no response text and no header leaves this class.
 *
 * [baseUrl] is api.github.com in production and a local fake endpoint in the JVM tests.
 */
class HttpCodingAgentGitHub(
    private val baseUrl: String = "https://api.github.com",
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 20_000
) : CodingAgentGitHub {
    private class Response(val status: Int, val bytes: ByteArray, val cut: Boolean, val rateLimited: Boolean) {
        val body: String get() = String(bytes, Charsets.UTF_8)
    }

    override fun repository(repository: String, token: OwnerSecret): CodingAgentGitHub.Repository {
        val json = objectOf(expect(get("/repos/${path(repository)}", token)))
        val branch = json.optString("default_branch").takeIf { it.isNotEmpty() } ?: throw CodingAgentException(CodingAgentFailure.GITHUB_UNEXPECTED)
        // „permissions“ is the account's right on the repository; what the token itself may write shows at the push.
        return CodingAgentGitHub.Repository(branch, json.optJSONObject("permissions")?.optBoolean("push", true) ?: true,
            json.optBoolean("archived", false))
    }

    override fun branchHead(repository: String, branch: String, token: OwnerSecret): String? {
        val response = get("/repos/${path(repository)}/git/ref/heads/${path(branch)}", token)
        if (response.status == 404) return null
        return objectOf(expect(response)).optJSONObject("object")?.optString("sha")?.takeIf { it.isNotEmpty() }
            ?: throw CodingAgentException(CodingAgentFailure.GITHUB_UNEXPECTED)
    }

    override fun pullRequest(repository: String, headBranch: String, token: OwnerSecret): CodingAgentGitHub.PullRequest? {
        val head = URLEncoder.encode(repository.substringBefore('/') + ":" + headBranch, "UTF-8")
        val body = expect(get("/repos/${path(repository)}/pulls?state=all&per_page=5&head=$head", token))
        val pulls = runCatching { JSONArray(body) }.getOrNull() ?: throw CodingAgentException(CodingAgentFailure.GITHUB_UNEXPECTED)
        val pull = pulls.optJSONObject(0) ?: return null
        return CodingAgentGitHub.PullRequest(pull.optInt("number"), pull.optString("html_url"), pull.optBoolean("draft", false),
            pull.optString("state"), !pull.isNull("merged_at") && pull.optString("merged_at").isNotEmpty())
    }

    override fun compare(repository: String, baseSha: String, headSha: String, token: OwnerSecret): CodingAgentGitHub.Comparison {
        val json = objectOf(expect(get("/repos/${path(repository)}/compare/${path(baseSha)}...${path(headSha)}?per_page=1", token)))
        return CodingAgentGitHub.Comparison(json.optInt("ahead_by"), json.optJSONArray("files")?.length() ?: 0)
    }

    /**
     * „Get a tree“ with `recursive=1` for the commit: only files (`blob`), in GitHub's order. GitHub itself cuts very
     * large trees and says so (`truncated`); a list longer than [MAX_TREE_BYTES] is not read at all (null).
     */
    override fun tree(repository: String, sha: String, token: OwnerSecret): CodingAgentRepositoryFiles? {
        val response = get("/repos/${path(repository)}/git/trees/${path(sha)}?recursive=1", token, maxBytes = MAX_TREE_BYTES)
        if (response.cut) return null
        val json = objectOf(expect(response))
        val entries = json.optJSONArray("tree") ?: throw CodingAgentException(CodingAgentFailure.GITHUB_UNEXPECTED)
        val paths = ArrayList<String>(entries.length())
        for (index in 0 until entries.length()) {
            val entry = entries.optJSONObject(index) ?: continue
            if (entry.optString("type") == "blob") entry.optString("path").takeIf { it.isNotEmpty() }?.let(paths::add)
        }
        return CodingAgentRepositoryFiles(paths, complete = !json.optBoolean("truncated", false))
    }

    /** „Get repository content“ as raw text (`application/vnd.github.raw+json`), read only up to [maxBytes]. */
    override fun fileHead(repository: String, sha: String, path: String, token: OwnerSecret, maxBytes: Int): String? {
        require(maxBytes in 1..MAX_BODY_BYTES)
        val response = get("/repos/${path(repository)}/contents/${path(path)}?ref=${path(sha)}", token,
            accept = "application/vnd.github.raw+json", maxBytes = maxBytes)
        if (response.status == 404) return null
        expect(response)
        val bytes = response.bytes
        // A file longer than the limit ends after its last whole line, so no character and no line is cut in half.
        val end = if (response.cut) bytes.lastIndexOf('\n'.code.toByte()).let { if (it < 0) 0 else it + 1 } else bytes.size
        return String(bytes, 0, end, Charsets.UTF_8)
    }

    private fun path(value: String): String = value.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun objectOf(body: String): JSONObject =
        runCatching { JSONObject(body) }.getOrNull() ?: throw CodingAgentException(CodingAgentFailure.GITHUB_UNEXPECTED)

    private fun expect(response: Response): String {
        if (response.status == 200) return response.body
        throw CodingAgentException(when {
            response.status == 401 -> CodingAgentFailure.GITHUB_TOKEN_REJECTED
            response.status == 429 || (response.status == 403 && response.rateLimited) -> CodingAgentFailure.GITHUB_RATE_LIMITED
            response.status == 403 -> CodingAgentFailure.GITHUB_FORBIDDEN
            response.status == 404 -> CodingAgentFailure.GITHUB_NOT_FOUND
            response.status in setOf(301, 302, 307, 308) -> CodingAgentFailure.GITHUB_MOVED
            response.status in 500..599 -> CodingAgentFailure.GITHUB_UNAVAILABLE
            else -> CodingAgentFailure.GITHUB_UNEXPECTED
        })
    }

    private fun get(pathAndQuery: String, token: OwnerSecret, accept: String = "application/vnd.github+json",
                    maxBytes: Int = MAX_BODY_BYTES): Response {
        val connection = try {
            URL(baseUrl + pathAndQuery).openConnection() as HttpURLConnection
        } catch (failure: Exception) {
            throw CodingAgentException(CodingAgentFailure.GITHUB_OFFLINE, failure)
        }
        try {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.useCaches = false
            connection.setRequestProperty("Authorization", "Bearer " + token.reveal())
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("User-Agent", "continuum-lokal-coding-agents")
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            var cut = false
            val bytes = stream?.use { input ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(8_192)
                while (true) {
                    val count = input.read(chunk, 0, minOf(chunk.size, maxBytes + 1 - buffer.size()))
                    if (count < 0) break
                    buffer.write(chunk, 0, count)
                    // One byte beyond the limit shows that more would follow; it is not kept.
                    if (buffer.size() > maxBytes) { cut = true; break }
                }
                buffer.toByteArray().let { if (cut) it.copyOf(maxBytes) else it }
            } ?: ByteArray(0)
            return Response(status, bytes, cut, connection.getHeaderField("x-ratelimit-remaining") == "0" ||
                connection.getHeaderField("retry-after") != null)
        } catch (failure: IOException) {
            throw CodingAgentException(CodingAgentFailure.GITHUB_OFFLINE, failure)
        } finally {
            connection.disconnect()
        }
    }

    override fun toString(): String = "HttpCodingAgentGitHub(credentials=redacted)"

    private companion object {
        const val MAX_BODY_BYTES = 2_000_000
        /** GitHub's own limit for one tree answer is 7 MB; a longer list is not read. */
        const val MAX_TREE_BYTES = 8_000_000
    }
}
