package dev.counterproof.app.root

import dev.counterproof.app.data.source.featureflag.FeatureFlagManager
import dev.counterproof.app.domain.usecase.InstallCorpusUseCase
import dev.counterproof.app.util.ApplicationScope
import dev.counterproof.app.util.analytics.Analytics
import dev.counterproof.app.util.defaultAsyncDispatcher
import dev.counterproof.app.util.isDebug
import dev.counterproof.app.util.logging.AppLogger
import dev.counterproof.app.util.onApplicationStartPlatformSpecific
import kotlinx.coroutines.launch
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin

/**
 * App bootstrap: starts Koin with all modules and runs one-time startup side effects
 * (logging, feature flags, analytics, bundled corpus install). Each platform's entry point calls [initialize] once,
 * passing platform-specific Koin setup via [onKoinStart].
 */
object AppInitializer {

    fun initialize(onKoinStart: KoinApplication.() -> Unit) {
        startKoin {
            onKoinStart()
            modules(appModules)
            onApplicationStart()
        }
    }

    private fun KoinApplication.onApplicationStart() {
        onApplicationStartPlatformSpecific()
        // Add common application start functions below

        // initialize logging
        AppLogger.initialize(isDebug = isDebug)

        refreshFeatureFlags()
        initializeAnalytics()
        installBundledCorpus()
    }
}

/**
 * Installs or upgrades the bundled corpus in the background (blueprint Section 5.3). The use case is resolved inside
 * the coroutine so the database is first opened off the main thread.
 */
private fun KoinApplication.installBundledCorpus() {
    val scope = koin.get<ApplicationScope>()
    scope.launch(defaultAsyncDispatcher) {
        koin.get<InstallCorpusUseCase>()()
            .onSuccess { report ->
                if (!report.upToDate) {
                    AppLogger.i("Corpus v${report.corpusVersion}: installed ${report.installed.size}, removed ${report.removed}")
                }
                report.skipped.forEach { (id, reason) -> AppLogger.e("Corpus case $id skipped: $reason") }
            }
            .onFailure { AppLogger.e("Corpus install failed", it) }
    }
}

private fun KoinApplication.refreshFeatureFlags() {
    val featureFlagManager by this.koin.inject<FeatureFlagManager>()
    featureFlagManager.syncsFlagsAsync()
}

private fun KoinApplication.initializeAnalytics() {
    val featureFlagManager by this.koin.inject<FeatureFlagManager>()
    val analytics by this.koin.inject<Analytics>()
    val isAnalyticsEnabled =
        featureFlagManager.getBoolean(FeatureFlagManager.Keys.IS_ANALYTICS_ENABLED)
    analytics.setEnabled(enabled = isAnalyticsEnabled)
}

// Koin module definitions (appModules, dataModule, presentationModule, …) live in Di.kt.
