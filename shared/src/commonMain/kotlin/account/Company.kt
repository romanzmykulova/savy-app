package im.savy.app.account

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Me(val id: Int = 0, val name: String = "")

/** What this CRM has for this person: a section it lacks is not drawn. */
@Serializable
data class Features(
    @SerialName("team_chat") val teamChat: Boolean = false,
    @SerialName("ai_chat") val aiChat: Boolean = false,
    /** AI chats with no project too; a Savy that does not say it gave both or none. */
    @SerialName("ai_chat_alone") val aiAlone: Boolean = true,
    val voice: Boolean = false,
    val push: Boolean = false,
)

/** The colours the person chose in this CRM, by the names of its tokens, `#rrggbb` or `#rrggbbaa`. */
@Serializable
data class Colours(val palette: String = "", val mode: String = "", val light: Map<String, String> = emptyMap(), val dark: Map<String, String> = emptyMap())

/** What this Savy calls itself, and its mark: an address there, '' = it has none. */
@Serializable
data class Brand(val name: String = "", val logo: String = "")

/** What `GET /app/me` says. */
@Serializable
data class About(
    val site: Brand = Brand(),
    val person: Me = Me(),
    val language: String = "",
    val features: Features = Features(),
    @SerialName("push_key") val pushKey: String = "",
    /** The number this phone rings under; 0 = the CRM knows no address of it. */
    val device: Int = 0,
    /** Does the CRM tell this phone of running work? null = an older one, or the phone rings nowhere. */
    val work: Boolean? = null,
    /** Whether what rang elsewhere still should is to be asked. */
    val ask: Boolean = false,
    val colours: Colours = Colours(),
)

/** One organization of the person. Everything hangs on it: its client, its session, its files. No secret stands here. */
@Serializable
data class Company(val address: String, val name: String, val about: About = About(), val logo: String = "") {
    val host get() = address.removePrefix("https://")
}
