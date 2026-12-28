package im.savy.app.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

/** The phone's own way to the internet. A client belongs to one company: two never share a connection or a cookie. */
expect fun platformClient(set: HttpClientConfig<*>.() -> Unit): HttpClient
