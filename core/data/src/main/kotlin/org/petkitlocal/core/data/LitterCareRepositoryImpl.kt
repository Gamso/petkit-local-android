package org.petkitlocal.core.data

import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.petkitlocal.core.datastore.LitterCareStore
import org.petkitlocal.core.datastore.StoredDump
import org.petkitlocal.core.datastore.StoredLitterCare
import org.petkitlocal.core.domain.auth.ServerScopedCache
import org.petkitlocal.core.domain.repository.DumpRun
import org.petkitlocal.core.domain.repository.LitterCare
import org.petkitlocal.core.domain.repository.LitterCareRepository

/** What the phone remembers of each litter box's care, in its own DataStore file. */
class LitterCareRepositoryImpl @Inject constructor(private val store: LitterCareStore) : LitterCareRepository {
    override fun observe(deviceId: Long): Flow<LitterCare> = store.care(deviceId).map { it.toDomain() }

    override suspend fun update(deviceId: Long, transform: (LitterCare) -> LitterCare): Boolean = try {
        store.update(deviceId) { transform(it.toDomain()).toStored() }
        true
    } catch (_: IOException) {
        // A full or unwritable disk: what was remembered stays as it was.
        false
    }

    private fun StoredLitterCare.toDomain() = LitterCare(
        dumpStepsKnown = dumpStepsKnown,
        dump = dump?.let {
            DumpRun(Instant.ofEpochMilli(it.askedAt), it.previousEnd?.let(Instant::ofEpochMilli), it.seen)
        },
        remindedMaintenance = remindedMaintenance?.let(Instant::ofEpochMilli),
    )

    private fun LitterCare.toStored() = StoredLitterCare(
        dumpStepsKnown = dumpStepsKnown,
        dump = dump?.let { StoredDump(it.askedAt.toEpochMilli(), it.previousEnd?.toEpochMilli(), it.seen) },
        remindedMaintenance = remindedMaintenance?.toEpochMilli(),
    )
}

/** The same memory, kept across sessions on one server: another server's device ids are other devices. */
class LitterCareServerCache @Inject constructor(private val store: LitterCareStore) : ServerScopedCache {
    override suspend fun keepOnlyFor(serverBaseUrl: String) {
        try {
            store.keepOnlyFor(serverBaseUrl)
        } catch (_: IOException) {
            // Unwritable: the old memory stays, and only ever matches a device id by chance.
        }
    }
}
