package com.androidive.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providercustom.OpenAICompatibleCustomProvider
import com.androidive.ai.providergemini.GeminiLiveProvider
import com.androidive.ai.provideropenai.OpenAIRealtimeProvider
import com.androidive.core.common.DefaultDispatcherProvider
import com.androidive.core.common.DispatcherProvider
import com.androidive.core.database.AndroidiveDatabase
import com.androidive.core.database.AndroidiveDatabaseMigrations
import com.androidive.core.database.AuditEventDao
import com.androidive.core.database.TaskRecordDao
import com.androidive.core.security.RemoteSessionTokenClient
import com.androidive.core.security.SessionTokenProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import javax.inject.Singleton

@HiltAndroidApp
class AndroidiveApp : Application()

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds
    abstract fun bindDispatchers(impl: DefaultDispatcherProvider): DispatcherProvider

    @Binds
    @IntoMap
    @StringKey("gemini-live")
    abstract fun bindGeminiLive(impl: GeminiLiveProvider): AIProvider

    @Binds
    @IntoMap
    @StringKey("openai-realtime")
    abstract fun bindOpenAIRealtime(impl: OpenAIRealtimeProvider): AIProvider

    @Binds
    @IntoMap
    @StringKey("openai-custom")
    abstract fun bindOpenAICustom(impl: OpenAICompatibleCustomProvider): AIProvider

    @Binds
    abstract fun bindSessionTokenProvider(impl: RemoteSessionTokenClient): SessionTokenProvider
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AndroidiveDatabase =
        Room.databaseBuilder(
            context,
            AndroidiveDatabase::class.java,
            AndroidiveDatabase.DB_NAME
        )
            .addMigrations(*AndroidiveDatabaseMigrations.ALL)
            .build()

    @Provides
    fun provideTaskRecordDao(db: AndroidiveDatabase): TaskRecordDao = db.taskRecordDao()

    @Provides
    fun provideAuditEventDao(db: AndroidiveDatabase): AuditEventDao = db.auditEventDao()
}
