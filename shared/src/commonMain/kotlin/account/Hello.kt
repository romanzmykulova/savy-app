package im.savy.app.account

import im.savy.app.net.Site
import im.savy.app.net.lenient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement

/** What a CRM says of itself to an app that nobody has signed in yet: `GET /app/hello`. */
@Serializable
data class Hello(
    @SerialName("app_api") val appApi: Int = 0,
    @SerialName("app_min") val appMin: Int = 0,
    val name: String = "",
    val address: String = "",
    val connect: String = "",
    val logo: String = "",
)

sealed interface Found {
    data class Crm(val hello: Hello) : Found
    /** Something there speaks our REST and does not know this app: an older CRM, or an ordinary WordPress, which answers the same. */
    data object NotForApp : Found
    data object NoCrm : Found
    data object NoAnswer : Found
}

suspend fun lookAt(site: Site): Found {
    val answer = try { site.get("app/hello") } catch (e: CancellationException) { throw e } catch (e: Exception) { return Found.NoAnswer }
    val data = answer.data
    return when {
        answer.ok && data != null -> runCatching { lenient.decodeFromJsonElement<Hello>(data) }.getOrNull()?.takeIf { it.appApi > 0 }?.let { Found.Crm(it) } ?: Found.NoCrm
        answer.code == "rest_no_route" -> Found.NotForApp
        answer.status in 500..599 -> Found.NoAnswer
        else -> Found.NoCrm
    }
}
