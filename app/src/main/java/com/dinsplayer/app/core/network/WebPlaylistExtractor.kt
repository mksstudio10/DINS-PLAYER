package com.dinsplayer.app.core.network

/**
 * Detects and extracts M3U playlists embedded inside HTML pages (wrappers, comments,
 * hidden containers, `<br>` markup, entity-encoded URLs, or injected ad footers).
 */
internal object WebPlaylistExtractor {

    enum class PeekKind {
        M3U,
        WEB_EMBEDDED_M3U,
        URL_LIST,
        HTML_NEED_MORE,
        NOT_PLAYLIST,
    }

    private val SCRIPT_STYLE_IFRAME_SVG_REGEX =
        Regex("""<(script|style|iframe|svg)\b[^>]*>[\s\S]*?</\1\s*>""", RegexOption.IGNORE_CASE)

    private val BLOCK_OR_COMMENT_BREAK_REGEX =
        Regex(
            """<br\s*/?>|</?(?:p|div|li|tr|td|th|pre|textarea|noscript|body|html|section|article|header|footer|code)\b[^>]*>|<!--|-->""",
            RegexOption.IGNORE_CASE,
        )

    // Possessive quantifiers avoid quadratic backtracking on unclosed tags with long whitespace.
    private val INLINE_TAG_REGEX =
        Regex("""</?[a-zA-Z][a-zA-Z0-9:-]*(?:\s++[^<>]*+)?/?>""")

    private val HTML_ENTITY_REGEX =
        Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|quot|apos|lt|gt|nbsp);""", RegexOption.IGNORE_CASE)

    private val SCHEME_URL_REGEX =
        Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*://\S+""")

    private val HTML_MARKER_REGEX =
        Regex(
            """<!doctype\s+html|<html\b|<head\b|<body\b|<script\b|<style\b|<div\b|<noscript\b|<meta\b|<iframe\b|<pre\b|<textarea\b|<!--""",
            RegexOption.IGNORE_CASE,
        )

    private val INJECTED_FOOTER_REGEX =
        Regex("""</(?:body|html)\s*>|<(?:script|style|iframe)\b""", RegexOption.IGNORE_CASE)

    private val NON_M3U_HEADER_BOUNDARY_REGEX =
        Regex("""</title\b|</head\b|<body\b|</script\b|</style\b""", RegexOption.IGNORE_CASE)

    private val TITLE_OR_META_LINE_REGEX =
        Regex("""</?title\b|<meta\b""", RegexOption.IGNORE_CASE)

    private val IGNORED_HTML_BLOCK_REGEX =
        Regex("""<(script|style|title)\b[^>]*>[\s\S]*?</\1\s*>""", RegexOption.IGNORE_CASE)

    private fun lineSliceAround(text: String, idx: Int): String {
        val lineStart = (text.lastIndexOf('\n', startIndex = idx).takeIf { it >= 0 } ?: -1) + 1
        val lineEnd = text.indexOf('\n', startIndex = idx).takeIf { it >= 0 } ?: text.length
        return text.substring(lineStart, lineEnd)
    }

    fun looksLikeHtml(text: String): Boolean {
        val prefix = text.removePrefix("\uFEFF").trimStart().take(2048)
        if (prefix.isEmpty()) return false
        val firstNonBlank = prefix.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (firstNonBlank.startsWith("#EXTM3U", ignoreCase = true) ||
            firstNonBlank.startsWith("#EXTINF:", ignoreCase = true)
        ) {
            return false
        }
        return prefix.startsWith('<') || HTML_MARKER_REGEX.containsMatchIn(prefix)
    }

    fun findM3uStart(text: String): Int {
        val isHtml = looksLikeHtml(text)
        val excluded = if (isHtml) IGNORED_HTML_BLOCK_REGEX.findAll(text).map { it.range }.toList() else emptyList()

        var extinfSearchFrom = 0
        while (extinfSearchFrom < text.length) {
            val extinfIdx = text.indexOf("#EXTINF:", startIndex = extinfSearchFrom, ignoreCase = true)
            if (extinfIdx < 0) break
            val inExcluded = excluded.any { extinfIdx in it }
            val inTitleOrMeta = isHtml && TITLE_OR_META_LINE_REGEX.containsMatchIn(lineSliceAround(text, extinfIdx))
            if (!inExcluded && !inTitleOrMeta) {
                val extm3uIdx = text.lastIndexOf("#EXTM3U", startIndex = extinfIdx, ignoreCase = true)
                if (extm3uIdx >= 0) {
                    val m3uInExcluded = excluded.any { extm3uIdx in it } ||
                        (isHtml && TITLE_OR_META_LINE_REGEX.containsMatchIn(lineSliceAround(text, extm3uIdx)))
                    val crossesExcluded = excluded.any { it.first >= extm3uIdx && it.last < extinfIdx }
                    val gap = text.substring(extm3uIdx, extinfIdx)
                    if (!m3uInExcluded && !crossesExcluded && !NON_M3U_HEADER_BOUNDARY_REGEX.containsMatchIn(gap)) {
                        return extm3uIdx
                    }
                }
                return extinfIdx
            }
            extinfSearchFrom = extinfIdx + 8
        }

        var searchFrom = 0
        while (searchFrom < text.length) {
            val idx = text.indexOf("#EXTM3U", startIndex = searchFrom, ignoreCase = true)
            if (idx < 0) return -1
            if (!isHtml) return idx

            val inExcluded = excluded.any { idx in it }
            if (!inExcluded && !TITLE_OR_META_LINE_REGEX.containsMatchIn(lineSliceAround(text, idx))) {
                val cleanedTail = stripHtmlMarkup(text.substring(idx))
                val hasUrl = cleanedTail.lineSequence().any {
                    SCHEME_URL_REGEX.containsMatchIn(it.trim())
                }
                if (hasUrl) return idx
            }
            searchFrom = idx + 7
        }
        return -1
    }

    fun unescapeHtmlEntities(input: String): String {
        if ('&' !in input) return input
        return HTML_ENTITY_REGEX.replace(input) { match ->
            val token = match.groupValues[1]
            when {
                token.equals("amp", ignoreCase = true) -> "&"
                token.equals("quot", ignoreCase = true) -> "\""
                token.equals("apos", ignoreCase = true) -> "'"
                token.equals("lt", ignoreCase = true) -> "<"
                token.equals("gt", ignoreCase = true) -> ">"
                token.equals("nbsp", ignoreCase = true) -> " "
                token.startsWith("#x", ignoreCase = true) -> {
                    val cp = token.substring(2).toIntOrNull(16)
                    decodeCodePoint(cp, match.value)
                }
                token.startsWith("#") -> {
                    val cp = token.substring(1).toIntOrNull(10)
                    decodeCodePoint(cp, match.value)
                }
                else -> match.value
            }
        }
    }

    private fun decodeCodePoint(cp: Int?, fallback: String): String {
        if (cp == null || cp !in 1..0x10FFFF) return fallback
        return String(Character.toChars(cp))
    }

    private fun stripHtmlMarkup(rawSlice: String): String {
        if ('<' !in rawSlice && !rawSlice.contains("-->")) return rawSlice
        var body = SCRIPT_STYLE_IFRAME_SVG_REGEX.replace(rawSlice, "\n")
        body = BLOCK_OR_COMMENT_BREAK_REGEX.replace(body, "\n")
        return INLINE_TAG_REGEX.replace(body, "")
    }

    fun extractM3u(raw: String): String? {
        val clean = raw.removePrefix("\uFEFF")
        val isHtml = looksLikeHtml(clean)
        val startIdx = findM3uStart(clean)
        if (startIdx < 0) return null

        val stripped = stripHtmlMarkup(clean.substring(startIdx))
        val kept = ArrayList<String>()
        var hasUrl = false
        var hasExtinf = false

        for (rawLine in stripped.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val decoded = unescapeHtmlEntities(trimmed).trim()
            if (decoded.isEmpty()) continue

            val isDirective = decoded.startsWith("#")
            val isUrl = !isDirective && SCHEME_URL_REGEX.containsMatchIn(decoded)
            if (isDirective || isUrl) {
                kept.add(decoded)
                if (isUrl) hasUrl = true
                if (decoded.startsWith("#EXTINF:", ignoreCase = true)) hasExtinf = true
            }
        }

        // Require at least one playable URL when extracted from HTML so tutorial pages
        // that merely quote #EXTINF: cannot verify as an empty playlist.
        val valid = if (isHtml) hasUrl else (hasUrl || hasExtinf)
        return if (valid) kept.joinToString("\n") else null
    }

    fun normalizeIfEmbedded(raw: String): String {
        val clean = raw.removePrefix("\uFEFF")
        if (looksLikeHtml(clean)) {
            return extractM3u(clean) ?: clean
        }

        val firstNonBlank = clean.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return clean
        val startsLikeM3u = firstNonBlank.startsWith("#EXTM3U", ignoreCase = true) ||
            firstNonBlank.startsWith("#EXTINF:", ignoreCase = true)

        if (startsLikeM3u) {
            val tailWindow = if (clean.length <= 32_768) clean else clean.substring(clean.length - 32_768)
            return if (INJECTED_FOOTER_REGEX.containsMatchIn(tailWindow)) {
                extractM3u(clean) ?: clean
            } else {
                clean
            }
        }

        return if (findM3uStart(clean) >= 0) {
            extractM3u(clean) ?: clean
        } else {
            clean
        }
    }

    fun classifyPeek(peek: String): PeekKind {
        val clean = peek.removePrefix("\uFEFF")
        val firstNonBlank = clean.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            ?: return PeekKind.NOT_PLAYLIST

        if (firstNonBlank.startsWith("#EXTM3U", ignoreCase = true) ||
            firstNonBlank.startsWith("#EXTINF:", ignoreCase = true)
        ) {
            return PeekKind.M3U
        }

        if (looksLikeHtml(clean)) {
            return if (findM3uStart(clean) >= 0) PeekKind.WEB_EMBEDDED_M3U else PeekKind.HTML_NEED_MORE
        }

        if (findM3uStart(clean) >= 0) {
            return PeekKind.M3U
        }

        val hasHttpUrl = clean.lineSequence().take(30).any { line ->
            val t = line.trim()
            t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true)
        }
        return if (hasHttpUrl) PeekKind.URL_LIST else PeekKind.NOT_PLAYLIST
    }

    fun isPlaylistContent(body: String): Boolean = when (classifyPeek(body)) {
        PeekKind.M3U, PeekKind.URL_LIST -> true
        PeekKind.WEB_EMBEDDED_M3U -> extractM3u(body) != null
        PeekKind.HTML_NEED_MORE, PeekKind.NOT_PLAYLIST -> false
    }

    fun extractSnippet(text: String, maxChars: Int = 150): String {
        val m3uStart = findM3uStart(text)
        if (looksLikeHtml(text) || m3uStart > 0) {
            extractM3u(text)?.let { return it.take(maxChars) }
            if (m3uStart >= 0) {
                return unescapeHtmlEntities(stripHtmlMarkup(text.substring(m3uStart))).trimStart().take(maxChars)
            }
        }
        return text.removePrefix("\uFEFF").trimStart().take(maxChars)
    }
}
