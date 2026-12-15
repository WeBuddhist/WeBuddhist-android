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
import org.pecha.app.core.theme.ThemeModeStore

/**
 * The first-launch move of what the Flutter app stored. Here rather than in
 * `:core:auth` because it also writes the theme and language: `:core:auth`
 * only sees it as a [SessionMigration].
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
        nonFatals: NonFatals,
        config: AppConfig,
    ): FlutterSessionMigration = FlutterSessionMigration(
        source = AndroidFlutterLegacySource(context),
        values = values,
        server = config.environment,
        authPrefs = authPrefs,
        theme = theme,
        language = language,
        progress = SharedPrefsMigrationProgress(context),
        nonFatals = nonFatals,
    )

    @Provides
    fun sessionMigration(migration: FlutterSessionMigration): SessionMigration = migration
}
