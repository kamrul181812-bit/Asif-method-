package com.example.util

import java.net.URI
import java.net.URLDecoder

/**
 * Extracts and validates Android package names from Google Play URLs, market:// links,
 * or raw package identifiers.
 */
object PlayStoreUrlParser {

    private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    data class ParseResult(
        val packageName: String?,
        val sourceUrl: String,
        val isValid: Boolean,
        val errorMessage: String? = null
    )

    fun parse(rawInput: String): ParseResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ParseResult(
                packageName = null,
                sourceUrl = "",
                isValid = false,
                errorMessage = "Enter a Google Play URL or package name."
            )
        }

        // Case 1: Raw package name
        if (PACKAGE_REGEX.matches(trimmed)) {
            return ParseResult(
                packageName = trimmed,
                sourceUrl = "",
                isValid = true
            )
        }

        // Case 2: Google Play web URL or market:// URI
        val normalized = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("market://", ignoreCase = true) -> trimmed
            trimmed.startsWith("play.google.com/", ignoreCase = true) -> "https://$trimmed"
            else -> return ParseResult(
                packageName = null,
                sourceUrl = trimmed,
                isValid = false,
                errorMessage = "Invalid package name or Google Play link."
            )
        }

        return try {
            val uri = URI(normalized)
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            val isPlayWeb = (scheme == "https" || scheme == "http") &&
                (host == "play.google.com" || host == "www.play.google.com")
            val isMarket = scheme == "market" && host == "details"

            if (!isPlayWeb && !isMarket) {
                return ParseResult(
                    packageName = null,
                    sourceUrl = trimmed,
                    isValid = false,
                    errorMessage = "Only Google Play app links or package names are supported."
                )
            }

            val query = uri.rawQuery.orEmpty()
            val idParam = query.split("&")
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) null
                    else {
                        val key = pair.substring(0, idx)
                        val value = pair.substring(idx + 1)
                        if (key.equals("id", ignoreCase = true)) value else null
                    }
                }
                .firstOrNull()
                ?.let { URLDecoder.decode(it, "UTF-8").trim() }

            if (idParam.isNullOrEmpty() || !PACKAGE_REGEX.matches(idParam)) {
                ParseResult(
                    packageName = null,
                    sourceUrl = trimmed,
                    isValid = false,
                    errorMessage = "Could not find a valid Android package ID in that link."
                )
            } else {
                ParseResult(
                    packageName = idParam,
                    sourceUrl = normalized,
                    isValid = true
                )
            }
        } catch (_: Exception) {
            ParseResult(
                packageName = null,
                sourceUrl = trimmed,
                isValid = false,
                errorMessage = "Malformed URL. Paste a valid Google Play app link."
            )
        }
    }

    fun isValidPackageName(pkg: String): Boolean = PACKAGE_REGEX.matches(pkg.trim())

    /**
     * Produces a clean human-readable fallback title from a package name when the app
     * is not currently installed locally.
     */
    fun fallbackDisplayName(packageName: String): String {
        val segment = packageName.substringAfterLast('.').replace('_', ' ').replace('-', ' ').trim()
        return if (segment.isEmpty()) packageName
        else segment.split(' ').filter { it.isNotEmpty() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
    }
}
