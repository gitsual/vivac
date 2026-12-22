package dev.vivac.launcher.pc

import java.net.URI

private const val MAX_LINK = 2048

/** Characters that can make an address read as another one. */
private val BIDI = setOf('\u061C', '\u200E', '\u200F') + ('\u202A'..'\u202E') + ('\u2066'..'\u2069')

/**
 * [url] if it may be offered for opening, else null: http or https, with a host, without user info
 * (`https://bank.com@evil.net`), not too long and without control or bidirectional characters.
 */
fun safeLink(url: String): String? {
    if (url.length > MAX_LINK || url.any { it.isISOControl() || it.isWhitespace() || it in BIDI }) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
    val authority = uri.rawAuthority ?: return null
    return url.takeIf { '@' !in authority && authority.substringBefore(':').isNotEmpty() }
}
