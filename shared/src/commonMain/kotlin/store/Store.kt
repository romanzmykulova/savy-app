package im.savy.app.store

import im.savy.app.account.percent
import im.savy.app.net.lenient
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.serializer
import kotlin.concurrent.atomics.AtomicBoolean

/** Where secrets are kept: the phone's own key store. Nothing of a session is ever written into a [Folder]. */
interface Vault {
    fun get(name: String): String?
    /** null = gone. */
    fun put(name: String, value: String?)
}

/** One at a time, for the moment a small file takes. Kotlin has no lock for every platform outside of coroutines. */
class Lock {
    private val held = AtomicBoolean(false)
    fun <T> hold(what: () -> T): T {
        while (!held.compareAndSet(false, true)) { /* a file's worth of time */ }
        return try { what() } finally { held.store(false) }
    }
}

/** Files of one owner, a company or the app itself, as JSON. A file that cannot be read is none: the CRM has it all. */
class Folder(private val at: Path) {
    @PublishedApi internal val lock = Lock()

    fun inside(name: String) = Folder(Path(at, percent(name)))

    fun read(name: String): String? = runCatching { SystemFileSystem.source(Path(at, name)).buffered().use { it.readString() } }.getOrNull()

    /** Whole or not at all: written beside and moved into place. */
    fun write(name: String, text: String) {
        runCatching {
            SystemFileSystem.createDirectories(at)
            val beside = Path(at, "$name.new")
            SystemFileSystem.sink(beside).buffered().use { it.writeString(text) }
            SystemFileSystem.atomicMove(beside, Path(at, name))
        }
    }

    fun names(): List<String> = runCatching { SystemFileSystem.list(at).map { it.name } }.getOrDefault(emptyList())
    fun drop(name: String) { runCatching { SystemFileSystem.delete(Path(at, name), mustExist = false) } }

    /** Everything goes. */
    fun clear() { lock.hold { runCatching { remove(at) } } }
    private fun remove(what: Path) {
        if (SystemFileSystem.metadataOrNull(what)?.isDirectory == true) SystemFileSystem.list(what).forEach(::remove)
        SystemFileSystem.delete(what, mustExist = false)
    }

    inline fun <reified T> load(name: String): T? = read(name)?.let { runCatching { lenient.decodeFromString(serializer<T>(), it) }.getOrNull() }
    /** [value] is read when its turn has come: of two at once the later one writes what is true then. */
    inline fun <reified T> save(name: String, crossinline value: () -> T) = lock.hold { write(name, lenient.encodeToString(serializer<T>(), value())) }
}
