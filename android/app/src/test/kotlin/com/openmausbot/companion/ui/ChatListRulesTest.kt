package com.openmausbot.companion.ui

import com.openmausbot.companion.core.Bot
import com.openmausbot.companion.core.BotTask
import com.openmausbot.companion.core.Chat
import com.openmausbot.companion.core.CompanionState
import com.openmausbot.companion.core.NeedsYouItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the chat list marks, where a tap leads, and what a search finds. */
class ChatListRulesTest {
    private val scout = bot(id = "scout", name = "Scout").copy(
        threadId = "main",
        tasks = listOf(
            BotTask(threadId = "main", title = "Main", createdAt = 1.0, updatedAt = 10.0),
            BotTask(threadId = "launch", title = "Launch plan", createdAt = 2.0, updatedAt = 30.0),
            BotTask(threadId = "tests", title = "Test run", createdAt = 3.0, updatedAt = 20.0),
        ),
    )

    private fun Bot.unread(vararg threads: String) =
        copy(tasks = tasks!!.map { it.copy(unread = it.threadId in threads) })

    private fun waiting(threadId: String, groupId: String? = null) = NeedsYouItem(
        id = "ask-$threadId",
        reason = NeedsYouItem.Reason.QUESTION,
        botId = "scout",
        botName = "Scout",
        text = "Which one?",
        at = 1.0,
        threadId = threadId,
        groupId = groupId,
    )

    @Test
    fun `needs you, group chats and bot-to-bot start closed, everything else open`() {
        for (id in listOf(ChatListRules.NEEDS_YOU, ChatListRules.GROUPS, ChatListRules.BOT_TO_BOT)) {
            assertFalse(ChatListRules.isExpanded(id, emptySet()), id)
            assertTrue(ChatListRules.isExpanded(id, setOf(id)), id)
        }
        val section = ChatListRules.sectionId("Work")
        for (id in listOf(ChatListRules.GENERAL, ChatListRules.PINNED, section)) {
            assertTrue(ChatListRules.isExpanded(id, emptySet()), id)
            assertFalse(ChatListRules.isExpanded(id, setOf(id)), id)
        }
    }

    @Test
    fun `a section named like a built-in one folds on its own`() {
        assertFalse(ChatListRules.sectionId("groups") == ChatListRules.GROUPS)
    }

    @Test
    fun `a bot is marked for any of its chats, not only the open one`() {
        assertEquals(RowMarks(unread = true), ChatListRules.marks(scout.unread("tests"), emptyList()))
        assertEquals(RowMarks(waiting = true), ChatListRules.marks(scout.unread(), listOf(waiting("launch"))))
        assertEquals(RowMarks(), ChatListRules.marks(scout.unread(), listOf(waiting("someone-else"))))
    }

    @Test
    fun `an older computer's bot-level unread still counts`() {
        assertTrue(ChatListRules.marks(scout.copy(unread = true), emptyList()).unread)
        // Once chats speak for themselves, the bot's own flag is not needed.
        assertFalse(ChatListRules.marks(scout.unread().copy(unread = true), emptyList()).unread)
    }

    @Test
    fun `a question asked in a group marks the group, not the bot`() {
        val item = waiting("launch", groupId = "room-1")
        assertFalse(ChatListRules.marks(scout.unread(), listOf(item)).waiting)
        assertTrue(ChatListRules.marks(room(), listOf(item)).waiting)
    }

    @Test
    fun `tapping a bot goes to what waits, then to what is unread, then back to where you were`() {
        val last = Chat.BotChat(scout)
        assertEquals(
            BotOpening.Waiting(waiting("tests")),
            ChatListRules.opening(scout.unread("launch"), listOf(waiting("tests")), last),
        )
        val unread = scout.unread("launch", "tests")
        assertEquals("launch", shown(ChatListRules.opening(unread, emptyList(), last)))
        assertEquals("main", shown(ChatListRules.opening(scout.unread(), emptyList(), last)))
    }

    @Test
    fun `an unread chat you were last in opens before a newer unread one`() {
        val unread = scout.unread("launch", "tests")
        val last = Chat.BotChat(unread.copy(threadId = "tests"))
        assertEquals("tests", shown(ChatListRules.opening(unread, emptyList(), last)))
    }

    private fun shown(opening: BotOpening) = assertIs<BotOpening.Show>(opening).chat.threadId

    @Test
    fun `Everyone leads the groups and the rest keep their order`() {
        val everyone = room().copy(id = "all", defaultKind = "team")
        val rooms = listOf(room().copy(id = "a"), everyone, room().copy(id = "b"))
        assertEquals(listOf("all", "a", "b"), ChatListRules.groups(rooms).map { it.id })
    }

    @Test
    fun `a group stacks the members it can find, in its own order`() {
        val state = CompanionState(bots = listOf(bot(id = "a"), bot(id = "b"), bot(id = "c").copy(hidden = true)))
        val members = ChatListRules.memberBots(state, room().copy(memberIds = listOf("c", "a", "missing", "b")))
        assertEquals(listOf("c", "a", "b"), members.map { it.id })
    }

    @Test
    fun `search finds bots by name or role, groups by name and chats by title`() {
        val state = CompanionState(
            bots = listOf(scout.copy(title = "Research"), bot(id = "gone", name = "Scout two").copy(hidden = true)),
            rooms = listOf(room().copy(id = "r", name = "Launch room"), room().copy(id = "dm", name = "Launch dm", dm = true)),
        )
        assertEquals(listOf("scout"), ChatListRules.bots(state, "sco").map { it.id })
        assertEquals(listOf("scout"), ChatListRules.bots(state, "RESEARCH").map { it.id })
        assertEquals(listOf("r"), ChatListRules.rooms(state, "launch").map { it.id })
        assertEquals(listOf("launch"), ChatListRules.chats(state, "launch").map { it.task.threadId })
        assertEquals(emptyList(), ChatListRules.chats(state, "zebra"))
    }

    @Test
    fun `the marks are spoken, because colour alone says nothing to TalkBack`() {
        assertNull(ChatListRules.spoken(RowMarks(working = true)))
        assertEquals("Waiting for you, Unread", ChatListRules.spoken(RowMarks(waiting = true, unread = true)))
    }
}

/** Which chats the sheet under the bot's name lists. */
class ChatHistoryRulesTest {
    private val many = bot(id = "scout").copy(
        threadId = "main",
        mainThreadId = "main",
        tasks = listOf(BotTask(threadId = "main", title = "Hello there", createdAt = 0.0)) +
            (1..12).map { BotTask(threadId = "t$it", title = "Chat $it", createdAt = it.toDouble()) },
    )

    private fun ids(bot: Bot, needsYou: List<NeedsYouItem> = emptyList()) =
        ChatHistoryRules.chats(Chat.BotChat(bot), needsYou).map { it.threadId }

    private fun waiting(threadId: String) =
        NeedsYouItem("i", NeedsYouItem.Reason.APPROVAL, "scout", "Scout", "OK?", 1.0, threadId)

    @Test
    fun `Main leads and the newest follow, up to the limit`() {
        val ids = ids(many)
        assertEquals(ChatHistoryRules.LIMIT, ids.size)
        assertEquals(listOf("main", "t12", "t11"), ids.take(3))
        assertEquals("Main", ChatHistoryRules.title(Chat.BotChat(many)))
    }

    @Test
    fun `an old chat that waits, is unread or is open is still listed`() {
        val bot = many.copy(
            threadId = "t1",
            tasks = many.tasks!!.map { if (it.threadId == "t2") it.copy(unread = true) else it },
        )
        val ids = ids(bot, listOf(waiting("t3")))
        assertEquals(ChatHistoryRules.LIMIT, ids.size)
        assertTrue(ids.containsAll(listOf("t1", "t2", "t3")))
    }

    private fun run(id: String, routine: String, at: Double) =
        BotTask(threadId = id, title = "$routine · Dec 25, 6:02 PM", createdAt = at, routineRunId = "run-$id")

    @Test
    fun `a routine has one row, its latest run, and takes no chat's place`() {
        val bot = many.copy(tasks = many.tasks!! + (1..30).map { run("bump$it", "Free bump", 100.0 + it) } + run("news", "News", 11.5))
        val chat = Chat.BotChat(bot)
        val ids = ids(bot)
        assertEquals(listOf("main", "bump30", "t12", "news", "t11"), ids.take(5))
        assertEquals(ChatHistoryRules.LIMIT + 2, ids.size)
        assertEquals("Free bump", ChatHistoryRules.title(chat, bot.tasks!!.first { it.threadId == "bump30" }))
        assertFalse(ChatHistoryRules.isRoutineRun(chat))
    }

    @Test
    fun `an older run is listed while it is open or waiting`() {
        val runs = (1..5).map { run("bump$it", "Free bump", 100.0 + it) }
        val bot = many.copy(threadId = "bump2", tasks = many.tasks!! + runs)
        assertEquals(listOf("bump5", "bump3", "bump2"), ids(bot, listOf(waiting("bump3"))).filter { it.startsWith("bump") })
        assertTrue(ChatHistoryRules.isRoutineRun(Chat.BotChat(bot)))
    }

    @Test
    fun `the header marks the other chats only`() {
        val chat = Chat.BotChat(many)
        assertEquals(RowMarks(), ChatHistoryRules.elsewhere(chat, listOf(waiting("main"))))
        assertEquals(RowMarks(waiting = true), ChatHistoryRules.elsewhere(chat, listOf(waiting("t4"))))
    }
}

/**
 * The header's two faces, and the one transition that changes what the list shows.
 */
class RosterBarTest {

    @Test
    fun `the bar starts closed and empty`() {
        val bar = RosterBar()
        assertFalse(bar.searchOpen)
        assertEquals("", bar.query)
    }

    @Test
    fun `opening search keeps whatever was typed`() {
        val bar = RosterBar(query = "scout").openSearch()
        assertTrue(bar.searchOpen)
        assertEquals("scout", bar.query)
    }

    @Test
    fun `Cancel closes the field and clears the query`() {
        val bar = RosterBar(searchOpen = true, query = "scout").cancelSearch()
        assertFalse(bar.searchOpen)
        assertEquals("", bar.query)
    }

    @Test
    fun `typing does not disturb whether the field is open`() {
        assertTrue(RosterBar(searchOpen = true).typed("no").searchOpen)
        assertFalse(RosterBar().typed("no").searchOpen)
    }
}
