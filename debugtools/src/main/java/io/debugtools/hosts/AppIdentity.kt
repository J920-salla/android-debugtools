package io.debugtools.hosts

/**
 * The environment header the app's requests carry ([RequestIdentity.environmentHeader]): what the backend treats them as. Debug builds send
 * `development`; `production` shows what the app's users see.
 */
enum class ApiEnvironment(val key: String, val header: String) {
    DEVELOPMENT("development", "development"),
    PRODUCTION("production", "production"),
    ;

    companion object {
        /** What the build sends: the tools exist only in debug builds, which send `development`. */
        val BUILD = DEVELOPMENT

        fun of(key: String?): ApiEnvironment? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The platform the app tells the server it is: its platform headers and search filter ([RequestIdentity.platform]).
 * Another platform shows what its users see.
 */
enum class AppPlatform(val key: String, val os: String, val source: String, val label: String) {
    ANDROID("android", "android", "mobile", "Android"),
    IOS("ios", "ios", "mobile", "iOS"),
    WEB("web", "web", "web", "Web"),
    ;

    companion object {
        val BUILD = ANDROID

        fun of(key: String?): AppPlatform? = entries.firstOrNull { it.key == key }
    }
}
