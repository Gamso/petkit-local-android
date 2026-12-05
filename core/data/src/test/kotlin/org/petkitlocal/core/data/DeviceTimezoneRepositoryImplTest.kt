package org.petkitlocal.core.data

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.model.DeviceTimezone
import org.petkitlocal.core.domain.model.TimezoneSource
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.network.PetkitApi
import org.petkitlocal.core.network.PetkitHttpClient

/** Integration: the time zone repository with the real Retrofit service against a scripted server. */
class DeviceTimezoneRepositoryImplTest {
    private val server = MockWebServer()
    private val routes = ConcurrentHashMap<String, Pair<Int, String>>()
    private val requests = CopyOnWriteArrayList<Pair<String, String>>()
    private lateinit var api: PetkitApi
    private lateinit var repository: DeviceTimezoneRepositoryImpl
    private val store = DeviceTimezoneStore()

    @BeforeEach
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val key = "${request.method} ${request.url.encodedPath.removePrefix("/app/v1/")}"
                requests += key to (request.body?.utf8() ?: "")
                val (code, body) = routes[key] ?: (404 to """{"error":"not_found","message":"$key"}""")
                return MockResponse.Builder()
                    .code(code)
                    .addHeader("Content-Type", "application/json")
                    .body(body)
                    .build()
            }
        }
        server.start()
        val base = server.url("/app/v1/")
        api = PetkitHttpClient.api(PetkitHttpClient.okHttpClient({ base }, { "token" }))
        repository = DeviceTimezoneRepositoryImpl(api, store)
    }

    @AfterEach
    fun stop() {
        server.close()
    }

    private fun on(method: String, path: String, body: String, code: Int = 200) {
        routes["$method $path"] = code to body
    }

    @Test
    fun `a refresh reads the zone the device reported`() = runBlocking {
        on("GET", "devices/2004/timezone", AUTOMATIC)

        assertEquals(Outcome.Success(Unit), repository.refresh(2004))

        assertEquals(
            DeviceTimezone(1.0, null, "Europe/Paris", TimezoneSource.DeviceZone),
            repository.observe(2004).first(),
        )
    }

    @Test
    fun `a fixed offset is sent as a number and the answer is kept`() = runBlocking {
        on("PUT", "devices/2004/timezone", """{"ok":true,"delivered":"queued","timezone":$FIXED}""")

        assertEquals(Outcome.Success(CommandDelivery.Queued), repository.set(2004, 5.75))

        assertEquals("""{"override":5.75}""", requests.single().second)
        assertEquals(DeviceTimezone(5.75, 5.75, "Europe/Paris", TimezoneSource.Fixed), repository.observe(2004).first())
    }

    @Test
    fun `automatic is sent as null`() = runBlocking {
        on("PUT", "devices/2004/timezone", """{"ok":true,"delivered":"mqtt","timezone":$AUTOMATIC}""")

        assertEquals(Outcome.Success(CommandDelivery.Mqtt), repository.set(2004, null))

        assertEquals("""{"override":null}""", requests.single().second)
    }

    @Test
    fun `a refused write keeps what was read`() = runBlocking {
        on("GET", "devices/2004/timezone", AUTOMATIC)
        repository.refresh(2004)
        on("PUT", "devices/2004/timezone", """{"error":"invalid_timezone","message":"no"}""", code = 422)

        val result = repository.set(2004, 3.0)

        assertInstanceOf(DomainError.Validation::class.java, (result as Outcome.Failure).error)
        assertEquals(1.0, repository.observe(2004).first()!!.effective)
    }

    @Test
    fun `a source this app does not know reads as null, and a blank zone as none`() = runBlocking {
        on(
            "GET",
            "devices/7/timezone",
            """{"effective":0,"override":null,"reported":null,"locale":"","source":"gps"}""",
        )

        repository.refresh(7)

        val read = repository.observe(7).first()!!
        assertNull(read.source)
        assertNull(read.zone)
    }

    private companion object {
        const val AUTOMATIC =
            """{"effective":1.0,"override":null,"reported":1.0,"locale":"Europe/Paris","source":"locale"}"""
        const val FIXED =
            """{"effective":5.75,"override":5.75,"reported":1.0,"locale":"Europe/Paris","source":"override"}"""
    }
}
