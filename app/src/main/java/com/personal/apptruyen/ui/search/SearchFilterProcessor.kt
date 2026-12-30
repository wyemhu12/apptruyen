package com.personal.apptruyen.ui.search

import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.data.model.Story
import java.text.Normalizer

enum class ChapterCountFilter(
    val label: String,
    val minChapters: Int,
) {
    NONE("Tất cả", 0),
    OVER_200("200+", 200),
    OVER_300("300+", 300),
    OVER_500("500+", 500),
    OVER_900("900+", 900),
}

/**
 * Pure filtering, active-filter evaluation, and compound-key deduplication helpers for Search.
 */
internal object SearchFilterProcessor {
    private val NON_MALE_WIKIDICH_GENDERS =
        setOf(
            "ngôn tình",
            "đam mỹ",
            "bách hợp",
            "nữ tần",
            "nữ tôn",
            "không cp",
            "đa nguyên",
        )

    fun hasAnyNonDefaultFilter(
        genre: Genre?,
        chapterFilter: ChapterCountFilter,
        completedOnly: Boolean,
        maleOnly: Boolean,
        activeSource: String,
    ): Boolean =
        genre != null ||
            chapterFilter != ChapterCountFilter.NONE ||
            !completedOnly ||
            (activeSource == SourceIds.WIKIDICH && !maleOnly)

    /**
     * Apply genre + chapter count + Wikidich maleOnly filters on a list of stories (client-side).
     */
    fun applyLocalFilters(
        stories: List<Story>,
        genre: Genre?,
        chapterFilter: ChapterCountFilter,
        completedOnly: Boolean,
        maleOnly: Boolean,
    ): List<Story> {
        val minChapters = chapterFilter.minChapters
        return stories.filter { story ->
            val matchesGenre =
                genre == null ||
                    story.genres.isEmpty() ||
                    story.sourceId == SourceIds.WIKIDICH ||
                    story.genres.any {
                        it.trim().equals(genre.name.trim(), ignoreCase = true)
                    }
            val matchesChapters = minChapters == 0 || story.totalChapters == 0 || story.totalChapters >= minChapters
            // Lọc completedOnly: cho qua truyện Full hoặc truyện chưa biết status
            val matchesStatus =
                !completedOnly ||
                    story.status.isBlank() ||
                    story.status.contains("Hoàn thành", ignoreCase = true) ||
                    story.status.contains("Full", ignoreCase = true)
            val matchesMale =
                !maleOnly ||
                    story.sourceId != SourceIds.WIKIDICH ||
                    story.genres.none { g ->
                        Normalizer
                            .normalize(g.trim(), Normalizer.Form.NFC)
                            .lowercase() in NON_MALE_WIKIDICH_GENDERS
                    }
            matchesGenre && matchesChapters && matchesStatus && matchesMale
        }
    }

    /** Dedup stories by compound key (sourceId:id) to prevent LazyColumn duplicate key crash. */
    fun deduplicateStories(stories: List<Story>): List<Story> {
        val seen = mutableSetOf<String>()
        return stories.filter { story ->
            val compoundKey = "${story.sourceId}:${story.id}"
            seen.add(compoundKey)
        }
    }
}
