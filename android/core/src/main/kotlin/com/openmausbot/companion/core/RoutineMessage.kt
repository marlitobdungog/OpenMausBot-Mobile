package com.openmausbot.companion.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Which routine wrote a line in a bot's chat, and the chat its full run is in. */
@Serializable
data class AutomationLine(
    val name: String = "",
    val runId: String? = null,
    /** The run's own chat. */
    val executionThreadId: String? = null,
    val scheduledFor: Double? = null,
    /** The run waits on the person's answer. */
    val needsYou: Boolean? = null,
    val failed: Boolean? = null,
    /** Set with [failed] when some of the work was done. */
    val partial: Boolean? = null,
    /** This line repeats a card from the run's chat; answering it here answers the run. */
    val copyOf: String? = null,
)

/**
 * What a routine run was told to do, without the header the computer puts in
 * front of it. Display only: the stored message keeps the header.
 */
data class RoutineInstruction(val name: String, val prompt: String) {
    companion object {
        /** Matches the desktop's `routine-message.ts`. */
        private val HEADER = Regex(
            """^\[(?:Scheduled routine|Routine) ("(?:[^"\\]|\\.)*") — do this now:\]\n(?:Trigger id: [^\n]*\n)?""",
        )

        fun parse(text: String): RoutineInstruction? {
            val header = HEADER.find(text) ?: return null
            val name = runCatching {
                CompanionJson.parseToJsonElement(header.groupValues[1]).jsonPrimitive.contentOrNull
            }.getOrNull() ?: return null
            return RoutineInstruction(name, text.substring(header.range.last + 1).trim())
        }
    }
}

val Message.routineInstruction: RoutineInstruction?
    get() = if (role == Message.Role.USER && kind == Message.Kind.TEXT) text?.let(RoutineInstruction::parse) else null
