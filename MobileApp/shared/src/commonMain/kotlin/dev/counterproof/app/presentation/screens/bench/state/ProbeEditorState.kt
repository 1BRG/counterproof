package dev.counterproof.app.presentation.screens.bench.state

import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The probe on the builder and its undo history (blueprint Section 4.1, "The 60 fps path", step 1).
 *
 * [probe] changes on every pointer move; [committed] is the last probe that was released (run and stored, or restored
 * by undo/redo). The undo stack holds up to [capacity] earlier committed probes. Main-thread only.
 */
class ProbeEditorState(initial: Probe, private val capacity: Int = DEFAULT_CAPACITY) {
    private val _probe = MutableStateFlow(initial)

    /** The in-progress probe; the Gauge pipeline collects it. */
    val probe: StateFlow<Probe> = _probe.asStateFlow()

    var committed: Probe = initial
        private set

    private val undoStack = ArrayDeque<Probe>()
    private val redoStack = ArrayDeque<Probe>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** The builder holds an edit that has not been committed. */
    val isDirty: Boolean get() = _probe.value != committed

    /** Replaces value [param] of the in-progress probe (a drag frame). */
    fun edit(param: Int, value: ProbeValue) {
        val values = _probe.value.values
        if (param !in values.indices || values[param] == value) return
        _probe.value = Probe(values.toMutableList().also { it[param] = value })
    }

    /** Replaces the whole in-progress probe (a brush, a history chip, a reduced witness). */
    fun set(probe: Probe) {
        _probe.value = probe
    }

    /** Starts over on [probe]: it becomes both the in-progress and the committed probe, and the undo history is cleared. */
    fun reset(probe: Probe) {
        undoStack.clear()
        redoStack.clear()
        committed = probe
        _probe.value = probe
    }

    /** Makes the in-progress probe the committed one. False (and no history entry) when nothing changed. */
    fun commit(): Boolean {
        val current = _probe.value
        if (current == committed) return false
        undoStack.addLast(committed)
        while (undoStack.size > capacity) undoStack.removeFirst()
        redoStack.clear()
        committed = current
        return true
    }

    /** Restores the previous committed probe; null when there is none. An uncommitted edit is discarded. */
    fun undo(): Probe? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(committed)
        committed = previous
        _probe.value = previous
        return previous
    }

    fun redo(): Probe? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(committed)
        committed = next
        _probe.value = next
        return next
    }

    companion object {
        const val DEFAULT_CAPACITY = 50
    }
}
