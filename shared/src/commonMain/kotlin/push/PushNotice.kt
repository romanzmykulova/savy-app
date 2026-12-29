package im.savy.app.push

import im.savy.app.net.lenient
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

/** One notice as the CRM sends it to a browser, and what the app gets beside it (the CRM: docs/spec/app.md § Notices). */
@Serializable
data class PushNotice(val title: String, val body: String = "", val navigate: String = "", val tag: String = "", val data: Data = Data()) {
    /**
     * [token] is what the CRM wants back when the notice is on the screen: `POST /phone/arrived`. [kind] is one of the sounds the phone keeps
     * apart: messages, mentions, ai, other. [where] is the room's name, '' = a conversation of two. [at] = when it should have rung (unix).
     */
    @Serializable
    data class Data(
        val token: String = "", val url: String = "", val room: Int = 0, val thread: Int = 0, val message: Int = 0, val chat: Int = 0,
        val kind: String = "other", val from: String = "", val by: Int = 0, val face: String = "", val where: String = "", val at: Long = 0,
    )
}

fun pushNotice(message: String): PushNotice? = runCatching {
    lenient.decodeFromJsonElement<PushNotice>(lenient.parseToJsonElement(message).jsonObject.getValue("notification"))
}.getOrNull()

/** Where a phone can be rung: what a browser would tell the CRM. */
@Serializable data class PushAddress(val endpoint: String = "", val p256dh: String = "", val auth: String = "")

/** The phone's side of ringing. A company is named by its address. */
interface Bell {
    /** Does the phone let the app show notices? */
    fun may(): Boolean
    /** Ask for an address for this company, by its public key; the answer comes to `Savy.addressed()`. [anew] = not the one it has, that one is dead. */
    fun ask(company: String, key: String, anew: Boolean)
    /** The company is gone: its address and its notices too. */
    fun forget(company: String)
    /** The rooms a notice stands about now. */
    fun standing(company: String): Set<Pair<Int, Int>>
    /** What stands about this room or thread was seen. */
    fun clear(company: String, room: Int, root: Int)

    /** A phone that cannot ring. */
    object None : Bell {
        override fun may() = false
        override fun ask(company: String, key: String, anew: Boolean) {}
        override fun forget(company: String) {}
        override fun standing(company: String) = emptySet<Pair<Int, Int>>()
        override fun clear(company: String, room: Int, root: Int) {}
    }
}
