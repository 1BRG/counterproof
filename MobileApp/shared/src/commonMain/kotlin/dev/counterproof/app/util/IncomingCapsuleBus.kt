package dev.counterproof.app.util

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Hand-off for proof capsules arriving from outside the app (Android share intent or an opened
 * file). `AppActivity` calls [offer] with the raw text; `AdaptiveRoot` collects [tokens] and
 * navigates to the capsule screen. Same shape as `AppGlobalUiState`: each token is delivered once.
 */
object IncomingCapsuleBus {
    private val channel = Channel<String>(Channel.BUFFERED)
    val tokens: Flow<String> = channel.receiveAsFlow()

    fun offer(raw: String) {
        channel.trySend(raw)
    }
}
