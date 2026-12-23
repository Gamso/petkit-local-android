package io.github.gamso.petkitlocal.mock

import io.github.gamso.petkitlocal.mock.seed.Seed
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A litter box's `cycle` and `last_cycle` (petkit-local#197), played step by step. */
class LitterCycleTest {
    private val action = "/devices/{id}/actions/{action}"
    private val t4 = "/devices/${Seed.T4}"
    private val slow = testConfig().copy(busySec = 60.0)

    private suspend fun Api.live(block: suspend DefaultClientWebSocketSession.() -> Unit) {
        client.webSocket("/app/v1/ws", request = { header(HttpHeaders.Authorization, "Bearer $token") }) { block() }
    }

    private suspend fun Api.box(): JsonObject = get("/devices/{id}", t4)["device"].jsonObject

    private fun JsonObject.text(
        part: String,
        key: String,
    ) = getValue(part)
        .jsonObject
        .getValue(key)
        .jsonPrimitive.contentOrNull

    private fun JsonObject.status() =
        getValue("entities")
            .jsonArray
            .map { it.jsonObject }
            .first { it["key"]!!.jsonPrimitive.content == "device_status" }["display"]!!
            .jsonPrimitive.content

    @Test
    fun `a dump runs, pauses with its reason, resumes, and says how it ended`() =
        mockTest(slow) { _, api ->
            api.login()
            assertEquals(JsonNull, api.box()["cycle"])
            assertEquals(JsonNull, api.box()["last_cycle"])
            api.live {
                incoming.nextMessage()
                api.post(action, "$t4/actions/dump_litter", """{"confirm":true}""")
                val running = incoming.until { it.type == "device" }.last()["device"]!!.jsonObject
                assertEquals("dumping", running.text("cycle", "mode"))
                assertEquals("active", running.text("cycle", "phase"))
                assertEquals(null, running.text("cycle", "typical_duration_sec"))

                api.client.control(HttpMethod.Post, "$t4/cycle/pause", """{"reason":"pet_approaching"}""")
                val paused = incoming.until { it.type == "device" }.last()["device"]!!.jsonObject
                assertEquals("paused", paused.text("cycle", "phase"))
                assertEquals("pet_approaching", paused.text("cycle", "pause_reason"))
                assertEquals(running.text("cycle", "started_at"), paused.text("cycle", "started_at"))
                // Paused, it still ignores another start.
                api.post(action, "$t4/actions/cleaning_start")

                api.post(action, "$t4/actions/resume")
                val resumed = incoming.until { it.type == "device" }.last()["device"]!!.jsonObject
                assertEquals("dumping", resumed.text("cycle", "mode"))
                assertEquals("active", resumed.text("cycle", "phase"))
                assertEquals(null, resumed.text("cycle", "pause_reason"))

                api.client.control(HttpMethod.Post, "$t4/cycle/finish")
                val ended = incoming.until { it.type == "device" }.last()["device"]!!.jsonObject
                assertEquals(JsonNull, ended["cycle"])
                assertEquals("dumping", ended.text("last_cycle", "mode"))
                assertEquals("completed", ended.text("last_cycle", "result"))
            }
            assertEquals("idle", api.box().status())
        }

    @Test
    fun `the last completed cycle gives the next one its usual length`() =
        mockTest(slow) { _, api ->
            api.login()
            api.client.control(HttpMethod.Post, "$t4/cycle", """{"ago_sec":337}""")
            api.client.control(HttpMethod.Post, "$t4/cycle/finish")
            assertEquals(
                337,
                api
                    .box()["last_cycle"]!!
                    .jsonObject["duration_sec"]!!
                    .jsonPrimitive.int,
            )
            api.client.control(HttpMethod.Post, "$t4/cycle")
            assertEquals(
                337,
                api
                    .box()["cycle"]!!
                    .jsonObject["typical_duration_sec"]!!
                    .jsonPrimitive.int,
            )
            assertEquals(409, api.client.control(HttpMethod.Post, "$t4/cycle").status)

            // Stopped on its way by a full bin: no completion, and the usual length stays.
            api.client.control(HttpMethod.Post, "$t4/cycle/finish", """{"result":"failed","bin_full":true}""")
            val box = api.box()
            assertEquals("failed", box.text("last_cycle", "result"))
            val bin = box["entities"]!!.jsonArray.map { it.jsonObject }.first { it["key"]!!.jsonPrimitive.content == "waste_bin" }
            assertEquals(true, bin["value"]!!.jsonPrimitive.content.toBoolean())
            api.client.control(HttpMethod.Post, "$t4/cycle")
            assertEquals(
                337,
                api
                    .box()["cycle"]!!
                    .jsonObject["typical_duration_sec"]!!
                    .jsonPrimitive.intOrNull,
            )
        }

    @Test
    fun `maintenance lasts until it is left, and the drum goes back first`() =
        mockTest(slow) { world, api ->
            api.login()
            api.client.control(HttpMethod.Put, "$t4/maintenance", """{"on":true,"ago_sec":1860}""")
            val inside = api.box()
            assertEquals("maintenance", inside.status())
            assertEquals("active", inside.text("cycle", "phase"))
            val since = inside["cycle"]!!.jsonObject["started_at"]!!.jsonPrimitive.double
            assertTrue(world.clock.now() - since in 1860.0..1870.0)
            // Out of service: a cleaning asked meanwhile does not start.
            api.post(action, "$t4/actions/cleaning_start")
            assertEquals("maintenance", api.box().status())

            api.client.control(HttpMethod.Put, "$t4/maintenance", """{"on":false,"resetting_sec":0.3}""")
            assertEquals("resetting", api.box().text("cycle", "phase"))
            kotlinx.coroutines.delay(800)
            val left = api.box()
            assertEquals(JsonNull, left["cycle"])
            assertEquals("maintenance", left.text("last_cycle", "mode"))
            assertEquals("idle", left.status())
        }

    @Test
    fun `a deaf box takes its buttons and reports nothing`() =
        mockTest(slow) { _, api ->
            api.login()
            api.client.control(HttpMethod.Put, "$t4/maintenance", """{"on":true}""")
            api.client.control(HttpMethod.Put, "$t4/deaf", """{"deaf":true}""")
            assertEquals(200, api.post(action, "$t4/actions/maintenance_stop").status)
            assertEquals("active", api.box().text("cycle", "phase"))
            assertEquals(422, api.client.control(HttpMethod.Put, "/devices/${Seed.D4}/deaf", """{"deaf":true}""").status)
        }

    @Test
    fun `the control API refuses what is not a step of a drum`() =
        mockTest { _, api ->
            assertEquals(422, api.client.control(HttpMethod.Post, "/devices/${Seed.D4}/cycle").status)
            assertEquals(400, api.client.control(HttpMethod.Post, "$t4/cycle", """{"mode":"spinning"}""").status)
            assertEquals(400, api.client.control(HttpMethod.Post, "$t4/cycle/pause", """{"reason":"bored"}""").status)
            assertEquals(400, api.client.control(HttpMethod.Post, "$t4/cycle/finish", """{"result":"fine"}""").status)
            assertEquals(400, api.client.control(HttpMethod.Put, "$t4/maintenance", """{"ago_sec":5}""").status)
        }
}
