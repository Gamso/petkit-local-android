package org.petkitlocal.core.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import org.petkitlocal.core.data.DeviceTimezoneRepositoryImpl
import org.petkitlocal.core.data.DeviceTimezoneStore
import org.petkitlocal.core.domain.auth.SessionScopedCache
import org.petkitlocal.core.domain.repository.DeviceTimezoneRepository

/** Devices' time zones, cleared with the session like every other cache. */
@Module
@InstallIn(SingletonComponent::class)
interface DeviceTimezoneDataModule {
    @Binds
    fun deviceTimezoneRepository(impl: DeviceTimezoneRepositoryImpl): DeviceTimezoneRepository

    @Binds
    @IntoSet
    fun deviceTimezoneSessionCache(impl: DeviceTimezoneStore): SessionScopedCache
}
