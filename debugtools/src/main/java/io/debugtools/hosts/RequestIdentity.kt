package io.debugtools.hosts

/**
 * How the app's requests say what they are, so the tools can change it: the backend environment, the platform,
 * the version and build, and the update check. Each part is the app's own header and endpoint names; a part left
 * out hides its option on the screen, as the app's backend would not understand it.
 */
data class RequestIdentity(
    /** The header that names the backend environment (`development`, `production`); null hides the choice. */
    val environmentHeader: String? = null,
    /** The headers and search filter that name the platform; null hides the choice. */
    val platform: PlatformHeaders? = null,
    /** The headers that carry the version name; the tester's version replaces the build's in each. */
    val versionHeaders: List<String> = emptyList(),
    /** The headers that carry the build number. */
    val buildHeaders: List<String> = emptyList(),
    /** The endpoint the app asks whether it must update; null hides "force the update". */
    val updateCheck: UpdateCheck? = null,
) {
    /** True when the tester's version or build reaches any request. */
    val changesVersion: Boolean get() = versionHeaders.isNotEmpty() || buildHeaders.isNotEmpty() || updateCheck != null
}

/** Where a request says which platform it comes from. */
data class PlatformHeaders(
    /** Carries the platform's OS ([AppPlatform.os]). */
    val osHeader: String,
    /** Carries the platform's source ([AppPlatform.source]); null when the app sends none. */
    val sourceHeader: String? = null,
    /**
     * The search filter key whose `android` value becomes the platform's OS, in the query and in a JSON body
     * (a key in the search filter, `visible_on`), so search shows that platform's products; null when there is none.
     */
    val searchFilterKey: String? = null,
) {
    /** What the screen says the choice changes. */
    val names: List<String> get() = listOfNotNull(osHeader, sourceHeader, searchFilterKey)
}

/** The app's update check: the tools can answer it "update required", and give it the tester's version. */
data class UpdateCheck(
    /** The end of the endpoint's path after its API's base URL (`app-version`). */
    val endpointSuffix: String,
    /** The header and JSON body key the check sends the version in; null when it sends it only in [RequestIdentity.versionHeaders]. */
    val versionKey: String? = null,
    /** The check's answer when an update is required; the app's own title and message show. */
    val forceUpdateBody: String,
)
