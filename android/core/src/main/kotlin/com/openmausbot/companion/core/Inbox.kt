package com.openmausbot.companion.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * A bot asking for a password or key. The value itself never appears here: it
 * goes straight to the computer and is not added to the chat.
 */
@Serializable
data class SecretRequest(
    val target: String? = null,
    val label: String = "Password",
    val description: String = "",
    val placeholder: String = "",
    /** The bot's own words on why it needs it. */
    val reason: String? = null,
    /** "ref", "file" or "email"; absent for the computer's own provider keys. */
    val delivery: String? = null,
    val provided: Boolean? = null,
    val dismissed: Boolean? = null,
    val superseded: Boolean? = null,
    val resumed: Boolean? = null,
    val stopped: Boolean? = null,
    val error: String? = null,
) {
    val isOpen: Boolean
        get() = provided != true && dismissed != true && superseded != true && stopped != true

    /**
     * Only a secret the bot named itself may be typed on a phone. Provider keys
     * and mailbox passwords are refused by the computer from here.
     */
    val canBeTypedHere: Boolean
        get() = target == CUSTOM_TARGET && delivery != "email"

    /** Answered, but the bot could not carry on afterwards. */
    val needsRetry: Boolean
        get() = (provided == true || dismissed == true) && resumed != true && stopped != true && error != null

    companion object {
        const val CUSTOM_TARGET = "customSecret"
    }
}

/** A bot asking the person to sign in to a site, or to do one step by hand. */
@Serializable
data class SignInRequest(
    val url: String = "",
    val site: String = "",
    val reason: String? = null,
    /** Set when the bot asks for one step by hand rather than a sign-in. */
    val instruction: String? = null,
    val done: Boolean? = null,
    val cancelled: Boolean? = null,
    val superseded: Boolean? = null,
    val expired: Boolean? = null,
    val stopped: Boolean? = null,
    val answeredInChat: Boolean? = null,
    val savedLogin: String? = null,
    val resumed: Boolean? = null,
    val error: String? = null,
) {
    val isOpen: Boolean
        get() = done != true && cancelled != true && superseded != true && expired != true &&
            stopped != true && answeredInChat != true

    val needsRetry: Boolean
        get() = (done == true || cancelled == true) && resumed != true && stopped != true && error != null
}

@Serializable
data class InboxSender(val name: String = "", val botId: String? = null)

/** Where an inbox row came from, precise enough to open the message itself. */
@Serializable
data class InboxOrigin(
    val botId: String,
    val threadId: String,
    val title: String = "",
    val groupId: String? = null,
    val messageId: String? = null,
)

@Serializable
data class InboxRow(
    val id: String,
    val kind: String,
    val tab: String,
    val from: InboxSender = InboxSender(),
    val origin: InboxOrigin? = null,
    val text: String = "",
    val at: Double = 0.0,
    val unread: Boolean = false,
    val card: OptionCard? = null,
    val secret: SecretRequest? = null,
    val signIn: SignInRequest? = null,
)

/** `GET /api/inbox`. One row this build cannot read costs that row, not the list. */
@Serializable(with = InboxViewSerializer::class)
data class InboxView(val rows: List<InboxRow> = emptyList())

object InboxViewSerializer : KSerializer<InboxView> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("InboxView")

    override fun deserialize(decoder: Decoder): InboxView {
        val input = decoder as? JsonDecoder
            ?: throw SerializationException("InboxView can only be decoded from JSON")
        val rows = input.decodeJsonElement().jsonObject["rows"] as? JsonArray
            ?: throw SerializationException("InboxView.rows must be an array")
        return InboxView(rows.mapNotNull {
            runCatching { input.json.decodeFromJsonElement(InboxRow.serializer(), it) }.getOrNull()
        })
    }

    override fun serialize(encoder: Encoder, value: InboxView) {
        val output = encoder as? JsonEncoder
            ?: throw SerializationException("InboxView can only be encoded as JSON")
        output.encodeJsonElement(buildJsonObject {
            put("rows", JsonArray(value.rows.map { output.json.encodeToJsonElement(InboxRow.serializer(), it) }))
        })
    }
}

/** One thing a bot cannot go on without. */
data class NeedsYouItem(
    val id: String,
    val reason: Reason,
    val botId: String,
    val botName: String,
    val text: String,
    val at: Double,
    val threadId: String,
    val groupId: String? = null,
    /** Null when only the chat is known, never the message. */
    val messageId: String? = null,
) {
    enum class Reason { QUESTION, APPROVAL, SECRET, SIGN_IN, OTHER }
}

/** What a transcript message is still waiting on the person for, or null. */
val Message.openRequest: NeedsYouItem.Reason?
    get() = when {
        card?.isPending == true ->
            if (card.isPermission && card.questions.isEmpty()) NeedsYouItem.Reason.APPROVAL
            else NeedsYouItem.Reason.QUESTION
        secret?.isOpen == true -> NeedsYouItem.Reason.SECRET
        signIn?.isOpen == true -> NeedsYouItem.Reason.SIGN_IN
        else -> null
    }

private fun Message.requestText(): String =
    card?.let { it.subtitle.ifBlank { it.title } }
        ?: secret?.let { it.reason ?: it.label }
        ?: signIn?.let { it.instruction ?: it.site }
        ?: text.orEmpty()

/**
 * Everything waiting on the person, newest first.
 *
 * [inbox] is the computer's own list, which also covers chats this phone has
 * not loaded. A row whose message was just answered here leaves at once rather
 * than on the next refresh. Older computers have no such list ([inbox] null):
 * the loaded messages and each chat's "waiting on you" flag stand in for it.
 *
 * A row with no chat behind it is left out: there is nothing here to open.
 */
fun CompanionState.needsYou(inbox: InboxView?): List<NeedsYouItem> {
    if (inbox != null) {
        return inbox.rows.mapNotNull { row ->
            val origin = row.origin
            if (row.tab != "needs-you" || row.kind != "ask" || origin == null) return@mapNotNull null
            val local = origin.messageId?.let { id -> transcript(origin.threadId).firstOrNull { it.id == id } }
            if (local != null && local.wasSettled) return@mapNotNull null
            NeedsYouItem(
                id = row.id,
                reason = when {
                    row.secret != null -> NeedsYouItem.Reason.SECRET
                    row.signIn != null -> NeedsYouItem.Reason.SIGN_IN
                    row.card != null ->
                        if (row.card.isPermission && row.card.questions.isEmpty()) NeedsYouItem.Reason.APPROVAL
                        else NeedsYouItem.Reason.QUESTION
                    else -> NeedsYouItem.Reason.OTHER
                },
                botId = origin.botId,
                botName = row.from.name.ifBlank { bot(origin.botId)?.name.orEmpty() },
                text = row.text,
                at = row.at,
                threadId = origin.threadId,
                groupId = origin.groupId,
                messageId = origin.messageId,
            )
        }.sortedByDescending { it.at }
    }

    val threads = bots.flatMap { bot -> listOf(bot.threadId) + bot.tasks.orEmpty().map(BotTask::threadId) } +
        rooms.map(Room::threadId)
    val loaded = threads.distinct().flatMap { threadId ->
        val room = roomOwningTask(threadId)
        val owner = if (room == null) botForThread(threadId) else null
        visibleTranscript(threadId).mapNotNull { message ->
            val reason = message.openRequest ?: return@mapNotNull null
            NeedsYouItem(
                id = message.id,
                reason = reason,
                botId = message.from?.botId ?: owner?.id.orEmpty(),
                botName = message.from?.name ?: owner?.name ?: room?.name.orEmpty(),
                text = message.requestText(),
                at = message.at,
                threadId = threadId,
                groupId = room?.id,
                messageId = message.id,
            )
        }
    }
    val covered = loaded.mapTo(mutableSetOf(), NeedsYouItem::threadId)
    val flagged = bots.flatMap { bot ->
        bot.visibleTasks.filter { it.activity == WAITING_ON_YOU && it.threadId !in covered }.map { task ->
            NeedsYouItem(
                id = "waiting:${task.threadId}",
                reason = NeedsYouItem.Reason.OTHER,
                botId = bot.id,
                botName = bot.name,
                text = task.displayTitle,
                at = task.listStamp,
                threadId = task.threadId,
            )
        }
    }
    return (loaded + flagged).sortedByDescending { it.at }
}

/** Something a bot reported that the person has not read. It waits on no answer. */
private val InboxRow.isUnreadNews: Boolean get() = unread && tab == "info" && kind != "ask"

/**
 * These chats with the inbox's unread news marked on them. The computer files a
 * routine's finished report as a line in the inbox and leaves its chat read, so
 * without this the report is in the chat and nothing says so.
 */
fun CompanionState.withNews(inbox: InboxView?): CompanionState {
    val news = inbox?.rows.orEmpty().filter { it.isUnreadNews }.mapNotNullTo(mutableSetOf()) { it.origin?.threadId }
    if (news.isEmpty()) return this
    fun List<BotTask>.marked() = map {
        // A run's own chat is left out of the lists, but not while it holds something unread.
        if (it.threadId in news) it.copy(unread = true, routineRunId = null) else it
    }
    return copy(
        bots = bots.map { bot ->
            val tasks = bot.tasks?.marked()
            if (bot.threadId !in news && tasks == bot.tasks) bot
            else bot.copy(unread = bot.unread || bot.threadId in news, tasks = tasks)
        },
        rooms = rooms.map { room ->
            val tasks = room.tasks?.marked()
            if (room.threadId !in news && tasks == room.tasks) room else room.copy(unread = true, tasks = tasks)
        },
    )
}

/**
 * Chats the app marks for the person: unread, or waiting on an answer. A
 * notification about any other chat has nothing left to show inside the app.
 */
fun CompanionState.attentionThreadIds(inbox: InboxView?): Set<String> = buildSet {
    val marked = withNews(inbox)
    marked.bots.filter { it.hidden != true }.forEach { bot ->
        if (bot.tasks.orEmpty().any { it.unread != null }) {
            bot.visibleTasks.filter { it.unread == true }.mapTo(this, BotTask::threadId)
        } else if (bot.unread) {
            add(bot.threadId)
        }
    }
    // A group has one mark for all its conversations.
    marked.rooms.filter(Room::unread).forEach { room ->
        add(room.threadId)
        room.tasks.orEmpty().mapTo(this, BotTask::threadId)
    }
    needsYou(inbox).mapTo(this, NeedsYouItem::threadId)
}

/** The person already answered it here, whatever the last list said. */
private val Message.wasSettled: Boolean
    get() = openRequest == null && (card?.requestId != null || secret != null || signIn != null)

internal const val WAITING_ON_YOU = "waiting-on-you"

/** Chats currently flagged as waiting on the person; a change is worth asking the computer about. */
internal val CompanionState.waitingThreadIds: Set<String>
    get() = buildSet {
        bots.forEach { bot ->
            if (bot.activity == WAITING_ON_YOU) add(bot.threadId)
            bot.tasks.orEmpty().forEach { if (it.activity == WAITING_ON_YOU) add(it.threadId) }
        }
        rooms.forEach { room -> room.tasks.orEmpty().forEach { if (it.activity == WAITING_ON_YOU) add(it.threadId) } }
    }
