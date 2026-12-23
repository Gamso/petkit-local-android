package org.petkitlocal.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.petkitlocal.core.datastore.LitterCareStore
import org.petkitlocal.core.domain.repository.DumpRun
import org.petkitlocal.core.domain.repository.LitterCare

/** Integration: what the phone remembers of a litter box, through the real DataStore file. */
class LitterCareRepositoryImplTest {
    @TempDir
    lateinit var dir: File

    private val asked = Instant.parse("2026-11-15T09:00:00Z")

    private fun TestScope.store() = LitterCareStore(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "care.preferences_pb") },
    )

    @Test
    fun `an emptying is remembered per device, field by field, until it is done`() = runTest {
        val repository = LitterCareRepositoryImpl(store())
        assertEquals(LitterCare(), repository.observe(BOX).first())

        val full = LitterCare(true, DumpRun(asked, asked.minusSeconds(60), seen = true), asked.plusSeconds(5))
        repository.update(BOX) { full }
        assertEquals(full, repository.observe(BOX).first())
        assertEquals(LitterCare(), repository.observe(BOX + 1).first())

        repository.update(BOX) { it.copy(dump = DumpRun(asked)) }
        assertEquals(DumpRun(asked), repository.observe(BOX).first().dump, "no end known before it")
        repository.update(BOX) { it.copy(dump = null) }
        assertEquals(full.copy(dump = null), repository.observe(BOX).first())
    }

    @Test
    fun `it outlives a session on the same server, and goes with a sign-in on another`() = runTest {
        val store = store()
        val repository = LitterCareRepositoryImpl(store)
        val cache = LitterCareServerCache(store)
        cache.keepOnlyFor("http://10.0.0.2:8097")
        repository.update(BOX) { it.copy(dumpStepsKnown = true) }

        cache.keepOnlyFor("http://10.0.0.2:8097")
        assertEquals(true, repository.observe(BOX).first().dumpStepsKnown)
        cache.keepOnlyFor("http://10.0.0.3:8097")
        assertEquals(LitterCare(), repository.observe(BOX).first())
    }

    private companion object {
        const val BOX = 1002L
    }
}
