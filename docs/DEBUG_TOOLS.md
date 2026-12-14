# Debug tools

Debug builds only.

A tester with one debug build points the app at another backend (a beta, say), sees which
requests the app sends, makes the app get a different response, skips or clears the HTTP cache, and edits the
app's stored values. No new build is needed. Release builds contain none of it.

## Version

The tools carry their own version (`DebugTools.VERSION`), shown beside the title and in the Tool tab, so testers
and developers can tell which tools a build has. It changes with each release of the tools to the testers, not with
each change on the way: every change between two releases ships under the next number.

- a release that adds a tool or an option: the minor number (1.0 → 1.1);
- a release with only fixes or polish: a third number (1.1 → 1.1.1);
- a release that drops or reworks something testers rely on: the major number (1.x → 2.0).

| Version | What changed |
|---|---|
| 2.1.0 | `DebugToolsConfig.theme` is an `AppTheme`, not a composable lambda, so apps built without the Compose compiler can install the tools (2.0.x crashed them at launch) |
| 2.0.3 | Two APIs whose betas share a host prefix are told apart by the pasted path |
| 2.0.2 | Apps on compileSdk 35 or 36 can take it (the AAR asked for 37) |
| 2.0.1 | Built for Java 17, so apps that compile on JDK 17 (with kapt) can take it |
| 2.0 | First public version. Hosts with quick servers, environment and platform; request log and mocks; app events; cache per API and endpoint; app version and force update; storage; the onboarding summary switch; the WebViews' requests and events; a folding JSON viewer; use cases. Each app passes its own APIs, beta host names, header names, Cloudflare domains and file names ("What each app passes") |

## Getting to the tools

- **Over the app's screens**, one of two, picked in the Tool tab (`ToolSettings.entryStyle`, the side handle by default). Both
  open the tools on tap, turn their wrench orange while anything is changed, and show how many changes are on
  (custom hosts + APIs without cache + mocks, `ToolsStatus.changeCount`) in an orange disc, or nothing when none.
  Both use the app's glass look without its blur (peach tint, light rim, soft shadow): they live in their own view
  and cannot sample the app's haze layer.
  - **The strip** (32 dp, rounded at the top) reads **أدوات الاختبار** at the start and the count at the far end,
    before the arrow; nothing sits in the middle, where the system's gesture line is drawn. It sits over the gesture
    area (above the buttons of three-button navigation) and takes its own room as the navigation bar does: the
    app's content gets a bottom inset that ends at the strip's top, so the app's bottom bar and lists end above it.
  - **The side handle** (`DebugToolsHandle`) is a small tab out of the screen's side that takes no room. Drag it
    anywhere: on release it settles on the nearer side at the height it was left, kept across restarts
    (`handle_left`, `handle_y`). The system's back gesture is kept off it (`systemGestureExclusion`) so it can be
    dragged from the edge.

  The overlay view covers the whole screen, but touches outside the strip or the handle pass through to the app.
  The Tool tab can hide both; the strip's inset goes with it.
- **An entry in the app's own screens** (optional): `DebugToolsEntryCard`, for example as the last item of an
  account list, says the same and opens the tools.
- **The launcher**: a second icon (an orange wrench) opens the tools without the app's screens.

The tools open as a sheet that slides up over the current screen; the close button, back or a tap above the sheet
slides it down. The sheet follows the app's language. Its top (header, master switch, tabs) is frosted glass: the
window blurs the screen behind it (Android 12 and up, while the device allows window blur; otherwise the top is
plain white) under the share sheet's see-through gradient, and the tab's content sits on an opaque panel below it.
Scrolling a tab's content up first folds the master switch's card away (`HeaderCollapse`), so the content gets that
room; the switch then sits beside the title. Scrolling back down, the list returns to its top before the card unfolds.
A page inside a tab keeps its back header (and the storage file's search) pinned at the top while its content
scrolls under a light fade. Each tab keeps its scroll
position when you move between tabs, and pages inside a tab (a request, a file, a JSON value) slide in and out in
the reading direction.

## What applies at once and what restarts

The interceptor reads the saved values on every request, so almost everything applies from the next request,
with no restart. Each option carries a badge: **يُطبّق فورًا / Applies now** or **يعيد التشغيل / Restarts the app**.

| Change | Effect |
|---|---|
| A host | Save signs the user out and restarts the app: the old backend's token means nothing to the new one, and singletons (carts, clients, in-memory caches) must start again |
| The master switch | At once, unless it changes the hosts in use (custom hosts saved): then it asks, signs out and restarts. When it turns a saved environment or platform on or off, the cache is emptied too (and the screen rebuilt when the tools close) |
| Cloudflare Access values | At once, on Save |
| No cache for an API or for one endpoint, clear the cache | At once, no Save |
| App version or build | On Save, from the next request; the update check runs at launch, so **Restart to run the update check** |
| Force the update | At once, no Save; seen at the next launch's update check |
| A mock (save, switch off, remove) | From the next request; when the tools close, the app's screen is rebuilt (its ViewModels cleared, the activity recreated) so it asks again and shows the new answer |
| The environment | At once: the cache is emptied and the screen rebuilt when the tools close |
| The platform, a quick server | Asks, then signs out, empties the cache and restarts the app |
| The onboarding summary switch | Written at once, seen at the next sign-in |
| A stored value | Written at once; a value the app reads only at startup needs **Restart the app** (Tool or storage), which keeps the user signed in |
| The strip or the handle, on or off | At once |

The save bar shows only while a host, CF value or app version is unsaved. It says which of the two effects Save has, and
**Undo** drops the draft.

## The tabs

**Master switch** (above the tabs): off, the app runs as a normal build (the build's hosts, the cache, no mocks)
and every value stays saved for later. The tabs are Hosts, Requests, Use cases, Events, Cache, Storage and Tool, each pill
with its icon and a count of what is changed in it. The tools open on the tab they were closed on (`last_tab` in
`<storageName>_settings`), Hosts the first time.

**Hosts**
1. **Top buttons**, one word each with its icon: **Share** (the app's share icon) sends the changed hosts as `key: url` lines, never the CF
   values. **Check** (a check badge, also under each field) sends one `GET` to each host's base URL. **Clear** empties every host, the CF
   values and the app version; the live switches (no cache, force update) stay as they are.
2. **Quick servers**: chips for the servers the app passes in `serverPresets` (**Production**, **Development**)
   and the last three server setups saved (`recent_setups`, named by the last server's first host label). The chip of the servers in use is selected. A tap
   asks, then saves those hosts (a URL equal to the build's own is saved as the default), signs out and restarts.
3. **Environment**: **Development** or **Production** in the app's environment header of every request (debug
   builds send `development`): production shows what the app's users see. Hidden when the app names no header. Applies
   at once and empties the cache.
4. **Platform**: **Android**, **iOS** or **Web**. The interceptor replaces the app's OS and source headers (`mobile`,
   `web` for Web) and the platform value of its search filter (`visible_on:android`), in the query and in a JSON
   body. Hidden when the app names no platform header. A change asks,
   signs out, empties the cache and restarts, so nothing of the old platform stays.
5. **App servers** (the targets with `isServer`) and **Other hosts** (the rest; folded until shown). Under each field:
   - a **paste** icon: reads the clipboard into that field. A beta link (a host prefix the app named, such as
     `api-<hash>`, or a bare hash) gives that field's URL; any other text goes in as typed; a setup another tester
     shared fills every host it names, whichever field it was pasted into.
   - a **check** icon: checks that host alone, and its status.
   - chips: **Default · host** empties the field (the build's host), then the last five hosts saved for that API
     (newest first, kept in `<storageName>_settings`) put one back with a tap.

   WebView hosts do not move. Save refuses a field that is not an http or
   https URL (**One of the links is not a valid URL**) and keeps the draft: the interceptor would drop such a URL
   and send the request to the build's own server.
6. **Beta access**: the Cloudflare Access values ("Cloudflare Access" below).

   | Status | Meaning |
   |---|---|
   | يعمل (code) / Answers (code) | Any answer but an empty 404 |
   | نائم / Asleep | A 404 with an empty body: the beta went to sleep. Wake it from the beta dashboard, check again |
   | محجوب / Blocked | 403, or a redirect to the Cloudflare Access login: the CF values are missing or wrong |
   | لا يستجيب / No answer | DNS, TLS or a timeout |

**Requests**
- **Request log**: the last 150 requests of this run (memory only, gone at the next launch), newest first. Each
  row has an icon for what the request is about (product, store, home, offers, cart, order, search, and so on;
  `RequestKind`, from the path), the endpoint (ids replaced by `{id}`), method, status, time, and tags for
  **mocked** and **mocked next time**. The search field and the filters stay pinned above the list. Requests the
  HTTP cache answered are hidden until **From cache (n)** is on. The list is live: at the top it follows new
  requests; scrolled down it stays put and a pill counts the new ones, and a tap on it goes back to the top.
  Clear empties it.
- **WebView requests**: the app's WebViews log their requests, when the app hands their reports to
  `DebugTools.webViews` (from its `WebViewClient`), in the same list, with the row icon in purple and a **WebView**
  tag; a page itself also gets a **Page** tag. **WebView only (n)** shows just them, and the search finds them by the
  word `webview`. Images, styles, scripts, fonts and media are left out (by extension or `Accept`), so a web
  page does not push the app's own requests out of the log; a page is always logged. A WebView does not hand the app
  its responses; an app can capture them for the page's own calls with a document-start script that wraps `fetch`
  and `XMLHttpRequest` and hands each finished call to `DebugTools.webViews.pageCall` (method, URL, status, response
  headers, body, the time); the entry of that request gets them, or a new entry when the log had none. Any other request (the page itself, frames, assets) has a
  status only when it failed (`onReceivedHttpError`, `onReceivedError`; an asset's failure is logged too), and a page a
  time from its request to `onPageFinished`. Bodies a page cannot read (`no-cors` answers, blobs) stay empty. Mocks never apply to
  them and their page has no **Change response**.
- **A request's page**: URL, headers as they went out (the app's own interceptors included), body; the response's
  status, headers and body. A JSON body opens in the **JSON viewer**: every object and array folds and opens with a
  tap (▾ / ▸), a folded one shows its size (`{ … }  12 keys`), and **Open all** / **Fold all** sit on top. A part
  holding more than 60 values, all levels counted, starts folded, never the root, so a long response opens on its
  outline. The viewer shows 400 lines at most and says how many more there are. A WebView request's page adds a
  **WebView** section: the page the app opened, the page on screen when the request went out (when it differs), the
  kind (the page itself or a call from the page), for a page whether it finished loading and in how long, redirect,
  user tap, and the user agent, each URL with a copy icon. Header values that look secret (`Authorization`, cookies,
  tokens, `CF-Access-Client-*`, API keys) show their first 6 characters until **Show secrets**: screenshots travel.
- **Copy**: the base URL, the request URL or the cURL command, each with its own icon, and a copy icon on the
  request and the response sections. Copied text goes to the clipboard.
- **Share as cURL**: the request as a `curl` command with every header as sent, the token included, and the
  body. It is the tester's own token on their own device; the screen says to share it with the team only.
- **Change response**: writes a mock from the logged response. **Fields** lists every value of the JSON by its
  path (`data.items[0].price`), each with the control its type needs: text, number (refused until it reads as one),
  a true/false switch; null and empty objects or arrays are changed in **JSON**, the raw editor. The status code is
  editable (100 to 599). A request that has a mock opens the mock.
- **Mocked responses**: every saved mock, with a switch (off: the server answers again) and an X to remove it.

**Use cases** (الحالات): freeze a screen with the data it showed, to look at that state again as often as needed,
on another build too. It is for looking at a screen's states: an action on a frozen screen (add to cart, follow a
store) goes to the server, so what follows may not match it, and the tab says so.
The tab has two sections, **Active cases** and **Saved cases**, picked with pills at its top (each with its count),
one shown at a time. While a case is active (showing, or waiting for its screen) a banner above both sections says
**A case is active now** with the case's name, whether it shows or waits, and **Stop**; its card is tinted and
outlined in orange, and the side handle and the strip count it as one change (orange, with the count), as does the
account-list entry (**case on**).
- **Active cases**: every screen the app showed in this run that made requests, newest first, with its icon, kind
  and subject (**Product details · كريم دريمس**, **Search results · عطر**), then its tags on their own line: the time,
  **On screen now** for the one on top, **Opens directly** (green) for a screen with a link or **Open by hand**
(amber) for one without, and its request count. A tap opens
  it: the case's name (the screen's subject at first) and **Save as case** come first, then **Select all** / **Select
  none**, then its own requests (the app's, not the WebViews'), each with a check box: the ones that answered 2xx or
  3xx with a body are picked at first, a request with no text answer cannot be.
- **Saved cases**: the folder row (**Pick a folder**, or **Change folder** beside its name, then **Import cases**
  and **Share all** once there is a folder), then every case in the folder, newest first. A card has the icon, name and screen with a share icon and the
  delete X, then its tags (**Showing now**, **Waiting for the
  screen**, **Opens directly** or **Open by hand**, the build that saved it, its response count), then one button
  across it, with a play icon (**Open**, **Arm**) or a stop icon (**Stop**). **Open** (a
  screen with a link) arms the case and starts the app's main screen from a fresh task with the screen's own deep
  link (the home screen needs none); the tools close. **Arm** (a screen with no link: orders, reviews, a category and
  the rest) arms it and closes the tools with **Open the screen in the app now to see the case**: it waits, answering
  nothing, until the tester opens that screen through the app, then shows it with the saved responses. **Stop** ends a
  case that is showing or waiting. The X deletes the case's file after a confirmation.
- **Share and import**: the share icon sends the case's file (`application/json`, from the folder, with read access
  granted to the app picked) through the system's share sheet, to another tester on any channel. **Share all** writes
  every case of the folder into one file, `<tag>-cases.json` (`{"format": 1, "cases": [...]}`, written over each time
  and never listed as a case), and shares it. **Import cases** opens the system's file picker: one case file, a
  share-all file, or several files at once (a long press on the first one, as the hint under the buttons says). Every
  case found is written to the folder under its own id, so the same case imported twice is one case; files with no
  case are skipped, and a message counts the cases added (**No case in the files you picked** when none).
- **How a case answers**: from **Open** until the case's screen shows, and while it stays on top, a request that
  matches a saved one gets the saved response (logged as mocked), before mocks and with the master switch on or off.
  The match is the same method and path, then the same query and body, then the same query, then the path alone when
  the case holds it once; anything else goes to the server. The first other screen ends the case, so opening the
  same screen the usual way gets the server's answers; a case opened by link whose screen never shows ends after 20
  seconds. A case armed by hand answers only once its screen shows, and waits for it until **Stop**.
- **The folder**: the system's folder picker (`ACTION_OPEN_DOCUMENT_TREE`), no permission in any manifest. The
  grant is persisted and the tree URI kept as `cases_folder`; one file per case, named after the case:
  `<name>.<tag>-case.json`, `<name> 2.<tag>-case.json` (`caseFiles`) when another case has that name (characters a file name
  cannot hold become spaces). A case keeps the file it was found or first written in, so files saved under their id by
  an earlier build keep that name (format 1:
  the screen with its kind, name, subject and link; the build; each response's method, path, query, request body,
  status, content type and body). Android drops the grant on uninstall, the files stay: after a reinstall pick the
  same folder and the cases come back. Files that are not cases are skipped.
- **Screens**: the app reports each screen it shows with `DebugTools.onScreen(DebugScreen(...))`: its kind, name,
  subject and, when the app can open it by a deep link, that link. `DebugToolsConfig.openScreen` opens a case's screen
  with it. A screen with no link is armed and opened by the tester.

**Events**: the analytics events the app sent in this run (the last 300, memory only), newest first, live like the
request log (a pill counts new ones while scrolled down). Each row has an icon from the event's name (the request
log's `RequestKind` words: Product Viewed is a product, Checkout Started a cart, Sign in Started a person), the
time and how many values it has. The search matches the name and any value. An event opens on a **Values / JSON**
selector: Values lists each value by its JSON path (`store.id`) with a copy icon, JSON shows the whole JSON with its
own copy icon, one at a time so each gets the page (the header's copy takes the name and the JSON). The events are the ones the app hands `DebugTools.logEvent`; hide personal details before. The JSON view is the same folding viewer as the requests'.
WebView pages' bridge events (`DebugTools.webViews.event`) are listed too,
with a **WebView** tag and a purple icon; their data is kept as the page sent it when it is a JSON object or list, and
under `data` when not. Their page has a **WebView** section with the page that sent the event. The search also
matches an event's page and the word `webview`. **Clear log** empties it.

**Cache**: **Clear cache** empties the app's OkHttp disk cache (`clearHttpCache`). Then one section per API: a switch sends every request of
that API to the server (`Cache-Control: no-cache`), and under it every endpoint the app called in this run, with
its icon, how many calls and how many the cache answered, and its own switch. An endpoint switched off earlier and
not called yet in this run is listed too. The endpoint counts are kept for the whole run, even after the log is
cleared.

**Storage**
- **App version**: the version and build the app's requests carry (the app's version and build headers, and the update check's version key in header and body;
  `RequestIdentity`). Empty fields mean the
  build's own, shown as placeholders. **Force the update** answers the update check (`RequestIdentity.updateCheck`) with
  `status: urgent`, so the app shows its force-update sheet. The check runs at launch: **Restart to run the update
  check** (no sign-out).
- **Files**: only the app's own SharedPreferences files, named by the app (`DebugToolsConfig.storageFiles`, set in
  `DebugToolsInstaller`), not the libraries'. A file with no keys is not listed. A file opens to its keys, each
  edited in place by its type: a switch for a boolean (written at once), a field for a number or text with a save
  icon once changed (refused until the value fits the type), and a text that holds JSON opens as its fields, like
  the response editor, and is saved back as one string. Values of keys named like a token or secret are hidden until
  edited. Delete a key with its icon, or clear the file after a confirmation.

**Tool**: the side handle or the strip (or neither), **Onboarding summary** (shows it after every sign-in,
whatever the server says: `OnboardingSharedPreferences.FORCE_SHOW_ON_LAUNCH` in the app's default prefs file,
handed over as `DebugToolsConfig.forceOnboarding`; it replaces the switch the account screen had), **Restart the
app** (no sign-out), and what the tools keep.

## Mocks

A mock answers every request with its method and path, whatever the host and the query string, while the master
switch is on and the mock is switched on. The request never leaves the device: the interceptor returns the mock
as the response, with `X-Debug-Tools-Mock: 1` and the saved `Content-Type`. It runs before the HTTP cache, so a
mocked answer is never cached. Mocks survive a restart; they live in their own prefs file.

A mock also answers before the app's own handling of the answer runs: the auth interceptor and the token
refresh never see it. A mocked `401` shows how a screen handles that answer; it does not refresh the token or
sign the user out. This is on purpose, so a tester can mock any status without losing the session.

## Cloudflare Access

Beta hosts may sit behind Cloudflare Access. The tools send `CF-Access-Client-Id` / `-Secret` only to the domains
the app names in `cfAccessHostSuffixes` (none by default), never to production or a third party. Name only domains
your team owns: a shared suffix such as `*.workers.dev` is open to anyone, and a host there would receive the token.

The value used: the one pasted on the screen, else what the app passes in `cfAccessClientId` / `cfAccessClientSecret`.
The library carries no values. Keep them out of your repository (a gitignored properties file or the CI's secrets).

## What is stored where

The files are named after the app's `storageName` (the default is `debug_tools`).

| Prefs file | Holds |
|---|---|
| `<storageName>` | Hosts (`url_<key>`), CF values, `environment`, `platform`, the master switch (`enabled`, written only when off), no-cache APIs (`no_cache_<key>`), no-cache endpoints (`no_cache_endpoints`), `app_version`, `app_build`, `force_update` |
| `<storageName>_mocks` | The mocks, as one JSON array |
| `<storageName>_settings` | The strip or handle on or off (`show_strip`), which of them (`entry_style`), the handle's side and height (`handle_left`, `handle_y`), the recent hosts per API (`recent_<key>`), the last three server setups (`recent_setups`), the tab the tools were closed on (`last_tab`), the use cases' folder (`cases_folder`) |

All three go with the app's data. The request log and the event log are never written to disk. The use cases are
files in the folder the tester picked, outside the app's data, so they stay after an uninstall.

## What each app passes

The library knows no app. The app's debug source set calls `DebugTools.install(context, DebugToolsConfig(...))` once
at startup and adds `DebugTools.interceptor(<its targets>)` first on each OkHttp client.

| `DebugToolsConfig` | What it is | Left out |
|---|---|---|
| `defaults` | The app's APIs (`ApiTarget`) with the build's base URLs, in the screen's order. `ApiTarget.key` is saved: never rename one. `isServer` lists it under Servers and keeps it in a recent setup; `beta` (`BetaHost`) says how its beta builds are named, so a pasted beta URL or hash fills it | Required |
| `identity` | `RequestIdentity`: the environment header, the platform headers and search filter, the version and build headers, the update check | Each part left out changes nothing and its option is hidden |
| `cfAccessClientId` / `cfAccessClientSecret` | The build's Cloudflare Access values | The tester pastes them |
| `cfAccessHostSuffixes` | Domains behind Cloudflare Access | None |
| `storageName`, `caseFiles` | Names of the prefs files and case files; never change an app's once testers used it | `debug_tools`, `debug` |
| `serverPresets` | The flavors' servers, one tap away | No quick servers |
| `theme` (`AppTheme`) | The app's theme around the tools' screen | A plain Material theme |
| `onSessionReset`, `clearHttpCache`, `localizeContext`, `appVersion`, `appBuild`, `storageFiles`, `openScreen`, `forceOnboarding` | The app's own hooks and values | That feature does nothing or is hidden |

An example: a shop app with two servers, `store` (betas at `api-<hash>.beta.example.com/store/v1/` and
`web-<hash>.beta.example.com/api/v1/`) and `content` (`gist-<hash>.beta.example.com/`), and a search proxy:

```kotlin
val store = ApiTarget(
    key = "store", label = "Store API", isServer = true,
    beta = BetaHost(
        domain = "beta.example.com",
        prefixes = linkedMapOf("api-" to "store/v1/", "web-" to "api/v1/"),
        pathSegment = "store", versioned = true,
    ),
)
val content = ApiTarget(
    key = "content", label = "Content API", isServer = true,
    beta = BetaHost(domain = "beta.example.com", prefixes = mapOf("gist-" to ""), pathSegment = "content"),
)
val search = ApiTarget(key = "search", label = "Search proxy")

DebugTools.install(
    context,
    DebugToolsConfig(
        defaults = mapOf(store to BuildConfig.STORE_URL, content to BuildConfig.CONTENT_URL, search to BuildConfig.SEARCH_URL),
        identity = RequestIdentity(
            environmentHeader = "X-Environment",
            platform = PlatformHeaders(osHeader = "X-App-OS", sourceHeader = "X-Source", searchFilterKey = "visible_on"),
            versionHeaders = listOf("X-App-Version"),
            buildHeaders = listOf("X-App-Build"),
            updateCheck = UpdateCheck(endpointSuffix = "app-version", versionKey = "App-Version", forceUpdateBody = "{...}"),
        ),
        cfAccessHostSuffixes = listOf(".beta.example.com"),
        storageName = "shop_debug_tools",
        caseFiles = CaseFileNames("shop"),
    ),
)
```

## How it is built

- `debugtools/` (`io.debugtools`), taken by each app with `debugImplementation` only. It knows no app: everything
  app-specific comes in `DebugToolsConfig`.
  - `hosts/`: `ApiTarget` and `BetaHost` (the app's APIs), `RequestIdentity` (its header and endpoint names),
    `AppIdentity` (`ApiEnvironment`, `AppPlatform`), `ServerPreset`, `HostOverrides`, `BetaUrlParser`, `SetupText`,
    `HostOverrideStore`, `CfAccessHosts`.
  - `network/`: `HostRewriteInterceptor` (rewrite, CF headers, no-cache per API or endpoint, app version headers,
    force update, mocks, log), `HostHealthCheck`, `ActiveHosts`.
  - `requests/`: `Endpoint` and `RequestKind` (a request's endpoint and its icon), `RequestLog` (with per-endpoint
    counts), `LoggedExchange`, `ExchangeCapture` (reads bodies with `peekBody`, up to 512 KB, never consuming them),
    `ResponseMock` / `ResponseMockStore`, `Curl`, `JsonTree` (the editor's model; keeps the fields' order),
    `JsonOutline` (the viewer's lines, what starts folded), `WebViewRecorder` (turns the WebViews' reports into log
    entries and events; matches a page's load or failure to its request by WebView, method and URL).
  - `cases/`: `DebugScreen` and `ScreenLog` (the screens of the run; `RequestLog` stamps each request with the
    visit on top), `SavedCase` and `CaseResponse` (the case file), `CaseStore` and `TreeCaseFiles` (the folder),
    `CaseReplay` (the opened case: opening, showing, idle; which saved response answers a request).
  - `events/`: `EventLog` and `LoggedEvent` (name, time, properties JSON), filled by `DebugTools.logEvent`.
  - `storage/`: `PrefsFiles` (lists `shared_prefs/*.xml`, edits with `commit()`).
  - `ui/`: `DebugToolsActivity` (translucent; the sheet slides in Compose), `DebugToolsScreen` and a file per tab,
    `DebugUi.kt` (the sheet's design), `CasesTab`, five ViewModels (`DebugToolsViewModel`, `CasesViewModel`,
    `RequestsViewModel`, `EventsViewModel`, `StorageViewModel`), `JsonViewer`, `DebugToolsEntryCard`,
    `DebugToolsStrip`, `DebugToolsHandle`, `ToolsStatus`, `AppScreenReload` (a mock change marks the screen stale;
    when the app's activity resumes, its `viewModelStore` is cleared and it is recreated).
  - `DebugTools`: `install(context, config)` and `interceptor(vararg targets)`. `install` also registers the strip
    (activity lifecycle callbacks that add a `ComposeView` to each `ComponentActivity`'s content, and a window
    insets listener on that content that hands the app's views the bottom inset plus the strip's height).

## Rules a change must keep

- Nothing of the tools may reach a release build: apps take them with `debugImplementation` only.
- The rewrite is the first interceptor of each client. Then the header, auth and logging interceptors and the HTTP
  cache key all see the real host, so a beta answer is never served from production's cache entry or the other way
  round, and a mock is never cached.
- A client rewrites only the URLs that start with its own targets' default base URLs: two APIs may share a host, so
  matching by host would move the wrong requests.
- The CF headers are set before the app's own header interceptors, so an app that adds a header only when the request
  has none never replaces them.
- The session reset (`onSessionReset`) runs before the new hosts are saved: the interceptor reads the hosts on the
  next request, so the old session's token must be gone first.
- Only a change of the hosts in use restarts the app. Anything the interceptor reads per request applies without
  one; do not add a restart for it.
- The log keeps headers in memory, tokens included, and the screen masks them by default. Never write the log to
  disk or to logcat.
- A case answers only from **Open** to the first other screen. Do not let it outlive its screen: the same screen opened
  the usual way must get the server's answers.
- The library names no app, domain or header of its own: anything app-specific is a `DebugToolsConfig` value.
- Counters use Western digits in Arabic too (numbers go into the strings as text).
- Raise `VERSION_NAME` and add a row to the version table above when the tools are released, not with each change.

## Tests

`./gradlew :debugtools:testDebugUnitTest`: parser, overrides, store, interceptor (rewrite, CF, no-cache, mocks,
log), health check, request capture and cURL, the event log, the WebView recorder, the JSON editor model and the
viewer's outline, the use cases (screens and visits, the case file and folder, the replay and the interceptor
answering from it), prefs files, the five ViewModels, and Robolectric UI tests of the sheet, the tabs, the entry card
and the JSON viewer.
