import im.savy.app.net.Site
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.*

class StreamTest {
    @Test fun events() = runTest {
        val heard = ArrayList<String>(); val site = Site("https://crm.example.com", HttpClient(MockEngine { respond(": hello\n\nevent: ping\ndata: {}\n\nevent: room\ndata: {\"room\":12,\ndata: \"seq\":344}\n\nevent: cut") }) { install(HttpTimeout) })
        site.listen("https://crm.example.com/crm-live/rooms?ticket=x") { e, d -> heard += "$e $d" }
        site.listen("https://evil.example/rooms") { e, _ -> heard += e }
        assertEquals(listOf("open ", "ping {}", "room {\"room\":12,\n\"seq\":344}"), heard)
    }

    /** The word REST wants runs out after 12 hours: a new one is fetched by the cookie, once, and the same call goes again. Only the CRM ends a session. */
    @Test fun aWornOutWord() = runTest {
        var gone = false; val asked = ArrayList<String>()
        val site = Site("https://crm.example.com", HttpClient(MockEngine { q ->
            val path = q.url.encodedPath.substringAfter("/crm/v1/"); val word = q.headers["X-CRM-Session"].orEmpty(); asked += "$path $word"
            if (path == "session/refresh") when { gone -> respond("""{"code":"crm_rest_session_no_cookie"}""", HttpStatusCode.Unauthorized); else -> respond("""{"data":{"session":"new"}}""") }
            else if (word == "new" && !gone) respond("""{"data":{}}""") else respond("""{"code":"crm_rest_session_expired"}""", HttpStatusCode.Unauthorized)
        }))
        site.session = im.savy.app.net.SiteSession("__Host-crm_session=c", "old")
        assertTrue(site.get("rooms").ok); assertEquals(listOf("rooms old", "session/refresh ", "rooms new"), asked); assertFalse(site.signedOut.value)
        gone = true; assertEquals(401, site.post("rooms", JsonObject(emptyMap())).status); assertTrue(site.signedOut.value)
    }
}
