package com.personal.apptruyen.util

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import java.text.Normalizer
import java.util.Locale

data class StoryTtsEndSkipConfig(
    val enabled: Boolean = false,
    val skipLastParagraphs: Int = 0,
    val customMarkers: ImmutableList<String> = persistentListOf(),
) {
    val hasActiveRule: Boolean
        get() = enabled && (skipLastParagraphs > 0 || customMarkers.isNotEmpty())

    val isDefault: Boolean
        get() = !enabled && skipLastParagraphs == 0 && customMarkers.isEmpty()

    fun normalized(): StoryTtsEndSkipConfig =
        copy(
            skipLastParagraphs = skipLastParagraphs.coerceIn(0, TtsAuthorNoteSkipHelper.MAX_SKIP_LAST_PARAGRAPHS),
            customMarkers = TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(customMarkers),
        )
}

data class TtsFilteredChapterResult(
    val ttsContent: String,
    val ttsParagraphs: List<String>,
    val skippedParagraphCount: Int,
    val skippedInlineIndices: Set<Int> = emptySet(),
)

internal data class IndexedNormalizedText(
    val text: String,
    val normToRawStart: IntArray,
)

/**
 * Compiled regexes, Unicode/cluster normalization, and pattern matchers for TTS author-note
 * and site embed/translation credit filtering.
 */
internal object TtsAuthorNotePatterns {
    const val MAX_SITE_CREDIT_LENGTH = 200
    private const val MAX_BODY_TRANSLATION_CREDIT_LENGTH = 160

    private val WHITESPACE_COLLAPSE_REGEX = Regex("\\s+")
    private val ANCHOR_TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")

    // Matches exact repeated noise characters stripped by TextFormatHelper.SPECIAL_CHARS_NOISE_REGEX
    private val RAW_NOISE_SEPARATOR_REGEX = Regex("^([*~^=+_%$#@&|/<>{\\[\\]\\\\])\\1{2,}$")
    private val STANDALONE_SEPARATOR_REGEX =
        Regex("^(?:[-–—―─*=~_+]{3,}|([*~^=+_%$#@&|/<>{\\[\\]\\\\])\\1{2,})$")
    private val INLINE_LEADING_SEPARATOR_REGEX = Regex("^(?:[-–—―─*=~_+]{3,})\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)

    private val LEADING_WRAPPERS_REGEX = Regex("^[\\s\"“‘'「『«(\\[（【〔《〈〖\\-–—―*★☆◆◇●○•·※~+=#]+")
    private val INLINE_QUOTED_SPEECH_REGEX =
        Regex("(?:\"[^\"\\n]{1,300}\"|“[^”\\n]{1,300}”|‘[^’\\n]{1,300}’|「[^」\\n]{1,300}」|『[^』\\n]{1,300}』|«[^»\\n]{1,300}»)")
    private val DIALOGUE_OPEN_QUOTES = setOf('"', '“', '‘', '\'', '「', '『', '«')
    private val DIALOGUE_CLOSE_QUOTES = setOf('"', '”', '’', '\'', '」', '』', '»')
    private val DIALOGUE_DASHES = setOf('-', '–', '—', '―')

    // Standalone chapter-end markers: ( tấu chương xong ), ( bản chương hoàn ), ( hết chương ), （本章完）...
    private val CHAPTER_END_MARKER_REGEX =
        Regex(
            "^[\\s(\\[（【「『«\\-–—―*~]*(?:tấu chương (?:xong|hoàn)|bản chương (?:xong|hoàn|kết thúc)|hoàn bản chương|" +
                "chương này (?:xong|hoàn|kết thúc)|(?:hết|xong|kết thúc) chương(?: này)?|本章完|本章结束|本章完结)[\\s.!?~)…\\]）】」』»\\-–—―*]*$",
        )

    // Group A1: Explicit author-note prefixes (runs on fullwidth-folded text, also tolerates TextFormatHelper "p. s:")
    private val EXPLICIT_SHORT_PREFIX_REGEX =
        Regex(
            "^(?:ps[1-5]?|p\\s*/\\s*s|p\\s*\\.\\s*s(?:\\s*\\.\\s*)?[1-5]?)\\s*[:\\-–—.!~,;…)\\]）】」』\\s]|" +
                "^(?:ngoài lề|tái bút)\\s*[:\\-–—.!~)\\]）】」』]",
        )
    private val EXPLICIT_PHRASE_PREFIX_REGEX =
        Regex(
            "^(?:lời tác giả|tác giả nói|tác giả có lời(?: muốn nói)?|tác giả nhắn(?: nhủ)?|lời của tác giả|" +
                "đôi lời(?: của)? tác giả|tác giả đôi lời|tâm sự tác giả|tâm sự của tác giả)\\s*([:\\-–—.!~)\\]）】」』])(.*)$",
        )

    // Group A2: Translator / converter footnotes & mini-theater (requires valid tail suffix)
    private val TRANSLATOR_OR_FOOTNOTE_PREFIX_REGEX =
        Regex(
            "^(?:t/n|tn|lời dịch giả|lời người dịch|lời converter|chú thích của tác giả|chú thích của dịch giả|" +
                "chú thích|tiểu kịch trường|kịch trường nhỏ|phiên ngoại nhỏ(?: cuối chương)?)\\s*(?:([:\\-–—.!~)\\]）】」』])(.*)|$)",
        )

    // Group A3: Two-tier site embed / translation / convert / reup attribution credits
    private val MULTI_SENTENCE_BOUNDARY_REGEX = Regex("[.!?…]\\s+\\p{L}")
    private val NARRATIVE_PROSE_GUARD_REGEX =
        Regex(
            "(?<![\\p{L}\\p{N}])(?:kể rằng|kể về|ghi chép|nói về|miêu tả|lưu truyền|thất lạc|học giả|sư phụ|" +
                "đời (?:đường|tống|minh|thanh|hán|tần))(?![\\p{L}\\p{N}])",
        )
    private val SITE_CREDIT_TIER1_UNAMBIGUOUS_REGEX =
        Regex(
            "^(?:truyện|bộ truyện|chương(?: truyện)?(?: này)?|bản (?:dịch|convert|edit|biên tập))\\s+" +
                "(?:này\\s+)?(?:được\\s+)?(?:nhúng|chuyển ngữ|convert|biên tập|edit|đăng tải|đăng độc quyền|" +
                "cập nhật|tổng hợp|reup|lấy nguồn)\\s+(?:bởi|tại|ở|từ|trên|của)(?![\\p{L}\\p{N}])",
        )
    private val SITE_CREDIT_TIER1_TRANSLATION_REGEX =
        Regex(
            "^(?:truyện|bộ truyện|chương(?: truyện)?(?: này)?|bản dịch)\\s+" +
                "(?:này\\s+)?(?:được\\s+)?dịch\\s+(?:bởi|tại|trên)(?![\\p{L}\\p{N}])",
        )
    private val SITE_CREDIT_TIER1_OWNERSHIP_REGEX =
        Regex(
            "^(?:bản (?:dịch|convert|edit)|truyện)\\s+(?:độc quyền\\s+)?(?:thuộc về|của nhóm|đăng độc quyền)(?![\\p{L}\\p{N}])",
        )
    private val SITE_CREDIT_TIER2_TAIL_REGEX =
        Regex(
            "^(?:truyện|bộ truyện|chương(?: truyện)?(?: này)?|tác phẩm)\\s+" +
                "(?:này\\s+)?(?:được\\s+)?(?:sưu tầm|chia sẻ|thực hiện|đăng|phát hành|cung cấp)\\s+(?:bởi|tại|trên)(?![\\p{L}\\p{N}])",
        )

    // Group C: Thank-you verb (Vietnamese + VietPhrase convert) + web-novel donation/vote terms
    private val THANKS_KEYWORD_REGEX =
        Regex("(?<!thầm )(?<![\\p{L}\\p{N}])(?:cảm ơn|cám ơn|cảm tạ|bái tạ|đa tạ|tạ ơn|vạn tạ|khấp tạ|cung tạ|thanks|thank)(?![\\p{L}\\p{N}])")
    private val WEB_NOVEL_DONATION_TERM_REGEX =
        Regex(
            "(?<![\\p{L}\\p{N}])(?:đánh thưởng|khen thưởng|tặng thưởng|donate|nguyệt phiếu|vé tháng|phiếu đề cử|vé đề cử|đề cử phiếu|" +
                "bỏ phiếu đề cử|bỏ phiếu|bầu phiếu|phiếu cổ vũ|phiếu đánh giá|thúc canh|thôi cân|minh chủ|vạn thưởng|khởi điểm tệ|" +
                "điểm xuất phát tệ|điểm tệ|thư hữu|sách hữu|độc giả|bạn đọc|theo dõi truyện|ủng hộ truyện|truy đọc|đặt mua chương|" +
                "tự động đặt mua|tự đặt mua|full đặt mua|thủ đặt|chư vị đặt mua|đại gia đặt mua|bằng hữu đặt mua|độc giả đặt mua|" +
                "đặt mua ủng hộ|đặt mua cổ vũ|dùng yêu phát điện|miễn phí lễ vật)(?![\\p{L}\\p{N}])",
        )

    // Group D: Vote requests, Fanqie ("Cà chua") rating remarks, and VietPhrase update-schedule notes
    private val CAU_VOTE_REQUEST_REGEX =
        Regex(
            "(?<!(?:yêu|thỉnh|khẩn|nhu|mưu|truy|khấu|cưỡng|kêu|khất|mong|cần|địa|toàn|cơ|hoàn|kiến) )" +
                "(?<![\\p{L}\\p{N}])cầu (?:nguyệt phiếu|vé tháng|phiếu đề cử|vé đề cử|đề cử|bỏ phiếu|" +
                "đặt mua|tự động đặt mua|tự đặt mua|full đặt mua|thủ đặt|đặt đọc|truy đọc|đặt theo dõi|" +
                "sưu tầm|cất giữ|thu tàng|ủng hộ|duy trì|phiếu đánh giá|phiếu|khen thưởng|đánh thưởng|donate|thúc canh|thôi cân|" +
                "hoa tươi phiếu đánh giá|hoa tươi|rải hoa|vạn thưởng|hảo bình|ngũ tinh hảo bình)(?![\\p{L}\\p{N}])",
        )
    private val OTHER_CLOSING_AUTHOR_REGEX =
        Regex(
            "(?<![\\p{L}\\p{N}])(?:xin nguyệt phiếu|xin vé tháng|xin phiếu đề cử|xin vé đề cử|xin đề cử|" +
                "xin một vé (?:nguyệt phiếu|vé tháng|phiếu đề cử|vé đề cử|đề cử|phiếu|ủng hộ)|" +
                "nhớ bấm theo dõi|nhớ đề cử|nhớ bình chọn(?: phiếu| cho truyện)?|gia canh|nợ canh|bù canh|trả nợ chương|" +
                "(?:hôm nay|ngày mai|mai) (?:cập nhật|đổi mới) (?:\\d+ )?(?:chương|canh)|" +
                "thời gian đổi mới|(?:canh (?:một|1|hai|2)|(?:một|1|hai|2) canh) đảng|sách mới kỳ|" +
                "bảng truyện mới|bảng sách mới|tân thư bảng|" +
                "lên khung (?:lại |sẽ )?(?:tăng thêm|gia canh|bạo canh|đổi mới|cập nhật)|" +
                "tăng thêm (?:\\d+ )?(?:chương|canh)|" +
                "(?:quyển sách|truyện) này mỗi ngày (?:đều là |ổn định )?(?:một|hai|ba|bốn|năm|\\d+) canh|" +
                "sách mới (?:cái gì đều cầu|cầu)|" +
                "cho điểm hệ thống|cho điểm vấn đề|quyển sách này cho điểm|sách mới cho điểm|" +
                "cà chua sửa lại|đánh kém bình|ngũ tinh hảo bình|năm sao hảo bình|5 sao hảo bình|cho cái hảo bình|" +
                "dùng yêu phát điện|chúc mọi người đọc truyện vui vẻ|chúc các bạn đọc truyện vui vẻ|" +
                "cảm ơn mọi người đã đọc|cám ơn mọi người đã đọc|cảm ơn các bạn đã theo dõi|cám ơn các bạn đã theo dõi)(?![\\p{L}\\p{N}])",
        )
    private const val CANH_TOKEN =
        "(?:canh ?(?:[1-5]|một|hai|ba|bốn|tư|năm)|(?:một|hai|ba|bốn|năm) canh|đệ (?:nhất|nhị|tam|tứ|ngũ) canh)"
    private const val CANH_CTX =
        "(?:chương|cập nhật|đổi mới|lên sóng|lên khung|sách mới|quyển sách|nguyệt phiếu|vé tháng|" +
            "phiếu đề cử|vé đề cử|đề cử|bỏ phiếu|đặt mua|truy đọc|sưu tầm|khen thưởng|đánh thưởng|" +
            "thúc canh|bù canh|nợ canh|gia canh|độc giả)"
    private val CANH_UPDATE_CONTEXT_REGEX =
        Regex("(?<![\\p{L}\\p{N}])(?:$CANH_TOKEN.{0,30}?$CANH_CTX|$CANH_CTX.{0,30}?$CANH_TOKEN)(?![\\p{L}\\p{N}])")

    // Inline trailing triggers (never allow bare \s after ps[1-5]? to protect "(PS5 mới ra)")
    private val INLINE_BRACKETED_PS_REGEX =
        Regex(
            "(?:^|\\s)([(\\[【「『«〔《]\\s*(?:ps[1-5]?|p\\s*/\\s*s|p\\s*\\.\\s*s(?:\\s*\\.\\s*)?[1-5]?)\\s*" +
                "(?:[:\\-–—.!~]|[)\\]】」』»〕》]\\s*[\\p{L}\\p{N}]))",
        )
    private val INLINE_SENTENCE_PS_REGEX =
        Regex(
            "[.!?…\"”」』)\\]]\\s+((?:ps[1-5]?|p\\s*/\\s*s|p\\s*\\.\\s*s(?:\\s*\\.\\s*)?[1-5]?)\\s*[:\\-–—.!~])",
        )
    private val INLINE_BRACKET_START_REGEX = Regex("\\s([(\\[【「『«〔《])")
    private val INLINE_SENTENCE_CREDIT_START_REGEX = Regex("[.!?…\"”」』)\\]]\\s+(?=[(\\[【「『«〔《]?[\\p{L}])")

    private fun isInvisibleFormatChar(codePoint: Int): Boolean =
        codePoint in 0x200B..0x200F ||
            codePoint in 0x202A..0x202E ||
            codePoint == 0x2060 ||
            codePoint == 0xFEFF ||
            codePoint == 0x00AD

    private fun isCombiningMark(codePoint: Int): Boolean {
        val type = Character.getType(codePoint)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt()
    }

    private fun isHorizontalUnicodeSpace(ch: Char): Boolean =
        ch == ' ' ||
            ch == '\t' ||
            ch == '\u00A0' ||
            ch == '\u1680' ||
            ch in '\u2000'..'\u200A' ||
            ch == '\u202F' ||
            ch == '\u205F' ||
            ch == '\u3000'

    private fun foldChar(ch: Char): Char =
        when {
            ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
            ch == '\u3002' -> '.'
            ch == '\u3001' -> ','
            isHorizontalUnicodeSpace(ch) -> ' '
            else -> ch
        }

    /**
     * Builds a normalized string alongside a 1:1 char-to-raw-UTF16 start-offset table.
     * Normalizes per base+combining-mark cluster via NFC, drops invisible format chars without
     * shifting raw indices, folds fullwidth ASCII/punctuation, and preserves horizontal spaces 1:1.
     */
    fun buildIndexedNormalizedText(raw: String): IndexedNormalizedText {
        val sb = StringBuilder(raw.length)
        var starts = IntArray(raw.length + 16)
        var outLen = 0
        var i = 0
        while (i < raw.length) {
            val clusterStart = i
            val firstCp = raw.codePointAt(i)
            i += Character.charCount(firstCp)
            while (i < raw.length && isCombiningMark(raw.codePointAt(i))) {
                i += Character.charCount(raw.codePointAt(i))
            }
            if (isInvisibleFormatChar(firstCp)) continue

            val clusterBuilder = StringBuilder(i - clusterStart)
            var j = clusterStart
            while (j < i) {
                val cp = raw.codePointAt(j)
                j += Character.charCount(cp)
                if (!isInvisibleFormatChar(cp) && cp != '\r'.code) {
                    clusterBuilder.appendCodePoint(cp)
                }
            }
            if (clusterBuilder.isEmpty()) continue

            val nfc = Normalizer.normalize(clusterBuilder.toString(), Normalizer.Form.NFC)
            for (k in nfc.indices) {
                val folded = foldChar(nfc[k])
                val lower = folded.toString().lowercase(Locale.ROOT)
                for (m in lower.indices) {
                    sb.append(lower[m])
                    if (outLen == starts.size) {
                        starts = starts.copyOf(starts.size * 2)
                    }
                    starts[outLen] = clusterStart
                    outLen++
                }
            }
        }
        return IndexedNormalizedText(sb.toString(), starts.copyOf(outLen))
    }

    fun normalizeForMatching(text: String): String =
        buildIndexedNormalizedText(text)
            .text
            .replace(WHITESPACE_COLLAPSE_REGEX, " ")
            .trim()

    fun normalizeForAnchor(text: String): String {
        val normalized = normalizeForMatching(text)
        val joined = ANCHOR_TOKEN_REGEX.findAll(normalized).joinToString(" ") { it.value }
        return joined.take(40).trim()
    }

    fun stripLeadingInlineSeparator(text: String): String {
        val trimmed = text.trim()
        val match = INLINE_LEADING_SEPARATOR_REGEX.matchEntire(trimmed) ?: return trimmed
        return match.groupValues[1].trim()
    }

    fun isRawNoiseSeparatorLine(rawLine: String): Boolean = RAW_NOISE_SEPARATOR_REGEX.matches(normalizeForMatching(rawLine))

    fun isStandaloneSeparatorLine(paragraph: String): Boolean = STANDALONE_SEPARATOR_REGEX.matches(normalizeForMatching(paragraph))

    fun isDialogueParagraph(paragraph: String): Boolean {
        val cleaned = buildIndexedNormalizedText(paragraph).text.trim()
        if (cleaned.isEmpty() || isExplicitAuthorPrefixParagraph(paragraph)) return false
        val firstChar = cleaned.first()
        if (firstChar in DIALOGUE_DASHES) return true
        return firstChar in DIALOGUE_OPEN_QUOTES && cleaned.last() in DIALOGUE_CLOSE_QUOTES
    }

    fun isChapterEndMarkerParagraph(paragraph: String): Boolean {
        val norm = normalizeForMatching(stripLeadingInlineSeparator(paragraph))
        return norm.isNotEmpty() && CHAPTER_END_MARKER_REGEX.matches(norm)
    }

    fun isExplicitAuthorPrefixParagraph(paragraph: String): Boolean {
        val norm = normalizeForMatching(stripLeadingInlineSeparator(paragraph))
        val unwrapped = norm.replace(LEADING_WRAPPERS_REGEX, "")
        if (unwrapped.isEmpty()) return false
        if (EXPLICIT_SHORT_PREFIX_REGEX.containsMatchIn(unwrapped)) return true
        val phraseMatch = EXPLICIT_PHRASE_PREFIX_REGEX.find(unwrapped) ?: return false
        val remainder = phraseMatch.groupValues[2].trimStart()
        return remainder.isEmpty() || remainder.first() !in DIALOGUE_OPEN_QUOTES
    }

    fun isTranslatorOrFootnoteParagraph(paragraph: String): Boolean {
        val norm = normalizeForMatching(stripLeadingInlineSeparator(paragraph))
        val unwrapped = norm.replace(LEADING_WRAPPERS_REGEX, "")
        val match = TRANSLATOR_OR_FOOTNOTE_PREFIX_REGEX.find(unwrapped) ?: return false
        val remainder = match.groupValues[2].trimStart()
        return remainder.isEmpty() || remainder.first() !in DIALOGUE_OPEN_QUOTES
    }

    fun isSiteAttributionCreditParagraph(
        paragraph: String,
        isTailWindow: Boolean,
    ): Boolean {
        val candidate = stripLeadingInlineSeparator(paragraph)
        if (isDialogueParagraph(candidate)) return false
        val norm = normalizeForMatching(candidate)
        if (norm.isEmpty() || norm.length > MAX_SITE_CREDIT_LENGTH) return false
        val unwrapped = norm.replace(LEADING_WRAPPERS_REGEX, "")
        if (unwrapped.isEmpty()) return false
        if (MULTI_SENTENCE_BOUNDARY_REGEX.containsMatchIn(unwrapped)) return false
        if (NARRATIVE_PROSE_GUARD_REGEX.containsMatchIn(unwrapped)) return false

        if (SITE_CREDIT_TIER1_UNAMBIGUOUS_REGEX.containsMatchIn(unwrapped) ||
            SITE_CREDIT_TIER1_OWNERSHIP_REGEX.containsMatchIn(unwrapped)
        ) {
            return true
        }
        if (SITE_CREDIT_TIER1_TRANSLATION_REGEX.containsMatchIn(unwrapped)) {
            return isTailWindow || unwrapped.length <= MAX_BODY_TRANSLATION_CREDIT_LENGTH
        }
        return isTailWindow && SITE_CREDIT_TIER2_TAIL_REGEX.containsMatchIn(unwrapped)
    }

    fun matchesGroupCOrD(paragraph: String): Boolean {
        val candidate = stripLeadingInlineSeparator(paragraph)
        if (isDialogueParagraph(candidate)) return false
        val norm = normalizeForMatching(INLINE_QUOTED_SPEECH_REGEX.replace(candidate, " "))
        if (norm.isEmpty()) return false
        if (THANKS_KEYWORD_REGEX.containsMatchIn(norm) && WEB_NOVEL_DONATION_TERM_REGEX.containsMatchIn(norm)) {
            return true
        }
        return CAU_VOTE_REQUEST_REGEX.containsMatchIn(norm) ||
            OTHER_CLOSING_AUTHOR_REGEX.containsMatchIn(norm) ||
            CANH_UPDATE_CONTEXT_REGEX.containsMatchIn(norm)
    }

    private fun computeQuoteDepth(norm: String): IntArray {
        val depths = IntArray(norm.length)
        var pairedDepth = 0
        var inDouble = false
        var inSingle = false
        for (i in norm.indices) {
            depths[i] = pairedDepth + (if (inDouble) 1 else 0) + (if (inSingle) 1 else 0)
            when (norm[i]) {
                '“', '‘', '「', '『', '«' -> pairedDepth++
                '”', '’', '」', '』', '»' -> pairedDepth = (pairedDepth - 1).coerceAtLeast(0)
                '"' -> inDouble = !inDouble
                '\'' -> {
                    val isApostrophe =
                        i > 0 && i + 1 < norm.length && norm[i - 1].isLetter() && norm[i + 1].isLetter()
                    if (!isApostrophe) inSingle = !inSingle
                }
            }
        }
        return depths
    }

    /**
     * Finds the earliest safe raw UTF-16 cut index for an inline trailing `(PS: ...)`, `PS. ...`,
     * `( tấu chương xong )`, or site credit inside a single paragraph, strictly outside quotation marks.
     */
    fun findInlineTrailingCutOffset(
        paragraph: String,
        allowExplicitPs: Boolean,
        allowChapterEnd: Boolean,
        allowSiteCredit: Boolean,
        isTailWindow: Boolean,
    ): Int? {
        val indexed = buildIndexedNormalizedText(paragraph)
        val norm = indexed.text
        if (norm.length < 4) return null
        val quoteDepth = computeQuoteDepth(norm)
        var bestNormIdx: Int? = null

        fun recordCandidate(normIdx: Int) {
            if (normIdx <= 0 || normIdx >= norm.length) return
            if (quoteDepth[normIdx] != 0) return
            if (norm.substring(0, normIdx).isBlank()) return
            val currentBest = bestNormIdx
            if (currentBest == null || normIdx < currentBest) {
                bestNormIdx = normIdx
            }
        }

        if (allowExplicitPs) {
            INLINE_BRACKETED_PS_REGEX.findAll(norm).forEach { match ->
                val idx = match.groups[1]?.range?.first ?: return@forEach
                recordCandidate(idx)
            }
            INLINE_SENTENCE_PS_REGEX.findAll(norm).forEach { match ->
                val idx = match.groups[1]?.range?.first ?: return@forEach
                recordCandidate(idx)
            }
        }

        if (allowChapterEnd) {
            INLINE_BRACKET_START_REGEX.findAll(norm).forEach { match ->
                val idx = match.groups[1]?.range?.first ?: return@forEach
                if (idx > 0 && quoteDepth[idx] == 0 && CHAPTER_END_MARKER_REGEX.matches(norm.substring(idx).trim())) {
                    recordCandidate(idx)
                }
            }
        }

        if (allowSiteCredit) {
            val creditStarts = mutableListOf<Int>()
            INLINE_SENTENCE_CREDIT_START_REGEX.findAll(norm).forEach { match ->
                val idx = match.range.last + 1
                if (idx in 1 until norm.length) creditStarts.add(idx)
            }
            INLINE_BRACKET_START_REGEX.findAll(norm).forEach { match ->
                val idx = match.groups[1]?.range?.first ?: return@forEach
                creditStarts.add(idx)
            }
            for (candIdx in creditStarts) {
                if (candIdx <= 0 || candIdx >= indexed.normToRawStart.size || quoteDepth[candIdx] != 0) continue
                val rawSuffix = paragraph.substring(indexed.normToRawStart[candIdx])
                if (isSiteAttributionCreditParagraph(rawSuffix, isTailWindow = isTailWindow)) {
                    recordCandidate(candIdx)
                }
            }
        }

        val chosen = bestNormIdx ?: return null
        return indexed.normToRawStart.getOrNull(chosen)
    }
}
