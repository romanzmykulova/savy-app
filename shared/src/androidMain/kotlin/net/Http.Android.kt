package im.savy.app.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp

actual fun platformClient(set: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(OkHttp) { set() }
