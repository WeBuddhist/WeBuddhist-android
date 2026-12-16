package org.pecha.app.core.practice

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.network.ApiV1
import retrofit2.Retrofit

/** The routine and bookmark API and remotes; the repositories are bound with them in step 3. */
@Module
@InstallIn(SingletonComponent::class)
object PracticeModule {
    @Provides
    @Singleton
    fun practiceV1Api(@ApiV1 retrofit: Retrofit): PracticeV1Api = retrofit.create(PracticeV1Api::class.java)

    @Provides
    fun routineRemote(v1: PracticeV1Api): RoutineRemote = ApiRoutineRemote(v1)

    @Provides
    fun bookmarksRemote(v1: PracticeV1Api): BookmarksRemote = ApiBookmarksRemote(v1)
}
