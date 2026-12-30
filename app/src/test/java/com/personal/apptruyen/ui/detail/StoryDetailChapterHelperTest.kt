package com.personal.apptruyen.ui.detail

import com.personal.apptruyen.data.model.Chapter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StoryDetailChapterHelperTest {
    private fun chapter(
        number: Int,
        title: String = "Chương $number",
        url: String = "https://sstruyen.pics/truyen/test/chuong-$number",
    ) = Chapter(
        storyId = "test",
        chapterNumber = number,
        title = title,
        url = url,
    )

    @Test
    fun `filterAndSortChapters handles ascending, descending, limit, and canLoadMore boundary`() {
        val chapters = listOf(chapter(3), chapter(1), chapter(4), chapter(2))

        val (ascPaged, ascCanLoadMore) =
            StoryDetailChapterHelper.filterAndSortChapters(
                allChapters = chapters,
                query = "",
                isDescending = false,
                limit = 2,
            )
        assertEquals(listOf(1, 2), ascPaged.map { it.chapterNumber })
        assertTrue(ascCanLoadMore)

        val (descAll, descCanLoadMore) =
            StoryDetailChapterHelper.filterAndSortChapters(
                allChapters = chapters,
                query = "",
                isDescending = true,
                limit = 4,
            )
        assertEquals(listOf(4, 3, 2, 1), descAll.map { it.chapterNumber })
        assertFalse(descCanLoadMore)
    }

    @Test
    fun `filterAndSortChapters matches exact number, chuong prefix, and title substring`() {
        val chapters =
            listOf(
                chapter(1, "Khởi đầu"),
                chapter(12, "Đại chiến"),
                chapter(120, "Tân thế giới"),
            )

        val (byExactNum, _) = StoryDetailChapterHelper.filterAndSortChapters(chapters, "12", false, 10)
        assertEquals(listOf(12, 120), byExactNum.map { it.chapterNumber })

        val (byPrefix, _) = StoryDetailChapterHelper.filterAndSortChapters(chapters, "Chương 120", false, 10)
        assertEquals(listOf(120), byPrefix.map { it.chapterNumber })

        val (byTitle, _) = StoryDetailChapterHelper.filterAndSortChapters(chapters, "chiến", false, 10)
        assertEquals(listOf(12), byTitle.map { it.chapterNumber })
    }

    @Test
    fun `resolveChapterUrlForReading prefers exact match, then regex substitution with hash suffix, then fallbacks`() {
        val chapters =
            listOf(
                chapter(1, url = "https://wikicv.org/truyen/test/chuong-1-AbC_123!"),
                chapter(2, url = "https://wikicv.org/truyen/test/chuong-2-ExactHash"),
            )

        assertEquals(
            "https://wikicv.org/truyen/test/chuong-2-ExactHash",
            StoryDetailChapterHelper.resolveChapterUrlForReading(
                chapters = chapters,
                storyUrl = "https://wikicv.org/truyen/test",
                fallbackRouteUrl = "https://wikicv.org/fallback",
                chapterNumber = 2,
            ),
        )
        assertEquals(
            "https://wikicv.org/truyen/test/chuong-5",
            StoryDetailChapterHelper.resolveChapterUrlForReading(
                chapters = chapters,
                storyUrl = "https://wikicv.org/truyen/test",
                fallbackRouteUrl = "https://wikicv.org/fallback",
                chapterNumber = 5,
            ),
        )
        assertEquals(
            "https://sstruyen.pics/truyen/story",
            StoryDetailChapterHelper.resolveChapterUrlForReading(
                chapters = listOf(chapter(1, url = "https://sstruyen.pics/truyen/no-pattern")),
                storyUrl = "https://sstruyen.pics/truyen/story",
                fallbackRouteUrl = "https://sstruyen.pics/fallback",
                chapterNumber = 3,
            ),
        )
        assertEquals(
            "https://sstruyen.pics/fallback",
            StoryDetailChapterHelper.resolveChapterUrlForReading(
                chapters = emptyList(),
                storyUrl = "",
                fallbackRouteUrl = "https://sstruyen.pics/fallback",
                chapterNumber = 1,
            ),
        )
    }
}
