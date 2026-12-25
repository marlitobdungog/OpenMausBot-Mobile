package com.openmausbot.companion.ui

import com.openmausbot.companion.core.Bot
import com.openmausbot.companion.core.BotTask
import com.openmausbot.companion.core.Chat
import com.openmausbot.companion.core.CompanionState
import com.openmausbot.companion.core.NeedsYouItem
import com.openmausbot.companion.core.Room
import com.openmausbot.companion.core.displayTitle
import com.openmausbot.companion.core.forTask
import com.openmausbot.companion.core.isWorking
import com.openmausbot.companion.core.listStamp
import com.openmausbot.companion.core.routineRuns
import com.openmausbot.companion.core.visibleTasks

/** What a row in the chat list says about everything behind it, not only the chat last opened. */
internal data class RowMarks(
    val waiting: Boolean = false,
    val unread: Boolean = false,
    val working: Boolean = false,
) {
    operator fun plus(other: RowMarks) = RowMarks(
        waiting = waiting || other.waiting,
        unread = unread || other.unread,
        working = working || other.working,
    )
}

/** Where tapping a bot leads. */
internal sealed interface BotOpening {
    /** Straight to the message that is waiting. */
    data class Waiting(val item: NeedsYouItem) : BotOpening
    data class Show(val chat: Chat.BotChat) : BotOpening
}

/** A chat found by its title. */
internal data class ChatMatch(val bot: Bot, val task: BotTask)

/** The decisions behind the chat list, apart from the screen so they can be tested. */
internal object ChatListRules {
    const val NEEDS_YOU = "needs-you"
    const val GROUPS = "groups"
    const val GENERAL = "general"
    const val PINNED = "pinned"
    const val BOT_TO_BOT = "bot-to-bot"

    /** Closed until opened: these are looked into now and then, not read down. */
    private val startsCollapsed = setOf(NEEDS_YOU, GROUPS, BOT_TO_BOT)

    fun sectionId(name: String): String = "section:$name"

    fun isExpanded(id: String, toggled: Set<String>): Boolean = (id in startsCollapsed) == (id in toggled)

    fun marks(bot: Bot, needsYou: List<NeedsYouItem>): RowMarks {
        val tasks = bot.visibleTasks
        return RowMarks(
            waiting = needsYou.any { it.belongsTo(bot) },
            // Older computers only say it for the bot as a whole.
            unread = if (tasks.any { it.unread != null }) tasks.any { it.unread == true } else bot.unread,
            working = bot.busy == true || tasks.any { it.isWorking },
        )
    }

    fun marks(room: Room, needsYou: List<NeedsYouItem>) = RowMarks(
        waiting = needsYou.any { it.groupId == room.id },
        unread = room.unread,
        working = room.busyBotId != null,
    )

    /** What needs the person first, then what they have not read, then where they were. */
    fun opening(bot: Bot, needsYou: List<NeedsYouItem>, remembered: Chat): BotOpening {
        needsYou.firstOrNull { it.belongsTo(bot) }?.let { return BotOpening.Waiting(it) }
        val last = (remembered as? Chat.BotChat) ?: Chat.BotChat(bot)
        if (bot.visibleTasks.any { it.threadId == last.threadId && it.unread == true }) return BotOpening.Show(last)
        val unread = bot.visibleTasks.filter { it.unread == true }.maxByOrNull { it.listStamp }
            ?.let { bot.forTask(it.threadId) }
        return BotOpening.Show(unread?.let(Chat::BotChat) ?: last)
    }

    /** Everyone first, then the computer's own order. */
    fun groups(rooms: List<Room>): List<Room> = rooms.sortedBy { if (isEveryone(it)) 0 else 1 }

    fun isEveryone(room: Room): Boolean = room.dm != true && room.defaultKind == "team"

    fun memberBots(state: CompanionState, room: Room): List<Bot> = room.memberIds.mapNotNull { state.bot(it) }

    fun bots(state: CompanionState, query: String): List<Bot> = state.bots.filter {
        it.hidden != true && (it.name.contains(query, ignoreCase = true) || it.title.contains(query, ignoreCase = true))
    }

    fun rooms(state: CompanionState, query: String): List<Room> =
        groups(state.rooms.filter { it.dm != true && it.name.contains(query, ignoreCase = true) })

    fun chats(state: CompanionState, query: String): List<ChatMatch> = state.bots
        .filter { it.hidden != true }
        .flatMap { bot ->
            val runs = bot.routineRuns().map { it.runs.first() }
            (bot.visibleTasks + runs).distinctBy { it.threadId }.map { ChatMatch(bot, it) }
        }
        .filter { it.task.displayTitle.contains(query, ignoreCase = true) }
        .sortedByDescending { it.task.listStamp }
        .take(CHAT_MATCHES)

    fun reason(reason: NeedsYouItem.Reason): String = when (reason) {
        NeedsYouItem.Reason.QUESTION -> "Asked you"
        NeedsYouItem.Reason.APPROVAL -> "Needs your OK"
        NeedsYouItem.Reason.SECRET -> "Needs a password"
        NeedsYouItem.Reason.SIGN_IN -> "Needs you to sign in"
        NeedsYouItem.Reason.OTHER -> "Waiting for you"
    }

    /** What TalkBack says after a row's name; the marks themselves are only colour and shape. */
    fun spoken(marks: RowMarks): String? = listOfNotNull(
        "Waiting for you".takeIf { marks.waiting },
        "Unread".takeIf { marks.unread },
    ).joinToString(", ").ifEmpty { null }

    private fun NeedsYouItem.belongsTo(bot: Bot): Boolean = groupId == null &&
        (threadId == bot.threadId || bot.tasks.orEmpty().any { it.threadId == threadId })

    private const val CHAT_MATCHES = 30
}
