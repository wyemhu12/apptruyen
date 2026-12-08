package com.personal.apptruyen.util

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.json.JSONArray
import org.json.JSONObject

/**
 * Helper nhận diện và cắt bỏ lời tác giả / phần cảm ơn cuối chương và chữ ký nhúng/dịch
 * chỉ dành cho luồng đọc TTS (Hướng 1 + Hướng 2), giữ nguyên 100% văn bản hiển thị trên ReaderScreen.
 */
object TtsAuthorNoteSkipHelper {
    const val MIN_TAIL_PARAGRAPHS = 3
    const val MAX_TAIL_PARAGRAPHS = 15
    const val MAX_SKIP_LAST_PARAGRAPHS = 5
    const val MIN_CUSTOM_MARKER_LENGTH = 2
    private const val MAX_INTERMEDIATE_PARAGRAPH_LENGTH = 350
    private const val MIN_ANCHOR_KEY_LENGTH = 6

    private val RAW_PARAGRAPH_SPLIT_REGEX = Regex("\\r?\\n\\s*\\r?\\n")

    private data class TailCutDecision(
        val cutIndex: Int,
        val trimmedParagraphIndex: Int? = null,
        val trimmedParagraphText: String? = null,
        val isPartialParagraphTrim: Boolean = false,
    )

    private sealed interface ParagraphTailAction {
        data object None : ParagraphTailAction

        data object FullCut : ParagraphTailAction

        data class PartialTrim(
            val trimmedText: String,
        ) : ParagraphTailAction
    }

    fun computeTailScanStartIndex(totalParagraphs: Int): Int {
        if (totalParagraphs <= 1) return 1
        val tailWindow = ((totalParagraphs + 3) / 4).coerceIn(MIN_TAIL_PARAGRAPHS, MAX_TAIL_PARAGRAPHS)
        return (totalParagraphs - tailWindow).coerceAtLeast(1)
    }

    fun sanitizeCustomMarkers(markers: Iterable<String>): ImmutableList<String> =
        markers
            .map { it.trim() }
            .filter { it.length >= MIN_CUSTOM_MARKER_LENGTH }
            .distinctBy { TtsAuthorNotePatterns.normalizeForMatching(it) }
            .toImmutableList()

    fun normalizeForAnchor(text: String): String = TtsAuthorNotePatterns.normalizeForAnchor(text)

    fun isDialogueParagraph(paragraph: String): Boolean = TtsAuthorNotePatterns.isDialogueParagraph(paragraph)

    fun isChapterEndMarkerParagraph(paragraph: String): Boolean = TtsAuthorNotePatterns.isChapterEndMarkerParagraph(paragraph)

    fun isExplicitAuthorPrefixParagraph(paragraph: String): Boolean = TtsAuthorNotePatterns.isExplicitAuthorPrefixParagraph(paragraph)

    fun isTranslatorOrFootnoteParagraph(paragraph: String): Boolean = TtsAuthorNotePatterns.isTranslatorOrFootnoteParagraph(paragraph)

    fun isSiteAttributionCreditParagraph(
        paragraph: String,
        isTailWindow: Boolean = true,
    ): Boolean = TtsAuthorNotePatterns.isSiteAttributionCreditParagraph(paragraph, isTailWindow)

    fun isStandaloneSeparatorLine(paragraph: String): Boolean = TtsAuthorNotePatterns.isStandaloneSeparatorLine(paragraph)

    fun isAuthorNoteParagraph(paragraph: String): Boolean =
        isExplicitAuthorPrefixParagraph(paragraph) ||
            isTranslatorOrFootnoteParagraph(paragraph) ||
            isChapterEndMarkerParagraph(paragraph) ||
            isSiteAttributionCreditParagraph(paragraph, isTailWindow = true) ||
            TtsAuthorNotePatterns.matchesGroupCOrD(paragraph)

    fun matchesCustomMarkers(
        paragraph: String,
        customMarkers: List<String>,
    ): Boolean {
        val cleanMarkers = sanitizeCustomMarkers(customMarkers)
        if (cleanMarkers.isEmpty()) return false
        val normParagraph = TtsAuthorNotePatterns.normalizeForMatching(paragraph)
        return normParagraph.isNotEmpty() &&
            cleanMarkers.any { normParagraph.contains(TtsAuthorNotePatterns.normalizeForMatching(it)) }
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

    private fun isConfirmedNoteText(
        text: String,
        paragraphs: List<String>,
        paragraphIndex: Int,
        globalSkipEnabled: Boolean,
        activeCustomMarkers: List<String>,
    ): Boolean {
        if (matchesCustomMarkers(text, activeCustomMarkers)) return true
        if (!globalSkipEnabled) return false
        if (isExplicitAuthorPrefixParagraph(text)) return true
        val needsSuffixValidation =
            isTranslatorOrFootnoteParagraph(text) ||
                isChapterEndMarkerParagraph(text) ||
                isSiteAttributionCreditParagraph(text, isTailWindow = true) ||
                TtsAuthorNotePatterns.matchesGroupCOrD(text)
        return needsSuffixValidation && isValidTailSuffixFrom(paragraphs, paragraphIndex, activeCustomMarkers)
    }

    private fun resolveParagraphTailAction(
        paragraphs: List<String>,
        index: Int,
        globalSkipEnabled: Boolean,
        activeCustomMarkers: List<String>,
    ): ParagraphTailAction {
        val p = paragraphs[index]
        if (p.contains('\n')) {
            val lines = p.split('\n')
            val cutLineIdx =
                lines.indexOfFirst { line ->
                    line.isNotBlank() && isConfirmedNoteText(line, paragraphs, index, globalSkipEnabled, activeCustomMarkers)
                }
            if (cutLineIdx >= 0) {
                val kept = lines.take(cutLineIdx).filter { it.isNotBlank() }
                return if (kept.none { TtsAuthorNotePatterns.normalizeForMatching(it).isNotEmpty() }) {
                    ParagraphTailAction.FullCut
                } else {
                    ParagraphTailAction.PartialTrim(kept.joinToString("\n"))
                }
            }
        }
        val validSuffix = globalSkipEnabled && isValidTailSuffixFrom(paragraphs, index, activeCustomMarkers)
        val isHeadFullNote =
            matchesCustomMarkers(p, activeCustomMarkers) ||
                (globalSkipEnabled && isExplicitAuthorPrefixParagraph(p)) ||
                (
                    validSuffix &&
                        (
                            isTranslatorOrFootnoteParagraph(p) ||
                                isChapterEndMarkerParagraph(p) ||
                                isSiteAttributionCreditParagraph(p, isTailWindow = true)
                        )
                )
        if (isHeadFullNote) return ParagraphTailAction.FullCut
        if (validSuffix) {
            val rawOffset = TtsAuthorNotePatterns.findInlineTrailingCutOffset(p, true, true, true, isTailWindow = true)
            if (rawOffset != null) {
                val prefix = p.substring(0, rawOffset).trimEnd()
                return if (TtsAuthorNotePatterns.normalizeForMatching(prefix).isEmpty()) {
                    ParagraphTailAction.FullCut
                } else {
                    ParagraphTailAction.PartialTrim(prefix)
                }
            }
            if (TtsAuthorNotePatterns.matchesGroupCOrD(p)) return ParagraphTailAction.FullCut
        }
        return ParagraphTailAction.None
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
                resolveParagraphTailAction(paragraphs, j, globalSkipEnabled, activeCustomMarkers) is ParagraphTailAction.FullCut &&
                isValidTailSuffixFrom(paragraphs, j, activeCustomMarkers)
        }
    }

    private fun findTailCutDecision(
        paragraphs: List<String>,
        globalSkipEnabled: Boolean,
        activeCustomMarkers: List<String>,
        rawContent: String,
        autoFormatEnabled: Boolean,
        textReplacementTransform: ((String) -> String)?,
    ): TailCutDecision {
        val total = paragraphs.size
        if (!globalSkipEnabled && activeCustomMarkers.isEmpty()) return TailCutDecision(total)
        val scanStartIndex = computeTailScanStartIndex(total)
        var decision = TailCutDecision(total)

        for (i in scanStartIndex until total) {
            if (globalSkipEnabled &&
                isStandaloneSeparatorLine(paragraphs[i]) &&
                shouldCutAtSeparator(paragraphs, i, globalSkipEnabled, activeCustomMarkers)
            ) {
                decision = TailCutDecision(cutIndex = i)
                break
            }
            when (val action = resolveParagraphTailAction(paragraphs, i, globalSkipEnabled, activeCustomMarkers)) {
                ParagraphTailAction.FullCut -> {
                    decision = TailCutDecision(cutIndex = i)
                    break
                }
                is ParagraphTailAction.PartialTrim -> {
                    decision = TailCutDecision(i + 1, i, action.trimmedText, isPartialParagraphTrim = true)
                    break
                }
                ParagraphTailAction.None -> Unit
            }
        }

        if (!decision.isPartialParagraphTrim &&
            globalSkipEnabled &&
            decision.cutIndex in (scanStartIndex + 1) until total &&
            isStandaloneSeparatorLine(paragraphs[decision.cutIndex - 1])
        ) {
            decision = TailCutDecision(cutIndex = decision.cutIndex - 1)
        }
        if (globalSkipEnabled && autoFormatEnabled && rawContent.isNotBlank()) {
            val rawAnchorCut = findRawSeparatorCutIndex(paragraphs, scanStartIndex, rawContent, activeCustomMarkers, textReplacementTransform)
            if (rawAnchorCut != null && rawAnchorCut < decision.cutIndex) decision = TailCutDecision(cutIndex = rawAnchorCut)
        }
        return decision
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
            if (!TtsAuthorNotePatterns.isRawNoiseSeparatorLine(rawParagraphs[r])) continue
            val transformedPost = textReplacementTransform?.invoke(rawParagraphs[r + 1]) ?: rawParagraphs[r + 1]
            if (transformedPost.trim().length > MAX_INTERMEDIATE_PARAGRAPH_LENGTH || isDialogueParagraph(transformedPost)) continue
            val anchorKey = normalizeForAnchor(transformedPost)
            if (anchorKey.length < MIN_ANCHOR_KEY_LENGTH) continue
            val prefixToMatch = anchorKey.take(30)
            for (idx in scanStartIndex until paragraphs.size) {
                if (normalizeForAnchor(paragraphs[idx]).startsWith(prefixToMatch)) {
                    val hasValidSuffix =
                        (idx..minOf(idx + 1, paragraphs.lastIndex)).any { j ->
                            resolveParagraphTailAction(paragraphs, j, true, activeCustomMarkers) is ParagraphTailAction.FullCut &&
                                isValidTailSuffixFrom(paragraphs, j, activeCustomMarkers)
                        }
                    if (hasValidSuffix) return idx
                }
            }
        }
        return null
    }

    fun filterTtsParagraphs(
        paragraphs: List<String>,
        globalSkipEnabled: Boolean = true,
        storyConfig: StoryTtsEndSkipConfig? = null,
        rawContent: String = "",
        autoFormatEnabled: Boolean = false,
        textReplacementTransform: ((String) -> String)? = null,
    ): List<String> =
        filterChapterForTts(
            paragraphs.joinToString("\n\n"),
            paragraphs,
            globalSkipEnabled,
            storyConfig,
            rawContent,
            autoFormatEnabled,
            textReplacementTransform,
        ).ttsParagraphs

    fun filterChapterForTts(
        processedContent: String,
        splitParagraphs: List<String>,
        globalSkipEnabled: Boolean,
        storyConfig: StoryTtsEndSkipConfig?,
        rawContent: String = "",
        autoFormatEnabled: Boolean = false,
        textReplacementTransform: ((String) -> String)? = null,
    ): TtsFilteredChapterResult {
        val total = splitParagraphs.size
        if (total <= 1) return TtsFilteredChapterResult(processedContent, splitParagraphs, 0)

        val activeCustomMarkers = if (storyConfig?.enabled == true) sanitizeCustomMarkers(storyConfig.customMarkers) else persistentListOf()
        val tailDecision =
            findTailCutDecision(splitParagraphs, globalSkipEnabled, activeCustomMarkers, rawContent, autoFormatEnabled, textReplacementTransform)
        val skipCount = if (storyConfig?.enabled == true) storyConfig.skipLastParagraphs.coerceIn(0, MAX_SKIP_LAST_PARAGRAPHS) else 0
        val cutByFixedCount = if (skipCount > 0) (total - skipCount).coerceAtLeast(1) else total
        val finalCutIndex = minOf(tailDecision.cutIndex, cutByFixedCount).coerceIn(1, total)

        val mutableParagraphs = splitParagraphs.take(finalCutIndex).toMutableList()
        val trimmedIndices = mutableSetOf<Int>()
        var contentModified = finalCutIndex < total

        val tailTrimIdx = tailDecision.trimmedParagraphIndex
        val tailTrimText = tailDecision.trimmedParagraphText
        if (tailDecision.isPartialParagraphTrim && tailTrimIdx != null && tailTrimText != null && tailTrimIdx in mutableParagraphs.indices) {
            mutableParagraphs[tailTrimIdx] = tailTrimText
            trimmedIndices.add(tailTrimIdx)
            contentModified = true
        }

        val skippedInlineIndices = linkedSetOf<Int>()
        if (globalSkipEnabled) {
            for (i in mutableParagraphs.indices) {
                val p = mutableParagraphs[i]
                if (p.contains('\n')) {
                    val lines = p.split('\n')
                    if (lines.any { it.isNotBlank() && isSiteAttributionCreditParagraph(it, isTailWindow = false) }) {
                        val keptLines = lines.filterNot { it.isBlank() || isSiteAttributionCreditParagraph(it, isTailWindow = false) }
                        if (keptLines.none { TtsAuthorNotePatterns.normalizeForMatching(it).isNotEmpty() }) {
                            skippedInlineIndices.add(i)
                        } else {
                            mutableParagraphs[i] = keptLines.joinToString("\n")
                            trimmedIndices.add(i)
                            contentModified = true
                        }
                    }
                } else if (isSiteAttributionCreditParagraph(p, isTailWindow = false)) {
                    skippedInlineIndices.add(i)
                } else {
                    val rawOffset = TtsAuthorNotePatterns.findInlineTrailingCutOffset(p, false, false, true, isTailWindow = false)
                    if (rawOffset != null) {
                        val prefix = p.substring(0, rawOffset).trimEnd()
                        if (TtsAuthorNotePatterns.normalizeForMatching(prefix).isEmpty()) {
                            skippedInlineIndices.add(i)
                        } else {
                            mutableParagraphs[i] = prefix
                            trimmedIndices.add(i)
                            contentModified = true
                        }
                    }
                }
            }
        }

        while (mutableParagraphs.size > 1 && mutableParagraphs.lastIndex in skippedInlineIndices) {
            val lastIdx = mutableParagraphs.lastIndex
            skippedInlineIndices.remove(lastIdx)
            trimmedIndices.remove(lastIdx)
            mutableParagraphs.removeAt(lastIdx)
            contentModified = true
        }
        if (skippedInlineIndices.size >= mutableParagraphs.size) skippedInlineIndices.clear()

        val tailDroppedCount = (total - mutableParagraphs.size).coerceAtLeast(0)
        val effectiveTrimmedCount = trimmedIndices.count { it < mutableParagraphs.size && it !in skippedInlineIndices }
        val totalSkippedCount = tailDroppedCount + skippedInlineIndices.size + effectiveTrimmedCount
        val ttsContent =
            if (!contentModified && skippedInlineIndices.isEmpty() && tailDroppedCount == 0) {
                processedContent
            } else {
                mutableParagraphs.joinToString("\n\n")
            }
        return TtsFilteredChapterResult(ttsContent, mutableParagraphs, totalSkippedCount, skippedInlineIndices.toSet())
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
