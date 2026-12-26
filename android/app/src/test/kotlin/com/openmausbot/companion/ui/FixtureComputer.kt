package com.openmausbot.companion.ui

import com.openmausbot.companion.core.Bot
import com.openmausbot.companion.core.BotTask
import com.openmausbot.companion.core.CompanionJson
import com.openmausbot.companion.core.Connection
import com.openmausbot.companion.core.Fleet
import com.openmausbot.companion.core.Frame
import com.openmausbot.companion.core.StreamFrame
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

/**
 * A small team on a loopback server: enough bots, groups, routines and open
 * questions to fill the main screens.
 */
internal class FixtureComputer : AutoCloseable {
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()
    private var scene: WiringScene? = null

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path.orEmpty().substringBefore('?')
                return when {
                    request.method != "GET" -> json("{}")
                    path == "/api/inbox" -> json(if (asked("/api/bots/piper/read")) INBOX else INBOX_WITH_NEWS)
                    path == "/api/routines" -> json(ROUTINES)
                    path == "/api/instances" -> json("""{"instances":[]}""")
                    path == "/api/threads/trip/messages" -> json("""{"messages":$TRIP,"hasMore":false}""")
                    path == "/api/threads/deploy/messages" -> json("""{"messages":$DEPLOY,"hasMore":false}""")
                    path == "/api/threads/news-1/messages" -> json("""{"messages":$NEWS_RUN,"hasMore":false}""")
                    path.startsWith("/api/threads/") -> json("""{"messages":[],"hasMore":false}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        start()
    }

    fun asked(path: String): Boolean = requests.any { it.path?.substringBefore('?') == path }

    fun scene(): WiringScene = WiringScene(
        connection = Connection(id = "studio", name = "Studio", host = "127.0.0.1", port = server.port),
        fleet = Fleet(bots, groups),
        events = {
            flow {
                emit(StreamFrame(Frame.Hello(cursor = "fixture:1", resumed = false), seq = 1))
                awaitCancellation()
            }
        },
    ).also { scene = it }

    override fun close() {
        scene?.session?.disconnect()
        server.shutdown()
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun task(id: String, title: String, minutesAgo: Int, unread: Boolean = false) = BotTask(
        threadId = id, title = title, createdAt = 1.0, updatedAt = NOW - minutesAgo * 60_000.0, unread = unread,
    )

    private fun run(id: String, title: String, minutesAgo: Int) = task(id, title, minutesAgo).copy(
        createdAt = NOW - minutesAgo * 60_000.0, routineRunId = "run-$id",
    )

    private fun member(id: String, name: String, title: String, color: String, vararg tasks: BotTask): Bot =
        bot(id = id, name = name, title = title).copy(
            threadId = tasks.first().threadId,
            mainThreadId = tasks.first().threadId,
            messages = emptyList(),
            color = color,
            tasks = tasks.toList(),
        )

    val bots: List<Bot> = listOf(
        member("mika", "Mika", "Chief of staff", "green", task("mika-main", "Morning plan", 4)).copy(chiefOfStaff = true),
        member(
            "scout", "Scout", "Research", "blue",
            task("scout-main", "Hello", 600), task("trip", "Trip to Cebu", 12), task("prices", "Compare laptop prices", 2_000),
            run("news-2", "Morning news · Dec 25, 9:00 AM", 60), run("news-1", "Morning news · Dec 24, 9:00 AM", 1_500),
        ).copy(messages = CompanionJson.decodeFromString(REPORT)),
        member(
            "ada", "Ada", "Engineer", "orange",
            task("ada-main", "Hello", 300), task("notes", "Release notes", 30, unread = true), task("deploy", "Staging deploy", 45),
        ),
        member("piper", "Piper", "Writer", "pink", task("piper-main", "Blog drafts", 1_500)),
    )

    private val groups = listOf(
        room("standup").copy(memberIds = listOf("scout", "ada")),
        room("everyone").copy(name = "Everyone", defaultKind = "team", memberIds = listOf("mika", "scout", "ada", "piper")),
    )

    companion object {
        private val NOW = System.currentTimeMillis().toDouble()

        private const val CARD =
            """{"title":"Question","subtitle":"Which hotel should I book?","options":["Bayfront","City Centre"],"requestId":"r1"}"""
        const val SECRET =
            """{"target":"customSecret","label":"Staging login","description":"","placeholder":"","helpUrl":"",""" +
                """"delivery":"ref","reason":"I need it to deploy the new build.","requestKey":"k"}"""

        private val TRIP = """[
            {"id":"u1","role":"user","kind":"text","at":${NOW - 800_000},"text":"Find me a hotel near the convention centre for two nights."},
            {"id":"b1","role":"bot","kind":"text","at":${NOW - 760_000},"text":"I found two that fit your budget. Both have free cancellation and breakfast."},
            {"id":"ask-trip","role":"bot","kind":"options","at":${NOW - 720_000},"card":$CARD}]"""

        val INSTRUCTION = "Read the front pages and pick the three stories that matter most. " + "Skip sport and celebrity news. ".repeat(20).trim()

        /** A routine's report in the main chat, and the run it came from. */
        private val REPORT = """[
            {"id":"r1","role":"bot","kind":"text","at":${NOW - 3_600_000},"text":"Three stories today.",
             "automation":{"routineId":"news","runId":"run-news-1","name":"Morning news","trigger":"schedule",
                           "executionThreadId":"news-1","scheduledFor":${NOW - 3_600_000}}}]"""

        private val NEWS_RUN = """[
            {"id":"n1","role":"user","kind":"text","at":${NOW - 3_700_000},
             "text":"[Scheduled routine \"Morning news\" — do this now:]\nTrigger id: news\n$INSTRUCTION"},
            {"id":"n2","role":"bot","kind":"text","at":${NOW - 3_600_000},"text":"Three stories today.","turnId":"n","turnTerminal":true}]"""

        private val DEPLOY = """[
            {"id":"u2","role":"user","kind":"text","at":${NOW - 3_000_000},"text":"Put the new build on staging."},
            {"id":"ask-deploy","role":"bot","kind":"secret","at":${NOW - 2_700_000},"secret":$SECRET}]"""

        private val INBOX = """{"rows":[
            {"id":"ask-trip","kind":"ask","tab":"needs-you","from":{"name":"Scout","botId":"scout"},"at":${NOW - 720_000},"unread":true,
             "origin":{"botId":"scout","threadId":"trip","title":"Trip to Cebu","messageId":"ask-trip"},
             "text":"Which hotel should I book?","card":$CARD},
            {"id":"ask-deploy","kind":"ask","tab":"needs-you","from":{"name":"Ada","botId":"ada"},"at":${NOW - 2_700_000},"unread":true,
             "origin":{"botId":"ada","threadId":"deploy","title":"Staging deploy","messageId":"ask-deploy"},
             "text":"Staging login","secret":$SECRET}]}"""

        /** Piper's routine finished: the report is in the main chat, which the computer leaves read. */
        private val INBOX_WITH_NEWS = INBOX.removeSuffix("]}") + """,
            {"id":"report","kind":"result","tab":"info","from":{"name":"Piper","botId":"piper"},"at":${NOW - 60_000},"unread":true,
             "origin":{"botId":"piper","threadId":"piper-main","title":"Blog drafts","messageId":"m9"},"text":"Three blog ideas"}]}"""

        private fun routine(id: String, name: String, bot: String, enabled: Boolean = true) =
            """{"id":"$id","name":"$name","prompt":"p","botId":"$bot","runOn":"maus","enabled":$enabled,
               "schedule":{"type":"daily","time":"09:00","weekdays":[1,2,3,4,5]},"durationMinutes":30,
               "nextRunAt":${NOW + 7_200_000},"createdAt":1,"updatedAt":1}"""

        private fun run(id: String, routine: String, name: String, bot: String, status: String, error: String = "") =
            """{"id":"$id","routineId":"$routine","routineName":"$name","botId":"$bot","runOn":"maus",
               "scheduledFor":${NOW - 5_000_000},"status":"$status","manual":false,"createdAt":1,"error":"$error"}"""

        private val ROUTINES = """{"routines":[
            ${routine("news", "Morning news", "scout")},${routine("backup", "Nightly backup check", "ada")},
            ${routine("blog", "Weekly blog ideas", "piper", enabled = false)}],
            "runs":[${run("x1", "news", "Morning news", "scout", "completed")},
            ${run("x2", "backup", "Nightly backup check", "ada", "failed", "The backup server did not answer")}]}"""
    }
}
