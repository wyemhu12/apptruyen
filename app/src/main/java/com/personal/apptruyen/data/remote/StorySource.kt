package com.personal.apptruyen.data.remote

import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.ChapterContentResult
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.data.model.Story

/**
 * Interface chung cho mọi nguồn scrape truyện.
 * Tất cả implementations chỉ trả về truyện đã hoàn thành, sắp xếp theo mới nhất.
 */
interface StorySource {
    val sourceId: String // e.g. "truyencom", "tangthuvien"
    val sourceName: String // e.g. "TruyenCom", "Tàng Thư Viện"
    val baseUrl: String // e.g. "https://truyencom.com"
    val legacyHosts: List<String> get() = emptyList()
    val handlesInternalRetries: Boolean get() = false

    /** Tìm truyện theo keyword, có thể lọc chỉ truyện đã hoàn thành */
    suspend fun search(
        keyword: String,
        completedOnly: Boolean = false,
    ): List<Story>

    /** Tìm truyện theo keyword kèm phân trang, lọc truyện nam và thể loại (mặc định ủy quyền về search 2 tham số ở trang 1) */
    suspend fun search(
        keyword: String,
        completedOnly: Boolean,
        page: Int,
        maleOnly: Boolean = true,
        genreSlug: String? = null,
    ): List<Story> = if (page <= 1) search(keyword, completedOnly) else emptyList()

    /** Lấy chi tiết truyện */
    suspend fun getStoryDetail(storyUrl: String): Story

    /** Lấy danh sách chương (trang đầu + totalPages) */
    suspend fun getFirstPageChapters(storyUrl: String): FirstPageResult

    /** Crawl các trang chương còn lại */
    suspend fun getRemainingChapters(
        storyUrl: String,
        totalPages: Int,
        onBatchReady: suspend (List<Chapter>) -> Unit,
    )

    /** Lấy toàn bộ danh sách chương */
    suspend fun getChapterList(storyUrl: String): List<Chapter>

    /** Lấy nội dung chương */
    suspend fun getChapterContent(chapterUrl: String): String

    /**
     * Lấy nội dung chương kèm title thực (nếu có).
     * Default: gọi getChapterContent() và wrap kết quả, title = null.
     * Override cho nguồn không có title trong danh sách chương (ví dụ TTV).
     */
    suspend fun getChapterContentWithTitle(chapterUrl: String): ChapterContentResult = ChapterContentResult(content = getChapterContent(chapterUrl))

    /** Truyện hoàn thành mới nhất (phân trang) */
    suspend fun getCompletedStories(
        page: Int = 1,
        maleOnly: Boolean,
    ): List<Story>

    /** Truyện theo thể loại (phân trang). completedOnly=true chỉ lấy truyện hoàn thành. */
    suspend fun getStoriesByGenre(
        genreSlug: String,
        page: Int = 1,
        minChapters: Int = 0,
        completedOnly: Boolean = true,
        maleOnly: Boolean,
    ): List<Story>

    /** Danh sách thể loại */
    suspend fun getGenreList(): List<Genre>

    /** Kết quả trang đầu chapter với tổng số trang */
    data class FirstPageResult(
        val chapters: List<Chapter>,
        val totalPages: Int,
    )
}

/**
 * Extension function để so khớp URL với nguồn truyện (hỗ trợ cả baseUrl và legacyHosts).
 * So khớp host chuẩn xác qua java.net.URI loại bỏ cổng, hỗ trợ cả subdomain.
 */
fun StorySource.matchesUrl(url: String): Boolean {
    val host =
        runCatching {
            java.net.URI(url).host
                ?: url.substringAfter("://").substringBefore("/").substringBefore(":")
        }.getOrDefault("").lowercase().substringBefore(":")

    val baseHost =
        baseUrl
            .substringAfter("://")
            .substringBefore("/")
            .lowercase()
            .substringBefore(":")
    if (host == baseHost || host.endsWith(".$baseHost")) return true

    return legacyHosts.any { legacy ->
        val legHost =
            legacy
                .substringAfter("://")
                .substringBefore("/")
                .lowercase()
                .substringBefore(":")
        host == legHost || host.endsWith(".$legHost")
    }
}
