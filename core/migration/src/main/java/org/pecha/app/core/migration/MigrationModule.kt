package org.pecha.app.core.migration

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.auth.AuthPrefs
import org.pecha.app.core.auth.SecureValues
import org.pecha.app.core.auth.SessionMigration
import org.pecha.app.core.di.AppConfig
import org.pecha.app.core.error.NonFatals
import org.pecha.app.core.l10n.AppLanguageStore
import org.pecha.app.core.notifications.FlutterNotificationSettingsImport
import org.pecha.app.core.reader.FlutterReaderSettingsImport
import org.pecha.app.core.mala.GroupMalaCountDao
import org.pecha.app.core.mala.MalaCountDao
import org.pecha.app.core.plans.PendingPlanActionDao
import org.pecha.app.core.plans.PendingSeriesEnrollmentDao
import org.pecha.app.core.timer.PendingTimerStopDao
import org.pecha.app.core.theme.ThemeModeStore

/**
 * The first-launch move of what the Flutter app stored. Here rather than in
 * `:core:auth` because it also writes the theme, the language and the
 * practice data: `:core:auth` only sees it as a [SessionMigration], run
 * before it reads who is signed in, so the data moves before any
 * repository has a user to read it for.
 */
@Module
@InstallIn(SingletonComponent::class)
object MigrationModule {
    @Provides
    @Singleton
    fun flutterSessionMigration(
        @ApplicationContext context: Context,
        values: SecureValues,
        authPrefs: AuthPrefs,
        theme: ThemeModeStore,
        language: AppLanguageStore,
        readerSettings: FlutterReaderSettingsImport,
        notificationSettings: FlutterNotificationSettingsImport,
        nonFatals: NonFatals,
        config: AppConfig,
    ): FlutterSessionMigration = FlutterSessionMigration(
        source = AndroidFlutterLegacySource(context),
        values = values,
        server = config.environment,
        authPrefs = authPrefs,
        theme = theme,
        language = language,
        readerSettings = readerSettings,
        notificationSettings = notificationSettings,
        progress = SharedPrefsMigrationProgress(context),
        nonFatals = nonFatals,
    )

    @Provides
    @Singleton
    fun flutterDataMigration(
        @ApplicationContext context: Context,
        malaCounts: MalaCountDao,
        groupCounts: GroupMalaCountDao,
        planActions: PendingPlanActionDao,
        seriesEnrollments: PendingSeriesEnrollmentDao,
        timerStops: PendingTimerStopDao,
        nonFatals: NonFatals,
    ): FlutterDataMigration = FlutterDataMigration(
        boxes = FlutterHiveFiles.of(context),
        malaCounts = malaCounts,
        groupCounts = groupCounts,
        planActions = planActions,
        seriesEnrollments = seriesEnrollments,
        timerStops = timerStops,
        beadImages = CoilBeadImageCache(context),
        progress = SharedPrefsDataMigrationProgress(context),
        nonFatals = nonFatals,
    )

    /** The session first: it decides whether the app opens signed in. */
    @Provides
    fun sessionMigration(session: FlutterSessionMigration, data: FlutterDataMigration): SessionMigration =
        SessionMigration {
            session.runOnce()
            data.runOnce()
        }
}
