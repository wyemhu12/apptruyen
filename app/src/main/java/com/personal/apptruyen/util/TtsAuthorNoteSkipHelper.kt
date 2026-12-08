package com.personal.apptruyen.util

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.json.JSONArray
import org.json.JSONObject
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
)

/**
 * Helper nhận diện và cắt bỏ lời tác giả / phần cảm ơn ở cuối chương chỉ dành cho luồng đọc TTS (Hướng 1 + Hướng 2).
 */
object TtsAuthorNoteSkipHelper {
    const val MIN_TAIL_PARAGRAPHS = 3
    const val MAX_TAIL_PARAGRAPHS = 12
    const val MAX_SKIP_LAST_PARAGRAPHS = 5
    const val MIN_CUSTOM_MARKER_LENGTH = 2
    private const val MAX_INTERMEDIATE_PARAGRAPH_LENGTH = 350
    private const val MIN_ANCHOR_KEY_LENGTH = 6

    private val WHITESPACE_AND_NBSP_REGEX = Regex("[\\s\\u00A0\\u2007\\u202F]+")
    private val ANCHOR_TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")
    private val RAW_PARAGRAPH_SPLIT_REGEX = Regex("\\r?\\n\\s*\\r?\\n")

    // Khớp chính xác tập ký tự lặp bị TextFormatHelper.SPECIAL_CHARS_NOISE_REGEX xóa
    private val RAW_NOISE_SEPARATOR_REGEX = Regex("^([*~^=+_%$#@&|/<>{\\[\\]\\\\])\\1{2,}$")
    private val STANDALONE_SEPARATOR_REGEX =
        Regex("^(?:[-–—―─*=~_+]{3,}|([*~^=+_%$#@&|/<>{\\[\\]\\\\])\\1{2,})$")
    private val INLINE_LEADING_SEPARATOR_REGEX = Regex("^(?:[-–—―─*=~_+]{3,})\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)

    private val LEADING_WRAPPERS_REGEX = Regex("^[\\s\"“‘'「『«(\\[（【\\-–—―*]+")
    private val INLINE_QUOTED_SPEECH_REGEX =
        Regex("(?:\"[^\"\\n]{1,300}\"|“[^”\\n]{1,300}”|‘[^’\\n]{1,300}’|「[^」\\n]{1,300}」|『[^』\\n]{1,300}』|«[^»\\n]{1,300}»)")
    private val DIALOGUE_OPEN_QUOTES = setOf('"', '“', '‘', '\'', '「', '『', '«')
    private val DIALOGUE_CLOSE_QUOTES = setOf('"', '”', '’', '\'', '」', '』', '»')
    private val DIALOGUE_DASHES = setOf('-', '–', '—', '―')

    // Dấu mốc kết thúc chương độc lập: ( tấu chương xong ), ( bản chương hoàn ), ( hết chương ), （本章完）...
    private val CHAPTER_END_MARKER_REGEX =
        Regex(
            "^[\\s(\\[（【「『«\\-–—―*~]*(?:tấu chương (?:xong|hoàn)|bản chương (?:xong|hoàn|kết thúc)|hoàn bản chương|" +
                "chương này (?:xong|hoàn|kết thúc)|(?:hết|xong|kết thúc) chương(?: này)?|本章完|本章结束|本章完结)[\\s.!?~)…\\]）】」』»\\-–—―*]*$",
        )

    // Nhóm A1: Tiền tố lời tác giả tường minh (bắt buộc có dấu phân cách hoặc ngoặc đóng)
    private val EXPLICIT_SHORT_PREFIX_REGEX =
        Regex("^(?:ps[1-5]?|p/s|p\\.s[1-5]?|ｐｓ[1-5１-５]?)\\s*[:：\\-–—.!~,，、;；…)\\]）】」』\\s]|^(?:ngoài lề|tái bút)\\s*[:：\\-–—.!~)\\]）】」』]")
    private val EXPLICIT_PHRASE_PREFIX_REGEX =
        Regex(
            "^(?:lời tác giả|tác giả nói|tác giả có lời(?: muốn nói)?|tác giả nhắn(?: nhủ)?|lời của tác giả|" +
                "đôi lời(?: của)? tác giả|tác giả đôi lời|tâm sự tác giả|tâm sự của tác giả)\\s*([:：\\-–—.!~)\\]）】」』])(.*)$",
        )

    // Nhóm A2: Tiền tố chú thích dịch giả / converter & tiểu kịch trường (yêu cầu isValidTailSuffixFrom)
    private val TRANSLATOR_OR_FOOTNOTE_PREFIX_REGEX =
        Regex(
            "^(?:t/n|tn|lời dịch giả|lời người dịch|lời converter|chú thích của tác giả|chú thích của dịch giả|" +
                "chú thích|tiểu kịch trường|kịch trường nhỏ|phiên ngoại nhỏ(?: cuối chương)?)\\s*(?:([:：\\-–—.!~)\\]）】」』])(.*)|$)",
        )

    // Nhóm C: Từ cảm ơn (gồm cả Hán-Việt convert: cảm tạ, bái tạ, đa tạ...) + thuật ngữ xuất bản mạng đặc thù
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

    // Nhóm D: Cụm từ xin phiếu / tương tác / than phiền điểm số Cà Chua (Fanqie) & Qidian
    private val CAU_VOTE_REQUEST_REGEX =
        Regex(
            "(?<!(?:yêu|thỉnh|khẩn|nhu|mưu|truy|khấu|cưỡng|kêu|khất|mong|cần|địa|toàn|cơ|hoàn|kiến) )" +
                "(?<![\\p{L}\\p{N}])cầu (?:nguyệt phiếu|vé tháng|phiếu đề cử|vé đề cử|đề cử|bỏ phiếu|" +
                "đặt mua|tự động đặt mua|tự đặt mua|full đặt mua|thủ đặt|đặt đọc|truy đọc|đặt theo dõi|" +
                "sưu tầm|phiếu đánh giá|phiếu|khen thưởng|đánh thưởng|donate|thúc canh|thôi cân|" +
                "hoa tươi phiếu đánh giá|hoa tươi|rải hoa|vạn thưởng|hảo bình|ngũ tinh hảo bình)(?![\\p{L}\\p{N}])",
        )
    private val OTHER_CLOSING_AUTHOR_REGEX =
        Regex(
            "(?<![\\p{L}\\p{N}])(?:xin nguyệt phiếu|xin vé tháng|xin phiếu đề cử|xin vé đề cử|xin đề cử|" +
                "xin một vé (?:nguyệt phiếu|vé tháng|phiếu đề cử|vé đề cử|đề cử|phiếu|ủng hộ)|" +
                "nhớ bấm theo dõi|nhớ đề cử|nhớ bình chọn(?: phiếu| cho truyện)?|gia canh|nợ canh|bù canh|trả nợ chương|" +
                "(?:hôm nay|ngày mai|mai) cập nhật (?:\\d+ )?(?:chương|canh)|" +
                "cho điểm hệ thống|cho điểm vấn đề|quyển sách này cho điểm|sách mới cho điểm|" +
                "cà chua sửa lại|đánh kém bình|ngũ tinh hảo bình|năm sao hảo bình|5 sao hảo bình|cho cái hảo bình|" +
                "dùng yêu phát điện|chúc mọi người đọc truyện vui vẻ|chúc các bạn đọc truyện vui vẻ|" +
                "cảm ơn mọi người đã đọc|cám ơn mọi người đã đọc|cảm ơn các bạn đã theo dõi|cám ơn các bạn đã theo dõi)(?![\\p{L}\\p{N}])",
        )
    private const val CANH_TOKEN =
        "(?:canh ?(?:[1-5]|một|hai|ba|bốn|tư|năm)|(?:một|hai|ba|bốn|năm) canh|đệ (?:nhất|nhị|tam|tứ|ngũ) canh)"
    private const val CANH_CTX =
        "(?:chương|cập nhật|lên sóng|nguyệt phiếu|vé tháng|phiếu đề cử|vé đề cử|đề cử|bỏ phiếu|" +
            "đặt mua|truy đọc|sưu tầm|khen thưởng|đánh thưởng|thúc canh|bù canh|nợ canh|gia canh|độc giả)"
    private val CANH_UPDATE_CONTEXT_REGEX =
        Regex("(?<![\\p{L}\\p{N}])(?:$CANH_TOKEN.{0,30}?$CANH_CTX|$CANH_CTX.{0,30}?$CANH_TOKEN)(?![\\p{L}\\p{N}])")

    fun computeTailScanStartIndex(totalParagraphs: Int): Int {
        if (totalParagraphs <= 1) return 1
        val tailWindow = ((totalParagraphs + 3) / 4).coerceIn(MIN_TAIL_PARAGRAPHS, MAX_TAIL_PARAGRAPHS)
        return (totalParagraphs - tailWindow).coerceAtLeast(1)
    }

    fun sanitizeCustomMarkers(markers: Iterable<String>): ImmutableList<String> =
        markers
            .map { it.trim() }
            .filter { it.length >= MIN_CUSTOM_MARKER_LENGTH }
            .distinctBy { normalizeWhitespaceAndCase(it) }
            .toImmutableList()

    fun normalizeForAnchor(text: String): String {
        val nfcLower = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        val joined = ANCHOR_TOKEN_REGEX.findAll(nfcLower).joinToString(" ") { it.value }
        return joined.take(40).trim()
    }

    private fun normalizeWhitespaceAndCase(text: String): String {
        val nfcLower = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        return nfcLower.replace(WHITESPACE_AND_NBSP_REGEX, " ").trim()
    }

    private fun stripLeadingInlineSeparator(text: String): String {
        val trimmed = text.trim()
        val match = INLINE_LEADING_SEPARATOR_REGEX.matchEntire(trimmed) ?: return trimmed
        return match.groupValues[1].trim()
    }

    fun isDialogueParagraph(paragraph: String): Boolean {
        val trimmed = Normalizer.normalize(paragraph, Normalizer.Form.NFC).trim()
        if (trimmed.isEmpty() || isExplicitAuthorPrefixParagraph(trimmed)) return false
        val firstChar = trimmed.first()
        if (firstChar in DIALOGUE_DASHES) return true
        return firstChar in DIALOGUE_OPEN_QUOTES && trimmed.last() in DIALOGUE_CLOSE_QUOTES
    }

    fun isChapterEndMarkerParagraph(paragraph: String): Boolean {
        val norm = normalizeWhitespaceAndCase(stripLeadingInlineSeparator(paragraph))
        return norm.isNotEmpty() && CHAPTER_END_MARKER_REGEX.matches(norm)
    }

    fun isExplicitAuthorPrefixParagraph(paragraph: String): Boolean {
        val norm = normalizeWhitespaceAndCase(stripLeadingInlineSeparator(paragraph))
        val unwrapped = norm.replace(LEADING_WRAPPERS_REGEX, "")
        if (unwrapped.isEmpty()) return false
        if (EXPLICIT_SHORT_PREFIX_REGEX.containsMatchIn(unwrapped)) return true
        val phraseMatch = EXPLICIT_PHRASE_PREFIX_REGEX.find(unwrapped) ?: return false
        val remainder = phraseMatch.groupValues[2].trimStart()
        return remainder.isEmpty() || remainder.first() !in DIALOGUE_OPEN_QUOTES
    }

    fun isTranslatorOrFootnoteParagraph(paragraph: String): Boolean {
        val norm = normalizeWhitespaceAndCase(stripLeadingInlineSeparator(paragraph))
        val unwrapped = norm.replace(LEADING_WRAPPERS_REGEX, "")
        val match = TRANSLATOR_OR_FOOTNOTE_PREFIX_REGEX.find(unwrapped) ?: return false
        val remainder = match.groupValues[2].trimStart()
        return remainder.isEmpty() || remainder.first() !in DIALOGUE_OPEN_QUOTES
    }

    fun isStandaloneSeparatorLine(paragraph: String): Boolean =
        STANDALONE_SEPARATOR_REGEX.matches(Normalizer.normalize(paragraph, Normalizer.Form.NFC).trim())

    private fun matchesGroupCOrD(paragraph: String): Boolean {
        val candidate = stripLeadingInlineSeparator(paragraph)
        if (isDialogueParagraph(candidate)) return false
        val norm = normalizeWhitespaceAndCase(INLINE_QUOTED_SPEECH_REGEX.replace(candidate, " "))
        if (norm.isEmpty()) return false
        if (THANKS_KEYWORD_REGEX.containsMatchIn(norm) && WEB_NOVEL_DONATION_TERM_REGEX.containsMatchIn(norm)) {
            return true
        }
        return CAU_VOTE_REQUEST_REGEX.containsMatchIn(norm) ||
            OTHER_CLOSING_AUTHOR_REGEX.containsMatchIn(norm) ||
            CANH_UPDATE_CONTEXT_REGEX.containsMatchIn(norm)
    }

    fun isAuthorNoteParagraph(paragraph: String): Boolean =
        isExplicitAuthorPrefixParagraph(paragraph) ||
            isTranslatorOrFootnoteParagraph(paragraph) ||
            isChapterEndMarkerParagraph(paragraph) ||
            matchesGroupCOrD(paragraph)

    fun matchesCustomMarkers(
        paragraph: String,
        customMarkers: List<String>,
    ): Boolean {
        val cleanMarkers = sanitizeCustomMarkers(customMarkers)
        if (cleanMarkers.isEmpty()) return false
        val normParagraph = normalizeWhitespaceAndCase(paragraph)
        return normParagraph.isNotEmpty() && cleanMarkers.any { normParagraph.contains(normalizeWhitespaceAndCase(it)) }
    }

    private fun isValidTailSuffixFrom(
        paragraphs: List<String>,
        startIndex: Int,
        activeCustomMarkers: List<String>,
    ): Boolean {
        var unmatchedCount = 0
        for (k in (startIndex + 1) until paragraphs.size) {
            val p = paragraphs[k]
            val isNoteOrSep =
                isAuthorNoteParagraph(p) || isStandaloneSeparatorLine(p) || matchesCustomMarkers(p, activeCustomMarkers)
            if (!isNoteOrSep) {
                unmatchedCount++
                if (unmatchedCount > 1 || p.trim().length > MAX_INTERMEDIATE_PARAGRAPH_LENGTH || isDialogueParagraph(p)) {
                    return false
                }
            }
        }
        return true
    }

    private fun isConfirmedAuthorNoteAt(
        paragraphs: List<String>,
        index: Int,
        globalSkipEnabled: Boolean,
        activeCustomMarkers: List<String>,
    ): Boolean {
        val p = paragraphs[index]
        if (matchesCustomMarkers(p, activeCustomMarkers)) return true
        if (!globalSkipEnabled) return false
        if (isExplicitAuthorPrefixParagraph(p)) return true
        if (isTranslatorOrFootnoteParagraph(p) || isChapterEndMarkerParagraph(p) || matchesGroupCOrD(p)) {
            return isValidTailSuffixFrom(paragraphs, index, activeCustomMarkers)
        }
        return false
    }

    fun filterTtsParagraphs(
        paragraphs: List<String>,
        globalSkipEnabled: Boolean = true,
        storyConfig: StoryTtsEndSkipConfig? = null,
        rawContent: String = "",
        autoFormatEnabled: Boolean = false,
        textReplacementTransform: ((String) -> String)? = null,
    ): List<String> {
        val total = paragraphs.size
        if (total <= 1) return paragraphs
        val activeCustomMarkers =
            if (storyConfig?.enabled == true) sanitizeCustomMarkers(storyConfig.customMarkers) else persistentListOf()
        val cutByMarkers =
            findMarkerCutIndex(paragraphs, globalSkipEnabled, activeCustomMarkers, rawContent, autoFormatEnabled, textReplacementTransform)
        val skipCount =
            if (storyConfig?.enabled == true) storyConfig.skipLastParagraphs.coerceIn(0, MAX_SKIP_LAST_PARAGRAPHS) else 0
        val cutByFixedCount = if (skipCount > 0) (total - skipCount).coerceAtLeast(1) else total
        val finalCutIndex = minOf(cutByMarkers, cutByFixedCount).coerceIn(1, total)
        return if (finalCutIndex == total) paragraphs else paragraphs.take(finalCutIndex)
    }

    private fun shouldCutAtSeparator(
        paragraphs: List<String>,
        sepIndex: Int,
        globalSkipEnabled: Boolean,
        activeCustomMarkers: List<String>,
    ): Boolean {
        val total = paragraphs.size
        if (sepIndex == total - 1) return true
        return ((sepIndex + 1)..minOf(sepIndex + 2, total - 1)).any { j ->
            val intermediateOk =
                j == sepIndex + 1 ||
                    (paragraphs[sepIndex + 1].trim().length <= MAX_INTERMEDIATE_PARAGRAPH_LENGTH && !isDialogueParagraph(paragraphs[sepIndex + 1]))
            intermediateOk &&
                isConfirmedAuthorNoteAt(paragraphs, j, globalSkipEnabled, activeCustomMarkers) &&
                isValidTailSuffixFrom(paragraphs, j, activeCustomMarkers)
        }
    }

    private fun findMarkerCutIndex(
        paragraphs: List<String>,
        globalSkipEnabled: Boolean,
        activeCustomMarkers: List<String>,
        rawContent: String,
        autoFormatEnabled: Boolean,
        textReplacementTransform: ((String) -> String)?,
    ): Int {
        val total = paragraphs.size
        if (!globalSkipEnabled && activeCustomMarkers.isEmpty()) return total
        val scanStartIndex = computeTailScanStartIndex(total)
        var cutByMarkers = total
        for (i in scanStartIndex until total) {
            val isNoteCut = isConfirmedAuthorNoteAt(paragraphs, i, globalSkipEnabled, activeCustomMarkers)
            val isSepCut =
                globalSkipEnabled &&
                    isStandaloneSeparatorLine(paragraphs[i]) &&
                    shouldCutAtSeparator(paragraphs, i, globalSkipEnabled, activeCustomMarkers)
            if (isNoteCut || isSepCut) {
                cutByMarkers = i
                break
            }
        }
        if (globalSkipEnabled && cutByMarkers in (scanStartIndex + 1) until total && isStandaloneSeparatorLine(paragraphs[cutByMarkers - 1])) {
            cutByMarkers -= 1
        }
        if (globalSkipEnabled && autoFormatEnabled && rawContent.isNotBlank()) {
            val rawAnchorCut = findRawSeparatorCutIndex(paragraphs, scanStartIndex, rawContent, activeCustomMarkers, textReplacementTransform)
            if (rawAnchorCut != null && rawAnchorCut < cutByMarkers) cutByMarkers = rawAnchorCut
        }
        return cutByMarkers
    }

    private fun findRawSeparatorCutIndex(
        paragraphs: List<String>,
        scanStartIndex: Int,
        rawContent: String,
        activeCustomMarkers: List<String>,
        textReplacementTransform: ((String) -> String)?,
    ): Int? {
        val rawParagraphs = rawContent.split(RAW_PARAGRAPH_SPLIT_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
        if (rawParagraphs.size <= 1) return null
        val rawScanStart = computeTailScanStartIndex(rawParagraphs.size)
        for (r in rawScanStart until rawParagraphs.size - 1) {
            val rawLine = Normalizer.normalize(rawParagraphs[r], Normalizer.Form.NFC).trim()
            if (!RAW_NOISE_SEPARATOR_REGEX.matches(rawLine)) continue
            val transformedPost = textReplacementTransform?.invoke(rawParagraphs[r + 1]) ?: rawParagraphs[r + 1]
            if (transformedPost.trim().length > MAX_INTERMEDIATE_PARAGRAPH_LENGTH || isDialogueParagraph(transformedPost)) continue
            val anchorKey = normalizeForAnchor(transformedPost)
            if (anchorKey.length < MIN_ANCHOR_KEY_LENGTH) continue
            val prefixToMatch = anchorKey.take(30)
            for (idx in scanStartIndex until paragraphs.size) {
                if (normalizeForAnchor(paragraphs[idx]).startsWith(prefixToMatch)) {
                    val hasValidSuffix =
                        (idx..minOf(idx + 1, paragraphs.lastIndex)).any { j ->
                            isConfirmedAuthorNoteAt(paragraphs, j, true, activeCustomMarkers) &&
                                isValidTailSuffixFrom(paragraphs, j, activeCustomMarkers)
                        }
                    if (hasValidSuffix) return idx
                }
            }
        }
        return null
    }

    fun filterChapterForTts(
        processedContent: String,
        splitParagraphs: List<String>,
        globalSkipEnabled: Boolean,
        storyConfig: StoryTtsEndSkipConfig?,
        rawContent: String = "",
        autoFormatEnabled: Boolean = false,
        textReplacementTransform: ((String) -> String)? = null,
    ): TtsFilteredChapterResult {
        if (splitParagraphs.isEmpty()) return TtsFilteredChapterResult(processedContent, splitParagraphs, 0)
        val filtered =
            filterTtsParagraphs(splitParagraphs, globalSkipEnabled, storyConfig, rawContent, autoFormatEnabled, textReplacementTransform)
        val skipped = (splitParagraphs.size - filtered.size).coerceAtLeast(0)
        val ttsContent = if (skipped == 0) processedContent else filtered.joinToString("\n\n")
        return TtsFilteredChapterResult(ttsContent, filtered, skipped)
    }

    fun parseAllStoryConfigs(json: String?): Map<String, StoryTtsEndSkipConfig> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            val root = JSONObject(json)
            val result = linkedMapOf<String, StoryTtsEndSkipConfig>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val storyId = keys.next().trim()
                if (storyId.isEmpty()) continue
                val obj = root.optJSONObject(storyId) ?: continue
                val markersArray = obj.optJSONArray("customMarkers")
                val rawMarkers = (0 until (markersArray?.length() ?: 0)).map { markersArray?.optString(it, "").orEmpty() }
                val config =
                    StoryTtsEndSkipConfig(
                        enabled = obj.optBoolean("enabled", false),
                        skipLastParagraphs = obj.optInt("skipLastParagraphs", 0),
                        customMarkers = sanitizeCustomMarkers(rawMarkers),
                    ).normalized()
                if (!config.isDefault) result[storyId] = config
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun serializeAllStoryConfigs(configs: Map<String, StoryTtsEndSkipConfig>): String {
        val root = JSONObject()
        for ((storyId, rawConfig) in configs) {
            val cleanId = storyId.trim()
            if (cleanId.isEmpty()) continue
            val normalized = rawConfig.normalized()
            if (normalized.isDefault) continue
            val itemObj =
                JSONObject()
                    .put("enabled", normalized.enabled)
                    .put("skipLastParagraphs", normalized.skipLastParagraphs)
                    .put("customMarkers", JSONArray(normalized.customMarkers))
            root.put(cleanId, itemObj)
        }
        return if (root.length() == 0) "" else root.toString()
    }

    fun getStoryConfig(
        json: String?,
        storyId: String,
    ): StoryTtsEndSkipConfig = parseAllStoryConfigs(json)[storyId] ?: StoryTtsEndSkipConfig()

    fun updateStoryConfigInJson(
        existingJson: String?,
        storyId: String,
        transform: (StoryTtsEndSkipConfig) -> StoryTtsEndSkipConfig,
    ): Pair<String, StoryTtsEndSkipConfig> {
        val mutableMap = parseAllStoryConfigs(existingJson).toMutableMap()
        val updated = transform(mutableMap[storyId] ?: StoryTtsEndSkipConfig()).normalized()
        if (updated.isDefault) mutableMap.remove(storyId) else mutableMap[storyId] = updated
        return serializeAllStoryConfigs(mutableMap) to updated
    }

    fun mergeStoryConfigsJson(
        existingJson: String?,
        backupJson: String?,
    ): String {
        val merged = parseAllStoryConfigs(existingJson).toMutableMap()
        for ((storyId, config) in parseAllStoryConfigs(backupJson)) {
            if (config.isDefault) merged.remove(storyId) else merged[storyId] = config
        }
        return serializeAllStoryConfigs(merged)
    }
}
