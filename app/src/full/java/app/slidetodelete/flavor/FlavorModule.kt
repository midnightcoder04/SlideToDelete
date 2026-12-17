package app.slidetodelete.flavor

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.Settings
import androidx.core.net.toUri
import app.slidetodelete.data.access.AllFilesAccess
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/** Tier 3 for the sideloaded `full` flavor, whose manifest declares the all-files permission. */
@Singleton
class FullAllFilesAccess @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : AllFilesAccess {
    override val supported: Boolean = true

    override fun isGranted(): Boolean = Environment.isExternalStorageManager()

    override fun requestIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FlavorModule {
    @Binds
    abstract fun bindAllFilesAccess(impl: FullAllFilesAccess): AllFilesAccess
}
