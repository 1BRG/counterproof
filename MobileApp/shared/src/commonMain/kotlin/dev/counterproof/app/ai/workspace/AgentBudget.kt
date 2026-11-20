package dev.counterproof.app.ai.workspace

/** Thrown by [AgentBudget.useLlmCall] once the model-call budget is spent; the runner turns it into a `BUDGET` outcome. */
class AgentBudgetExceeded(val reason: String) : RuntimeException("Agent budget spent: $reason")

/**
 * The limits of one agent run (blueprint Section 6.2). A run that hits [maxLlmCalls] stops with [AgentBudgetExceeded];
 * tool calls past [maxToolCalls] are answered with an error string instead, so the model can still submit.
 */
class AgentBudget(
    val maxLlmCalls: Int = DEFAULT_MAX_LLM_CALLS,
    val maxToolCalls: Int = DEFAULT_MAX_TOOL_CALLS,
    val maxNudges: Int = DEFAULT_MAX_NUDGES,
) {
    var llmCalls: Int = 0
        private set
    var toolCalls: Int = 0
        private set
    var nudgesLeft: Int = maxNudges
        private set

    val toolCallsLeft: Int get() = (maxToolCalls - toolCalls).coerceAtLeast(0)

    /** Counts one model call; throws [AgentBudgetExceeded] when it is over [maxLlmCalls]. */
    fun useLlmCall() {
        if (++llmCalls > maxLlmCalls) throw AgentBudgetExceeded(REASON_MODEL_CALLS)
    }

    /** Counts one tool call; false when it is over [maxToolCalls]. */
    fun tryToolCall(): Boolean = ++toolCalls <= maxToolCalls

    fun useNudge() {
        if (nudgesLeft > 0) nudgesLeft--
    }

    companion object {
        const val DEFAULT_MAX_LLM_CALLS = 24
        const val DEFAULT_MAX_TOOL_CALLS = 40
        const val DEFAULT_MAX_NUDGES = 2
        const val REASON_MODEL_CALLS = "model calls"
    }
}
