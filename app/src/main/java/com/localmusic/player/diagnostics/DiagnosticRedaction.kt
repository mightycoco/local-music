package com.localmusic.player.diagnostics

/**
 * Redact URI and absolute filesystem path tokens before exception text enters diagnostics.
 * URI matching accepts every hierarchical scheme and does not treat parentheses as delimiters.
 */
internal fun redactDiagnosticMessage(message: String): String {
    val withoutHierarchicalUris = message.replace(
        Regex("""(?i)\\b[a-z][a-z0-9+.-]*://[^\\s]+"""),
        "<redacted-uri>"
    )
    val withoutOpaqueUris = withoutHierarchicalUris.replace(
        Regex("""(?i)\\b(?:content|file|mailto|data|tel|geo|market|intent|magnet):[^\\s]+"""),
        "<redacted-uri>"
    )
    val withoutWindowsPaths = withoutOpaqueUris.replace(
        Regex("""(?i)(?<![a-z0-9])[a-z]:[\\/][^\\s"'<>|]+"""),
        "<redacted-path>"
    )
    val withoutUnixPaths = withoutWindowsPaths.replace(
        Regex("""(?<![a-z0-9])/(?:[^\\s"'<>|]+/)*[^\\s"'<>|]+""", RegexOption.IGNORE_CASE),
        "<redacted-path>"
    )
    return withoutUnixPaths
        .replace(Regex("[\\r\\n\\t]"), " ")
        .take(180)
        .ifBlank { "<no-message>" }
}
