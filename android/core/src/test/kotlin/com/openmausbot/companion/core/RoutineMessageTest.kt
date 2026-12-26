package com.openmausbot.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoutineMessageTest {
    private fun message(json: String): Message = CompanionJson.decodeFromString(json)

    @Test
    fun aRoutinesReportNamesItsRoutineAndRun() {
        // As a 0.1.212 computer sends it.
        val line = message(
            """{"id":"m","at":2,"role":"bot","kind":"text","text":"Done","automation":{"routineId":"r","runId":"run",
               "name":"Daily report","trigger":"manual","executionThreadId":"t","scheduledFor":1798198037810}}""",
        ).automation
        assertEquals(AutomationLine("Daily report", "run", "t", 1798198037810.0), line)
        assertNull(message("""{"id":"m","at":2,"role":"bot","kind":"text","text":"Hi"}""").automation)
    }

    @Test
    fun theInstructionLosesItsHeaderAndOnlyThat() {
        fun parsed(text: String) = RoutineInstruction.parse(text)
        val prompt = "Brief me\n\nSecond paragraph."
        assertEquals(
            RoutineInstruction("Daily \"shop\" report", prompt),
            parsed("[Routine \"Daily \\\"shop\\\" report\" — do this now:]\nTrigger id: 82a5\n$prompt"),
        )
        assertEquals(RoutineInstruction("News", prompt), parsed("[Scheduled routine \"News\" — do this now:]\n$prompt"))
        assertNull(parsed("Look at [Routine \"News\" — do this now:]\n$prompt"))
        assertNull(parsed(prompt))
        // Only what was sent to the bot is an instruction.
        val quoted = Message("m", Message.Role.BOT, Message.Kind.TEXT, 1.0, text = "[Routine \"News\" — do this now:]\nHi")
        assertNull(quoted.routineInstruction)
        assertEquals("News", previewText(quoted.copy(role = Message.Role.USER)))
    }

    @Test
    fun aReportNeverFoldsIntoAnotherTurn() {
        val report = Message("report", Message.Role.BOT, Message.Kind.TEXT, 1.0, text = "Done", turnId = "t", automation = AutomationLine("News"))
        val answer = Message("answer", Message.Role.BOT, Message.Kind.TEXT, 2.0, text = "Hi", turnId = "t", turnTerminal = true)
        assertEquals(listOf("report", "answer"), transcriptRows(listOf(report, answer), ActivityDetail.REDUCED).map { it.id })
    }
}
