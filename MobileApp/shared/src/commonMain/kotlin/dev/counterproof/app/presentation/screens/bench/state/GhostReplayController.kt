package dev.counterproof.app.presentation.screens.bench.state

import dev.counterproof.app.presentation.screens.bench.GhostUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The first-launch ghost replay (feature F16). This is the Epic 5 seam: it owns the banner and the "any input skips"
 * rule. Epic 7 adds `GhostScript` playback, which drives the real editor and engine through the same Bench events and
 * calls [show] / [finish].
 */
class GhostReplayController {
    private val _ghost = MutableStateFlow<GhostUi?>(null)

    /** The banner while a ghost is playing; null otherwise. */
    val ghost: StateFlow<GhostUi?> = _ghost.asStateFlow()

    val isPlaying: Boolean get() = _ghost.value != null

    fun show(text: String) {
        _ghost.value = GhostUi(text)
    }

    /** Any user input skips the replay. Returns whether a ghost was playing. */
    fun skip(): Boolean {
        val playing = isPlaying
        _ghost.value = null
        return playing
    }

    fun finish() {
        _ghost.value = null
    }
}
