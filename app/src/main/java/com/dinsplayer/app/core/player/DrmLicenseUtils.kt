package com.dinsplayer.app.core.player

import com.dinsplayer.app.data.models.Channel
import java.net.URLDecoder
import java.util.Base64

/**
 * Hasil pemecahan `license_key` format Kodi (`url|Header=Val&Header2=Val2|post|resp`).
 */
internal data class ParsedLicenseKey(
    val uri: String,
    val headers: Map<String, String> = emptyMap(),
)

/**
 * Utilitas murni JVM untuk parsing header lisensi DRM format Kodi, penggabungan header
 * case-insensitive, deteksi token JWT/Akamai kedaluwarsa, dan pencocokan channel hasil refresh.
 */
internal object DrmLicenseUtils {

    private val AKAMAI_EXP_REGEX = Regex("""(?:hdntl=exp=|~exp=)(\d+)""", RegexOption.IGNORE_CASE)
    private val JWT_PART_REGEX = Regex("""^[A-Za-z0-9_-]+$""")
    private val JWT_EXP_CLAIM_REGEX = Regex(""""exp"\s*:\s*(\d+)""")
    private val KNOWN_PIPE_HEADER_PREFIX = Regex(
        """^\s*(?:User-Agent|Referer|Referrer|Origin|Content-Type|Authorization|Cookie)\s*=""",
        RegexOption.IGNORE_CASE,
    )

    private val CANONICAL_HEADER_NAMES = mapOf(
        "content-type" to "Content-Type",
        "user-agent" to "User-Agent",
        "referer" to "Referer",
        "referrer" to "Referer",
        "origin" to "Origin",
        "authorization" to "Authorization",
        "cookie" to "Cookie",
    )

    fun parseKodiLicenseKey(raw: String): ParsedLicenseKey {
        val trimmed = raw.trim()
        val isHttp = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        if (!isHttp || '|' !in trimmed) {
            return ParsedLicenseKey(uri = trimmed)
        }

        val parts = trimmed.split('|')
        val cleanUri = parts[0].trim()
        val headers = LinkedHashMap<String, String>()

        fun putHeaderCaseInsensitive(rawKey: String, rawValue: String) {
            val cleanKey = rawKey.filter { it.code in 0x21..0x7E }.trim()
            if (cleanKey.isBlank()) return
            val decodedValue = if ('%' in rawValue) {
                try {
                    URLDecoder.decode(rawValue.replace("+", "%2B"), "UTF-8")
                } catch (_: Exception) {
                    rawValue
                }
            } else {
                rawValue
            }
            val cleanValue = decodedValue.filter { it == '\t' || it.code in 0x20..0x7E }.trim()
            if (cleanValue.isBlank()) return

            val normalizedKey = CANONICAL_HEADER_NAMES[cleanKey.lowercase()] ?: cleanKey
            val existingKey = headers.keys.firstOrNull { it.equals(normalizedKey, ignoreCase = true) }
            if (existingKey != null && existingKey != normalizedKey) {
                headers.remove(existingKey)
            }
            headers[normalizedKey] = cleanValue
        }

        fun parseHeaderSegment(segment: String) {
            if (segment.isBlank()) return
            for (pair in segment.split('&')) {
                val eqIdx = pair.indexOf('=')
                if (eqIdx <= 0) continue
                val key = pair.substring(0, eqIdx)
                val value = pair.substring(eqIdx + 1)
                putHeaderCaseInsensitive(key, value)
            }
        }

        parts.getOrNull(1)?.trim()?.let { seg1 ->
            if (!seg1.startsWith("{") && !seg1.contains("{SSM}", ignoreCase = true)) {
                parseHeaderSegment(seg1)
            }
        }

        for (i in 2 until parts.size) {
            val seg = parts[i].trim()
            if (seg.isEmpty() || seg.startsWith("{") || seg.contains("{SSM}", ignoreCase = true)) {
                continue
            }
            if (KNOWN_PIPE_HEADER_PREFIX.containsMatchIn(seg)) {
                parseHeaderSegment(seg)
            }
        }

        return ParsedLicenseKey(uri = cleanUri, headers = headers)
    }

    fun mergeHeadersCaseInsensitive(
        base: Map<String, String>,
        overrides: Map<String, String>,
    ): Map<String, String> {
        val merged = LinkedHashMap<String, String>(base.size + overrides.size)
        base.forEach { (k, v) ->
            val existing = merged.keys.firstOrNull { it.equals(k, ignoreCase = true) }
            if (existing != null && existing != k) merged.remove(existing)
            merged[k] = v
        }
        overrides.forEach { (k, v) ->
            val existing = merged.keys.firstOrNull { it.equals(k, ignoreCase = true) }
            if (existing != null && existing != k) merged.remove(existing)
            merged[k] = v
        }
        return merged
    }

    fun isTokenExpired(
        urlOrLicenseUri: String?,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L,
        leewaySec: Long = 30L,
    ): Boolean {
        if (urlOrLicenseUri.isNullOrBlank()) return false
        return try {
            val cleanUri = parseKodiLicenseKey(urlOrLicenseUri).uri

            val akamaiMatch = AKAMAI_EXP_REGEX.find(cleanUri)
            val akamaiExp = akamaiMatch?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (akamaiExp != null && akamaiExp <= nowEpochSec + leewaySec) {
                return true
            }

            val query = cleanUri.substringAfter('?', "").substringBefore('#')
            if (query.isBlank()) return false

            for (pair in query.split('&')) {
                val eqIdx = pair.indexOf('=')
                if (eqIdx <= 0) continue
                val rawVal = pair.substring(eqIdx + 1)
                val decoded = if ('%' in rawVal) {
                    try {
                        URLDecoder.decode(rawVal.replace("+", "%2B"), "UTF-8")
                    } catch (_: Exception) {
                        rawVal
                    }
                } else {
                    rawVal
                }
                val candidate = decoded.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
                val jwtParts = candidate.split('.')
                if (jwtParts.size != 3) continue
                if (jwtParts.any { it.isEmpty() || !JWT_PART_REGEX.matches(it) }) continue

                val payloadB64 = jwtParts[1]
                val padLen = (4 - payloadB64.length % 4) % 4
                val paddedPayload = if (padLen > 0) payloadB64 + "=".repeat(padLen) else payloadB64
                val payloadJson = String(Base64.getUrlDecoder().decode(paddedPayload), Charsets.UTF_8)
                val expMatch = JWT_EXP_CLAIM_REGEX.find(payloadJson)
                val exp = expMatch?.groupValues?.getOrNull(1)?.toLongOrNull()
                if (exp != null && exp <= nowEpochSec + leewaySec) {
                    return true
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    fun findMatchingChannel(
        channels: List<Channel>,
        currentTitle: String,
        currentTvgId: String,
        currentUrl: String,
    ): Channel? {
        if (channels.isEmpty()) return null

        val cleanTvgId = currentTvgId.trim()
        val cleanTitle = currentTitle.trim()

        if (cleanTvgId.isNotEmpty() && cleanTitle.isNotEmpty()) {
            channels.firstOrNull {
                it.tvgId.equals(cleanTvgId, ignoreCase = true) &&
                    it.name.equals(cleanTitle, ignoreCase = true)
            }?.let { return it }
        }

        if (cleanTvgId.isNotEmpty()) {
            val tvgMatches = channels.filter { it.tvgId.equals(cleanTvgId, ignoreCase = true) }
            if (tvgMatches.size == 1) return tvgMatches.first()
        }

        if (cleanTitle.isNotEmpty()) {
            channels.firstOrNull { it.name.equals(cleanTitle, ignoreCase = true) }?.let { return it }
        }

        val normalizedCurrentUrl = normalizeStreamUrl(currentUrl)
        if (normalizedCurrentUrl.isNotEmpty()) {
            channels.firstOrNull { ch ->
                normalizeStreamUrl(ch.url) == normalizedCurrentUrl ||
                    ch.resolvedSources().any { normalizeStreamUrl(it.url) == normalizedCurrentUrl }
            }?.let { return it }
        }

        return null
    }

    private fun normalizeStreamUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed
            .substringBefore('|')
            .substringBefore('#')
            .substringBefore('?')
            .trim()
    }
}
