package app.slidetodelete.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.work.WorkManager
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.BrowseDao
import app.slidetodelete.data.db.MediaDao
import app.slidetodelete.data.db.Migration2To3
import app.slidetodelete.data.db.Migration3To4
import app.slidetodelete.data.db.Migration4To5
import app.slidetodelete.data.db.Migration5To6
import app.slidetodelete.data.db.Migration6To7
import app.slidetodelete.data.db.Migration7To8
import app.slidetodelete.data.db.Migration8To9
import app.slidetodelete.data.db.Migration9To10
import app.slidetodelete.data.db.Migration10To11
import app.slidetodelete.data.db.Migration11To12
import app.slidetodelete.data.db.MoveDao
import app.slidetodelete.data.db.FileHashDao
import app.slidetodelete.data.db.StatsDao
import app.slidetodelete.data.db.CompressDao
import app.slidetodelete.data.db.AnalysisDao
import app.slidetodelete.data.db.FileDao
import app.slidetodelete.data.db.SwipeDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            .addMigrations(Migration2To3, Migration3To4, Migration4To5, Migration5To6, Migration6To7, Migration7To8, Migration8To9, Migration9To10, Migration10To11, Migration11To12)
            .addCallback(AppDatabase.ProtectionCallback)
            .build()

    @Provides
    fun provideMediaDao(db: AppDatabase): MediaDao = db.mediaDao()

    @Provides
    fun provideSwipeDao(db: AppDatabase): SwipeDao = db.swipeDao()

    @Provides
    fun provideBrowseDao(db: AppDatabase): BrowseDao = db.browseDao()

    @Provides
    fun provideAnalysisDao(db: AppDatabase): AnalysisDao = db.analysisDao()

    @Provides
    fun provideFileDao(db: AppDatabase): FileDao = db.fileDao()

    @Provides
    fun provideCompressDao(db: AppDatabase): CompressDao = db.compressDao()

    @Provides
    fun provideStatsDao(db: AppDatabase): StatsDao = db.statsDao()

    @Provides
    fun provideMoveDao(db: AppDatabase): MoveDao = db.moveDao()

    @Provides
    fun provideFileHashDao(db: AppDatabase): FileHashDao = db.fileHashDao()

    @Provides
    fun provideClock(): Clock = Clock.systemDefaultZone()

    @Provides
    @Singleton
    fun providePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("user_prefs") }

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)
}
