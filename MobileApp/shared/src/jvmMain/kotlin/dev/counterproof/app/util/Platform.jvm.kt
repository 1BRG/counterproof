package dev.counterproof.app.util

import dev.counterproof.app.data.source.featureflag.FeatureFlagManager
import dev.counterproof.app.data.source.featureflag.NoImplFeatureFlagManager
import dev.counterproof.app.data.source.local.DatabaseProvider
import dev.counterproof.app.data.source.local.DatabaseProviderImpl
import dev.counterproof.app.data.source.local.databaseModule
import dev.counterproof.app.data.source.preferences.PreferencesDataStoreProvider
import dev.counterproof.app.data.source.preferences.PreferencesDataStoreProviderImpl
import dev.counterproof.app.util.analytics.Analytics
import dev.counterproof.app.util.analytics.NoImplAnalytics
import dev.counterproof.app.util.file.FileManager
import dev.counterproof.app.util.file.FileManagerImpl
import io.github.vinceglb.filekit.FileKit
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
    single { NoImplFeatureFlagManager } bind FeatureFlagManager::class
    single { NoImplAnalytics } bind Analytics::class
}

internal actual fun onApplicationStartPlatformSpecific() {
    FileKit.init("dev.counterproof.app")
}

actual fun getPlatform(): Platform = Platform.Desktop

internal actual val isAndroid: Boolean
    get() = false
internal actual val isDebug: Boolean
    get() = System.getProperty("app.debug") == "true" ||
        System.getenv("APP_DEBUG") == "true"

internal actual val isMacOs: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

actual val defaultAsyncDispatcher: CoroutineDispatcher = Dispatchers.IO
