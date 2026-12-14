package io.debugtools.cases

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/** What kind of screen the app shows, for the use cases' titles and icons. */
enum class ScreenKind { HOME, PRODUCT, STORE, SEARCH, OFFERS, COUPONS, CATEGORIES, CATEGORY, CARTS, ORDERS, WALLET, OTHER }

/**
 * A screen of the app as the use cases see it: its kind, what it is about, and the app's own deep
 * link that opens it again. The app's debug source set builds it from the navigation entry on top.
 */
data class DebugScreen(
    val kind: ScreenKind,
    /** The navigation destination's name (`ProductDetails`), shown for a screen of no known kind. */
    val name: String,
    /** What the screen is about, as the tester reads it: a product's or store's name or id, a search's words. */
    val detail: String? = null,
    /**
     * The link that opens this screen through the app's own deep-link handling (`myapp://product?id=…`);
     * null for the home screen (a fresh start lands there) and for screens that have no link.
     */
    val link: String? = null,
) {
    /** A use case can open this screen again: it has a link, or it is the home screen. */
    val canOpen: Boolean get() = link != null || kind == ScreenKind.HOME

    /** The same screen about the same thing: what a use case waits for after it opened its link. */
    fun sameAs(other: DebugScreen): Boolean =
        kind == other.kind && if (kind == ScreenKind.OTHER) name == other.name else link == other.link
}

/** One time a screen came on top, and the requests made while it was there belong to it. */
data class ScreenVisit(val id: Long, val screen: DebugScreen, val startedAt: Long)

/**
 * The screens the app showed in this run, newest first, and the one on top. Memory only. The app reports a
 * screen each time a navigator's destination changes; the same screen reported twice in a row is one visit.
 */
class ScreenLog(private val capacity: Int = DEFAULT_CAPACITY, private val clock: () -> Long = System::currentTimeMillis) {

    private val ids = AtomicLong()
    private val _visits = MutableStateFlow<List<ScreenVisit>>(emptyList())
    val visits: StateFlow<List<ScreenVisit>> = _visits.asStateFlow()

    val current: ScreenVisit? get() = _visits.value.firstOrNull()

    fun onScreen(screen: DebugScreen) {
        _visits.update { visits ->
            if (visits.firstOrNull()?.screen == screen) visits
            else (listOf(ScreenVisit(ids.incrementAndGet(), screen, clock())) + visits).take(capacity)
        }
    }

    fun clear() {
        _visits.value = emptyList()
    }

    companion object {
        const val DEFAULT_CAPACITY = 40
    }
}
