package com.mobulum.evchargers

import com.mobulum.evchargers.data.LiveStatusClient
import com.mobulum.evchargers.model.AvailabilityStatus
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LiveStatusClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun parsesLivePlResponseAndCachesSubsequentCalls() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "country": "pl",
                      "live": true,
                      "cached_at": "2026-12-31T12:00:00Z",
                      "statuses": {
                        "5001": { "status": "AVAILABLE", "price": "2.49 PLN/kWh" },
                        "5002": { "status": "OCCUPIED" }
                      }
                    }
                    """.trimIndent(),
                ),
        )

        var now = 1_000L
        val client = LiveStatusClient(
            baseUrl = server.url("/").toString(),
            cacheTtlMs = 60_000L,
            clockMs = { now },
        )

        val first = client.fetchStatuses("pl", listOf(5001L, 5002L))
        assertEquals(AvailabilityStatus.AVAILABLE, first[5001L]?.status)
        assertEquals("2.49 PLN/kWh", first[5001L]?.price)
        assertEquals(AvailabilityStatus.OCCUPIED, first[5002L]?.status)
        assertEquals(1, server.requestCount)

        // Within TTL — served strictly from cache
        now += 15_000L
        val second = client.fetchStatuses("pl", listOf(5001L, 5002L))
        assertEquals(2, second.size)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun gracefullyHandlesNonLiveAndHttpErrors() = runTest {
        val client = LiveStatusClient(baseUrl = server.url("/").toString())

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"country":"de","live":false,"cached_at":"2026-12-31T12:00:00Z","statuses":{}}"""),
        )
        assertTrue(client.fetchStatuses("de", listOf(1L)).isEmpty())

        server.enqueue(MockResponse().setResponseCode(502))
        assertTrue(client.fetchStatuses("pl", listOf(99L)).isEmpty())
    }
}
