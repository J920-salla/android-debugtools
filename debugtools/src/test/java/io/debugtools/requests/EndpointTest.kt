package io.debugtools.requests

import io.debugtools.TestTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import io.debugtools.hosts.ApiTarget

class EndpointTest {

    @Test
    fun `ids and hashes become one placeholder and the query goes`() {
        assertEquals("v2/products/{id}/reviews", Endpoint.template("v2/products/123/reviews?page=2"))
        assertEquals("orders/{id}", Endpoint.template("/orders/0b1c2d3e4f5a6b7c8d9e/"))
        assertEquals("v2/home", Endpoint.template("v2/home"))
        assertEquals("/", Endpoint.template(""))
    }

    @Test
    fun `a word with no digit is never taken for an id`() {
        assertEquals("v1/recommendations-for-customers", Endpoint.template("v1/recommendations-for-customers"))
    }

    @Test
    fun `an endpoint is read only under its API's base and survives its key`() {
        val endpoint = Endpoint.of(TestTargets.CONTENT, "https://api.example.com/content/", "https://api.example.com/content/v2/stores/9")

        assertEquals(Endpoint(TestTargets.CONTENT, "v2/stores/{id}"), endpoint)
        assertEquals(endpoint, Endpoint.fromKey(endpoint!!.key, TestTargets.ALL))
        assertNull(Endpoint.of(TestTargets.STORE, "https://api.example.com/store/v1/", "https://api.example.com/content/v2/home"))
    }

    @Test
    fun `the kind follows the path's words, the more specific first`() {
        assertEquals(RequestKind.CART, RequestKind.of("cart/{id}/products"))
        assertEquals(RequestKind.ORDER, RequestKind.of("v1/orders/{id}"))
        assertEquals(RequestKind.PRODUCT, RequestKind.of("v2/products/{id}"))
        assertEquals(RequestKind.HOME, RequestKind.of("v2/home"))
        assertEquals(RequestKind.OFFER, RequestKind.of("v2/offers"))
        assertEquals(RequestKind.SEARCH, RequestKind.of("1/indexes/*/queries"))
        assertEquals(RequestKind.SETTINGS, RequestKind.of("v1/app-version"))
        assertEquals(RequestKind.OTHER, RequestKind.of("v1/ping"))
    }
}
