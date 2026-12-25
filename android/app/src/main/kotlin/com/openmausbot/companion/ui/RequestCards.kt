package com.openmausbot.companion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmausbot.companion.core.Chat
import com.openmausbot.companion.core.Message
import com.openmausbot.companion.core.SecretRequest
import com.openmausbot.companion.core.Session
import com.openmausbot.companion.core.SignInRequest
import kotlinx.coroutines.launch

/** What the request cards say; what they may do is on the request itself. */
internal object RequestCardRules {
    const val ANSWER_ON_COMPUTER = "For your safety, this one is typed in on your computer."

    fun secretReason(secret: SecretRequest): String =
        secret.reason?.takeIf(String::isNotBlank) ?: secret.description

    fun secretOutcome(secret: SecretRequest): String = when {
        secret.superseded == true -> "Replaced by a newer request"
        secret.provided == true -> if (secret.error != null && secret.resumed != true) "Saved, but the bot couldn't go on" else "Saved"
        secret.dismissed == true -> "Skipped"
        else -> "The task was stopped"
    }

    fun signInTitle(request: SignInRequest): String = when {
        !request.instruction.isNullOrBlank() -> request.instruction.orEmpty()
        request.site.isNotBlank() -> "Sign in to ${request.site}"
        else -> "Sign in"
    }

    fun signInOutcome(request: SignInRequest): String = when {
        request.superseded == true -> "Replaced by a newer request"
        request.answeredInChat == true -> "Answered in the chat"
        request.done == true -> "Done"
        request.cancelled == true -> "Skipped"
        request.expired == true -> "Nobody answered in time"
        else -> "The task was stopped"
    }
}

/**
 * A bot asking for a password. What is typed goes straight to the computer: it
 * is not added to the chat, not kept in saved state, and gone from here once
 * sent. A connection others could read is refused before anything is sent.
 */
@Composable
internal fun SecretCard(chat: Chat, message: Message) {
    val secret = message.secret ?: return
    val session = LocalCompanion.current.session
    val connection by session.connection.collectAsState()
    val focus = LocalFocusManager.current
    // Deliberately not rememberSaveable: saved state is written to disk.
    var value by remember(message.id) { mutableStateOf("") }
    val answer = rememberAnswer(message.id)
    val botId = chat.askingBot(message)

    RequestCard(open = secret.isOpen) {
        Text(secret.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        if (!secret.isOpen) {
            Settled(RequestCardRules.secretOutcome(secret), secret.error.takeIf { secret.needsRetry }, answer) {
                session.resumeSecret(botId, chat.threadId, message.id)
            }
            return@RequestCard
        }
        RequestCardRules.secretReason(secret).takeIf(String::isNotBlank)?.let {
            Text(it, fontSize = 15.sp, color = secondaryTint)
        }
        val typedHere = secret.canBeTypedHere && connection?.canCarrySecrets == true
        val send = {
            focus.clearFocus()
            answer.send {
                session.saveSecret(botId, chat.threadId, message.id, value.trim()).also { if (it == null) value = "" }
            }
        }
        if (typedHere) {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text("Password") },
                singleLine = true,
                enabled = !answer.sending,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { if (value.isNotBlank()) send() }),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                text = if (secret.canBeTypedHere) Session.UNPROTECTED_ROUTE_MESSAGE else RequestCardRules.ANSWER_ON_COMPUTER,
                fontSize = 15.sp,
            )
        }
        ErrorLine(answer.error ?: secret.error)
        Answers(
            skipEnabled = !answer.sending,
            onSkip = { answer.send { session.dismissSecret(botId, chat.threadId, message.id) } },
            confirm = if (typedHere) "Send" else null,
            confirmEnabled = !answer.sending && value.isNotBlank(),
            onConfirm = send,
        )
    }
}

/** A bot asking the person to sign in somewhere, or do one step, on the computer it works on. */
@Composable
internal fun SignInCard(chat: Chat, message: Message) {
    val request = message.signIn ?: return
    val session = LocalCompanion.current.session
    val answer = rememberAnswer(message.id)
    val botId = chat.askingBot(message)

    RequestCard(open = request.isOpen) {
        Text(
            RequestCardRules.signInTitle(request),
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        if (!request.isOpen) {
            Settled(RequestCardRules.signInOutcome(request), request.error.takeIf { request.needsRetry }, answer) {
                session.answerSignIn(botId, chat.threadId, message.id, done = request.done == true)
            }
            return@RequestCard
        }
        request.reason?.takeIf(String::isNotBlank)?.let { Text(it, fontSize = 15.sp, color = secondaryTint) }
        Text("Do this on the bot's computer, then tap Done. The bot never sees your password.", fontSize = 15.sp)
        ErrorLine(answer.error ?: request.error)
        Answers(
            skipEnabled = !answer.sending,
            onSkip = { answer.send { session.answerSignIn(botId, chat.threadId, message.id, done = false) } },
            confirm = "Done",
            confirmEnabled = !answer.sending,
            onConfirm = { answer.send { session.answerSignIn(botId, chat.threadId, message.id, done = true) } },
        )
    }
}

private fun Chat.askingBot(message: Message): String = when (this) {
    is Chat.BotChat -> bot.id
    is Chat.RoomChat -> message.from?.botId.orEmpty()
}

/** One answer on its way at a time, and what went wrong with the last one. */
private class Answer(private val launch: (suspend () -> Unit) -> Unit) {
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun send(request: suspend () -> String?) {
        if (sending) return
        sending = true
        error = null
        launch {
            try {
                error = request()
            } finally {
                sending = false
            }
        }
    }
}

@Composable
private fun rememberAnswer(messageId: String): Answer {
    val scope = rememberCoroutineScope()
    return remember(messageId) { Answer { body -> scope.launch { body() } } }
}

@Composable
private fun RequestCard(open: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (open) statusColors.attentionContainer else MaterialTheme.colorScheme.surfaceContainer, shape)
            .border(1.dp, if (open) statusColors.attentionOutline else MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun Settled(outcome: String, error: String?, answer: Answer, retry: suspend () -> String?) {
    Text(outcome, fontSize = 14.sp, color = secondaryTint)
    if (error == null) return
    ErrorLine(answer.error ?: error)
    TextButton(onClick = { answer.send(retry) }, enabled = !answer.sending) { Text("Try again") }
}

@Composable
private fun ErrorLine(text: String?) {
    text ?: return
    Text(
        text = text,
        fontSize = 14.sp,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun Answers(
    skipEnabled: Boolean,
    onSkip: () -> Unit,
    confirm: String?,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = onSkip,
            enabled = skipEnabled,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.weight(1f).heightIn(min = MIN_TOUCH_TARGET),
        ) { Text("Skip") }
        if (confirm != null) {
            Button(
                onClick = onConfirm,
                enabled = confirmEnabled,
                modifier = Modifier.weight(1.8f).heightIn(min = MIN_TOUCH_TARGET),
            ) { Text(confirm) }
        }
    }
}
