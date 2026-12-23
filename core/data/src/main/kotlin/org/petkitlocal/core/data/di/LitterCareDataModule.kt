package org.petkitlocal.core.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import org.petkitlocal.core.data.LitterCareRepositoryImpl
import org.petkitlocal.core.data.LitterCareServerCache
import org.petkitlocal.core.domain.auth.ServerScopedCache
import org.petkitlocal.core.domain.repository.LitterCareRepository

/** What the phone remembers of each litter box's care, kept for one server across its sessions. */
@Module
@InstallIn(SingletonComponent::class)
interface LitterCareDataModule {
    @Binds
    fun litterCareRepository(impl: LitterCareRepositoryImpl): LitterCareRepository

    @Binds
    @IntoSet
    fun litterCareServerCache(impl: LitterCareServerCache): ServerScopedCache
}
