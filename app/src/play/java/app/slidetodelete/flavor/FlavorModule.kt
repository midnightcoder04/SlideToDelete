package app.slidetodelete.flavor

import android.content.Intent
import app.slidetodelete.data.access.AllFilesAccess
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/** The `play` flavor has no Tier 3: nothing here can grant or request it. */
@Singleton
class PlayAllFilesAccess @Inject constructor() : AllFilesAccess {
    override val supported: Boolean = false

    override fun isGranted(): Boolean = false

    override fun requestIntent(): Intent? = null
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FlavorModule {
    @Binds
    abstract fun bindAllFilesAccess(impl: PlayAllFilesAccess): AllFilesAccess
}
