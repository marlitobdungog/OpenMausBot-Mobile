package com.openmausbot.companion.ui

import com.openmausbot.companion.core.AutomationLine
import com.openmausbot.companion.core.BotTask
import com.openmausbot.companion.core.CompanionState
import com.openmausbot.companion.core.Message
import com.openmausbot.companion.core.ThreadRef
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class RoutineLineRulesTest {
    private val report = Message("m", Message.Role.BOT, Message.Kind.TEXT, 10.0, text = "Which one?")
    private fun status(line: AutomationLine, vararg later: Message) =
        RoutineLineRules.status(report, line, listOf(report) + later)

    @Test
    fun `a question is marked until the person writes back`() {
        val asking = AutomationLine("News", needsYou = true)
        val reply = Message("u", Message.Role.USER, Message.Kind.TEXT, 11.0, text = "The first")
        assertEquals(RoutineLineRules.Status.NEEDS_YOU, status(asking))
        assertNull(status(asking, reply))
        assertEquals(RoutineLineRules.Status.NEEDS_YOU, status(asking.copy(copyOf = "card"), reply))
    }

    @Test
    fun `a run that did not finish says so`() {
        assertNull(status(AutomationLine("News")))
        assertEquals(RoutineLineRules.Status.FAILED, status(AutomationLine("News", failed = true)))
        assertEquals(RoutineLineRules.Status.PARTIAL, status(AutomationLine("News", failed = true, partial = true)))
    }

    @Test
    fun `only a long trigger is cut short`() {
        assertFalse(RoutineLineRules.isLong("Read the front pages.\n".repeat(7)))
        assertTrue(RoutineLineRules.isLong("Read the front pages.\n".repeat(9)))
        assertTrue(RoutineLineRules.isLong("x".repeat(601)))
    }

    @Test
    fun `the run opens only while its chat is there`() {
        val bot = bot(id = "b").copy(tasks = listOf(BotTask(threadId = "run", title = "News", createdAt = 0.0, routineRunId = "r")))
        val state = CompanionState(bots = listOf(bot))
        assertEquals(ThreadRef("b", "run", "News"), RoutineLineRules.run(AutomationLine("News", executionThreadId = "run"), state))
        assertNull(RoutineLineRules.run(AutomationLine("News", executionThreadId = "gone"), state))
    }
}
