package im.savy.app.net

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** The version people can have now, as the page of the app says it. [code] is what Android compares. */
@Serializable data class Newest(val version: String = "", val code: Int = 0)

/** Where the app is had: one page for every CRM. */
const val APP_PAGE = "https://savy.im/app/"

suspend fun newest(): Newest? {
    val client = siteClient()
    return try { client.get("${APP_PAGE}version.json").takeIf { it.status.value == 200 }?.let { lenient.decodeFromString(Newest.serializer(), it.bodyAsText()) } } catch (e: CancellationException) { throw e } catch (_: Exception) { null } finally { client.close() }
}
