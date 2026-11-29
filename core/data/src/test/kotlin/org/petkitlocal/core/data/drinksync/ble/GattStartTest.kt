package org.petkitlocal.core.data.drinksync.ble

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class) // currentTime
@Suppress("MagicNumber")
class GattStartTest {
    /** Answers [answers] in turn, counting the calls. */
    private class Client(vararg answers: GattStart) {
        private val queue = ArrayDeque(answers.toList())
        var calls = 0

        fun start(): GattStart {
            calls++
            return queue.removeFirst()
        }
    }

    @Test
    fun `an operation taken at once is called once, without waiting`() = runTest {
        val client = Client(GattStart.Started)

        assertEquals(GattStart.Started, startWhileBusy(start = client::start))
        assertEquals(1, client.calls)
        assertEquals(0, currentTime)
    }

    @Test
    fun `a busy client is asked again after a short wait, until it takes the operation`() = runTest {
        val client = Client(GattStart.Busy(201), GattStart.Busy(null), GattStart.Started)
        val heard = mutableListOf<Pair<Int, GattStart>>()

        val answer = startWhileBusy(onBusy = { attempt, busy -> heard += attempt to busy }, start = client::start)

        assertEquals(GattStart.Started, answer)
        assertEquals(3, client.calls)
        assertEquals(2 * GattStart.BUSY_RETRY_DELAY_MS, currentTime)
        assertEquals(listOf(1 to GattStart.Busy(201), 2 to GattStart.Busy(null)), heard)
    }

    @Test
    fun `a client busy every time is given up on after the last attempt`() = runTest {
        val client = Client(*Array(GattStart.BUSY_ATTEMPTS + 1) { GattStart.Busy(null) })

        assertEquals(GattStart.Busy(null), startWhileBusy(start = client::start))
        assertEquals(GattStart.BUSY_ATTEMPTS, client.calls)
        assertEquals((GattStart.BUSY_ATTEMPTS - 1) * GattStart.BUSY_RETRY_DELAY_MS, currentTime)
    }

    @Test
    fun `a refusal other than busy is not retried`() = runTest {
        val client = Client(GattStart.Refused(6), GattStart.Started)

        assertEquals(GattStart.Refused(6), startWhileBusy(start = client::start))
        assertEquals(1, client.calls)
    }

    @Test
    fun `the Android 13 status codes and the older booleans map to an answer`() {
        assertEquals(GattStart.Started, GattStart.ofStatusCode(0))
        assertEquals(GattStart.Busy(201), GattStart.ofStatusCode(201))
        assertEquals(GattStart.Refused(200), GattStart.ofStatusCode(200))
        assertEquals(GattStart.Started, GattStart.ofBoolean(true))
        assertEquals(GattStart.Busy(null), GattStart.ofBoolean(false))
    }
}
