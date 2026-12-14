package io.debugtools.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import io.debugtools.events.EventLog
import io.debugtools.events.EventSource

@OptIn(ExperimentalCoroutinesApi::class)
class EventsViewModelTest {

    private val log = EventLog()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `new events show at once, and the search matches names and values`() {
        val vm = EventsViewModel(log)
        log.add("Product Viewed", """{"product_id":"981"}""")
        log.add("Cart Viewed", """{"cart_id":"5"}""")

        assertEquals(2, vm.state.value.entries.size)
        vm.doIntent(EventsIntent.Search("981"))
        assertEquals(listOf("Product Viewed"), vm.state.value.shownEntries.map { it.name })
        vm.doIntent(EventsIntent.Search("cart"))
        assertEquals(listOf("Cart Viewed"), vm.state.value.shownEntries.map { it.name })
    }

    @Test
    fun `an event opens and closes, and clearing the log closes it`() {
        log.add("Cart Viewed", "{}")
        val vm = EventsViewModel(log)
        val id = log.entries.value.first().id

        vm.doIntent(EventsIntent.Select(id))
        assertEquals("Cart Viewed", vm.state.value.selected?.name)
        vm.doIntent(EventsIntent.ClearLog)

        assertNull(vm.state.value.selected)
        assertEquals(0, vm.state.value.entries.size)
    }

    @Test
    fun `a WebView page's event is found by its page, or by the word webview`() {
        val vm = EventsViewModel(log)
        log.add("Cart Viewed", "{}")
        log.add("checkout_step", """{"step":"payment"}""", EventSource.WEBVIEW, "https://checkout.example.com/c/abc")

        vm.doIntent(EventsIntent.Search("checkout.example"))
        assertEquals(listOf("checkout_step"), vm.state.value.shownEntries.map { it.name })
        vm.doIntent(EventsIntent.Search("WebView"))
        assertEquals(listOf("checkout_step"), vm.state.value.shownEntries.map { it.name })
    }
}
