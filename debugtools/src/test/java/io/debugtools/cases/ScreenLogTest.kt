package io.debugtools.cases

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import io.debugtools.requests.LoggedExchange
import io.debugtools.requests.RequestLog

class ScreenLogTest {

    private val home = DebugScreen(ScreenKind.HOME, "Home")
    private val product = DebugScreen(ScreenKind.PRODUCT, "ProductDetails", "9", "myapp://?type=products&id=9")

    @Test
    fun `each screen that comes on top is a visit, newest first, and a repeat of the top one is not`() {
        val log = ScreenLog()

        log.onScreen(home)
        log.onScreen(home)
        log.onScreen(product)
        log.onScreen(home)

        assertEquals(listOf(home, product, home), log.visits.value.map { it.screen })
        assertEquals(home, log.current?.screen)
    }

    @Test
    fun `a request is stamped with the visit on top when it is logged`() {
        val screens = ScreenLog()
        val requests = RequestLog(visit = { screens.current?.id })
        fun request(id: Long) = LoggedExchange(id, 0, "GET", "https://a/x", "/x", emptyList(), null, code = 200)

        requests.add(request(1))
        screens.onScreen(product)
        requests.add(request(2))

        assertEquals(listOf(screens.current?.id, null), requests.entries.value.map { it.visitId })
    }

    @Test
    fun `a screen opens again from its link, or as the home screen, and matches the same subject only`() {
        assertTrue(product.canOpen)
        assertTrue(home.canOpen)
        assertFalse(DebugScreen(ScreenKind.OTHER, "MyReviews").canOpen)
        assertTrue(product.sameAs(product.copy(detail = "Oud")))
        assertFalse(product.sameAs(product.copy(link = "myapp://?type=products&id=10")))
        assertTrue(DebugScreen(ScreenKind.OTHER, "MyReviews").sameAs(DebugScreen(ScreenKind.OTHER, "MyReviews")))
    }
}
