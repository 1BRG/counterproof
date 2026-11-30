package dev.counterproof.app.util

import com.google.firebase.Firebase
import com.google.firebase.analytics.analytics
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import dev.counterproof.app.common.BuildConfig
import dev.counterproof.app.data.source.featureflag.FeatureFlagManager
import dev.counterproof.app.data.source.featureflag.FeatureFlagManagerImpl
import dev.counterproof.app.data.source.local.DatabaseProvider
import dev.counterproof.app.data.source.local.DatabaseProviderImpl
import dev.counterproof.app.data.source.local.databaseModule
import dev.counterproof.app.data.source.preferences.PreferencesDataStoreProvider
import dev.counterproof.app.data.source.preferences.PreferencesDataStoreProviderImpl
import dev.counterproof.app.util.analytics.Analytics
import dev.counterproof.app.util.analytics.FirebaseAnalyticsImpl
import dev.counterproof.app.util.file.FileManager
import dev.counterproof.app.util.file.FileManagerImpl
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

internal actual val platformModule: Module = module {

    includes(databaseModule)
    singleOf(::DatabaseProviderImpl) bind DatabaseProvider::class
    singleOf(::PreferencesDataStoreProviderImpl) bind PreferencesDataStoreProvider::class
    factory<FileManager> { FileManagerImpl() }
    factoryOf(::AppUtilImpl) bind AppUtil::class
    single<FeatureFlagManagerImpl> {
        val remoteConfig = Firebase.remoteConfig.apply {
            setConfigSettingsAsync(
                remoteConfigSettings {
                    // set minimumFetchIntervalInSeconds to 0 to get fresh updates in debug mode for testing
                    if (BuildConfig.DEBUG) minimumFetchIntervalInSeconds = 3600
                },
            )
            setDefaultsAsync(FeatureFlagManager.DEFAULT_VALUES)
        }
        FeatureFlagManagerImpl(remoteConfig = remoteConfig)
    } bind FeatureFlagManager::class
    single { FirebaseAnalyticsImpl(firebaseAnalytics = Firebase.analytics) } bind Analytics::class
}

internal actual fun onApplicationStartPlatformSpecific() = Unit

actual fun getPlatform(): Platform = Platform.Android

internal actual val isAndroid = true
internal actual val isDebug = BuildConfig.DEBUG
internal actual val isMacOs = false
actual val defaultAsyncDispatcher: CoroutineDispatcher = Dispatchers.IO
