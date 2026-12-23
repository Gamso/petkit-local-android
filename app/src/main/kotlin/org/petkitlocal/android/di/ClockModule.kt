package org.petkitlocal.android.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** The phone's clock and time zone: what "today" means to the use cases. */
@Module
@InstallIn(SingletonComponent::class)
object ClockModule {
    @Provides
    fun clock(): Clock = PhoneClock
}

/**
 * The phone's clock in the time zone the phone is in now. `Clock.systemDefaultZone()` keeps the
 * zone it was made in, and the repositories that live as long as the app keep their clock: after a
 * flight, or a zone the network corrects, they would go on filing events under the old zone's days
 * while the screens ask for the new one's.
 */
internal object PhoneClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = system(zone)

    override fun instant(): Instant = Instant.now()
}
