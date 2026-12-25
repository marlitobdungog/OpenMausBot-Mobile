package com.openmausbot.companion.ui

import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.openmausbot.companion.core.Chat
import com.openmausbot.companion.core.CompanionJson
import com.openmausbot.companion.core.Connection
import com.openmausbot.companion.core.Fleet
import com.openmausbot.companion.core.Message
import com.openmausbot.companion.core.Session
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The tabs, the chat list and the request cards, over a computer that lives in this test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class MainScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>(
        effectContext = object : MotionDurationScale { override val scaleFactor = 0f },
    )

    private val computer = FixtureComputer()

    @After
    fun stop() = computer.close()

    @Test
    fun `the list says who waits and opens the exact question`() {
        mount()
        compose.onNodeWithText("Needs you").assertIsDisplayed()
        // Closed by default: the question itself waits for a tap.
        assertTrue(compose.onAllNodesWithText("Which hotel should I book?").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Needs you").performClick()
        compose.onNodeWithText("Which hotel should I book?").performClick()
        compose.waitUntil(5_000) { computer.asked("/api/threads/trip/messages") }
        awaitText("Trip to Cebu")
        compose.onNodeWithText("Trip to Cebu").assertIsDisplayed()
    }

    @Test
    fun `a routine's report marks its bot unread until the chat is opened`() {
        mount()
        val unreadPiper = hasText("Piper") and hasStateDescription("Unread")
        compose.waitUntil(5_000) { compose.onAllNodes(unreadPiper).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(unreadPiper).performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { computer.asked("/api/bots/piper/read") }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Piper").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(unreadPiper).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun `group chats stay folded, with Everyone first once opened`() {
        mount()
        assertTrue(compose.onAllNodesWithText("Everyone").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Group chats").performClick()
        val everyone = compose.onNodeWithText("Everyone").fetchSemanticsNode().positionInRoot.y
        val standup = compose.onNodeWithText("Standup").fetchSemanticsNode().positionInRoot.y
        assertTrue(everyone < standup)
    }

    @Test
    fun `the tabs switch and say which one is open`() {
        mount()
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("Connected Apps", ignoreCase = true).assertIsDisplayed()
        compose.onNode(hasText("Chats")).performClick()
        compose.onNodeWithText("Needs you").assertIsDisplayed()
        compose.onNode(hasText("Chats") and isSelectable()).assertIsSelected()
    }

    @Test
    fun `routines open on the one that failed, title and reason in view`() {
        mount()
        compose.onNodeWithText("Routines").performClick()
        awaitText("Had a problem")
        compose.onNodeWithText("Had a problem").assertIsDisplayed()
        compose.onNodeWithText("The backup server did not answer", substring = true).assertIsDisplayed()
    }

    @Test
    fun `every chat can be searched from the history sheet`() {
        mount()
        compose.onNodeWithText("Scout").performClick()
        awaitText("Trip to Cebu")
        compose.onNodeWithText("Trip to Cebu").performClick()
        compose.onNodeWithText("All chats and search").performClick()
        compose.onNodeWithText("Scout's chats").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasContentDescription("Search chats")).performTextInput("laptop")
        compose.onNodeWithText("Compare laptop prices").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Main").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `routine runs are left out of the bot's chats and found under all chats`() {
        mount()
        compose.onNodeWithText("Scout").performClick()
        awaitText("Trip to Cebu")
        compose.onNodeWithText("Trip to Cebu").performClick()
        compose.onNodeWithText("Compare laptop prices").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Morning news").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("All chats and search").performClick()
        compose.onNodeWithText("2 runs").performScrollTo().performClick()
        compose.waitForIdle()
        val older = DateUtils.formatDateTime(
            compose.activity,
            computer.bots[1].tasks!!.first { it.threadId == "news-1" }.createdAt.toLong(),
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
        )
        compose.onNodeWithText(older).performScrollTo().performClick()
        compose.waitUntil(5_000) { computer.asked("/api/threads/news-1/messages") }
    }

    @Test
    fun `a routine's report names its routine and opens that run with its trigger`() {
        mount()
        compose.onNodeWithText("Scout").performClick()
        awaitText("Trip to Cebu")
        compose.onNodeWithText("Trip to Cebu").performClick()
        compose.onNodeWithText("Main").performClick()
        awaitText("Three stories today.")
        compose.onNodeWithText("Morning news").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("do this now", substring = true).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithText("See run").performClick()
        awaitText("Routine · Morning news")
        assertTrue(computer.asked("/api/threads/news-1/messages"))
        // The trigger itself, without the header the computer adds.
        compose.onNodeWithText(FixtureComputer.INSTRUCTION).assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Trigger id", substring = true).fetchSemanticsNodes().isEmpty())
        val short = compose.onNodeWithText(FixtureComputer.INSTRUCTION).fetchSemanticsNode().size.height
        compose.onNodeWithText("Show full message").performClick()
        compose.onNodeWithText("Show less").assertExists()
        assertTrue(compose.onNodeWithText(FixtureComputer.INSTRUCTION).fetchSemanticsNode().size.height > short)
    }

    @Test
    fun `the bot's name opens its chats, Main first`() {
        mount()
        compose.onNodeWithText("Ada").performClick()
        awaitText("Put the new build on staging.")
        compose.onNodeWithContentDescription("Options for Ada").assertIsDisplayed()
        compose.onNode(hasStateDescription("Other chats: Unread")).performClick()
        compose.onNodeWithText("Chats with Ada").assertIsDisplayed()
        compose.onNodeWithText("Release notes").performClick()
        compose.waitUntil(5_000) { computer.asked("/api/threads/notes/messages") }
    }

    @Test
    fun `an unprotected network never gets a password field`() {
        // The fixture is plain HTTP, which others on the network could read.
        mount()
        compose.onNodeWithText("Needs you").performClick()
        compose.onNodeWithText("Staging login").performClick()
        awaitText(Session.UNPROTECTED_ROUTE_MESSAGE)
        assertTrue(compose.onAllNodesWithText("Password").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Send").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a password is hidden as it is typed and sent only once there is one`() {
        val scene = WiringScene(
            connection = Connection.parse("https://bots.example.com"),
            fleet = Fleet(computer.bots, emptyList()),
        )
        val request = CompanionJson.decodeFromString<Message>(
            """{"id":"m","role":"bot","kind":"secret","at":1,"secret":${FixtureComputer.SECRET}}""",
        )
        compose.setContent {
            CompositionLocalProvider(LocalCompanion provides scene.environment) {
                CompanionTheme(darkTheme = true) { SecretCard(Chat.BotChat(computer.bots[2]), request) }
            }
        }
        compose.onNodeWithText("I need it to deploy the new build.").assertIsDisplayed()
        compose.onNodeWithText("Send").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("hunter2")
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().config
        assertTrue(SemanticsProperties.Password in field)
        assertEquals("•••••••", field[SemanticsProperties.EditableText].text)
        compose.onNodeWithText("Send").assertIsEnabled()
    }

    private fun awaitText(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun mount() {
        val scene = computer.scene()
        compose.setContent {
            CompositionLocalProvider(LocalCompanion provides scene.environment) {
                CompanionTheme(darkTheme = true) { PairedScreen(resolution = null, bondGeneration = 0, onCommit = { _, _ -> }) }
            }
        }
        compose.runOnIdle { scene.session.connect() }
        awaitText("Needs you")
        compose.waitForIdle()
    }
}
