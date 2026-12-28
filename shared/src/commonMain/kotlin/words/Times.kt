package im.savy.app.words

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** A moment of the CRM (UTC) as the clock on this phone shows it; null = that was none. */
fun local(at: String, zone: TimeZone = TimeZone.currentSystemDefault()): LocalDateTime? = runCatching { Instant.parse(at).toLocalDateTime(zone) }.getOrNull()
