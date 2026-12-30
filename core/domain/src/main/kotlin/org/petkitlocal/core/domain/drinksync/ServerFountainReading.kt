package org.petkitlocal.core.domain.drinksync

import kotlinx.coroutines.delay
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome

/**
 * One reading of a fountain by petkit-local, over the server's Bluetooth (petkit-local#254): asked
 * for, then waited for, as the server answers at once and reads afterwards.
 */
internal class ServerFountainReading(private val repository: DrinkSyncRepository) {
    /** What the reading came to; still [ServerSync.pending] when it did not end in time. */
    suspend fun read(accessoryId: Long): Outcome<ServerSync> {
        var answer = repository.requestServerSync(accessoryId)
        var polls = 0
        while ((answer as? Outcome.Success)?.value?.pending == true && polls < MAX_POLLS) {
            polls++
            delay(POLL_MS)
            answer = poll(accessoryId, answer)
        }
        return answer
    }

    /** How the reading stands; [last] again when the question does not get through. */
    private suspend fun poll(accessoryId: Long, last: Outcome<ServerSync>): Outcome<ServerSync> =
        when (val answer = repository.bleSync(accessoryId)) {
            is Outcome.Failure -> if (answer.error is DomainError.Network) last else answer

            is Outcome.Success -> {
                answer.value.secret?.wipe()
                // Switched off in the panel meanwhile: nothing will read it.
                Outcome.Success(answer.value.serverSync ?: ServerSync(false, ServerSyncFailure.Failed))
            }
        }

    private companion object {
        const val POLL_MS = 2_000L

        /** Four minutes: the server gives one reading two and a half, and may be on another fountain. */
        const val MAX_POLLS = 120
    }
}
