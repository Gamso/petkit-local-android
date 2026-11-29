package org.petkitlocal.core.data.drinksync.ble

import kotlinx.coroutines.delay

/**
 * Whether Android's GATT client took an operation. It runs one operation at a time and refuses a
 * call made while another is in flight: `ERROR_GATT_WRITE_REQUEST_BUSY` from the Android 13 write
 * calls, `false` from every other call (and from the writes below Android 13), which cannot tell
 * busy from anything else and so are retried as busy.
 */
internal sealed interface GattStart {
    data object Started : GattStart

    /** Refused while another operation was in flight; [code] is null where the call returns a boolean. */
    data class Busy(val code: Int?) : GattStart

    /** Refused for another reason: retrying will not help. */
    data class Refused(val code: Int) : GattStart

    companion object {
        /** `BluetoothStatusCodes.SUCCESS`. */
        const val STATUS_SUCCESS = 0

        /** `BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY` (Android 13). */
        const val STATUS_BUSY = 201

        /** How many times an operation is tried while the client says it is busy. */
        const val BUSY_ATTEMPTS = 5

        /** The wait between two of those tries: long enough for one GATT round trip. */
        const val BUSY_RETRY_DELAY_MS = 80L

        /** The status code an Android 13 `writeCharacteristic` / `writeDescriptor` returns. */
        fun ofStatusCode(code: Int): GattStart = when (code) {
            STATUS_SUCCESS -> Started
            STATUS_BUSY -> Busy(code)
            else -> Refused(code)
        }

        /** The boolean the other calls return. */
        fun ofBoolean(started: Boolean): GattStart = if (started) Started else Busy(null)
    }
}

/**
 * Calls [start] until the client takes the operation, at most [attempts] times, [retryDelayMs]
 * apart, as long as it answers [GattStart.Busy]; [onBusy] hears each busy answer that is retried.
 * Returns the last answer.
 */
internal suspend fun startWhileBusy(
    attempts: Int = GattStart.BUSY_ATTEMPTS,
    retryDelayMs: Long = GattStart.BUSY_RETRY_DELAY_MS,
    onBusy: (attempt: Int, answer: GattStart) -> Unit = { _, _ -> },
    start: () -> GattStart,
): GattStart {
    var answer = start()
    var attempt = 1
    while (answer is GattStart.Busy && attempt < attempts) {
        onBusy(attempt, answer)
        delay(retryDelayMs)
        attempt++
        answer = start()
    }
    return answer
}
