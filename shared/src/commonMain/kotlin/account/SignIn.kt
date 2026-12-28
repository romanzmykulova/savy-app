package im.savy.app.account

import im.savy.app.net.Site
import im.savy.app.net.lenient
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Where the browser comes back to, and where a page of a CRM hands its address over. */
const val BACK = "im.savy.app:/connected"
const val ADD = "im.savy.app:/add"

private val url64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

/** Random bytes nobody can guess: [Uuid.random] draws from the phone's secure source on every platform. */
@OptIn(ExperimentalUuidApi::class)
private fun secret(): String = url64.encode(Uuid.random().toByteArray() + Uuid.random().toByteArray() + Uuid.random().toByteArray())

/** A sign-in that went out to the browser and has not come back. Kept in the vault: Android may end the app meanwhile. */
@Serializable
data class Attempt(val address: String, val state: String, val verifier: String)

fun attempt(address: String) = Attempt(address, secret(), secret())

fun challengeOf(verifier: String): String = url64.encode(sha256(verifier.encodeToByteArray()))

/** The page to open in the phone's browser; null = `connect` leads away from the CRM's own address, so nobody is sent there. */
fun pageOf(attempt: Attempt, hello: Hello, device: String): String? {
    if (hello.connect.isEmpty() || !hello.connect.startsWith(attempt.address + "/")) return null
    return hello.connect + "?challenge=" + challengeOf(attempt.verifier) + "&state=" + attempt.state + "&device=" + percent(device)
}

sealed interface Back {
    data class Code(val code: String, val address: String) : Back
    data object Declined : Back
    /** Not an answer to our question: another app, an old page, a link somebody made. */
    data object Foreign : Back
}

/**
 * What the browser brought. The answer counts only for our own question (`state`). `iss` names the CRM that answers, and the code goes
 * to that address alone: a site with an address of its own may sign people in at another one, and nothing of that is brought here.
 */
fun backFrom(link: String, attempt: Attempt?): Back {
    if (attempt == null || !link.startsWith("$BACK?")) return Back.Foreign
    val said = query(link)
    val by = said["iss"]?.let(::siteAddress)
    return when {
        said["state"] != attempt.state || by == null || by != said["iss"] -> Back.Foreign
        !said["code"].isNullOrEmpty() -> Back.Code(said.getValue("code"), by)
        else -> Back.Declined
    }
}

/** The address a page of a CRM hands to the app (`im.savy.app:/add?address=…`). Only shown to the person, who goes on or does not. */
fun addressFrom(link: String): String? = if (link.startsWith("$ADD?")) query(link)["address"]?.let(::siteAddress) else null

sealed interface SignedIn {
    data class Yes(val cookie: String, val person: Me) : SignedIn
    data class No(val message: String) : SignedIn
}

/** The code for the session. A call whose answer was lost is made again: the CRM answers the same one within its minute. */
suspend fun trade(site: Site, code: String, attempt: Attempt): SignedIn {
    val answer = site.open("app/token", buildJsonObject { put("code", code); put("verifier", attempt.verifier) })
    val cookie = runCatching { answer.data!!.jsonObject.getValue("cookie").jsonPrimitive.content }.getOrNull()
    val person = runCatching { lenient.decodeFromJsonElement<Me>(answer.data!!.jsonObject.getValue("person")) }.getOrNull()
    return if (answer.ok && !cookie.isNullOrEmpty() && person != null && person.id > 0) SignedIn.Yes(cookie, person) else SignedIn.No(answer.message)
}

internal fun query(link: String): Map<String, String> = link.substringAfter('?', "").substringBefore('#').split('&').filter { '=' in it }
    .associate { it.substringBefore('=') to unpercent(it.substringAfter('=')) }

internal fun percent(text: String): String = buildString {
    for (b in text.encodeToByteArray()) { val c = b.toInt() and 0xff; if (c.toChar().let { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-_.~" }) append(c.toChar()) else append('%').append(c.toString(16).uppercase().padStart(2, '0')) }
}

private fun unpercent(text: String): String {
    val out = ArrayList<Byte>(text.length); var i = 0
    while (i < text.length) {
        val code = if (text[i] == '%' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (code != null) { out.add(code.toByte()); i += 3 } else { text[i].toString().encodeToByteArray().forEach(out::add); i++ }
    }
    return out.toByteArray().decodeToString()
}
