package com.openmausbot.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmausbot.companion.R
import com.openmausbot.companion.core.AutomationLine
import com.openmausbot.companion.core.CompanionState
import com.openmausbot.companion.core.Message
import com.openmausbot.companion.core.ThreadRef

/** How a routine's lines read in a chat, matching the web app. */
internal object RoutineLineRules {
    enum class Status(val label: String) { NEEDS_YOU("needs you"), FAILED("didn't finish"), PARTIAL("partly done") }

    /** A trigger longer than this shows its first [SHOWN_LINES]. */
    private const val LONG_CHARS = 600
    private const val LONG_LINES = 8
    const val SHOWN_LINES = 7

    fun isLong(prompt: String): Boolean = prompt.length > LONG_CHARS || prompt.lines().size > LONG_LINES

    /** [transcript] is the chat the line is in: a question is settled once the person wrote after it. */
    fun status(message: Message, line: AutomationLine, transcript: List<Message>): Status? = when {
        line.partial == true -> Status.PARTIAL
        line.failed == true -> Status.FAILED
        line.needsYou != true -> null
        message.card?.isPending
            ?: (line.copyOf != null || transcript.none { it.role == Message.Role.USER && it.at > message.at }) -> Status.NEEDS_YOU
        else -> null
    }

    /** The run's own chat, or null once it is gone from the computer. */
    fun run(line: AutomationLine, state: CompanionState): ThreadRef? {
        val threadId = line.executionThreadId ?: return null
        val bot = state.bots.firstOrNull { bot ->
            bot.threadId == threadId || bot.tasks.orEmpty().any { it.threadId == threadId }
        } ?: return null
        return ThreadRef(botId = bot.id, threadId = threadId, title = line.name)
    }
}

/** Above a line a routine wrote: which routine, when, and the way to its full run. */
@Composable
internal fun RoutineCaption(
    line: AutomationLine,
    at: Double,
    status: RoutineLineRules.Status?,
    onOpenRun: (() -> Unit)?,
) {
    val tint = when (status) {
        null -> MaterialTheme.colorScheme.primary
        RoutineLineRules.Status.FAILED -> MaterialTheme.colorScheme.error
        else -> statusColors.attentionText
    }
    Box(
        modifier = Modifier
            .heightIn(min = if (onOpenRun != null) MIN_TOUCH_TARGET else 0.dp)
            .then(if (onOpenRun != null) Modifier.clickable(role = Role.Button, onClick = onOpenRun) else Modifier)
            .semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .background(secondaryTint.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_bolt), contentDescription = "Routine", tint = tint, modifier = Modifier.size(14.dp))
            Text(
                line.name,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text("· ${RelativeStamp.time(line.scheduledFor ?: at)}", fontSize = 12.sp, maxLines = 1, color = secondaryTint)
            status?.let { Text("· ${it.label}", fontSize = 12.sp, maxLines = 1, color = tint) }
            if (onOpenRun != null) {
                Text("See run", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** What started a run: the person's own words. A long one shows its beginning, and the rest on a tap. */
@Composable
internal fun RoutineTriggerBody(messageId: String, prompt: String) {
    var expanded by rememberSaveable(messageId) { mutableStateOf(false) }
    val long = remember(prompt) { RoutineLineRules.isLong(prompt) }
    Column {
        SelectionContainer {
            Text(
                prompt,
                fontSize = 17.sp,
                color = BubbleColor.mineText,
                maxLines = if (long && !expanded) RoutineLineRules.SHOWN_LINES else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (long) {
            Box(
                modifier = Modifier
                    .heightIn(min = MIN_TOUCH_TARGET)
                    .clickable(role = Role.Button) { expanded = !expanded },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    if (expanded) "Show less" else "Show full message",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BubbleColor.mineText,
                )
            }
        }
    }
}
