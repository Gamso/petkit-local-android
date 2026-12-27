package org.petkitlocal.core.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps a slow read from undoing a live update. A refresh asks for the list, then for each
 * device, and writes it all at the end: what `/ws` said of a device meanwhile is newer than what
 * was read, and nothing would say it again until the device's next report. So the live writes are
 * counted, and a read is written without the devices they touched since it began.
 */
@Singleton
class DeviceCacheWrites @Inject constructor() {
    private val mutex = Mutex()
    private var count = 0L
    private var allAt = 0L
    private val touchedAt = HashMap<Long, Long>()

    /** Where a read begins: to be taken before its first request, and given to [read]. */
    suspend fun mark(): Long = mutex.withLock { count }

    /** Runs [write], what a live message says of [deviceId]. */
    suspend fun live(deviceId: Long, write: suspend () -> Unit) = mutex.withLock {
        touchedAt[deviceId] = ++count
        write()
    }

    /** Runs [write], a live message that replaces every device. */
    suspend fun liveAll(write: suspend () -> Unit) = mutex.withLock {
        allAt = ++count
        write()
    }

    /**
     * Runs [write] for a read begun at [mark], with the devices it must leave as they are; not at
     * all when every device was replaced since.
     */
    suspend fun read(mark: Long, write: suspend (newer: Set<Long>) -> Unit) = mutex.withLock {
        if (allAt <= mark) write(touchedAt.filterValues { it > mark }.keys)
    }
}
