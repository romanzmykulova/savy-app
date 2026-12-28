package im.savy.app.account

private val scheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")

/**
 * What a person typed or pasted as the address of their CRM, as `https://host[:port]`; null = that is no address.
 * A copied link of any page of the CRM will do. Always https: a session must not travel in the open.
 */
fun siteAddress(typed: String): String? {
    val host = typed.trim().replaceFirst(scheme, "").substringBefore('/').substringBefore('?').substringBefore('#').lowercase().trimEnd('.')
    val name = host.substringBefore(':')
    val port = host.substringAfter(':', "")
    if (host.contains(':') && (port.toIntOrNull() ?: 0) !in 1..65535) return null
    val parts = name.split('.')
    val sound = parts.size >= 2 && name.length <= 253 && parts.last().any { it in 'a'..'z' } &&
        parts.all { it.length in 1..63 && !it.startsWith('-') && !it.endsWith('-') && it.all { c -> c in 'a'..'z' || c in '0'..'9' || c == '-' } }
    return if (sound) "https://$name" + (if (port.isEmpty() || port.toInt() == 443) "" else ":${port.toInt()}") else null
}
