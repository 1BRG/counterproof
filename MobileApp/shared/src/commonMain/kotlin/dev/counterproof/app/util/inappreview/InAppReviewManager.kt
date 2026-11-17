@file:OptIn(ExperimentalTime::class)

package dev.counterproof.app.util.inappreview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.counterproof.app.data.source.preferences.UserPreferences
import dev.counterproof.app.util.logging.AppLogger
import org.koin.compose.koinInject
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.ExperimentalTime

@Composable
expect fun rememberInAppReviewManager(): InAppReviewManager

@Composable
fun rememberInAppReviewTrigger(): InAppReviewTrigger {
    val inAppReviewManager = rememberInAppReviewManager()
    val userPreferences: UserPreferences = koinInject()

    return remember {
        InAppReviewTrigger(
            inAppReviewManager = inAppReviewManager,
            userPreferences = userPreferences,
        )
    }
}

interface InAppReviewManager {

    fun requestReview()
}

object NoImplInAppReviewManager : InAppReviewManager {
    override fun requestReview() {
        println("Implementation is not available in this platform")
    }
}

/**
 * Decides *when* to ask for an in-app review: applies a cooldown ([COOLDOWN_DURATION]) and
 * usage-based conditions before delegating to [InAppReviewManager]. Trigger from key moments
 * (after purchase, during generation) — never spam.
 */
class InAppReviewTrigger(
    private val inAppReviewManager: InAppReviewManager,
    private val userPreferences: UserPreferences,
) {

    private companion object {
        const val KEY_LAST_TIME_REVIEW_SHOWN = "KEY_LAST_TIME_REVIEW_SHOWN"
        val COOLDOWN_DURATION = 7.days // Until this time passes, the review will not be shown again
    }

    /**
     * Tries to show review after a successful purchase event.
     */
    suspend fun triggerAfterSuccessfulPurchase() {
        showReviewPromptIfEligible(ignoreCooldownPeriod = true, onShown = {
            AppLogger.i("Tried to show in app review after successful purchase")
        })
    }

    private suspend inline fun showReviewPromptIfEligible(
        condition: () -> Boolean = { true },
        ignoreCooldownPeriod: Boolean = false,
        onShown: () -> Unit = {},
    ) {
        val now = Clock.System.now()
        val lastPromptTime = userPreferences.getLong(KEY_LAST_TIME_REVIEW_SHOWN, 0L) ?: 0L
        val isCooldownOver =
            now.toEpochMilliseconds() - lastPromptTime >= COOLDOWN_DURATION.inWholeMilliseconds
        if ((isCooldownOver || ignoreCooldownPeriod) && condition()) {
            inAppReviewManager.requestReview()
            userPreferences.putLong(KEY_LAST_TIME_REVIEW_SHOWN, now.toEpochMilliseconds())
            onShown()
        }
        return
    }
}
