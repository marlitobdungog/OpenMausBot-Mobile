package com.openmausbot.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmausbot.companion.R
import com.openmausbot.companion.core.BotTask
import com.openmausbot.companion.core.Chat
import com.openmausbot.companion.core.ChatTarget
import com.openmausbot.companion.core.NeedsYouItem
import com.openmausbot.companion.core.displayTitle
import com.openmausbot.companion.core.isArchived
import com.openmausbot.companion.core.isWorking
import com.openmausbot.companion.core.listStamp
import com.openmausbot.companion.core.routineName
import com.openmausbot.companion.core.routineRuns
import com.openmausbot.companion.core.target
import com.openmausbot.companion.core.threadGroups
import kotlinx.coroutines.launch

/** Which chats the sheet under the bot's name lists, and what it calls them. */
internal object ChatHistoryRules {
    const val MAIN = "Main"

    /** Recent chats shown before "All chats and search" takes over. */
    const val LIMIT = 8

    /** Routines shown beside them, one row each. They never take an ordinary chat's place. */
    const val ROUTINE_LIMIT = 4

    fun isMain(chat: Chat, threadId: String): Boolean =
        chat is Chat.BotChat && chat.bot.mainThreadId == threadId

    fun title(chat: Chat, task: BotTask): String =
        if (isMain(chat, task.threadId)) MAIN else task.routineName ?: task.displayTitle

    fun title(chat: Chat): String = if (isMain(chat, chat.threadId)) MAIN else chat.threadTitle

    /** The open chat is one run of a routine. */
    fun isRoutineRun(chat: Chat): Boolean =
        chat is Chat.BotChat && chat.bot.tasks.orEmpty().any { it.threadId == chat.threadId && it.routineRunId != null }

    /**
     * Main first, then newest. A chat that is waiting, unread or open now is
     * listed however old it is; put-away chats are under "All chats". A routine
     * has one row, its latest run, so a frequent one does not bury the rest.
     */
    fun chats(chat: Chat, needsYou: List<NeedsYouItem>): List<BotTask> {
        val waiting = needsYou.mapTo(mutableSetOf(), NeedsYouItem::threadId)
        val all = when (chat) {
            is Chat.BotChat -> chat.bot.threadGroups().flatMap { it.tasks }.filter { it.routineRunId == null }
            is Chat.RoomChat -> chat.room.tasks.orEmpty()
        }.sortedByDescending { it.listStamp }
        val (main, others) = all.partition { isMain(chat, it.threadId) }
        fun mustShow(task: BotTask) = task.threadId == chat.threadId || task.unread == true || task.threadId in waiting
        val (kept, rest) = others.partition(::mustShow)
        val shown = (kept + rest.take((LIMIT - main.size - kept.size).coerceAtLeast(0))).toSet()
        val routines = (chat as? Chat.BotChat)?.bot?.routineRuns().orEmpty()
        val latest = routines.mapNotNull { routine -> routine.runs.firstOrNull { !it.isArchived } }.take(ROUTINE_LIMIT)
        val runs = (latest + routines.flatMap { it.runs }.filter(::mustShow)).distinctBy { it.threadId }
        return main + (others.filter { it in shown } + runs).sortedByDescending { it.listStamp }
    }

    /** What the bot's other chats hold while this one is open. */
    fun elsewhere(chat: Chat, needsYou: List<NeedsYouItem>): RowMarks {
        val others = when (chat) {
            is Chat.BotChat -> chat.bot.tasks.orEmpty()
            is Chat.RoomChat -> chat.room.tasks.orEmpty()
        }.filter { it.threadId != chat.threadId }
        val ids = others.mapTo(mutableSetOf(), BotTask::threadId)
        return RowMarks(
            waiting = needsYou.any { it.threadId in ids },
            unread = others.any { it.unread == true && (it.routineRunId == null || it.hasUnreadReport) },
        )
    }
}

/** A bot's (or group's) chats, opened from its name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatHistorySheet(
    chat: Chat,
    needsYou: List<NeedsYouItem>,
    canStartChat: Boolean,
    onSelect: (ChatTarget) -> Unit,
    onOpenAll: () -> Unit,
    onStartChat: () -> Unit,
    onDismiss: () -> Unit,
) {
    val session = LocalCompanion.current.session
    val scope = rememberCoroutineScope()
    var switching by remember { mutableStateOf(false) }
    val chats = remember(chat, needsYou) { ChatHistoryRules.chats(chat, needsYou) }
    val waiting = remember(needsYou) { needsYou.mapTo(mutableSetOf(), NeedsYouItem::threadId) }
    val now = remember(chats) { System.currentTimeMillis() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            text = "Chats with ${chat.name}",
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp).semantics { heading() },
        )
        // The list gives way first: the two actions below it are always in reach.
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(chats, key = { it.threadId }) { task ->
                ChatHistoryRow(
                    title = ChatHistoryRules.title(chat, task),
                    task = task,
                    current = task.threadId == chat.threadId,
                    waiting = task.threadId in waiting,
                    now = now,
                    onClick = {
                        if (task.threadId == chat.threadId) {
                            onDismiss()
                        } else if (!switching) {
                            switching = true
                            scope.launch {
                                try {
                                    switchTask(session, task, chat)?.let { onSelect(it.target) }
                                } finally {
                                    switching = false
                                }
                            }
                        }
                    },
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        SheetAction("All chats and search", rememberVectorPainter(Icons.Filled.Search), leads = true, onClick = onOpenAll)
        SheetAction("New chat", painterResource(R.drawable.ic_new_chat), enabled = canStartChat, onClick = onStartChat)
    }
}

@Composable
private fun ChatHistoryRow(
    title: String,
    task: BotTask,
    current: Boolean,
    waiting: Boolean,
    now: Long,
    onClick: () -> Unit,
) {
    val unread = task.unread == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (current) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) {
                selected = current
                ChatListRules.spoken(RowMarks(waiting = waiting, unread = unread))?.let { stateDescription = it }
            }
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = if (current || unread) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (task.routineRunId != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoutineMark()
                    Text("Routine", fontSize = 13.sp, color = secondaryTint)
                }
            }
        }
        if (task.isWorking) {
            Text("Working", fontSize = 13.sp, color = statusColors.ok)
        } else {
            Text(RelativeStamp.list(task.listStamp, now), fontSize = 13.sp, color = secondaryTint)
        }
        if (waiting) WaitingMark() else if (unread) UnreadDot()
    }
}

/** The clock that sets a routine's chat apart from an ordinary one. */
@Composable
internal fun RoutineMark(modifier: Modifier = Modifier, contentDescription: String? = null) {
    Icon(
        painterResource(R.drawable.ic_schedule),
        contentDescription = contentDescription,
        tint = secondaryTint,
        modifier = modifier.size(14.dp),
    )
}

@Composable
private fun SheetAction(
    text: String,
    icon: Painter,
    enabled: Boolean = true,
    leads: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.4f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(text, fontSize = 16.sp, color = tint, modifier = Modifier.weight(1f))
        if (leads) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = secondaryTint)
    }
}
