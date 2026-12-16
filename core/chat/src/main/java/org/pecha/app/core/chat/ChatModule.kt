package org.pecha.app.core.chat

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.network.ApiV2
import org.pecha.app.core.realtime.LiveSignals
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object ChatModule {
    @Provides
    @Singleton
    fun chatRoomsApi(@ApiV2 retrofit: Retrofit): ChatRoomsApi = retrofit.create(ChatRoomsApi::class.java)

    @Provides
    fun chatRoomsRemote(api: ChatRoomsApi): ChatRoomsRemote = ApiChatRoomsRemote(api)

    @Provides
    @Singleton
    fun chatRoomsRepository(remote: ChatRoomsRemote, store: ScreenCacheStore, live: LiveSignals, auth: AuthService): ChatRoomsRepository =
        ChatRoomsRepository(remote, store, live, currentUserId = {
            when (val state = auth.state.value) {
                is SessionState.SignedIn -> state.userId
                is SessionState.GuestAccount -> state.userId
                else -> null
            }
        })
}
