package io.github.gmepar.curlyplay.data

import java.net.URI
import java.util.Locale

/**
 * Pure-Kotlin SSRF, scheme, and credential-redaction validator shared across TV dialogs,
 * M3U/Xtream/EPG/logo fetchers, and the LAN Phone PWA Remote.
 *
 * Security policy:
 * - Allows ONLY `http://` and `https://` URLs (strictly rejects `file://`, `content://`,
 *   `javascript:`, `data:`, `gopher:`, `ftp:`, control characters, and embedded whitespace).
 * - Rejects loopback (`localhost`, `*.localhost`, `127.0.0.0/8`, `::1`), unspecified
 *   (`0.0.0.0/8`, `::`), and link-local / cloud metadata (`169.254.0.0/16`, `fe80::/10`),
 *   including IPv4-mapped IPv6 (`::ffff:127.0.0.1`) and obfuscated integer/hex/octal IPs.
 * - Intentionally PERMITS standard RFC1918 LAN IPv4 addresses (`192.168.x.x`, `10.x.x.x`,
 *   `172.16-31.x.x`) so users running a local NAS, TVHeadend, or xTeVe IPTV proxy continue
 *   to work seamlessly on their home network.
 */
object UrlSecurityValidator {

    private const val MAX_URL_LENGTH = 2048
    private val USERINFO_URL_REGEX = Regex("""(?i)(https?://)([^/\s@]+)@""")
    private val XTREAM_PATH_REGEX = Regex("""(?i)(/(?:live|movie|series)/)([^/\s]+)/([^/\s]+)(/)""")

    fun isSafeExternalPlaylistUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return false
        for (ch in trimmed) {
            if (ch <= ' ' || ch == '\u007F') return false
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("javascript:") ||
            lower.startsWith("data:") ||
            lower.startsWith("gopher:") ||
            lower.startsWith("ftp:")
        ) {
            return false
        }
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
            if (scheme != "http" && scheme != "https") return false
            val rawHost = uri.host ?: return false
            val host = rawHost
                .lowercase(Locale.ROOT)
                .trim('[', ']')
                .substringBefore('%')
                .trimEnd('.')
            if (host.isEmpty()) return false
            !isBlockedLoopbackOrMetadataHost(host)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Redacts credentials, Xtream path secrets, and query parameters before logging or diagnostics.
     */
    fun redactUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        var cleaned = USERINFO_URL_REGEX.replace(trimmed, "$1[REDACTED]@")
        cleaned = XTREAM_PATH_REGEX.replace(cleaned, "$1[REDACTED]/[REDACTED]$4")
        val qIdx = cleaned.indexOf('?')
        if (qIdx >= 0) {
            cleaned = cleaned.substring(0, qIdx) + "?[REDACTED]"
        }
        return cleaned
    }

    private fun isBlockedLoopbackOrMetadataHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".localhost")) return true

        // IPv6 loopback, unspecified, link-local (fe80::/10), and IPv4-mapped IPv6
        if (host.contains(':')) {
            if (host == "::" || host == "::1") return true
            val mappedSuffix = when {
                host.startsWith("::ffff:") -> host.removePrefix("::ffff:")
                host.startsWith("0:0:0:0:0:ffff:") -> host.removePrefix("0:0:0:0:0:ffff:")
                else -> null
            }
            if (mappedSuffix != null) {
                return isBlockedMappedIpv4(mappedSuffix)
            }
            val expanded = expandIpv6FirstHextet(host)
            if (expanded != null) {
                // fe80::/10 covers 0xfe80..0xfebf
                if (expanded in 0xFE80..0xFEBF) return true
            }
            if (isAllZeroOrLoopbackIpv6(host)) return true
            return false
        }

        return isBlockedIpv4Host(host)
    }

    private fun isBlockedMappedIpv4(mapped: String): Boolean {
        if (mapped.contains(':')) {
            val parts = mapped.split(':')
            if (parts.size == 2) {
                val hi = parts[0].toIntOrNull(16) ?: return false
                val lo = parts[1].toIntOrNull(16) ?: return false
                if (hi in 0..0xFFFF && lo in 0..0xFFFF) {
                    val firstOctet = (hi ushr 8) and 0xFF
                    val secondOctet = hi and 0xFF
                    return firstOctet == 0 ||
                        firstOctet == 127 ||
                        (firstOctet == 169 && secondOctet == 254)
                }
            }
            return false
        }
        return isBlockedIpv4Host(mapped)
    }

    private fun isBlockedIpv4Host(host: String): Boolean {
        if (host == "0.0.0.0" || host.startsWith("0.") ||
            host.startsWith("127.") || host.startsWith("169.254.")
        ) {
            return true
        }
        val parsedIpv4 = parseNumericIpv4(host) ?: return false
        val firstOctet = (parsedIpv4 ushr 24) and 0xFF
        val secondOctet = (parsedIpv4 ushr 16) and 0xFF
        return firstOctet == 0 ||
            firstOctet == 127 ||
            (firstOctet == 169 && secondOctet == 254)
    }

    /**
     * Parses dotted or single-integer / hex / octal IPv4 representations (e.g. `127.0.0.1`,
     * `0x7f000001`, `2130706433`, `0177.0.0.1`) into an unsigned 32-bit Int, or returns null
     * if [host] is a regular domain name.
     */
    private fun parseNumericIpv4(host: String): Int? {
        val parts = host.split('.')
        if (parts.isEmpty() || parts.size > 4) return null
        val values = LongArray(parts.size)
        for (i in parts.indices) {
            val part = parts[i]
            if (part.isEmpty()) return null
            val v = parseFlexibleUInt(part) ?: return null
            values[i] = v
        }
        val combined: Long = when (values.size) {
            1 -> if (values[0] in 0L..0xFFFFFFFFL) values[0] else return null
            2 -> if (values[0] <= 0xFFL && values[1] <= 0xFFFFFFL) {
                (values[0] shl 24) or values[1]
            } else return null
            3 -> if (values[0] <= 0xFFL && values[1] <= 0xFFL && values[2] <= 0xFFFFL) {
                (values[0] shl 24) or (values[1] shl 16) or values[2]
            } else return null
            4 -> if (values.all { it in 0L..0xFFL }) {
                (values[0] shl 24) or (values[1] shl 16) or (values[2] shl 8) or values[3]
            } else return null
            else -> return null
        }
        return combined.toInt()
    }

    private fun parseFlexibleUInt(token: String): Long? {
        return try {
            when {
                token.startsWith("0x") -> token.substring(2).takeIf { it.isNotEmpty() }?.toLong(16)
                token.length > 1 && token.startsWith("0") && token.all { it in '0'..'7' } -> token.toLong(8)
                token.all { it in '0'..'9' } -> token.toLong(10)
                else -> null
            }
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun expandIpv6FirstHextet(host: String): Int? {
        val first = host.substringBefore(':')
        if (first.isEmpty()) return 0
        return first.toIntOrNull(16)
    }

    private fun isAllZeroOrLoopbackIpv6(host: String): Boolean {
        val parts = host.split(':')
        if (parts.isEmpty()) return false
        var allZero = true
        var lastVal = -1
        for (i in parts.indices) {
            val p = parts[i]
            if (p.isEmpty()) continue
            val v = p.toIntOrNull(16) ?: return false
            if (i < parts.lastIndex && v != 0) return false
            if (v != 0) allZero = false
            lastVal = v
        }
        return allZero || lastVal == 1
    }
}
