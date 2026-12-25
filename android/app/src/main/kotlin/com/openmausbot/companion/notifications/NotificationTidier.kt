package com.openmausbot.companion.notifications

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.openmausbot.companion.core.Session
import com.openmausbot.companion.core.attentionThreadIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** A bot notification that is in the shade now. */
data class PostedNotification(val threadId: String, val kind: String?, val postedAtMillis: Long) {
    val isBlocking: Boolean get() = kind == "approval" || kind == "question"
}

interface PostedNotifications {
    /** Takes every bot notification that [settled] accepts out of the shade. */
    fun removeWhere(settled: (PostedNotification) -> Boolean)
}

/**
 * Takes a notification out of the shade once the app has nothing to show for it.
 *
 * Android draws the dot on the launcher icon for as long as a notification is in
 * the shade, and only a tap on the notification itself removes it. Without this,
 * reading the chat in the app, or on the computer, leaves the dot behind.
 *
 * Two rules:
 *  - a chat that stops being unread or waiting loses its notifications at once,
 *    with the app in front or not;
 *  - while the app is in front, a notification whose chat has no mark goes too.
 *    Some never get one: the computer announces a finished routine without
 *    marking its chat unread. In the background that notification stays, since
 *    it is the only sign the person gets.
 */
internal class NotificationTidier(
    private val session: Session,
    private val posted: PostedNotifications,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) : DefaultLifecycleObserver {
    private var inFront: Job? = null

    fun start() {
        scope.launch {
            var before = emptySet<String>()
            combine(session.state, session.inbox) { state, inbox -> state.attentionThreadIds(inbox) }
                .distinctUntilChanged()
                .collect { marked ->
                    val settled = before - marked
                    before = marked
                    if (settled.isNotEmpty()) posted.removeWhere { it.threadId in settled }
                }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        inFront?.cancel()
        inFront = scope.launch {
            while (true) {
                sweep()
                delay(GRACE_MILLIS)
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        inFront?.cancel()
        inFront = null
    }

    private fun sweep() {
        // Before the chats have loaded, "no mark" means nothing.
        if (session.status.value != Session.Status.Live) return
        val inbox = session.inbox.value
        val marked = session.state.value.attentionThreadIds(inbox)
        val newest = now() - GRACE_MILLIS
        posted.removeWhere {
            it.threadId !in marked &&
                it.postedAtMillis <= newest &&
                // Without the computer's list, a question can be open in a chat this phone has not loaded.
                (inbox != null || !it.isBlocking)
        }
    }

    companion object {
        /** Long enough for a new notification's banner to be seen and for its chat to be marked. */
        const val GRACE_MILLIS = 5_000L
    }
}

internal fun installNotificationTidier(
    lifecycle: Lifecycle,
    session: Session,
    posted: PostedNotifications,
    scope: CoroutineScope,
): NotificationTidier = NotificationTidier(session, posted, scope).also {
    it.start()
    lifecycle.addObserver(it)
}
