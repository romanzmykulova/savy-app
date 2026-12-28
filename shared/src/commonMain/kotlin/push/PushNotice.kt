package im.savy.app.push

import im.savy.app.net.lenient
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

/** One notice as the CRM sends it to a browser: the app gets the same. */
@Serializable
data class PushNotice(val title: String, val body: String = "", val navigate: String = "", val tag: String = "", val data: Data = Data()) {
    /** [token] is what the CRM wants back when the notice is on the screen: `POST /phone/arrived`. */
    @Serializable data class Data(val token: String = "", val url: String = "")
}

fun pushNotice(message: String): PushNotice? = runCatching {
    lenient.decodeFromJsonElement<PushNotice>(lenient.parseToJsonElement(message).jsonObject.getValue("notification"))
}.getOrNull()
