package io.debugtools.cases

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaseReplayTest {

    private var now = 0L
    private val replay = CaseReplay(clock = { now }, timeoutMs = 1_000)

    private val product = DebugScreen(ScreenKind.PRODUCT, "ProductDetails", "Oud", "myapp://?type=products&id=9&store=4")
    private val home = DebugScreen(ScreenKind.HOME, "Home")

    private val details = CaseResponse("GET", "/store/v1/products/9/details", code = 200, body = """{"name":"Oud"}""")
    private val searchA = CaseResponse("POST", "/1/indexes/*/queries", requestBody = """{"q":"a"}""", code = 200, body = "A")
    private val searchB = CaseResponse("POST", "/1/indexes/*/queries", requestBody = """{"q":"b"}""", code = 200, body = "B")
    private val reviewsPage1 = CaseResponse("GET", "/reviews", query = "page=1", code = 200, body = "1")
    private val reviewsPage2 = CaseResponse("GET", "/reviews", query = "page=2", code = 200, body = "2")
    private val case = SavedCase("c1", "Oud sold out", product, 0, "4.14.0 (205)", listOf(details, searchA, searchB, reviewsPage1, reviewsPage2))

    private fun answer(method: String, path: String, query: String? = null, body: String? = null) =
        replay.answer(method, path, query) { body }

    @Test
    fun `nothing is answered until a case is opened`() {
        assertNull(answer("GET", details.path))
    }

    @Test
    fun `an opened case answers its requests on the way to its screen and on it, then stops on the next screen`() {
        replay.open(case)
        assertEquals(details, answer("GET", details.path))

        replay.onScreen(home)
        assertEquals("another screen on the way does not end it", details, answer("GET", details.path))

        replay.onScreen(product)
        assertEquals(CaseReplay.State.Showing(case), replay.state.value)
        assertEquals(details, answer("GET", details.path))

        replay.onScreen(home)
        assertEquals(CaseReplay.State.Idle, replay.state.value)
        assertNull(answer("GET", details.path))
    }

    @Test
    fun `the same screen about another product is not the case's screen`() {
        replay.open(case)

        replay.onScreen(product.copy(link = "myapp://?type=products&id=10&store=4"))

        assertEquals(CaseReplay.State.Opening(case, 0), replay.state.value)
    }

    @Test
    fun `a case armed by hand answers nothing on the way, waits past the timeout, and starts on its screen`() {
        val myReviews = DebugScreen(ScreenKind.OTHER, "MyReviews")
        val manual = case.copy(screen = myReviews)
        replay.open(manual, manual = true)

        replay.onScreen(home)
        now = 60_000
        assertNull(answer("GET", details.path))
        assertEquals(CaseReplay.State.Opening(manual, 0, manual = true), replay.state.value)

        replay.onScreen(myReviews)
        assertEquals(details, answer("GET", details.path))

        replay.onScreen(home)
        assertNull(answer("GET", details.path))
    }

    @Test
    fun `stop ends an armed case`() {
        replay.open(case)

        replay.stop()

        assertNull(answer("GET", details.path))
    }

    @Test
    fun `a case whose screen never shows ends after the timeout`() {
        replay.open(case)
        now = 1_001

        assertNull(answer("GET", details.path))
        assertEquals(CaseReplay.State.Idle, replay.state.value)
    }

    @Test
    fun `two calls to one path are told apart by their body, then by their query`() {
        replay.open(case)

        assertEquals(searchB, answer("POST", searchA.path, body = """{"q":"b"}"""))
        assertEquals(searchA, answer("POST", searchA.path, body = """{"q":"z"}"""))
        assertEquals(reviewsPage2, answer("GET", "/reviews", query = "page=2"))
        assertNull("a query the case never saw goes to the server", answer("GET", "/reviews", query = "page=3"))
    }

    @Test
    fun `a path the case holds once answers whatever the query`() {
        replay.open(case)

        assertEquals(details, answer("GET", details.path, query = "ts=123"))
        assertNull(answer("GET", "/store/v1/cart"))
    }
}
