package com.openmausbot.companion.notifications

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.lifecycle.Lifecycle
import com.openmausbot.companion.core.Fleet
import com.openmausbot.companion.core.Frame
import com.openmausbot.companion.core.InboxOrigin
import com.openmausbot.companion.core.InboxRow
import com.openmausbot.companion.core.InboxView
import com.openmausbot.companion.core.StreamFrame
import com.openmausbot.companion.lifecycle.FakeStream
import com.openmausbot.companion.lifecycle.TestOwner
import com.openmausbot.companion.lifecycle.bot
import com.openmausbot.companion.lifecycle.hello
import com.openmausbot.companion.lifecycle.notify
import com.openmausbot.companion.lifecycle.session
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The reported bug: a dot on the launcher icon with nothing new inside the app.
 * Android draws that dot for every notification still in the shade, so these
 * read the real shade after a real [LocalNotificationPoster] posted to it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationTidierTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val shade get() = app.getSystemService(NotificationManager::class.java)
        .activeNotifications.map { it.tag }

    @BeforeTest
    fun allowNotifications() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private inner class Scene(val stream: FakeStream, val owner: TestOwner, val test: TestScope) {
        fun send(vararg frames: StreamFrame) {
            frames.forEach(stream::emit)
            test.runCurrent()
        }

        fun open() {
            owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            test.runCurrent()
        }

        fun leave() {
            owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            test.runCurrent()
        }

        fun pass(millis: Long) {
            test.advanceTimeBy(millis)
            test.runCurrent()
        }
    }

    /** A live session behind Home, with the tidier installed. */
    private suspend fun TestScope.scene(inbox: (suspend () -> InboxView)? = null): Scene {
        val stream = FakeStream()
        val poster = LocalNotificationPoster(app)
        val fleet: suspend () -> Fleet = { Fleet(listOf(bot()), emptyList()) }
        val session = if (inbox == null) session(stream, poster, hydrate = fleet)
        else session(stream, poster, hydrate = fleet, inbox = inbox)
        val owner = TestOwner()
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        // The shade stamps real time; virtual time only has to run ahead of it.
        val started = System.currentTimeMillis()
        val tidier = NotificationTidier(session, poster, backgroundScope) {
            started + testScheduler.currentTime
        }
        tidier.start()
        owner.registry.addObserver(tidier)
        session.connect()
        session.awaitRestored()
        runCurrent()
        return Scene(stream, owner, this).also { it.send(hello("s:1", resumed = false)) }
    }

    private fun unread(value: Boolean, seq: Int) = StreamFrame(Frame.Bot(bot(unread = value)), seq)

    @Test
    fun `reading the chat anywhere clears its notifications, even in the background`() = runTest {
        val scene = scene()
        scene.send(notify("done", 2), unread(true, 3))
        scene.send(notify("done", 4))
        assertEquals(listOf("openmaus.t1.2", "openmaus.t1.4"), shade.sorted())
        scene.send(unread(false, 5))
        assertEquals(emptyList(), shade)
    }

    @Test
    fun `an unread chat keeps its notification while the app is open`() = runTest {
        val scene = scene()
        scene.send(notify("done", 2), unread(true, 3))
        scene.pass(10_000)
        scene.open()
        scene.pass(20_000)
        assertEquals(listOf("openmaus.t1.2"), shade)
    }

    @Test
    fun `a notification whose chat was never marked stays until the app opens`() = runTest {
        val scene = scene()
        scene.send(notify("done", 2))
        scene.pass(60_000)
        assertEquals(listOf("openmaus.t1.2"), shade)
        scene.open()
        assertEquals(emptyList(), shade)
    }

    @Test
    fun `one that arrives while the app is open is shown first, then cleared`() = runTest {
        val scene = scene()
        scene.open()
        scene.send(notify("done", 2))
        assertEquals(listOf("openmaus.t1.2"), shade)
        scene.pass(12_000)
        assertEquals(emptyList(), shade)
    }

    @Test
    fun `nothing more is cleared after leaving the app`() = runTest {
        val scene = scene()
        scene.open()
        scene.leave()
        scene.send(notify("done", 2))
        scene.pass(60_000)
        assertEquals(listOf("openmaus.t1.2"), shade)
    }

    @Test
    fun `an open question keeps its notification until it is answered`() = runTest {
        var rows = listOf(
            InboxRow(
                id = "r1", kind = "ask", tab = "needs-you",
                origin = InboxOrigin(botId = "b1", threadId = "t1"),
            ),
        )
        val scene = scene { InboxView(rows) }
        scene.send(notify("question", 2))
        scene.pass(10_000)
        scene.open()
        scene.pass(20_000)
        assertEquals(listOf("openmaus.t1.2"), shade)

        rows = emptyList()
        // Any blocking frame makes the app ask for the list again.
        scene.send(StreamFrame(Frame.BotDeleted("other"), 3))
        scene.pass(2_000)
        assertEquals(emptyList(), shade)
    }

    @Test
    fun `a routine's unread report keeps its notification until it is read`() = runTest {
        var rows = listOf(
            InboxRow(
                id = "r1", kind = "result", tab = "info", unread = true,
                origin = InboxOrigin(botId = "b1", threadId = "t1"),
            ),
        )
        val scene = scene { InboxView(rows) }
        scene.send(notify("done", 2))
        scene.pass(10_000)
        scene.open()
        scene.pass(20_000)
        assertEquals(listOf("openmaus.t1.2"), shade)

        // Read on the computer.
        rows = emptyList()
        scene.send(StreamFrame(Frame.Unknown("notifications.read"), 3))
        scene.pass(2_000)
        assertEquals(emptyList(), shade)
    }

    @Test
    fun `without the computer's list a question is never cleared by guesswork`() = runTest {
        val scene = scene()
        scene.send(notify("question", 2))
        scene.pass(10_000)
        scene.open()
        scene.pass(20_000)
        assertEquals(listOf("openmaus.t1.2"), shade)
    }
}
