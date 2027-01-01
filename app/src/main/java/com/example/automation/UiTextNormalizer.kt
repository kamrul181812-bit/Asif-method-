package com.example.automation

/**
 * Shared text normalization and safe label-matching helpers for Accessibility UI automation.
 *
 * Normalizes case, repeated whitespace, punctuation, and "&" vs "and" aliases so screen
 * classification and button matching stay reliable across Android/Island versions without
 * falsely matching unrelated prose.
 */
object UiTextNormalizer {
    private val PUNCTUATION_REGEX = Regex("[^\\p{L}\\p{N}\\s]+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    /**
     * Converts text to lowercase alphanumeric words with "&" normalized to "and".
     * Example: "  Accept  &  Continue! " -> "accept and continue"
     */
    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        val ampersandReplaced = raw.replace("&", " and ")
        return ampersandReplaced
            .lowercase()
            .replace(PUNCTUATION_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    fun equalsNormalized(a: String, b: String): Boolean {
        val na = normalize(a)
        val nb = normalize(b)
        return na.isNotEmpty() && na == nb
    }

    /**
     * Matches normalized needle as whole words inside normalized haystack so short tokens
     * like "accept" or "ok" do not accidentally match words like "acceptable" or "tokens".
     */
    fun containsPhrase(haystack: String, needle: String): Boolean {
        val nh = normalize(haystack)
        val nn = normalize(needle)
        if (nh.isEmpty() || nn.isEmpty()) return false
        return (" $nh ").contains(" $nn ")
    }

    /**
     * True if either node text or contentDescription equals one of the candidate labels
     * after normalization.
     */
    fun matchesExactLabel(node: UiNodeRef, candidates: List<String>): Boolean {
        val normText = normalize(node.text)
        val normDesc = normalize(node.contentDescription)
        return candidates.any { candidate ->
            val nc = normalize(candidate)
            nc.isNotEmpty() && (normText == nc || normDesc == nc)
        }
    }

    /**
     * Safe display label for a node when showing progress status.
     */
    fun displayLabel(node: UiNodeRef, fallback: String): String {
        return node.text.trim().ifBlank { node.contentDescription.trim().ifBlank { fallback } }
    }
}
