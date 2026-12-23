package org.petkitlocal.core.data

import java.time.Duration
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import org.petkitlocal.core.domain.model.CyclePhase
import org.petkitlocal.core.domain.model.CycleResult
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterCycleEnd
import org.petkitlocal.core.domain.model.PauseReason
import org.petkitlocal.core.network.PetkitJson
import org.petkitlocal.core.network.dto.LitterCycleDto
import org.petkitlocal.core.network.dto.LitterCycleEndDto
import org.petkitlocal.core.network.dto.LitterCyclePhase
import org.petkitlocal.core.network.dto.LitterCycleResult

/** A stored `LitterCycle`; text that is not one (it never should be) is none. */
internal fun decodeCycle(json: String): LitterCycle? = decodeOrNull(LitterCycleDto.serializer(), json)?.let { dto ->
    LitterCycle(
        mode = dto.mode,
        phase = when (dto.phase) {
            LitterCyclePhase.PAUSED -> CyclePhase.Paused

            LitterCyclePhase.RESETTING -> CyclePhase.Resetting

            // A phase the server adds later is still a cycle under way.
            else -> CyclePhase.Active
        },
        pauseReason = dto.pauseReason?.let { PAUSE_REASONS[it] ?: PauseReason.Unknown },
        startedAt = dto.startedAt?.let(::epochSecondsToInstant),
        typicalDuration = dto.typicalDurationSec?.let { Duration.ofSeconds(it.toLong()) },
    )
}

/** A stored `LitterCycleEnd`; text that is not one (it never should be) is none. */
internal fun decodeCycleEnd(json: String): LitterCycleEnd? =
    decodeOrNull(LitterCycleEndDto.serializer(), json)?.let { dto ->
        LitterCycleEnd(
            mode = dto.mode,
            result = when (dto.result) {
                LitterCycleResult.COMPLETED -> CycleResult.Completed
                LitterCycleResult.CANCELED -> CycleResult.Canceled
                LitterCycleResult.FAILED -> CycleResult.Failed
                else -> CycleResult.Unknown
            },
            startedAt = dto.startedAt?.let(::epochSecondsToInstant),
            endedAt = epochSecondsToInstant(dto.endedAt),
            duration = dto.durationSec?.let { Duration.ofSeconds(it.toLong()) },
        )
    }

private fun <T> decodeOrNull(serializer: KSerializer<T>, json: String): T? = try {
    PetkitJson.decodeFromString(serializer, json)
} catch (_: IllegalArgumentException) {
    null
}

/** `LitterCycle.pause_reason`. */
private val PAUSE_REASONS = mapOf(
    "pet_approaching" to PauseReason.PetApproaching,
    "pet_entered" to PauseReason.PetEntered,
    "cover_opened" to PauseReason.CoverOpened,
)
