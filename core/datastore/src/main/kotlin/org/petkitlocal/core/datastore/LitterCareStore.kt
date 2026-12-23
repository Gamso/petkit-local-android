package org.petkitlocal.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What is stored of one litter box's care; times are epoch milliseconds. */
data class StoredLitterCare(
    val dumpStepsKnown: Boolean = false,
    val dump: StoredDump? = null,
    val remindedMaintenance: Long? = null,
)

/** An emptying whose remover is still to take off. */
data class StoredDump(val askedAt: Long, val previousEnd: Long?, val seen: Boolean)

/**
 * What the phone remembers of each litter box's care, which no device reports: whether emptying
 * was followed to its end once, the emptying under way, and the maintenance the user was last
 * reminded of. Nothing here is secret. Device ids are the server's, so the file also names the
 * server they belong to ([keepOnlyFor]).
 */
class LitterCareStore(private val dataStore: DataStore<Preferences>) {
    /** An unreadable file reads as nothing remembered. */
    fun care(deviceId: Long): Flow<StoredLitterCare> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { Keys(deviceId).read(it) }
        .distinctUntilChanged()

    /** In one transaction. Throws [IOException] when the file cannot be written. */
    suspend fun update(deviceId: Long, transform: (StoredLitterCare) -> StoredLitterCare) {
        val keys = Keys(deviceId)
        dataStore.edit { keys.write(it, transform(keys.read(it))) }
    }

    /** Forgets everything when [serverBaseUrl] (normalised) is another server than the one it was kept for. */
    suspend fun keepOnlyFor(serverBaseUrl: String) {
        dataStore.edit { preferences ->
            if (preferences[SERVER] != serverBaseUrl) {
                preferences.clear()
                preferences[SERVER] = serverBaseUrl
            }
        }
    }

    private class Keys(id: Long) {
        private val known = booleanPreferencesKey("dump_steps_known_$id")
        private val askedAt = longPreferencesKey("dump_asked_at_$id")
        private val previousEnd = longPreferencesKey("dump_previous_end_$id")
        private val seen = booleanPreferencesKey("dump_seen_$id")
        private val reminded = longPreferencesKey("maintenance_reminded_$id")

        fun read(from: Preferences) = StoredLitterCare(
            dumpStepsKnown = from[known] == true,
            dump = from[askedAt]?.let { StoredDump(it, from[previousEnd], from[seen] == true) },
            remindedMaintenance = from[reminded],
        )

        fun write(to: MutablePreferences, care: StoredLitterCare) {
            to[known] = care.dumpStepsKnown
            to.put(askedAt, care.dump?.askedAt)
            to.put(previousEnd, care.dump?.previousEnd)
            to.put(seen, care.dump?.seen)
            to.put(reminded, care.remindedMaintenance)
        }

        private fun <T : Any> MutablePreferences.put(key: Preferences.Key<T>, value: T?) {
            if (value == null) remove(key) else this[key] = value
        }
    }

    private companion object {
        val SERVER = stringPreferencesKey("server_base_url")
    }
}
