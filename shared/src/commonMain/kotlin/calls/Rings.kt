package im.savy.app.calls

import im.savy.app.net.Site
import im.savy.app.net.lenient
import im.savy.app.rooms.TeamChat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/** What rings at the person in one organization and what runs there. Asked while the app is seen: at each ring of the bell, and every minute; without the bell every 5 s, for it rings only 45 s. */
class Rings(private val site: Site, private val scope: CoroutineScope, private val chat: TeamChat, private val heard: (CallList) -> Unit) {
    private val now = MutableStateFlow(CallList())
    val state: StateFlow<CallList> = now
    private val may = MutableStateFlow(false)
    /** Are there calls here for this person? Else nothing of them is drawn. */
    val offered: StateFlow<Boolean> = may
    private val bells = MutableSharedFlow<Int>(extraBufferCapacity = 16)
    /** The bell rang about this room. */
    val rang: SharedFlow<Int> = bells
    private val one = Mutex(); private var live: Job? = null; private var soon: Job? = null; private var asked = 0L
    /** ms the phone's clock is behind the CRM's. */
    var skew = 0L; private set

    init {
        chat.looked = { on -> live?.cancel(); live = if (on) scope.launch { while (true) { if (!ask()) return@launch; delay(if (now.value.ringing.isNotEmpty()) 2_000 else if (chat.bell) 60_000 else 5_000) } } else null }
        chat.rung = { room -> bells.tryEmit(room); if (may.value) look() }
    }

    fun running(room: Int) = now.value.running.firstOrNull { it.room == room }

    /** One call, also one that is over; null = no answer. */
    suspend fun call(id: Int): TeamCall? = try { site.get("calls/$id").takeIf { it.ok }?.read<TeamCall>() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    /** Now, or a second after the last time. */
    fun look() { if (soon?.isActive == true) return; soon = scope.launch { delay((asked + 1_000 - ms()).coerceIn(0, 1_000)); scope.launch { ask() } } }

    /** false = no calls for this person: not asked again before the app is opened anew. */
    private suspend fun ask(): Boolean = one.withLock {
        asked = ms(); val a = try { site.get("calls") } catch (e: CancellationException) { throw e } catch (_: Exception) { return true }
        if (a.status == 404) { may.value = false; now.value = CallList(); heard(now.value); return false }
        val all = a.takeIf { it.ok }?.read<CallList>() ?: return true
        clock(a.at); a.meta?.let { m -> runCatching { chat.names(lenient.decodeFromJsonElement(Met.serializer(), m).people) } }
        may.value = true; now.value = all; heard(all); true
    }

    private fun ms() = Clock.System.now().toEpochMilliseconds()
    /** `Wed, 30 Dec 2026 16:36:03 GMT` */
    private fun clock(said: String) {
        val p = said.split(' '); if (p.size < 5) return; val month = MONTHS.indexOf(p[2]) + 1; if (month == 0) return
        val at = ms("${p[3]}-${month.toString().padStart(2, '0')}-${p[1].padStart(2, '0')}T${p[4]}Z"); if (at > 0) skew = at - ms()
    }
    private companion object { val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec") }
}

/** Somebody calls me: [name] in the direct or room [where] ('' = of us two). It rings until [until], ms of this phone's clock. */
data class Incoming(val company: String, val call: Int, val room: Int, val by: Int, val name: String, val face: String, val where: String, val direct: Boolean, val until: Long)

/** What a phone does while somebody calls, beside what the app draws. */
interface Ringer {
    /** Every call that rings now; [seen] = the app is before somebody's eyes and draws them itself; [busy] = the person is in a call already. */
    fun rings(all: List<Incoming>, seen: Boolean, busy: Boolean)
}
