package io.debugtools.events

import org.junit.Assert.assertEquals
import org.junit.Test
import io.debugtools.requests.RequestKind

class EventLogTest {

    @Test
    fun `events come newest first, up to the log's size`() {
        val log = EventLog(capacity = 2, clock = { 1_000L })

        log.add("Product Viewed", """{"product_id":"1"}""")
        log.add("Cart Viewed", "{}")
        log.add("Checkout Started", "{}")

        assertEquals(listOf("Checkout Started", "Cart Viewed"), log.entries.value.map { it.name })
        assertEquals(1_000L, log.entries.value.first().timeMillis)
    }

    @Test
    fun `an event's icon comes from its name`() {
        assertEquals(RequestKind.PRODUCT, LoggedEvent(1, "Product Viewed", 0, "{}").kind)
        assertEquals(RequestKind.CART, LoggedEvent(2, "Checkout Started", 0, "{}").kind)
        assertEquals(RequestKind.USER, LoggedEvent(3, "Sign in Started", 0, "{}").kind)
    }

    @Test
    fun `clear empties the log`() {
        val log = EventLog()
        log.add("Cart Viewed", "{}")

        log.clear()

        assertEquals(emptyList<LoggedEvent>(), log.entries.value)
    }
}
