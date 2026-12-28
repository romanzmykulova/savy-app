import im.savy.app.net.Site
import im.savy.app.rooms.*
import im.savy.app.store.Folder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.content.TextContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemTemporaryDirectory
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
        val work = launch { queue.run { sent += it.id } }
        queue.waiting.first { it.size == 1 }
        work.cancel()
        assertEquals(listOf("k1", "k1", "k1", "k1", "k2", "k3"), asked.map { it.substringAfter("client_key\":\"").substringBefore('"') })
        assertEquals(2, sent.size); assertEquals("The room is archived.", queue.waiting.value.single().refused)
        assertEquals("k2", Queue(site, folder).waiting.value.single().key)
    }

    @Test fun newerWordsWin() {
        val old = listOf(Message(1, seq = 5, md = "edited"), Message(3, seq = 3)); val page = listOf(Message(1, seq = 2, md = "first"), Message(2, seq = 4))
        assertEquals(listOf("edited", "", ""), merged(old, page).map { it.md }); assertEquals(listOf(1, 2, 3), merged(old, page).map { it.id })
    }
}
