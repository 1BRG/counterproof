package dev.counterproof.app.ai.executor

import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import kotlin.time.Instant

/**
 * The only code that touches Koog's message constructors (blueprint Section 6.2, the serialisation fallback).
 *
 * - **Level 1**: [encode] stores `Json.encodeToString(Message.Assistant.serializer(), message)` (without the provider's
 *   raw response) in [RecordedTurn.assistantJson]; [decode] reads it back.
 * - **Level 2**: [encode] always fills [RecordedTurn.text], [RecordedTurn.toolCalls] and the token counts as well, and
 *   [decode] falls back to [build] when the primary form is missing or no longer decodes (a Koog upgrade).
 */
object AssistantCodec {
    /** Level 2 messages carry this timestamp: a recording must never depend on the wall clock. */
    val FIXED_TIMESTAMP: Instant = Instant.fromEpochMilliseconds(0)

    fun encode(message: Message.Assistant): RecordedTurn {
        val stripped = message.copy(rawResponse = null)
        val text = message.parts.filterIsInstance<MessagePart.Text>().joinToString("\n") { it.text }.ifEmpty { null }
        val calls = message.parts.filterIsInstance<MessagePart.Tool.Call>().map {
            RecordedToolCall(id = it.id.orEmpty(), tool = it.tool, argsJson = it.args)
        }
        return RecordedTurn(
            assistantJson = AgentRecordingJson.json.encodeToString(Message.Assistant.serializer(), stripped),
            text = text,
            toolCalls = calls,
            inputTokens = message.metaInfo.inputTokensCount,
            outputTokens = message.metaInfo.outputTokensCount,
        )
    }

    /** The recorded message: Level 1 when [RecordedTurn.assistantJson] is present and decodes, else Level 2. */
    fun decode(turn: RecordedTurn): Message.Assistant = turn.assistantJson?.let(::decodeLevel1)
        ?: build(turn.text, turn.toolCalls, turn.inputTokens, turn.outputTokens)

    /** Level 2: the assistant message rebuilt from its text and tool calls. */
    fun build(
        text: String?,
        toolCalls: List<RecordedToolCall>,
        inputTokens: Int? = null,
        outputTokens: Int? = null,
    ): Message.Assistant {
        val parts = buildList<MessagePart.ResponsePart> {
            if (!text.isNullOrEmpty() || toolCalls.isEmpty()) add(MessagePart.Text(text.orEmpty()))
            for (call in toolCalls) add(MessagePart.Tool.Call(call.id.ifEmpty { null }, call.tool, call.argsJson))
        }
        val total = if (inputTokens != null && outputTokens != null) inputTokens + outputTokens else null
        val meta = ResponseMetaInfo(FIXED_TIMESTAMP, total, inputTokens, outputTokens)
        return Message.Assistant(parts, meta, if (toolCalls.isEmpty()) "stop" else "tool_calls")
    }

    private fun decodeLevel1(json: String): Message.Assistant? = try {
        AgentRecordingJson.json.decodeFromString(Message.Assistant.serializer(), json)
    } catch (e: IllegalArgumentException) {
        // SerializationException is an IllegalArgumentException: the stored form no longer matches Koog's model.
        null
    }
}
