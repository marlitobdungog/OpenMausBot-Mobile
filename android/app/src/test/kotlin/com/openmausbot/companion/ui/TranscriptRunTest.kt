package com.openmausbot.companion.ui

import com.openmausbot.companion.core.BotTask
import com.openmausbot.companion.core.Chat
import com.openmausbot.companion.core.Message
import com.openmausbot.companion.core.Room
import com.openmausbot.companion.core.Sender
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * DELTA-06: where a run of bubbles ends, pinned against `endsRun` in
 * `ios/App/ChatView.swift`.
 *
 * The Swift asks three questions of the *next* message and none of this one:
 * a different role ends the run, a different speaker ends the run, and anything
 * that is not text ends the run. Everything else continues it, which is what
 * gives a stretch of replies one tail instead of one per bubble.
 */
class TranscriptRunTest {

    @Test
    fun `the last message always ends the run`() {
        // iOS: `guard index + 1 < messages.count else { return true }`.
        val messages = listOf(botText("m1"), botText("m2"))
        assertTrue(TranscriptLayout.endsRun(messages, 1))
        assertTrue(TranscriptLayout.endsRun(listOf(botText("only")), 0))
        assertTrue(TranscriptLayout.endsRun(emptyList(), 0))
    }

    @Test
    fun `two texts from the same side are one run`() {
        val messages = listOf(botText("m1"), botText("m2"))
        assertFalse(TranscriptLayout.endsRun(messages, 0))
    }

    @Test
    fun `the run ends where the side changes`() {
        // iOS: `if this.role != next.role { return true }`.
        assertTrue(TranscriptLayout.endsRun(listOf(botText("m1"), userText("m2")), 0))
        assertTrue(TranscriptLayout.endsRun(listOf(userText("m1"), botText("m2")), 0))
    }

    @Test
    fun `in a room the run ends where the speaker changes`() {
        // iOS: `if this.from?.name != next.from?.name { return true }`.
        val nora = Sender(botId = "bot-1", name = "Nora", color = "green")
        val ravi = Sender(botId = "bot-2", name = "Ravi", color = "cyan")
        assertTrue(
            TranscriptLayout.endsRun(listOf(botText("m1", nora), botText("m2", ravi)), 0),
        )
        assertFalse(
            TranscriptLayout.endsRun(listOf(botText("m1", nora), botText("m2", nora)), 0),
        )
        // A bot chat attributes nothing, so both sides are null and match.
        assertFalse(TranscriptLayout.endsRun(listOf(botText("m1"), botText("m2")), 0))
        // Named then unnamed is still a change.
        assertTrue(TranscriptLayout.endsRun(listOf(botText("m1", nora), botText("m2")), 0))
    }

    @Test
    fun `a card or a tool chip between two texts breaks the run visually`() {
        // iOS: `return next.kind != .text`.
        assertTrue(TranscriptLayout.endsRun(listOf(botText("m1"), botActivity("m2")), 0))
        assertTrue(TranscriptLayout.endsRun(listOf(botText("m1"), botOptions("m2")), 0))
        assertTrue(TranscriptLayout.endsRun(listOf(botText("m1"), botScreen("m2")), 0))
        assertTrue(TranscriptLayout.endsRun(listOf(botText("m1"), botUnknown("m2")), 0))
    }

    @Test
    fun `what this message is never matters — only what the next one is`() {
        // The Swift reads `this.role` and `this.from`, never `this.kind`. A tool
        // chip followed by more of the same bot's text does not end the run, and
        // the bubble that eventually does end it is the one that gets the tail.
        val messages = listOf(botActivity("m1"), botText("m2"))
        assertFalse(TranscriptLayout.endsRun(messages, 0))
        assertTrue(TranscriptLayout.endsRun(messages, 1))
    }

    @Test
    fun `an index off the end of the transcript ends the run rather than throwing`() {
        assertTrue(TranscriptLayout.endsRun(listOf(botText("m1")), 5))
        assertTrue(TranscriptLayout.endsRun(listOf(botText("m1")), -1))
    }

    @Test
    fun `the tail hangs on the speaker's own side, and only at the end of a run`() {
        // iOS: `SpeechBubble(tail: tailed ? (mine ? .trailing : .leading) : .none)`.
        assertEquals(BubbleTail.TRAILING, TranscriptLayout.tail(userText("m1"), endsRun = true))
        assertEquals(BubbleTail.LEADING, TranscriptLayout.tail(botText("m1"), endsRun = true))
        assertEquals(BubbleTail.NONE, TranscriptLayout.tail(userText("m1"), endsRun = false))
        assertEquals(BubbleTail.NONE, TranscriptLayout.tail(botText("m1"), endsRun = false))
    }
}

/** What the composer's + and the header's menu offer, and when a new chat may start. */
class ChatActionsTest {

    @Test
    fun `the + adds to the message and shares the chat, for bots and groups alike`() {
        for (chat in listOf(Chat.BotChat(bot(name = "Scout")), Chat.RoomChat(taskCapableRoom()))) {
            val actions = sheet(chat)
            assertEquals(
                listOf(ChatActionId.PHOTOS, ChatActionId.FILES, ChatActionId.SHARE_MARKDOWN, ChatActionId.SHARE_JSON),
                actions.map { it.id },
            )
            assertEquals(
                listOf("Photo Library", "Choose File", "Share transcript", "Share as JSON"),
                actions.map { it.title },
            )
            assertEquals("This chat as Markdown", actions[2].subtitle)
        }
    }

    @Test
    fun `a running bot can be interrupted, an idle bot and a group cannot`() {
        val interrupt = sheet(Chat.BotChat(bot(busy = true))).last()
        assertEquals(ChatActionId.INTERRUPT, interrupt.id)
        assertEquals("Stop the current turn", interrupt.subtitle)
        assertTrue(interrupt.destructive)
        assertFalse(sheet(Chat.BotChat(bot())).any { it.id == ChatActionId.INTERRUPT })
        val busyRoom = Chat.RoomChat(taskCapableRoom().copy(busyBotId = "bot-1"))
        assertFalse(sheet(busyRoom).any { it.id == ChatActionId.INTERRUPT })
    }

    @Test
    fun `the header menu is about the bot, so a group has none`() {
        val menu = ChatActions.menu(Chat.BotChat(bot(name = "Scout")))
        assertEquals(
            listOf("Call", "Watch computer", "What this bot does", "Bot settings"),
            menu.map { it.title },
        )
        assertEquals(emptyList(), ChatActions.menu(Chat.RoomChat(taskCapableRoom())))
    }

    @Test
    fun `an unanswered question stops a group's new chat, and only a group's`() {
        val group = Chat.RoomChat(taskCapableRoom())
        assertFalse(ChatActions.canStartChat(group, hasPendingApproval = true))
        assertTrue(ChatActions.canStartChat(group, hasPendingApproval = false))
        assertTrue(ChatActions.canStartChat(Chat.BotChat(bot()), hasPendingApproval = true))
    }

    @Test
    fun `a busy chat, a DM and an older room cannot start a new one`() {
        assertFalse(ChatActions.canStartChat(Chat.BotChat(bot(busy = true)), hasPendingApproval = false))
        assertFalse(ChatActions.canStartChat(Chat.RoomChat(taskCapableRoom().copy(busyBotId = "bot-1")), false))
        assertFalse(ChatActions.canStartChat(Chat.RoomChat(taskCapableRoom().copy(dm = true)), false))
        assertFalse(ChatActions.canStartChat(Chat.RoomChat(room()), false))
    }

    private fun sheet(chat: Chat) = ChatActions.sheet(chat, canAddAttachment = true)

    private fun taskCapableRoom(): Room =
        room().copy(tasks = listOf(BotTask("thread-room-1", "Plan", 0.0)))
}

private fun botText(id: String, from: Sender? = null): Message = Message(
    id = id,
    role = Message.Role.BOT,
    kind = Message.Kind.TEXT,
    at = 1.0,
    text = "hello",
    from = from,
)

private fun userText(id: String): Message = Message(
    id = id,
    role = Message.Role.USER,
    kind = Message.Kind.TEXT,
    at = 1.0,
    text = "hello",
)

private fun botActivity(id: String): Message =
    botText(id).copy(kind = Message.Kind.ACTIVITY, text = null)

private fun botOptions(id: String): Message =
    botText(id).copy(kind = Message.Kind.OPTIONS, text = null)

private fun botScreen(id: String): Message =
    botText(id).copy(kind = Message.Kind.SCREEN, text = null)

private fun botUnknown(id: String): Message = botText(id).copy(kind = Message.Kind.UNKNOWN)
