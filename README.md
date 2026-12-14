# Android debug tools

In-app testing tools for Android debug builds: point the app at other servers (a beta build, say) and check them,
see every request and change its response, skip or clear the HTTP cache, look at the analytics events, freeze a
screen with its responses as a use case, and edit the app's stored values. No new build is needed, and release
builds contain none of it.

The tools are one library that knows no app: each app passes its own APIs, header names and hooks. What each tab
does and how it is built: [docs/DEBUG_TOOLS.md](docs/DEBUG_TOOLS.md).

## Add it to an app

1. Add JitPack to the app's repositories (`settings.gradle`):

   ```groovy
   dependencyResolutionManagement {
       repositories {
           maven { url "https://jitpack.io" }
       }
   }
   ```

2. Take the library in debug builds only:

   ```groovy
   debugImplementation "com.github.J920-salla:android-debugtools:v<version>"
   ```

3. From the app's debug source set, install the tools once at startup and put their interceptor first on each
   OkHttp client. The app brings its own OkHttp (5.x). Everything app-specific is passed here; the library carries
   no app's names and no secrets. What each field does: [docs/DEBUG_TOOLS.md](docs/DEBUG_TOOLS.md#what-each-app-passes).

   ```kotlin
   val store = ApiTarget(
       key = "store", label = "Store API", isServer = true,
       beta = BetaHost(domain = "beta.example.com", prefixes = mapOf("api-" to "store/v1/"), pathSegment = "store", versioned = true),
   )

   DebugTools.install(
       context,
       DebugToolsConfig(
           defaults = mapOf(store to BuildConfig.BASE_URL),
           identity = RequestIdentity(versionHeaders = listOf("X-App-Version")),
           cfAccessClientId = BuildConfig.CF_ACCESS_CLIENT_ID,
           cfAccessClientSecret = BuildConfig.CF_ACCESS_CLIENT_SECRET,
           cfAccessHostSuffixes = listOf(".beta.example.com"),
           storageName = "myapp_debug_tools",
           onSessionReset = { /* sign out */ },
       ),
   )
   okHttpBuilder.addInterceptor(DebugTools.interceptor(store))
   ```

## Work on the tools inside an app

To change the tools and try them in an app before a release, build the app against a local checkout: add
`includeBuild("../android-debugtools")` to the app's `settings.gradle`, with a dependency substitution of the JitPack
coordinates by the `:debugtools` project.

## Release

1. Set `VERSION_NAME` in `gradle.properties` (it is also the version the tools' screen shows) and add the
   release to the version list in `docs/DEBUG_TOOLS.md`.
2. Tag it: `git tag v<VERSION_NAME> && git push origin v<VERSION_NAME>`. JitPack builds the tag the first time an
   app asks for it (`jitpack.yml`).
3. Bump the version in each app.

## Build

`./gradlew :debugtools:testDebugUnitTest :debugtools:detekt :debugtools:assembleRelease` (JDK 21).

## License

MIT, see [LICENSE](LICENSE).
