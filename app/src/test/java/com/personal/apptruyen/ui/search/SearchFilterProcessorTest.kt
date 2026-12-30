package com.personal.apptruyen.ui.search

import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.data.model.Story
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.text.Normalizer

class SearchFilterProcessorTest {
    private val sampleGenre = Genre(name = "Tiên hiệp", slug = "tien-hiep")

    private fun story(
        id: String,
        sourceId: String = SourceIds.SSTRUYEN,
        genres: List<String> = emptyList(),
        totalChapters: Int = 500,
        status: String = "Hoàn thành",
    ) = Story(
        id = id,
        slug = id,
        title = "Truyện $id",
        author = "Tác giả",
        description = "",
        coverImageUrl = "",
        url = "https://example.com/$id",
        sourceId = sourceId,
        genres = genres,
        totalChapters = totalChapters,
        status = status,
    )

    @Test
    fun `hasAnyNonDefaultFilter treats default flags as inactive and respects activeSource for maleOnly`() {
        assertFalse(
            SearchFilterProcessor.hasAnyNonDefaultFilter(
                genre = null,
                chapterFilter = ChapterCountFilter.NONE,
                completedOnly = true,
                maleOnly = true,
                activeSource = SourceIds.WIKIDICH,
            ),
        )
        assertFalse(
            SearchFilterProcessor.hasAnyNonDefaultFilter(
                genre = null,
                chapterFilter = ChapterCountFilter.NONE,
                completedOnly = true,
                maleOnly = false,
                activeSource = SourceIds.SSTRUYEN,
            ),
        )
        assertTrue(
            SearchFilterProcessor.hasAnyNonDefaultFilter(
                genre = null,
                chapterFilter = ChapterCountFilter.NONE,
                completedOnly = true,
                maleOnly = false,
                activeSource = SourceIds.WIKIDICH,
            ),
        )
        assertTrue(
            SearchFilterProcessor.hasAnyNonDefaultFilter(
                genre = sampleGenre,
                chapterFilter = ChapterCountFilter.NONE,
                completedOnly = true,
                maleOnly = true,
                activeSource = SourceIds.SSTRUYEN,
            ),
        )
        assertTrue(
            SearchFilterProcessor.hasAnyNonDefaultFilter(
                genre = null,
                chapterFilter = ChapterCountFilter.OVER_300,
                completedOnly = true,
                maleOnly = true,
                activeSource = SourceIds.SSTRUYEN,
            ),
        )
        assertTrue(
            SearchFilterProcessor.hasAnyNonDefaultFilter(
                genre = null,
                chapterFilter = ChapterCountFilter.NONE,
                completedOnly = false,
                maleOnly = true,
                activeSource = SourceIds.SSTRUYEN,
            ),
        )
    }

    @Test
    fun `applyLocalFilters filters by genre, chapter count, completed status, and Wikidich NFC maleOnly`() {
        val nfdFemaleTag = Normalizer.normalize("Ngôn tình", Normalizer.Form.NFD)
        val input =
            listOf(
                story(id = "ok", genres = listOf("Tiên hiệp"), totalChapters = 400, status = "Hoàn thành"),
                story(id = "unknown-status-and-chapters", genres = emptyList(), totalChapters = 0, status = ""),
                story(id = "wrong-genre", genres = listOf("Đô thị"), totalChapters = 600, status = "Full"),
                story(id = "too-short", genres = listOf("Tiên hiệp"), totalChapters = 150, status = "Full"),
                story(id = "ongoing", genres = listOf("Tiên hiệp"), totalChapters = 500, status = "Đang ra"),
                story(
                    id = "wiki-female-nfd",
                    sourceId = SourceIds.WIKIDICH,
                    genres = listOf(nfdFemaleTag),
                    totalChapters = 500,
                    status = "Hoàn thành",
                ),
                story(
                    id = "wiki-male",
                    sourceId = SourceIds.WIKIDICH,
                    genres = listOf("Huyền huyễn"),
                    totalChapters = 500,
                    status = "Hoàn thành",
                ),
            )

        val filtered =
            SearchFilterProcessor.applyLocalFilters(
                stories = input,
                genre = sampleGenre,
                chapterFilter = ChapterCountFilter.OVER_300,
                completedOnly = true,
                maleOnly = true,
            )

        assertEquals(listOf("ok", "unknown-status-and-chapters", "wiki-male"), filtered.map { it.id })
    }

    @Test
    fun `deduplicateStories uses compound sourceId and id key preserving first occurrence`() {
        val firstSs = story(id = "1", sourceId = SourceIds.SSTRUYEN, totalChapters = 100)
        val dupSs = story(id = "1", sourceId = SourceIds.SSTRUYEN, totalChapters = 999)
        val sameIdWiki = story(id = "1", sourceId = SourceIds.WIKIDICH, totalChapters = 250)

        val deduped = SearchFilterProcessor.deduplicateStories(listOf(firstSs, dupSs, sameIdWiki))

        assertEquals(listOf(firstSs, sameIdWiki), deduped)
    }
}
