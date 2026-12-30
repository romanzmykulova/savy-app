package im.savy.app

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import im.savy.app.store.Folder
import im.savy.app.store.Vault
import im.savy.app.ui.SavyApp
import kotlinx.coroutines.Dispatchers
import kotlinx.io.files.Path
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Pictures for whoever builds, `build/pictures`; they judge nothing. Invented people, and no network: what the phone kept. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi", application = android.app.Application::class)
class ScreensShotTest {
    @get:Rule val rule = createComposeRule()

    private fun app(at: File) = Savy(object : Phone {
        override val files = Folder(Path(at.path)); override val name = "Pixel"
        override val vault = object : Vault { override fun get(name: String): String? = null; override fun put(name: String, value: String?) {} }
        override fun browse(url: String) = true
    }, Dispatchers.Default)
    /** [at] = the organization's folder, written anew since: the app opened again. */
    private fun savy(mode: String, at: String): Savy = app(File(at).parentFile!!)
    private fun savy(mode: String): Savy {
        val at = File.createTempFile("savy", "").apply { delete(); mkdirs() }
        fun put(name: String, text: String) = File(at, name).apply { parentFile!!.mkdirs() }.writeText(text)
        val violet = """{"primary":"#7c3aed","text-on-primary":"#ffffff","primary-soft":"#ede4fb","primary-text":"#5b21b6","bg":"#ffffff","bg-alt":"#f4f0fa","surface":"#ffffff","surface-2":"#f4f0fa","border":"#e6ddf3","text":"#2a2433","text-secondary":"#564c66"}"""
        val night = """{"primary":"#a78bfa","text-on-primary":"#1c1430","primary-soft":"#2e2350","primary-text":"#c4b5fd","bg":"#171226","bg-alt":"#110d1d","surface":"#1f1833","surface-2":"#2a2145","border":"#372c58","text":"#f3f0fa","text-secondary":"#cfc6e4"}"""
        put("companies.json", """{"companies":[{"address":"https://crm.example.com","name":"Orchard & Sons","about":{"person":{"id":1,"name":"Marta Example"},"features":{"team_chat":true,"push":true},"push_key":"x","colours":{"mode":"$mode","light":$violet,"dark":$night}}},{"address":"https://two.example.com","name":"Lighthouse","about":{"person":{"id":9,"name":"Marta Example"},"features":{"team_chat":true}}}],"open":"https://crm.example.com"}""".replace(""""name":"Orchard & Sons",""", """"name":"Orchard & Sons","logo":"https://crm.example.com/mark.svg",""").replace(""""name":"Lighthouse",""", """"name":"Lighthouse","logo":"https://two.example.com/lamp.svg","""))
        fun lies(url: String) = "faces/" + java.security.MessageDigest.getInstance("SHA-256").digest(url.encodeToByteArray()).take(16).joinToString("") { "%02x".format(it) }
        put("crm.example.com/" + lies("https://crm.example.com/mark.svg"), """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40"><circle cx="20" cy="24" r="14" fill="#7c3aed"/><path d="M20 11C20 6 24 3 28 3C28 8 24 11 20 11Z" fill="#15803d"/></svg>""")
        put("two.example.com/" + lies("https://two.example.com/lamp.svg"), """<svg xmlns="http://www.w3.org/2000/svg" width="30" height="40"><path d="M8 38L12 12H18L22 38ZM10 8H20V4H10Z" fill="#ffffff"/></svg>""")
        put("crm.example.com/rooms.json", """{"rooms":[{"id":1,"title":"🔥 Harvest","people_count":6,"can":{"write":true},"unread":true,"calls":2,"last_message_at":"2026-12-28T08:04:00Z","last":{"id":6,"author":3,"by":"Ada","ai":true,"text":"Marta Example the forecast: Day Rain Tue 10 % Wed 80 %"},"project":{"id":4,"name":"Harvest","color":"#b45309"}},{"id":2,"title":"Tomas Example","direct":true,"faces":[2],"people_count":2,"unread":true,"last_message_at":"2026-12-28T07:00:00Z","last":{"id":7,"author":2,"by":"Tomas Example","text":"See you at the gate at eight"}},{"id":3,"title":"Everybody, with a name much too long for one line of a phone","topic":"What concerns us all","people_count":41,"muted":true,"last":{"id":8,"author":1,"by":"Marta Example","text":"Thank you all for the harvest"},"last_message_at":"2026-12-20T07:00:00Z"}],"people":{"1":{"id":1,"name":"Marta Example"},"2":{"id":2,"name":"Tomas Example"},"3":{"id":3,"name":"Ada","ai":true}},"me":{"id":1}}""")
        put("crm.example.com/owner.json", "1"); put("two.example.com/owner.json", "9")
        put("two.example.com/rooms.json", """{"rooms":[{"id":1,"title":"Lamps","people_count":3,"calls":1,"unread":true}]}""")
        val apple = File(at, "apple.png").apply { android.graphics.Bitmap.createBitmap(400, 300, android.graphics.Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFFB91C1C.toInt()) }.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, outputStream()) }
        File(at, "crm.example.com/pictures").mkdirs(); apple.copyTo(File(at, "crm.example.com/pictures/2"))
        put("crm.example.com/attached.json", """{"1/0":[{"path":"${apple.path}","name":"apples.png","mime":"image/png","size":240000},{"path":"x","name":"a very long name of a contract.pdf","mime":"application/pdf","size":2400000}]}""")
        put("crm.example.com/unsent.json", """[{"key":"k","room":1,"root":0,"text":"Then I order the crates.","at":"2026-12-28T08:06:00Z"},{"key":"l","room":1,"root":0,"text":"And ladders","at":"2026-12-28T08:06:00Z","refused":"The room is archived."}]""")
        put("crm.example.com/room-1.json", """{"seq":9,"readTo":3,"messages":[
            {"id":1,"room":1,"author":2,"md":"Morning! The **north field** is ready, see https://example.com/plan","at":"2026-12-27T08:00:00Z","seq":1,"reactions":[{"emoji":"👀","count":1,"names":["Ada"]},{"emoji":"✅","count":1,"names":["Ada"]},{"emoji":"👍","count":12,"me":true,"names":["Marta Example"]}]},
            {"id":2,"room":1,"author":2,"md":"- ladders\n- crates: `40`\n\n> Who brings the van?","at":"2026-12-27T08:01:00Z","seq":2,"replies":{"count":3,"faces":[1,3],"last_at":"2026-12-27T09:12:00Z"}},
            {"id":31,"room":1,"author":1,"md":"I do, see [the plan](https://example.com/plan) and `van 2`.","at":"2026-12-27T08:02:00Z","seq":3},
            {"id":32,"room":1,"author":1,"md":"At **seven**.","at":"2026-12-27T08:03:00Z","seq":3,"edited":true,"reactions":[{"emoji":"👍","count":2,"me":false,"names":["Tomas Example","Ada"]},{"emoji":"🚀","count":1,"me":true,"names":["Marta Example"]}]},
            {"id":4,"room":1,"author":2,"kind":"event","html":"<b>Tomas Example</b> added Ada","at":"2026-12-28T08:00:00Z","seq":4},
            {"id":5,"room":1,"author":3,"ai":true,"md":"@[Marta Example](user:1) the forecast:\n\n| Day | Rain |\n|---|---|\n| Tue | 10 % |\n| Wed | 80 % |","at":"2026-12-28T08:04:00Z","seq":5,"files":[{"id":1,"name":"forecast.pdf","size":240000,"url":"https://example.com/f"}]},{"id":6,"room":1,"author":2,"at":"2026-12-28T08:05:00Z","seq":6,"files":[{"id":2,"name":"apples.png","mime":"image/png","size":240000,"url":"https://crm.example.com/f"}]}]}""")
        return Savy(object : Phone {
            override val files = Folder(Path(at.path)); override val name = "Pixel"
            override val vault = object : Vault { override fun get(name: String): String? = null; override fun put(name: String, value: String?) {} }
            override fun browse(url: String) = true
        }, Dispatchers.Default)
    }

    private fun walk(name: String, mode: String, letters: Float = 1f) {
        val savy = savy(mode)
        rule.setContent { val d = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(d.density, letters)) { SavyApp(savy) } }
        rule.onRoot().captureRoboImage("build/pictures/$name-rooms.png")
        rule.onNodeWithText("🔥 Harvest").performClick(); rule.waitForIdle()
        Thread.sleep(400); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/$name-room.png")
        rule.onNodeWithTag("title").assertExists()
        rule.onNodeWithTag("messages").performScrollToNode(androidx.compose.ui.test.hasTestTag("thread")); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/$name-up.png")
        rule.mainClock.autoAdvance = false; rule.onNodeWithTag("thread").performClick(); for (n in 1..16) { rule.mainClock.advanceTimeByFrame(); if (n in listOf(6, 9, 13)) rule.onRoot().captureRoboImage("build/pictures/$name-slides-$n.png") }
        rule.mainClock.autoAdvance = true; Thread.sleep(200); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/$name-thread.png")
    }

    /** Ten short ones in a row by one person, then three of one's own. */
    private fun run(name: String, mode: String, letters: Float = 1f) {
        val savy = savy(mode); val at = (savy.spaces.value.first()).outbox.parent!!.toString()
        fun one(id: Int, by: Int, text: String, more: String = "") = """{"id":$id,"room":3,"author":$by,"md":"$text","at":"2026-12-27T08:${10 + id / 4}:00Z","seq":$id$more}"""
        File(at, "room-3.json").writeText("""{"seq":99,"readTo":99,"messages":[${(listOf("Good morning", "Is anybody at the barn?", "I need the long ladder", "Never mind", "Found it", "Who has the key of the van?", "It is not on its hook", "Lena?", "Got it", "Thanks").mapIndexed { i, x -> one(i + 1, 2, x, when (i) { 4 -> ""","reactions":[{"emoji":"🎉","count":3,"me":true,"names":["Marta Example"]}]"""; 8 -> ""","replies":{"count":2,"faces":[1,3],"last_at":"2026-12-27T09:12:00Z"}"""; else -> "" }) } + listOf("You are welcome", "It was me", "Sorry").mapIndexed { i, x -> one(40 + i, 1, x) }).joinToString(",")}]}""")
        val rooms = File(at, "rooms.json"); rooms.writeText(rooms.readText().replace(""""people_count":41,""", """"people_count":41,"can":{"write":true},"""))
        rule.setContent { val d = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(d.density, letters)) { SavyApp(savy(mode, at)) } }
        rule.onNodeWithTag("rooms").performScrollToNode(androidx.compose.ui.test.hasText("Everybody, with", substring = true)); rule.onNodeWithText("Everybody, with", substring = true).performClick(); rule.waitForIdle(); Thread.sleep(400); rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/pictures/run-$name.png")
        rule.onAllNodesWithTag("react")[1].performClick(); rule.waitForIdle(); captureScreenRoboImage("build/pictures/run-$name-picks.png")
    }
    @Test fun runLight() = run("light", "light")
    @Test fun runDark() = run("dark", "dark")
    @Test fun runLarge() = run("large", "light", 2f)

    /** What only an AI colleague brings: whose access, a set time, its work and what came of it. */
    @Test fun work() {
        val savy = savy("light"); val at = savy.spaces.value.first().outbox.parent!!.toString()
        File(at, "room-1.json").writeText("""{"seq":99,"readTo":99,"messages":[
            {"id":1,"room":1,"author":3,"ai":true,"routine":{"id":1,"weekdays":[1,2,3,4,5],"at":"08:00"},"md":"Two offers wait for an answer.","at":"2026-12-27T08:00:00Z","seq":1},
            {"id":2,"room":1,"author":1,"md":"@[Ada](user:3) compare the three vans, please","at":"2026-12-27T08:10:00Z","seq":2,"reactions":[{"emoji":"👀","count":1,"names":["Ada"]}],"jobs":[{"id":7,"agent":3,"state":"works","title":"Compare three vans","for":1,"done":1,"all":3,"steps":[{"title":"Find the prices","state":"done","notes":["Two of three found"]},{"title":"Compare them","state":"now"},{"title":"Write it up","state":"next"}],"can":{"stop":true}}]},
            {"id":3,"room":1,"author":3,"ai":true,"for":2,"about":{"job":7,"title":"Compare three vans","message":2},"md":"Which one may cost more than 900?","at":"2026-12-27T08:20:00Z","seq":3,"tasks":[{"id":5,"title":"Order the van","status_label":"In progress"}],"pinned":{"by":2,"at":"2026-12-27T08:21:00Z"},"saved":{"id":4,"until":"2036-12-30T08:00:00Z"}},
            {"id":4,"room":1,"root":2,"in_room":true,"author":2,"md":"The blue one","at":"2026-12-27T08:22:00Z","seq":4},
            {"id":5,"room":1,"author":2,"md":"📞","html":"📞 Call, 12 min: Tomas Example, Marta Example","call":{"id":3,"state":"over"},"at":"2026-12-27T08:40:00Z","seq":5}]}""")
        File(at, "unsent.json").writeText("[]"); File(at, "attached.json").writeText("{}")
        val rooms = File(at, "rooms.json"); rooms.writeText(rooms.readText().replace(""""people_count":6,""", """"people_count":6,"pins":1,"ai":{"ids":[3]},"""))
        rule.setContent { SavyApp(savy("light", at)) }; rule.onNodeWithText("🔥 Harvest").performClick(); rule.waitForIdle(); Thread.sleep(400); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/work-closed.png")
        rule.onNodeWithTag("messages").performScrollToNode(androidx.compose.ui.test.hasTestTag("job")); rule.onNodeWithTag("job").performClick(); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/work.png")
    }

    @Test fun mixed() = walk("mixed", "mixed")
    @Test fun light() = walk("light", "light")
    @Test fun dark() = walk("dark", "dark")
    @Test fun darkLarge() = walk("dark-large", "dark", 1.5f)
    /** For the page people get the app from: a talk worth reading, and a site that lets one wait, so nothing says "no connection". */
    @Test fun window() {
        val mute = java.net.ServerSocket(0); val host = "localhost:${mute.localPort}"; val at = File.createTempFile("savy", "").apply { delete(); mkdirs() }; val own = Folder(Path(at.path)).inside(host).at.toString()
        fun put(name: String, text: String) = File(own, name).apply { parentFile!!.mkdirs() }.writeText(text)
        val mark = "https://$host/mark.svg"; val day = java.time.Instant.now().epochSecond / 86_400; val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val light = """{"primary":"#0f766e","text-on-primary":"#ffffff","primary-soft":"#d5efeb","primary-text":"#115e59","bg":"#ffffff","bg-alt":"#eef5f4","surface":"#ffffff","surface-2":"#eef4f3","border":"#d9e6e4","text":"#152523","text-secondary":"#48605d"}"""
        val dark = """{"primary":"#5eead4","text-on-primary":"#06302b","primary-soft":"#134e4a","primary-text":"#99f6e4","bg":"#0c1a19","bg-alt":"#0b2522","surface":"#0c1a19","surface-2":"#17302d","border":"#24443f","text":"#eefaf8","text-secondary":"#b5cfcb"}"""
        File(at, "companies.json").writeText("""{"companies":[{"address":"https://$host","name":"Orchard & Sons","logo":"$mark","about":{"person":{"id":1,"name":"Marta Hill"},"features":{"team_chat":true,"push":true},"push_key":"x","colours":{"mode":"mixed","light":$light,"dark":$dark}}}],"open":"https://$host","notNow":$day}""")
        put("owner.json", "1")
        put("faces/" + java.security.MessageDigest.getInstance("SHA-256").digest(mark.encodeToByteArray()).take(16).joinToString("") { "%02x".format(it) }, """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40"><circle cx="20" cy="24" r="14" fill="#0f766e"/><path d="M20 11C20 6 24 3 28 3C28 8 24 11 20 11Z" fill="#65a30d"/></svg>""")
        fun room(id: Int, title: String, time: String, by: String, text: String, more: String) = """{"id":$id,"title":"$title","last_message_at":"${today}T$time:00Z","can":{"write":true},"last":{"id":$id,"author":${if (by == "Marta") 1 else 2},"by":"$by","text":"$text"},$more}"""
        put("rooms.json", """{"rooms":[${listOf(
            room(1, "Harvest", "08:12", "Ada", "The van is booked for seven", """"people_count":6,"unread":true,"calls":1,"project":{"id":4,"name":"Harvest","color":"#b45309"}"""),
            room(2, "Tomas Reed", "08:05", "Tomas", "See you at the gate at eight", """"direct":true,"faces":[2],"people_count":2,"unread":true"""),
            room(3, "Everybody", "07:40", "Marta", "Thank you all for yesterday", """"people_count":41"""),
            room(4, "Farm shop", "07:31", "Lena", "New labels are here", """"people_count":5,"project":{"id":5,"name":"Farm shop","color":"#be185d"}"""),
            room(5, "Lena Novak", "07:02", "Lena", "Yes, that works for me", """"direct":true,"faces":[4],"people_count":2"""),
            room(6, "Machines", "06:48", "Tomas", "The small tractor is back", """"people_count":4,"muted":true"""),
            room(7, "Offers", "06:20", "Marta", "I sent the third one today", """"people_count":3,"project":{"id":6,"name":"Offers","color":"#4d7c0f"}""")).joinToString(",")}],
            "people":{"1":{"id":1,"name":"Marta Hill"},"2":{"id":2,"name":"Tomas Reed"},"3":{"id":3,"name":"Ada","ai":true},"4":{"id":4,"name":"Lena Novak"}},"me":{"id":1}}""")
        put("room-1.json", """{"seq":9,"readTo":9,"messages":[
            {"id":1,"room":1,"author":2,"md":"Morning! The north field is ready.","at":"${today}T07:50:00Z","seq":1},
            {"id":2,"room":1,"author":2,"md":"We need:\n- 40 crates\n- the long ladders\n- a second van","at":"${today}T07:51:00Z","seq":2,"replies":{"count":3,"faces":[4,1],"last_at":"${today}T07:58:00Z"}},
            {"id":3,"room":1,"author":1,"md":"Crates are in the barn.","at":"${today}T08:03:00Z","seq":3},
            {"id":4,"room":1,"author":1,"md":"@[Ada](user:3) can you book the van for **seven**?","at":"${today}T08:04:00Z","seq":4},
            {"id":5,"room":1,"author":3,"ai":true,"md":"@[Marta Hill](user:1) the van is booked for seven. It holds 60 crates.","at":"${today}T08:12:00Z","seq":5,"files":[{"id":1,"name":"booking.pdf","size":84000,"url":"https://example.com/f"}]}]}""")
        put("thread-2.json", """{"seq":9,"readTo":9,"messages":[
            {"id":2,"room":1,"author":2,"md":"We need:\n- 40 crates\n- the long ladders\n- a second van","at":"${today}T07:51:00Z","seq":2},
            {"id":11,"room":1,"root":2,"author":4,"md":"The ladders are at my place, I bring them.","at":"${today}T07:54:00Z","seq":6},
            {"id":12,"room":1,"root":2,"author":1,"md":"Perfect, thank you!","at":"${today}T07:56:00Z","seq":7},
            {"id":13,"room":1,"root":2,"author":4,"md":"And coffee for everybody ☕","at":"${today}T07:58:00Z","seq":8}]}""")
        val savy = Savy(object : Phone {
            override val files = Folder(Path(at.path)); override val name = "Pixel"
            override val vault = object : Vault { override fun get(name: String): String? = null; override fun put(name: String, value: String?) {} }
            override fun browse(url: String) = true
        }, Dispatchers.Default)
        rule.setContent { SavyApp(savy) }; Thread.sleep(600); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/window-list.png")
        rule.onNodeWithText("Harvest").performClick(); rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/window-room.png")
        rule.onNodeWithTag("thread").performClick(); rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/window-thread.png")
    }

    @Test fun companies() {
        val savy = savy("light"); rule.setContent { SavyApp(savy) }; rule.onNodeWithTag("companies").performClick(); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/companies.png"); rule.onAllNodesWithTag("bell")[0].performClick(); rule.waitForIdle(); rule.onRoot().captureRoboImage("build/pictures/notices.png")
    }
}
