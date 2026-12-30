package im.savy.app.calls

import im.savy.app.Space
import im.savy.app.push.PushNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlin.time.Clock

/** Who calls the person now, in all organizations: told by a push while nobody looks, by the CRM's list while the app is seen. Each rings no longer than its time. */
class Callers(on: CoroutineDispatcher, private val phoning: Phoning?, private val ringer: Ringer?, private val of: (String) -> Space?) {
    private val scope = CoroutineScope(SupervisorJob() + on.limitedParallelism(1))
    private val now = MutableStateFlow<List<Incoming>>(emptyList())
    val state: StateFlow<List<Incoming>> = now
    private val eyes = MutableStateFlow(false)
    /** Answered or declined here, in the last minutes: an older word that they ring is not believed. */
    private val dealt = MutableStateFlow<Set<Pair<String, Int>>>(emptySet())
    private val ends = HashMap<Pair<String, Int>, Job>()

    init { scope.launch { combine(now, eyes, phoning?.state?.map { it.on }?.distinctUntilChanged() ?: flowOf(false)) { all, seen, busy -> Triple(all, seen, busy) }.distinctUntilChanged().collect { (all, seen, busy) -> ringer?.rings(all, seen, busy) } } }

    internal fun seen(on: Boolean) { eyes.value = on; if (on) phoning?.online() }
    internal fun watch(space: Space) { if (phoning != null) space.calls = { all -> listed(space, all); phoning.after(space, all) } }
    internal fun gone(company: String) = now.update { all -> all.filter { it.company != company } }
    private fun nowMs() = Clock.System.now().toEpochMilliseconds()

    private fun listed(space: Space, all: CallList) {
        val at = space.now.value.address; val people = space.chat.list.value.people
        val rings = all.ringing.filter { !it.quiet && it.until != null }.mapNotNull { c -> val until = ms(c.until!!) - space.rings.skew; val by = people[c.by]
            Incoming(at, c.id, c.room, c.by, by?.name.orEmpty(), by?.avatar.orEmpty(), if (c.pair) "" else c.title, c.direct, until).takeIf { until > nowMs() } }
        put({ it.company == at }, rings)
    }

    /** false = that is an ordinary notice. */
    internal fun pushed(space: Space, notice: PushNotice): Boolean {
        val d = notice.data; val at = space.now.value.address; if (d.call == 0 || phoning == null || !d.ring && !d.quiet) return false
        if (!d.ring) { put({ it.company == at && it.call == d.call }, emptyList()); return true }
        // A phone whose clock is wrong: it rings, for the push service keeps such a word no longer than that, and the CRM is asked at once.
        val left = d.until * 1000 - nowMs(); val until = nowMs() + if (left in 1..RING_MS) left else RING_MS
        put({ it.company == at && it.call == d.call }, listOf(Incoming(at, d.call, d.room, d.by, d.from.ifEmpty { notice.title }, d.face, d.where, d.where.isEmpty(), until)))
        scope.launch { val c = try { space.site.get("calls/${d.call}") } catch (e: CancellationException) { throw e } catch (_: Exception) { return@launch }
            if (c.status == 404 || c.read<TeamCall>()?.let { it.me != "rung" } == true) put({ it.company == at && it.call == d.call }, emptyList()) }
        return true
    }

    private fun put(old: (Incoming) -> Boolean, new: List<Incoming>) {
        now.update { all -> val these = new.filter { (it.company to it.call) !in dealt.value }.map { n -> all.firstOrNull { it.company == n.company && it.call == n.call && kotlin.math.abs(it.until - n.until) < 2_000 } ?: n }; all.filter { a -> !old(a) } + these }
        for (one in new) { val key = one.company to one.call; scope.launch { ends.remove(key)?.cancel(); ends[key] = scope.launch { delay(maxOf(0, one.until - nowMs())); now.update { all -> all.filter { it.company to it.call != key } } } } }
    }

    private fun deal(one: Incoming) { val key = one.company to one.call; dealt.update { it + key }; now.update { all -> all.filter { it.company to it.call != key } }; scope.launch { delay(120_000); dealt.update { it - key } } }

    /** The microphone was allowed before. Out of a call this phone holds already. */
    fun answer(one: Incoming) { deal(one); scope.launch { of(one.company)?.let { s -> phoning?.open(s, wants(one)) } } }
    /** It was not. */
    fun refused(one: Incoming, why: String) { deal(one); scope.launch { of(one.company)?.let { s -> phoning?.refused(s, wants(one), why) } } }
    private fun wants(one: Incoming) = Want(one.room, one.call, direct = one.direct, title = one.where.ifEmpty { one.name }, answers = true)

    /** Told with the time a notice gives its app. */
    suspend fun decline(one: Incoming) { deal(one); val s = of(one.company) ?: return; s.chat.acts.done { s.site.post("calls/${one.call}/decline", buildJsonObject { }) }; s.rings.look() }
    fun declines(one: Incoming) { scope.launch { decline(one) } }

    private companion object { /** As long as the CRM lets a call ring. */ const val RING_MS = 45_000L }
}
