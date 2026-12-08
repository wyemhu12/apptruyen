package com.personal.apptruyen.tts

/**
 * Preprocesses text before sending to TTS engine.
 * Fixes the issue where TTS pauses too long at periods in abbreviations
 * and acronyms (e.g., Dr.Bach, S.H.I.E.L.D., Mr. Bean).
 *
 * Only affects text sent to TTS — UI display remains unchanged.
 */
object TtsTextPreprocessor {

    // Common abbreviations whose trailing dot should be stripped (not expanded into English words)
    private val TITLE_ABBREVIATIONS =
        listOf(
            "Prof",
            "Mrs",
            "Dr",
            "Mr",
            "Ms",
            "vs",
            "St",
            "Jr",
            "Sr",
            "Corp",
            "Inc",
            "Ltd",
        )

    // Matches "etc." (case-insensitive) to replace with Vietnamese "vân vân"
    private val ETC_REGEX = Regex("\\betc *\\.", RegexOption.IGNORE_CASE)

    // Matches abbreviation key + optional spaces + dot: Dr. / Dr.Bach / Dr .Bach
    private val ABBREVIATION_REGEX: Regex

    // Matches acronyms with dots: S.H.I.E.L.D. or S.H.I.E.L.D (≥2 letter-dot pairs)
    private val ACRONYM_DOTS_REGEX = Regex("\\b([A-Za-z]\\.){2,}[A-Za-z]?")

    // Fallback: dot between two letters (abc.xyz → abc xyz)
    private val MID_WORD_DOT_REGEX = Regex("(?<=[A-Za-zÀ-ỹ])\\.(?=[A-Za-zÀ-ỹ])")

    // Remove quotation marks
    private val QUOTES_REGEX = Regex("[\"“”]")

    // Remove separator lines (3 or more of specific symbols)
    private val SEPARATORS_REGEX = Regex("[-_+=*~]{3,}")

    init {
        val keys =
            TITLE_ABBREVIATIONS
                .sortedByDescending { it.length }
                .joinToString("|") { Regex.escape(it) }
        ABBREVIATION_REGEX = Regex("\\b($keys) *\\.(?= *[A-Za-zÀ-ỹ])")
    }

    fun preprocess(text: String): String {
        var result = text

        // Step 1: Acronym dots (S.H.I.E.L.D. → SHIELD)
        result = ACRONYM_DOTS_REGEX.replace(result) { it.value.replace(".", "") }

        // Step 2a: Replace "etc." with Vietnamese "vân vân"
        result =
            ETC_REGEX.replace(result) { match ->
                val afterIdx = match.range.last + 1
                val afterChar = result.getOrNull(afterIdx)
                if (afterChar != null && afterChar.isLetter()) "vân vân " else "vân vân"
            }

        // Step 2b: Known abbreviations (Dr. → Dr, Dr.Bach → Dr Bach) — strip dot without translating to English
        result =
            ABBREVIATION_REGEX.replace(result) { match ->
                val key = match.groupValues[1]
                val afterIdx = match.range.last + 1
                val afterChar = result.getOrNull(afterIdx)
                // Add space if the next char is a letter (Dr.Bach → Dr Bach)
                if (afterChar != null && afterChar.isLetter()) "$key " else key
            }

        // Step 3: Remaining mid-word dots → space (abc.xyz → abc xyz)
        result = MID_WORD_DOT_REGEX.replace(result, " ")

        // Step 4: Remove quotation marks
        result = QUOTES_REGEX.replace(result, "")

        // Step 5: Remove separator lines
        result = SEPARATORS_REGEX.replace(result, " ")

        // Step 6: Collapse multiple spaces and trim
        result = result.replace(Regex(" {2,}"), " ").trim()

        return result
    }
}
