package com.openmausbot.companion.core

import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

/** What is waiting on the person: the computer's list, its stand-in for older computers, and the answers. */
@OptIn(ExperimentalCoroutinesApi::class)
class InboxTest {
    @Test
    fun onlyOpenAsksCountAndOneUnreadableRowDoesNotCostTheList() {
        val view = CompanionJson.decodeFromString<InboxView>(
            """{"anchor":3,"rows":[
              {"id":"m1","kind":"ask","tab":"needs-you","from":{"name":"Scout","botId":"b1"},
               "origin":{"botId":"b1","threadId":"t1","title":"Trip","messageId":"m1"},
               "text":"Which hotel?","at":10,"unread":true,"card":{"title":"Question","subtitle":"Which hotel?","options":["A"],"requestId":"r1"}},
              {"id":"m2","kind":"ask","tab":"needs-you","from":{"name":"Ada","botId":"b2"},
               "origin":{"botId":"b2","threadId":"t2","title":"Build","groupId":"g1","messageId":"m2"},
               "text":"Staging login","at":20,"unread":true,"secret":{"target":"customSecret","label":"Staging login","savedAt":4}},
              {"id":"bad","kind":"ask","tab":"needs-you","at":"not a number"},
              {"id":"m3","kind":"result","tab":"info","from":{"name":"Ada"},"text":"Done","at":30,"unread":true},
              {"id":"m4","kind":"ask","tab":"needs-you","from":{"name":"Someone"},"text":"Wants access","at":40,"unread":true}
            ]}""",
        )

        assertEquals(listOf("m1", "m2", "m3", "m4"), view.rows.map(InboxRow::id))
        val waiting = CompanionState().needsYou(view)
        assertEquals(listOf("m2", "m1"), waiting.map(NeedsYouItem::id))
        assertEquals(listOf(NeedsYouItem.Reason.SECRET, NeedsYouItem.Reason.QUESTION), waiting.map(NeedsYouItem::reason))
        assertEquals("g1", waiting.first().groupId)
    }

    @Test
    fun aCardAnsweredHereLeavesTheListBeforeTheComputerRefreshesIt() {
        val open = message("m1", card = OptionCard("Bash", "ls", listOf("Allow"), requestId = "r1", tool = "Bash"))
        val state = CompanionState(bots = listOf(bot("b1", "t1")), messages = mapOf("t1" to listOf(open)))
        val view = InboxView(listOf(InboxRow(
            id = "m1", kind = "ask", tab = "needs-you", at = 1.0, card = open.card,
            origin = InboxOrigin("b1", "t1", messageId = "m1"),
        )))

        assertEquals(NeedsYouItem.Reason.APPROVAL, state.needsYou(view).single().reason)
        val answered = state.apply(Frame.MessagePatch("t1", open.copy(card = open.card!!.copy(answered = "allow"))))
        assertTrue(answered.needsYou(view).isEmpty())
    }

    @Test
    fun unreadNewsMarksItsChatAndNothingElse() {
        fun row(thread: String, kind: String = "result", tab: String = "info", unread: Boolean = true) =
            InboxRow(id = "row-$thread", kind = kind, tab = tab, unread = unread, origin = InboxOrigin("b1", thread))
        fun task(id: String, run: String? = null) = BotTask(id, id, 1.0, unread = false, routineRunId = run)
        val state = CompanionState(
            bots = listOf(
                bot("b1", "main").copy(tasks = listOf(task("main"), task("report"), task("run", run = "r1"), task("read"))),
                bot("b2", "other"),
            ),
        )
        val inbox = InboxView(listOf(
            row("report"), row("run"), row("read", unread = false), row("main", kind = "ask", tab = "needs-you"),
        ))

        val marked = state.withNews(inbox)
        val tasks = marked.bots.first().visibleTasks
        assertEquals(listOf("report", "run"), tasks.filter { it.unread == true }.map { it.threadId })
        assertEquals(state.bots.last(), marked.bots.last())
        assertEquals(setOf("main", "report", "run"), state.attentionThreadIds(inbox))
        assertEquals(state, state.withNews(null))
    }

    @Test
    fun anOlderComputerFallsBackToLoadedCardsAndWaitingFlags() {
        val state = CompanionState(
            bots = listOf(bot("b1", "t1").copy(tasks = listOf(
                BotTask("t1", "Main", 1.0, activity = "waiting-on-you"),
                BotTask("t9", "Not loaded", 5.0, activity = "waiting-on-you"),
                BotTask("t8", "Idle", 9.0, activity = "idle"),
            ))),
            messages = mapOf("t1" to listOf(message("m1", signIn = SignInRequest(site = "example.com")))),
        )

        val waiting = state.needsYou(null)
        assertEquals(listOf("t9", "t1"), waiting.map(NeedsYouItem::threadId))
        assertNull(waiting.first().messageId)
        assertEquals(NeedsYouItem.Reason.SIGN_IN, waiting.last().reason)
        assertEquals("example.com", waiting.last().text)
    }

    @Test
    fun passwordAndSignInMessagesDecodeAndKnowWhatThePhoneMayAnswer() {
        val secret = CompanionJson.decodeFromString<Message>(
            """{"id":"m","role":"bot","kind":"secret","at":1,"secret":{"target":"customSecret","label":"Login","description":"d",
               "placeholder":"","helpUrl":"","delivery":"ref","reason":"To deploy","requestKey":"k"}}""",
        )
        assertEquals(Message.Kind.SECRET, secret.kind)
        assertEquals(NeedsYouItem.Reason.SECRET, secret.openRequest)
        assertTrue(secret.secret!!.canBeTypedHere)
        assertFalse(secret.secret!!.copy(target = "openaiApiKey").canBeTypedHere)
        assertFalse(secret.secret!!.copy(delivery = "email").canBeTypedHere)
        assertNull(secret.copy(secret = secret.secret!!.copy(provided = true)).openRequest)

        val signIn = CompanionJson.decodeFromString<Message>(
            """{"id":"m","role":"bot","kind":"signin","at":1,"signIn":{"url":"https://a.test","site":"a.test","place":"vm"}}""",
        )
        assertEquals(NeedsYouItem.Reason.SIGN_IN, signIn.openRequest)
        assertNull(signIn.copy(signIn = signIn.signIn!!.copy(answeredInChat = true)).openRequest)
    }

    @Test
    fun answersReachTheCardRoutesAndAPasswordNeverTravelsAnUnencryptedNetwork() = runTest {
        MockWebServer().use { server ->
            server.start()
            val lan = requireNotNull(Connection.parse(server.url("/").toString()))
            val client = CompanionClient(lan, "token")
            repeat(4) { server.enqueue(MockResponse().setBody("{}")) }
            client.saveSecret("b1", "t1", "m1", "hunter2")
            client.dismissSecret("b1", "t1", "m1")
            client.answerSignIn("b1", "t1", "m2", done = true)
            client.answerSignIn("b1", "t1", "m2", done = false)
            val sent = List(4) { assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)) }
            assertEquals(
                listOf(
                    "/api/bots/b1/secret-cards/m1/save", "/api/bots/b1/secret-cards/m1/dismiss",
                    "/api/bots/b1/sign-in-cards/m2/done", "/api/bots/b1/sign-in-cards/m2/cancel",
                ),
                sent.map { it.path },
            )
            assertEquals("""{"threadId":"t1","value":"hunter2"}""", sent.first().body.readUtf8())

            val office = requireNotNull(Connection.parse("http://192.168.1.20:3000"))
            assertFalse(office.canCarrySecrets)
            assertTrue(requireNotNull(Connection.parse("https://bots.example.com")).canCarrySecrets)
            val session = session(office)
            assertEquals(Session.UNPROTECTED_ROUTE_MESSAGE, session.saveSecret("b1", "t1", "m1", "hunter2"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun theListFollowsTheStreamInOneRequestPerBurstAndSurvivesABlip() = runTest {
        val frames = Channel<StreamFrame>(Channel.UNLIMITED)
        val answers = ArrayDeque<() -> InboxView>()
        var asked = 0
        val session = session(events = frames.consumeAsFlow()) {
            asked += 1
            answers.removeFirst().invoke()
        }
        val one = InboxView(listOf(InboxRow("m1", "ask", "needs-you")))
        answers += { one }
        session.connect()
        frames.send(StreamFrame(Frame.Hello("s:1", resumed = true), 1))
        runCurrent()
        assertEquals(one, session.inbox.value)

        // A blip keeps the list; five frames of one card are one request.
        answers += { throw APIError.Transport("offline", null) }
        repeat(5) { frames.send(StreamFrame(Frame.MessagePatch("t1", message("m1", signIn = SignInRequest())), 2 + it)) }
        advanceTimeBy(1_000)
        assertEquals(2, asked)
        assertEquals(one, session.inbox.value)

        // Streaming text says nothing about what is waiting.
        frames.send(StreamFrame(Frame.Message("t1", message("m5")), 8))
        advanceTimeBy(1_000)
        assertEquals(2, asked)

        answers += { throw APIError.Status(404, null) }
        frames.send(StreamFrame(Frame.BotDeleted("b1"), 9))
        advanceTimeBy(1_000)
        assertNull(session.inbox.value)
        session.disconnect()
    }

    private suspend fun TestScope.session(
        connection: Connection = requireNotNull(Connection.parse("https://bots.example.com")),
        events: Flow<StreamFrame> = emptyFlow(),
        inbox: suspend (CompanionClient) -> InboxView = { InboxView() },
    ) = Session(
        scope = backgroundScope,
        connectionStore = object : ConnectionStore {
            override suspend fun load() = connection
            override suspend fun save(connection: Connection) = Unit
            override suspend fun clear() = Unit
        },
        tokenStore = object : TokenStore {
            override suspend fun save(connectionId: String, token: String) = Unit
            override suspend fun read(connectionId: String) = TokenStore.ReadResult.Found("token")
            override suspend fun remove(connectionId: String) = Unit
        },
        onboardingStore = InMemoryOnboardingStore(),
        deviceNameProvider = { "Pixel" },
        eventsFn = { _, _, _ -> events },
        hydrateFn = { _, _ -> Fleet(emptyList(), emptyList()) },
        instancesFn = { emptyList() },
        inboxFn = inbox,
        metadataFn = { throw APIError.Status(404) },
    ).also { it.awaitRestored() }

    private fun message(id: String, card: OptionCard? = null, signIn: SignInRequest? = null) = Message(
        id = id, role = Message.Role.BOT, kind = Message.Kind.TEXT, at = 1.0, card = card, signIn = signIn,
    )

    private fun bot(id: String, threadId: String) = Bot(
        id = id, threadId = threadId, name = id, title = "", description = "", notifications = true, color = "green",
        unread = false, modelSelection = ModelSelection("instance", "model"), createdAt = 1.0,
    )
}
