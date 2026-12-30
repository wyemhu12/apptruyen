package com.personal.apptruyen.ui.detail

import com.personal.apptruyen.data.model.Chapter
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * Pure chapter filtering, sorting, pagination, and URL fallback resolution helpers for StoryDetail.
 */
internal object StoryDetailChapterHelper {
    private val CHAPTER_URL_REGEX = Regex("/chuong-\\d+(-[A-Za-z0-9_!-]+)?")

    fun filterAndSortChapters(
        allChapters: List<Chapter>,
        query: String,
        isDescending: Boolean,
        limit: Int,
    ): Pair<ImmutableList<Chapter>, Boolean> {
        val filtered =
            if (query.isBlank()) {
                allChapters
            } else {
                val normalized = query.trim().lowercase()
                allChapters.filter { chapter ->
                    chapter.title.lowercase().contains(normalized) ||
                        chapter.chapterNumber.toString() == normalized ||
                        "chương ${chapter.chapterNumber}".contains(normalized)
                }
            }
        val sorted =
            if (isDescending) {
                filtered.sortedByDescending { it.chapterNumber }
            } else {
                filtered.sortedBy { it.chapterNumber }
            }
        val paged = sorted.take(limit).toImmutableList()
        val canLoadMore = paged.size < sorted.size
        return Pair(paged, canLoadMore)
    }

    fun resolveChapterUrlForReading(
        chapters: List<Chapter>,
        storyUrl: String?,
        fallbackRouteUrl: String,
        chapterNumber: Int,
    ): String {
        val exact = chapters.find { it.chapterNumber == chapterNumber }?.url
        if (!exact.isNullOrBlank()) return exact

        val sampleUrl =
            chapters
                .firstOrNull()
                ?.url
                .orEmpty()
        if (sampleUrl.isNotBlank() && CHAPTER_URL_REGEX.containsMatchIn(sampleUrl)) {
            return sampleUrl.replace(CHAPTER_URL_REGEX, "/chuong-$chapterNumber")
        }
        return storyUrl?.takeIf { it.isNotBlank() } ?: fallbackRouteUrl
    }
}
