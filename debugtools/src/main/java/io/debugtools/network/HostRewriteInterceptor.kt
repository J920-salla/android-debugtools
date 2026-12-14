package io.debugtools.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.AppPlatform
import io.debugtools.requests.Endpoint
import io.debugtools.requests.ExchangeCapture
import io.debugtools.requests.RequestLog
import io.debugtools.cases.CaseReplay
import io.debugtools.requests.ResponseMock
import io.debugtools.requests.ResponseMockStore
import java.io.IOException

/**
 * Moves a request to the host the tester saved, and gives a Cloudflare Access host its headers.
 *
 * It is each client's first interceptor, so the auth and header interceptors, Chucker, the logger and the
 * HTTP cache key all see the new URL. A client asks for the [targets] it serves, and only a URL that starts
 * with one of their default base URLs moves: two APIs may share a host, and other base
 * URLs a client calls must pass untouched.
 *
 * The CF headers are set before the app's header interceptor runs, which adds a header only when the
 * request does not carry it, so the app's own (possibly empty) values never replace them.
 *
 * A request with a saved mock never leaves the device: the mock is the response. Every exchange is written to
 * the request log, with the headers that really went out (read from the network response's request).
 *
 * A target or endpoint the tester took off the cache gets `Cache-Control: no-cache`, so OkHttp never
 * answers it from the disk cache and always asks the server.
 *
 * The header and endpoint names below come from the app ([ActiveHosts.identity]); a part the app left out
 * changes nothing. A saved version name or build number replaces the build's in the app's version headers (the
 * app's header interceptor adds a header only when it is missing) and in the update check's body; with "force
 * update" on, the update check answers "update required" without asking the server.
 *
 * A saved environment replaces the environment header, and a saved platform replaces the platform headers and
 * the search filter's `android` in the request's query and JSON body, so search shows that platform's products
 * too.
 */
class HostRewriteInterceptor(
    targets: Set<ApiTarget>,
    private val mocks: () -> ResponseMockStore? = { null },
    private val log: () -> RequestLog? = { null },
    /** The build's base URLs, so the log groups requests by endpoint while the tools are switched off too. */
    private val defaults: () -> Map<ApiTarget, String>? = { null },
    /** The use case being shown; its saved responses answer first, with the tools switched on or off. */
    private val replay: () -> CaseReplay? = { null },
    private val activeHosts: () -> ActiveHosts?,
) : Interceptor {

    private val targets = targets.toList()

    override fun intercept(chain: Interceptor.Chain): Response {
        val active = activeHosts()
        val endpoint = endpointOf(chain.request().url, active)
        val request = active?.let { rewrite(chain.request(), it) } ?: chain.request()
        val log = log()
        val startedAt = System.currentTimeMillis()
        val saved = replay()?.answer(request.method, request.url.encodedPath, request.url.encodedQuery) {
            ExchangeCapture.requestBodyText(request)
        }
        if (saved != null) {
            val response = mockResponse(request, ResponseMock(saved.method, saved.path, saved.code, saved.body, saved.contentType))
            log?.add(ExchangeCapture.of(log.nextId(), request, response, startedAt, mocked = true, endpoint = endpoint).copy(replayed = true))
            return response
        }
        val mock = active?.let { forcedUpdate(request, endpoint, it) ?: mocks()?.find(request.method, request.url.encodedPath) }
        if (mock != null) {
            val response = mockResponse(request, mock)
            log?.add(ExchangeCapture.of(log.nextId(), request, response, startedAt, mocked = true, endpoint = endpoint))
            return response
        }
        if (log == null) return chain.proceed(request)
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            log.add(ExchangeCapture.failed(log.nextId(), request, startedAt, e, endpoint))
            throw e
        }
        log.add(ExchangeCapture.of(log.nextId(), request, response, startedAt, endpoint = endpoint))
        return response
    }

    /** The endpoint of a request, read from its URL before the move, so it is the same on every host. */
    private fun endpointOf(url: HttpUrl, active: ActiveHosts?): Endpoint? {
        val defaults = active?.defaults ?: defaults() ?: return null
        val text = url.toString()
        val target = targets
            .filter { target -> defaults[target]?.let(text::startsWith) == true }
            .maxByOrNull { target -> defaults.getValue(target).length } ?: return null
        return Endpoint.of(target, defaults.getValue(target), text)
    }

    private fun forcedUpdate(request: Request, endpoint: Endpoint?, active: ActiveHosts): ResponseMock? {
        val check = active.identity.updateCheck ?: return null
        if (!active.overrides.activeForceUpdate || endpoint?.template?.endsWith(check.endpointSuffix) != true) return null
        return ResponseMock(request.method, request.url.encodedPath, OK, check.forceUpdateBody)
    }

    private fun mockResponse(request: Request, mock: ResponseMock): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(mock.code)
        .message("Mocked by the debug tools")
        .header(MOCK_HEADER, "1")
        .header("Content-Type", mock.contentType)
        .body(mock.body.toResponseBody(mock.contentType.toMediaTypeOrNull()))
        .build()

    fun rewrite(request: Request, active: ActiveHosts): Request {
        val target = targetOf(request.url, active)
        val url = target?.let { movedUrl(request.url, it, active) } ?: request.url
        val addsCfAccess = active.sendsCfAccessTo(url.host)
        val endpoint = target?.let { Endpoint.of(it, active.defaults.getValue(it), request.url.toString()) }
        val skipsCache = target != null && active.overrides.skipsCache(target, endpoint?.key)
        val identity = active.identity
        val sendsVersion = identity.versionHeaders.isNotEmpty() || identity.updateCheck?.versionKey != null
        val version = active.overrides.activeAppVersion?.takeIf { target != null && sendsVersion }
        val build = active.overrides.activeAppBuild?.takeIf { target != null && identity.buildHeaders.isNotEmpty() }
        val environment = active.overrides.activeEnvironment?.takeIf { target != null && identity.environmentHeader != null }
        val platformHeaders = identity.platform
        val platform = active.overrides.activePlatform?.takeIf { target != null && platformHeaders != null }
        val updateCheck = identity.updateCheck
        val unchanged = url == request.url && !addsCfAccess && !skipsCache && version == null && build == null
        if (unchanged && environment == null && platform == null) return request

        val filterKey = platformHeaders?.searchFilterKey
        val finalUrl = if (platform != null && filterKey != null) withPlatformInQuery(url, platform, filterKey) else url
        return request.newBuilder().url(finalUrl).apply {
            environment?.let { header(identity.environmentHeader!!, it.header) }
            if (platform != null && platformHeaders != null) {
                header(platformHeaders.osHeader, platform.os)
                platformHeaders.sourceHeader?.let { header(it, platform.source) }
                filterKey?.let { withPlatformInBody(request, platform, it) }
            }
            if (skipsCache) header(CACHE_CONTROL, NO_CACHE)
            version?.let { value ->
                identity.versionHeaders.forEach { header(it, value) }
                val key = updateCheck?.versionKey
                if (key != null) {
                    if (request.header(key) != null) header(key, value)
                    if (endpoint?.template?.endsWith(updateCheck.endpointSuffix) == true) withVersionInBody(request, key, value)
                }
            }
            build?.let { value -> identity.buildHeaders.forEach { header(it, value) } }
            if (addsCfAccess) {
                if (request.header(CF_ACCESS_CLIENT_ID).isNullOrBlank()) {
                    header(CF_ACCESS_CLIENT_ID, active.cfAccessClientId)
                }
                if (request.header(CF_ACCESS_CLIENT_SECRET).isNullOrBlank()) {
                    header(CF_ACCESS_CLIENT_SECRET, active.cfAccessClientSecret)
                }
            }
        }.build()
    }

    /** The update check sends its version in the body too; the body keeps every other field. */
    private fun Request.Builder.withVersionInBody(request: Request, key: String, version: String) {
        val body = request.body ?: return
        if (body.contentType()?.subtype?.contains("json") != true || body.isOneShot()) return
        val json = runCatching { JSONObject(Buffer().also(body::writeTo).readUtf8()) }.getOrNull() ?: return
        if (!json.has(key)) return
        json.put(key, version)
        method(request.method, json.toString().toRequestBody(body.contentType()))
    }

    /**
     * Rewrites each parameter's value on its own, so a value holding an encoded `&` or `=` keeps its
     * boundaries (the decoded query string as a whole would split there).
     */
    private fun withPlatformInQuery(url: HttpUrl, platform: AppPlatform, filterKey: String): HttpUrl {
        if (url.querySize == 0 || (0 until url.querySize).none { url.queryParameterValue(it)?.contains(filterKey) == true }) return url
        val builder = url.newBuilder().query(null)
        for (i in 0 until url.querySize) {
            val value = url.queryParameterValue(i)
            builder.addQueryParameter(url.queryParameterName(i), value?.let { if (filterKey in it) platformFilter(it, platform, filterKey) else it })
        }
        return builder.build()
    }

    /** Search sends its filters in a JSON body; every other field stays as it was. */
    private fun Request.Builder.withPlatformInBody(request: Request, platform: AppPlatform, filterKey: String) {
        val body = request.body ?: return
        if (body.contentType()?.subtype?.contains("json") != true || body.isOneShot()) return
        val text = Buffer().also(body::writeTo).readUtf8()
        if (filterKey !in text) return
        method(request.method, platformFilter(text, platform, filterKey).toRequestBody(body.contentType()))
    }

    /** The client's target whose default base URL [url] starts with; the longest, as one can prefix another. */
    private fun targetOf(url: HttpUrl, active: ActiveHosts): ApiTarget? {
        val text = url.toString()
        return targets
            .filter { target -> active.defaults[target]?.let(text::startsWith) == true }
            .maxByOrNull { target -> active.defaults.getValue(target).length }
    }

    private fun movedUrl(url: HttpUrl, target: ApiTarget, active: ActiveHosts): HttpUrl? {
        val default = active.defaults[target] ?: return null
        val override = active.overrides.activeUrl(target) ?: return null
        return (override + url.toString().removePrefix(default)).toHttpUrlOrNull()
    }

    companion object {
        /** The prefix of Cloudflare Access's two header names; the values come from the screen or the build. */
        private const val CF_ACCESS_HEADER_PREFIX = "CF-Access-Client-"
        const val CF_ACCESS_CLIENT_ID = CF_ACCESS_HEADER_PREFIX + "Id"
        const val CF_ACCESS_CLIENT_SECRET = CF_ACCESS_HEADER_PREFIX + "Secret"
        const val CACHE_CONTROL = "Cache-Control"
        const val NO_CACHE = "no-cache"
        const val MOCK_HEADER = "X-Debug-Tools-Mock"
        private const val OK = 200

        /** [filterKey] set to Android, in any of the quotings a filter string can come in. */
        fun platformFilter(text: String, platform: AppPlatform, filterKey: String): String =
            Regex("""(${Regex.escape(filterKey)}\\*"?\s*:\s*\\*"?)android\b""").replace(text) { it.groupValues[1] + platform.os }
    }
}
