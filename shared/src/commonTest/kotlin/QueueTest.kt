import im.savy.app.net.Site
import im.savy.app.rooms.*
import im.savy.app.store.Folder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.content.TextContent
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString
import kotlin.random.Random
import kotlin.test.*

/** Nothing sent is lost or doubled: over a line that breaks, an app that is ended, an answer that never came. */
class QueueTest {
    private val folder = Folder(Path(SystemTemporaryDirectory, "savy-queue-${Random.nextLong()}"))
    @AfterTest fun clean() = folder.clear()

    @Test fun inOrderOnceAndAcrossAnEndedApp() = runTest {
        val asked = ArrayList<String>(); var fail = 3
        val site = Site("https://crm.example.com", HttpClient(MockEngine { request ->
            asked += (request.body as TextContent).text
            if (fail-- > 0) respond("<html>gateway</html>", io.ktor.http.HttpStatusCode.BadGateway)
            else if ("no" in asked.last().substringBefore("root")) respond("""{"code":"crm_room_archived","message":"The room is archived.","data":{"status":409}}""", io.ktor.http.HttpStatusCode.Conflict)
            else respond("""{"data":{"id":${100 + asked.size},"room":1,"seq":5}}""", io.ktor.http.HttpStatusCode.Created)
        }))
        Queue(site, folder).apply { add(Unsent("k1", 1, 0, "one", "")); add(Unsent("k2", 1, 0, "no", "")); add(Unsent("k3", 1, 0, "three", "")) }
        // The app was ended: another one finds them.
        val queue = Queue(site, folder); val sent = ArrayList<Int>()
        queue.seen(true); val work = launch { queue.run { message, _ -> sent += message.id } }
        queue.waiting.first { list -> list.any { it.refused.isNotEmpty() } }
        work.cancel()
        assertEquals(listOf("k1", "k1", "k1", "k1", "k2"), asked.map { it.substringAfter("client_key\":\"").substringBefore('"') })
        assertEquals(1, sent.size); assertEquals(listOf("k2", "k3"), queue.waiting.value.map { it.key }, "a refused one is never overtaken"); assertEquals("The room is archived.", queue.waiting.value[0].refused)
        assertEquals("k2", Queue(site, folder).waiting.value[0].key)
    }

    /** A file the CRM has already is not sent once more when the message after it is lost, nor when the app was ended between them. */
    @Test fun aFileGoesOnce() = runTest {
        val at = Path(SystemTemporaryDirectory, "savy-file-${Random.nextLong()}"); SystemFileSystem.sink(at).buffered().use { it.writeString("picture") }
        val asked = ArrayList<String>(); val cut = kotlinx.coroutines.flow.MutableStateFlow(true)
        val site = Site("https://crm.example.com", HttpClient(MockEngine { q ->
            val text = q.body as? TextContent; asked += text?.text ?: "file"
            if (text == null) respond("""{"data":{"id":77,"name":"a.jpg"}}""", io.ktor.http.HttpStatusCode.Created)
            else if (cut.value) throw kotlinx.io.IOException("cut") else respond("""{"data":{"id":9,"room":1,"seq":5}}""", io.ktor.http.HttpStatusCode.Created)
        }))
        val ended = Queue(site, folder); ended.add(Unsent("k", 1, 0, "", "", files = listOf(Attached(at.toString(), "a.jpg", "image/jpeg", 7))))
        launch { ended.run { _, _ -> } }.let { first -> ended.stuck.first { it.isNotEmpty() }; first.cancelAndJoin() }; cut.value = false
        val again = Queue(site, folder); val work = launch { again.run { _, _ -> } }; again.waiting.first { it.isEmpty() }; work.cancel()
        assertEquals(1, asked.count { it == "file" }, asked.toString()); assertTrue("\"files\":[77]" in asked.last(), asked.last()); assertFalse(SystemFileSystem.exists(at), "our copy goes with it")
    }

    /** Many at once: the file ends as what is true. */
    @Test fun theFileKeepsUp() = runTest {
        val site = Site("https://crm.example.com", HttpClient(MockEngine { respond("") }))
        repeat(20) { n ->
            val queue = Queue(site, folder.inside("$n"))
            (1..20).map { launch(kotlinx.coroutines.Dispatchers.Default) { queue.add(Unsent("$it", it, 0, "x", "")) } }.forEach { it.join() }
            assertEquals(20, Queue(site, folder.inside("$n")).waiting.value.size)
        }
    }

    /** An old message that changed comes with the changes: it must not hide that the ones between were never loaded. */
    @Test fun noHoleBehindAnOldChange() = runTest {
        val asked = ArrayList<String>()
        val site = Site("https://crm.example.com", HttpClient(MockEngine { q ->
            val path = q.url.encodedPathAndQuery.substringAfter("/crm/v1/"); asked += path
            respond(when {
                "changes" in path -> """{"data":{"messages":[{"id":10,"room":1,"seq":2001},{"id":1001,"room":1,"seq":2002}],"seq":2002,"people":[]}}"""
                "before=951" in path -> """{"data":{"messages":[{"id":950,"room":1,"seq":950}],"seq":2002,"more_before":true}}"""
                "messages" in path -> """{"data":{"messages":[{"id":951,"room":1,"seq":951},{"id":1000,"room":1,"seq":1000}],"seq":2000,"more_before":true}}"""
                else -> """{"data":{"rooms":[{"id":1,"seq":2002}],"people":[]}}"""
            })
        }))
        val chat = TeamChat(site, folder.inside("hole"), backgroundScope); chat.open(1); chat.columns.first { it[1 to 0]?.fresh == true }
        chat.refresh(); chat.older(1)
        assertEquals(listOf(950, 951, 1000, 1001), chat.columns.value.getValue(1 to 0).messages.map { it.id }, asked.toString())
    }

    /** What 0.5.0 kept has no reactions and no word of what may be changed: it is shown, and asked for anew. */
    @Test fun anOlderVersionsFile() { assertEquals(0, im.savy.app.net.lenient.decodeFromString(Kept.serializer(), """{"messages":[{"id":1}],"seq":9}""").since); assertEquals(9, Kept(seq = 9, with = Kept.FIELDS).since) }

    @Test fun newerWordsWin() {
        val old = listOf(Message(1, seq = 5, md = "edited"), Message(3, seq = 3)); val page = listOf(Message(1, seq = 2, md = "first"), Message(2, seq = 4))
        assertEquals(listOf("edited", "", ""), merged(old, page).map { it.md }); assertEquals(listOf(1, 2, 3), merged(old, page).map { it.id })
    }
}
