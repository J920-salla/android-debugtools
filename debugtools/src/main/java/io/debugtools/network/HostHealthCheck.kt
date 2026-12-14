package io.debugtools.network

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What one request to a base URL says about its server. */
sealed interface HostStatus {
    /** It answered with anything but the sleeping-beta 404. */
    data class Answers(val code: Int) : HostStatus

    /** A 404 with an empty body: how a beta that went to sleep answers every path. */
    data object Asleep : HostStatus

    /** Cloudflare Access stopped the request: a 403, or a redirect to its login page. */
    data object Blocked : HostStatus

    /** No answer at all: DNS, TLS or a timeout. */
    data class Unreachable(val reason: String) : HostStatus
}

/**
 * One `GET` on a base URL, with the Cloudflare Access headers for a CF host. Its own client without the
 * app's interceptors or cache, and it does not follow redirects, so a CF login page shows as [HostStatus.Blocked].
 */
class HostHealthCheck(
    private val client: OkHttpClient = defaultClient(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun check(baseUrl: String, active: ActiveHosts): HostStatus = withContext(dispatcher) {
        val request = try {
            Request.Builder().url(baseUrl).get().build()
        } catch (e: IllegalArgumentException) {
            return@withContext HostStatus.Unreachable(e.message ?: "bad url")
        }
        val withHeaders = if (active.sendsCfAccessTo(request.url.host)) {
            request.newBuilder()
                .header(HostRewriteInterceptor.CF_ACCESS_CLIENT_ID, active.cfAccessClientId)
                .header(HostRewriteInterceptor.CF_ACCESS_CLIENT_SECRET, active.cfAccessClientSecret)
                .build()
        } else {
            request
        }
        try {
            client.newCall(withHeaders).execute().use { response ->
                val location = response.header("Location").orEmpty()
                when {
                    response.code == HTTP_FORBIDDEN || CF_LOGIN_HOST in location -> HostStatus.Blocked
                    response.code == HTTP_NOT_FOUND && response.body.bytes().isEmpty() -> HostStatus.Asleep
                    else -> HostStatus.Answers(response.code)
                }
            }
        } catch (e: IOException) {
            HostStatus.Unreachable(e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val CF_LOGIN_HOST = "cloudflareaccess.com"
        private const val TIMEOUT_SECONDS = 10L

        private fun defaultClient() = OkHttpClient.Builder()
            .followRedirects(false)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
