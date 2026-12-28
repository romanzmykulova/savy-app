package im.savy.app.store

import im.savy.app.account.percent
import im.savy.app.net.lenient
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.serializer

/** Where secrets are kept: the phone's own key store. Nothing of a session is ever written into a [Folder]. */
interface Vault {
    fun get(name: String): String?
    /** null = gone. */
    fun put(name: String, value: String?)
}

/** Files of one owner, a company or the app itself, as JSON. A file that cannot be read is none: the CRM has it all. */
class Folder(private val at: Path) {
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
    fun clear() { runCatching { remove(at) } }
    private fun remove(what: Path) {
        if (SystemFileSystem.metadataOrNull(what)?.isDirectory == true) SystemFileSystem.list(what).forEach(::remove)
        SystemFileSystem.delete(what, mustExist = false)
    }

    inline fun <reified T> load(name: String): T? = read(name)?.let { runCatching { lenient.decodeFromString(serializer<T>(), it) }.getOrNull() }
    inline fun <reified T> save(name: String, value: T) = write(name, lenient.encodeToString(serializer<T>(), value))
}
