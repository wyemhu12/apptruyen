package com.personal.apptruyen.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.personal.apptruyen.data.local.ChapterDao
import com.personal.apptruyen.data.local.DatabaseTransactionRunner
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.local.StoryDao
import com.personal.apptruyen.data.local.entity.ChapterEntity
import com.personal.apptruyen.data.local.entity.StoryEntity
import com.personal.apptruyen.data.local.migrateWikidichEnabledSourcesIfNeeded
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.ChapterContentResult
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.data.remote.BaseScraper
import com.personal.apptruyen.data.remote.ScraperCircuitBreaker
import com.personal.apptruyen.data.remote.ScraperException
import com.personal.apptruyen.data.remote.StorySource
import com.personal.apptruyen.data.remote.matchesUrl
import com.personal.apptruyen.data.repository.ISourceAuthRepository
import com.personal.apptruyen.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import timber.log.Timber
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StoryRepository
    @Inject
    constructor(
        private val sources: Set<@JvmSuppressWildcards StorySource>,
        private val storyDao: StoryDao,
        private val chapterDao: ChapterDao,
        @ApplicationScope private val appScope: CoroutineScope,
        private val dataStore: DataStore<Preferences>,
        private val circuitBreaker: ScraperCircuitBreaker,
        private val authRepository: ISourceAuthRepository,
        private val transactionRunner: DatabaseTransactionRunner,
    ) : IStoryRepository {
        // ---- Genre cache (in-memory, 1-hour TTL, keyed by active source IDs) ----
        private data class GenreCacheSnapshot(
            val genres: List<Genre>,
            val sourceIds: Set<String>,
            val timestamp: Long,
        )

        @Volatile
        private var genreCache: GenreCacheSnapshot? = null
        private val genreCacheTtlMs = 60 * 60 * 1000L // 1 hour

        // Timeout per nguồn: tránh 1 nguồn chậm kéo chậm tất cả
        private val perSourceTimeoutMs = 10_000L

        // Số trang load cùng lúc từ mỗi source mỗi lần "load more"
        // Giúp có đủ truyện unique sau dedup (4 sources × 20 truyện/trang × 3 trang = ~240 → dedup ~40-60 unique)
        private val pagesPerBatch = 3

        // ---- Single-active-source helper ----

        override fun observeActiveSource(): Flow<String> =
            dataStore.data
                .catch { e ->
                    if (e is IOException) {
                        Timber.w(e, "Failed to read DataStore in observeActiveSource, emitting emptyPreferences")
                        emit(emptyPreferences())
                    } else {
                        throw e
                    }
                }.map { prefs -> SourceIds.resolveSingleSource(prefs[SettingsKeys.ENABLED_SOURCES]) }
                .distinctUntilChanged()

        override suspend fun setActiveSource(sourceId: String) {
            if (sourceId !in SourceIds.ALL_ACTIVE_SOURCES) return
            dataStore.edit { prefs ->
                prefs[SettingsKeys.ENABLED_SOURCES] = sourceId
                prefs[SettingsKeys.IS_WIKIDICH_MIGRATED] = true
            }
        }

        /**
         * Lấy nguồn duy nhất đang hoạt động từ DataStore preferences.
         * Nếu chưa có config, mặc định dùng SourceIds.DEFAULT_SINGLE_SOURCE.
         */
        private suspend fun activeSources(): Set<@JvmSuppressWildcards StorySource> {
            dataStore.migrateWikidichEnabledSourcesIfNeeded()
            val raw =
                try {
                    dataStore.data.first()[SettingsKeys.ENABLED_SOURCES]
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.w(e, "Failed to read enabled sources from DataStore, falling back to default single source")
                    null
                }
            val activeId = SourceIds.resolveSingleSource(raw)
            val matched = sources.filter { it.sourceId == activeId }.toSet()
            return matched.ifEmpty { sources.take(1).toSet() }
        }

        /**
         * Find the source that owns a given URL based on baseUrl matching.
         * Throws if no source matches — prevents fetching from wrong source.
         */
        private fun sourceFor(url: String): StorySource =
            sources.firstOrNull { it.matchesUrl(url) }
                ?: throw ScraperException.ParseException("Nguồn truyện này không còn hoạt động hoặc không được hỗ trợ", url)

        /**
         * Smart dedup: cùng truyện từ nhiều nguồn (slug trùng) → giữ bản có nhiều chương nhất.
         * Tránh hiện trùng kết quả trong search/browse.
         */
        private fun smartDedup(stories: List<Story>): List<Story> =
            stories
                .groupBy { it.slug.ifBlank { it.id } }
                .map { (_, group) ->
                    group.maxByOrNull { it.totalChapters } ?: group.first()
                }

        // ---- Browse: Completed stories (aggregated, batch-loaded) ----

        /**
         * Load truyện hoàn thành. `page` là logical page (1, 2, 3...).
         * Mỗi logical page load [pagesPerBatch] pages thực từ mỗi source song song.
         * Ví dụ: page=1 → load source pages 1,2,3. page=2 → load source pages 4,5,6.
         */
        private fun timeoutFor(source: StorySource): Long = if (source.sourceId == "wikidich") 25_000L else perSourceTimeoutMs

        private fun sourcePagesFor(
            source: StorySource,
            logicalPage: Int,
        ): Iterable<Int> {
            if (source.sourceId == "wikidich") {
                return listOf(logicalPage)
            }
            val startPage = (logicalPage - 1) * pagesPerBatch + 1
            return startPage until (startPage + pagesPerBatch)
        }

        override suspend fun getCompletedStories(
            page: Int,
            maleOnly: Boolean,
        ): List<Story> =
            supervisorScope {
                activeSources()
                    .filter {
                        // Skip sources with open circuit breaker
                        circuitBreaker.getState(it.sourceId) != ScraperCircuitBreaker.State.OPEN
                    }.ifEmpty { activeSources() }
                    .map { source ->
                        async {
                            try {
                                val pageRange = sourcePagesFor(source, page)
                                val timeoutMs = timeoutFor(source)
                                withTimeoutOrNull(timeoutMs + 5_000L) {
                                    // Fetch pages from this source in parallel
                                    val pages =
                                        pageRange.map { p ->
                                            async {
                                                try {
                                                    withTimeoutOrNull(timeoutMs) {
                                                        source.getCompletedStories(p, maleOnly)
                                                    } ?: emptyList()
                                                } catch (e: Exception) {
                                                    if (e is CancellationException) throw e
                                                    if (e is ScraperException.LoginRequiredException) throw e
                                                    emptyList()
                                                }
                                            }
                                        }
                                    pages.awaitAll().flatten()
                                }?.also {
                                    Timber.tag("StoryRepo").d("%s completedStories returned %d results", source.sourceName, it.size)
                                    circuitBreaker.recordSuccess(source.sourceId)
                                    if (it.isNotEmpty()) {
                                        authRepository.clearLoginRequired(source.sourceId)
                                    }
                                } ?: run {
                                    Timber.tag("StoryRepo").d("%s completedStories timeout", source.sourceName)
                                    circuitBreaker.recordFailure(source.sourceId)
                                    emptyList()
                                }
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                if (e is ScraperException.LoginRequiredException) {
                                    Timber.tag("StoryRepo").w(e, "%s completedStories requires login", source.sourceName)
                                    authRepository.markLoginRequired(source.sourceId)
                                } else {
                                    Timber.tag("StoryRepo").d(e, "%s completedStories failed", source.sourceName)
                                    circuitBreaker.recordFailure(source.sourceId)
                                }
                                emptyList()
                            }
                        }
                    }.awaitAll()
                    .flatten()
                    .let { smartDedup(it) }
                // NOTE: Không cần lọc status ở đây — mỗi source đã force status="Hoàn thành"
                // hoặc lọc server-side (TC/SST .copy(status="Hoàn thành"), TTV fns=ht)
            }

        /**
         * Load truyện theo thể loại. Batch-load giống getCompletedStories.
         *
         * minChapters: lọc ở repo level (không phải scraper) vì genre page
         * thường không hiển thị số chương → totalChapters=0 → bị lọc nhầm.
         * Chỉ lọc story có totalChapters > 0 (có data).
         */
        override suspend fun getStoriesByGenre(
            genreSlug: String,
            page: Int,
            minChapters: Int,
            completedOnly: Boolean,
            maleOnly: Boolean,
        ): List<Story> =
            supervisorScope {
                val allResults =
                    activeSources()
                        .filter {
                            circuitBreaker.getState(it.sourceId) != ScraperCircuitBreaker.State.OPEN
                        }.ifEmpty { activeSources() }
                        .map { source ->
                            async {
                                try {
                                    val pageRange = sourcePagesFor(source, page)
                                    val timeoutMs = timeoutFor(source)
                                    withTimeoutOrNull(timeoutMs + 5_000L) {
                                        val pages =
                                            pageRange.map { p ->
                                                async {
                                                    try {
                                                        // Forward completedOnly cho từng scraper — mỗi nguồn xử lý khác nhau:
                                                        // TTV: bỏ/thêm &fns=ht
                                                        // SST: bỏ/thêm ?loc=hoan-thanh
                                                        // Wikidich: /tim-kiem?... (kèm session nếu có)
                                                        withTimeoutOrNull(timeoutMs) {
                                                            source.getStoriesByGenre(genreSlug, p, 0, completedOnly, maleOnly)
                                                        } ?: emptyList()
                                                    } catch (e: Exception) {
                                                        if (e is CancellationException) throw e
                                                        if (e is ScraperException.LoginRequiredException) throw e
                                                        emptyList()
                                                    }
                                                }
                                            }
                                        pages.awaitAll().flatten()
                                    }?.also {
                                        Timber.tag("StoryRepo").d(
                                            "%s getStoriesByGenre(%s) returned %d results",
                                            source.sourceName,
                                            genreSlug,
                                            it.size,
                                        )
                                        circuitBreaker.recordSuccess(source.sourceId)
                                        if (it.isNotEmpty()) {
                                            authRepository.clearLoginRequired(source.sourceId)
                                        }
                                    } ?: run {
                                        Timber.tag("StoryRepo").d("%s getStoriesByGenre timeout", source.sourceName)
                                        circuitBreaker.recordFailure(source.sourceId)
                                        emptyList()
                                    }
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    if (e is ScraperException.LoginRequiredException) {
                                        Timber.tag("StoryRepo").w(e, "%s getStoriesByGenre requires login", source.sourceName)
                                        authRepository.markLoginRequired(source.sourceId)
                                    } else {
                                        Timber.tag("StoryRepo").d(e, "%s getStoriesByGenre failed", source.sourceName)
                                        circuitBreaker.recordFailure(source.sourceId)
                                    }
                                    emptyList()
                                }
                            }
                        }.awaitAll()
                        .flatten()
                        .let { smartDedup(it) }

                // Lọc minChapters ở repo level: chỉ lọc story có totalChapters > 0
                // (story có totalChapters=0 = genre page không hiển thị số chương → giữ lại)
                if (minChapters > 0) {
                    allResults.filter { it.totalChapters == 0 || it.totalChapters >= minChapters }
                } else {
                    allResults
                }
            }

        // ---- Genre list (merged, deduplicated by slug) ----

        override suspend fun getGenreList(): List<Genre> {
            val activeSrcs = activeSources()
            if (activeSrcs.isEmpty()) return emptyList()
            val activeIds = activeSrcs.map { it.sourceId }.toSet()
            val now = System.currentTimeMillis()
            genreCache
                ?.takeIf { now - it.timestamp < genreCacheTtlMs && it.sourceIds == activeIds }
                ?.let { return it.genres }

            val genres =
                supervisorScope {
                    val sourceGenres =
                        activeSrcs
                            .map { source ->
                                async {
                                    try {
                                        withTimeoutOrNull(perSourceTimeoutMs) {
                                            val result = source.getGenreList()
                                            Timber.tag("StoryRepo").d("%s returned %d genres", source.sourceName, result.size)
                                            result
                                        } ?: run {
                                            Timber.tag("StoryRepo").d("%s getGenreList timeout", source.sourceName)
                                            emptyList()
                                        }
                                    } catch (e: Exception) {
                                        if (e is CancellationException) throw e
                                        Timber.tag("StoryRepo").w(e, "%s getGenreList failed", source.sourceName)
                                        emptyList()
                                    }
                                }
                            }.awaitAll()

                    // Gom union tất cả thể loại theo slug và sắp xếp theo tên
                    sourceGenres
                        .flatten()
                        .groupBy { it.slug }
                        .map { (_, list) -> list.first() }
                        .sortedBy { it.name }
                }

            Timber.tag("StoryRepo").d("Total genres after merge: %d", genres.size)
            genreCache = GenreCacheSnapshot(genres = genres, sourceIds = activeIds, timestamp = now)
            return genres
        }

        // ---- Search (aggregated from all sources) ----

        override suspend fun searchStories(
            keyword: String,
            completedOnly: Boolean,
            page: Int,
            maleOnly: Boolean,
            genreSlug: String?,
        ): List<Story> =
            supervisorScope {
                activeSources()
                    .filter {
                        circuitBreaker.getState(it.sourceId) != ScraperCircuitBreaker.State.OPEN
                    }.ifEmpty { activeSources() }
                    .map { source ->
                        async {
                            try {
                                val timeoutMs = timeoutFor(source)
                                withTimeoutOrNull(timeoutMs) {
                                    val result =
                                        if (source.sourceId != SourceIds.WIKIDICH &&
                                            page == 1 &&
                                            maleOnly &&
                                            genreSlug == null
                                        ) {
                                            source.search(keyword, completedOnly)
                                        } else {
                                            source.search(keyword, completedOnly, page, maleOnly, genreSlug)
                                        }
                                    Timber.tag("StoryRepo").d(
                                        "%s search '%s' returned %d results",
                                        source.sourceName,
                                        keyword,
                                        result.size,
                                    )
                                    result
                                }?.also {
                                    circuitBreaker.recordSuccess(source.sourceId)
                                    authRepository.clearLoginRequired(source.sourceId)
                                } ?: run {
                                    Timber.tag("StoryRepo").w(
                                        "%s search timeout after %dms",
                                        source.sourceName,
                                        timeoutMs,
                                    )
                                    circuitBreaker.recordFailure(source.sourceId)
                                    emptyList()
                                }
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                if (e is ScraperException.LoginRequiredException) {
                                    Timber.tag("StoryRepo").w(e, "%s search requires login", source.sourceName)
                                    authRepository.markLoginRequired(source.sourceId)
                                } else {
                                    Timber.tag("StoryRepo").w(e, "%s search failed", source.sourceName)
                                    circuitBreaker.recordFailure(source.sourceId)
                                }
                                emptyList()
                            }
                        }
                    }.awaitAll()
                    .flatten()
                    .let { smartDedup(it) }
            }

        // ---- Story Detail ----

        override suspend fun getStoryDetail(storyUrl: String): Story {
            // Try local cache first (offline-first) via URL, canonical sourceId_slug, or same-source legacy slug
            val cached = findCachedStory(storyUrl)

            if (cached != null) {
                val chapterCountInDb = chapterDao.getChapterCount(cached.id)
                val effectiveCachedTotal = resolveSafeTotalChapters(0, cached.totalChapters, chapterCountInDb)
                if (effectiveCachedTotal > cached.totalChapters) {
                    storyDao.updateTotalChaptersIfGreater(cached.id, effectiveCachedTotal)
                }

                // Fire-and-forget background refresh — uses app-scoped coroutine
                appScope.launch {
                    try {
                        val source = sourceFor(storyUrl)
                        val fresh = source.getStoryDetail(storyUrl)
                        val latestInDb = storyDao.getStoryById(cached.id)
                        val dbChapterCount = chapterDao.getChapterCount(cached.id)
                        val safeTotalChapters =
                            resolveSafeTotalChapters(
                                freshTotal = fresh.totalChapters,
                                existingTotal = maxOf(cached.totalChapters, latestInDb?.totalChapters ?: 0),
                                dbChapterCount = dbChapterCount,
                            )
                        val safeCoverImageUrl = resolveSafeCoverUrl(fresh.coverImageUrl, cached.coverImageUrl)
                        val entity =
                            fresh.toEntity().copy(
                                id = cached.id,
                                coverImageUrl = safeCoverImageUrl,
                                isInLibrary = cached.isInLibrary,
                                addedTimestamp = cached.addedTimestamp,
                                storyReplacementsEnabled = cached.storyReplacementsEnabled,
                                storyCustomReplacements = cached.storyCustomReplacements,
                                totalChapters = safeTotalChapters,
                            )
                        storyDao.insertStory(entity)
                        if (safeTotalChapters > 0) {
                            storyDao.updateTotalChaptersIfGreater(cached.id, safeTotalChapters)
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Timber.tag("StoryRepo").d(e, "Background refresh failed")
                    }
                }
                val domainStory = cached.toDomain().copy(totalChapters = effectiveCachedTotal)
                return if (
                    domainStory.coverImageUrl.contains("data:", ignoreCase = true) ||
                    domainStory.coverImageUrl.contains("base64", ignoreCase = true)
                ) {
                    domainStory.copy(coverImageUrl = "")
                } else {
                    domainStory
                }
            }

            // No cache — fetch from web (blocking)
            val source = sourceFor(storyUrl)
            val story = source.getStoryDetail(storyUrl)
            val existingEntity =
                storyDao.getStoryById(story.id)?.takeIf { it.id.isNotBlank() }
                    ?: storyDao.getStoryById(story.slug)?.takeIf {
                        it.id.isNotBlank() && it.sourceId == story.sourceId
                    }
            val resolvedId = existingEntity?.id ?: story.id
            val dbChapterCount = chapterDao.getChapterCount(resolvedId)
            val safeTotal =
                resolveSafeTotalChapters(
                    freshTotal = story.totalChapters,
                    existingTotal = existingEntity?.totalChapters ?: 0,
                    dbChapterCount = dbChapterCount,
                )
            val safeCoverUrl = resolveSafeCoverUrl(story.coverImageUrl, existingEntity?.coverImageUrl)
            val resolvedStory =
                story.copy(
                    id = resolvedId,
                    totalChapters = safeTotal,
                    coverImageUrl = safeCoverUrl,
                )
            val entity =
                resolvedStory.toEntity().let { e ->
                    if (existingEntity != null) {
                        e.copy(
                            totalChapters = safeTotal,
                            coverImageUrl = safeCoverUrl,
                            isInLibrary = existingEntity.isInLibrary,
                            addedTimestamp = existingEntity.addedTimestamp,
                            storyReplacementsEnabled = existingEntity.storyReplacementsEnabled,
                            storyCustomReplacements = existingEntity.storyCustomReplacements,
                        )
                    } else {
                        e.copy(
                            totalChapters = safeTotal,
                            coverImageUrl = safeCoverUrl,
                        )
                    }
                }
            storyDao.insertStory(entity)
            if (safeTotal > 0) {
                storyDao.updateTotalChaptersIfGreater(resolvedId, safeTotal)
            }
            return resolvedStory
        }

        private suspend fun findCachedStory(storyUrl: String): StoryEntity? {
            val normalizedUrl = storyUrl.trim()
            storyDao.getStoryByUrl(normalizedUrl)?.takeIf { it.id.isNotBlank() }?.let { return it }
            val trimmedUrl = normalizedUrl.trimEnd('/')
            if (trimmedUrl != normalizedUrl) {
                storyDao.getStoryByUrl(trimmedUrl)?.takeIf { it.id.isNotBlank() }?.let { return it }
            }

            val rawSlug = extractStoryId(normalizedUrl) ?: return null
            val matchedSource = sources.firstOrNull { it.matchesUrl(normalizedUrl) }

            if (matchedSource != null) {
                val canonicalId = "${matchedSource.sourceId}_$rawSlug"
                storyDao.getStoryById(canonicalId)?.takeIf { it.id.isNotBlank() }?.let { return it }

                // Tương thích ngược với truyện đã lưu từ phiên bản cũ (id = rawSlug không có tiền tố nguồn),
                // nhưng CHỈ khớp khi cùng sourceId để tránh ghi đè chéo giữa Tàng Thư Viện và SsTruyện.
                val legacyCached = storyDao.getStoryById(rawSlug)?.takeIf { it.id.isNotBlank() }
                if (legacyCached != null && legacyCached.sourceId == matchedSource.sourceId) {
                    return legacyCached
                }
                return null
            }

            // Fallback cho các nguồn cũ đã ngừng cào trực tuyến (truyencom, truyenfull, tangthuvien...) chỉ đọc offline
            val deprecatedSourceId = deprecatedSourceIdForUrl(normalizedUrl)
            if (deprecatedSourceId != null) {
                storyDao
                    .getStoryById("${deprecatedSourceId}_$rawSlug")
                    ?.takeIf { it.id.isNotBlank() && it.sourceId == deprecatedSourceId }
                    ?.let { return it }
                return storyDao
                    .getStoryById(rawSlug)
                    ?.takeIf { it.id.isNotBlank() && it.sourceId == deprecatedSourceId }
            }
            return storyDao
                .getStoryById(rawSlug)
                ?.takeIf { it.id.isNotBlank() && it.sourceId !in SourceIds.ALL_ACTIVE_SOURCES }
        }

        private fun deprecatedSourceIdForUrl(url: String): String? {
            val host =
                url
                    .trim()
                    .toHttpUrlOrNull()
                    ?.host
                    ?.lowercase(Locale.ROOT)
                    ?.trimEnd('.')
                    ?: return null
            return when {
                host == "tangthuvien.org" ||
                    host.endsWith(".tangthuvien.org") ||
                    host == "tangthuvien.vn" ||
                    host.endsWith(".tangthuvien.vn") -> SourceIds.TANGTHUVIEN
                host == "truyencom.com" || host.endsWith(".truyencom.com") -> "truyencom"
                host == "truyenfull.today" ||
                    host.endsWith(".truyenfull.today") ||
                    host == "truyenfull.vn" ||
                    host.endsWith(".truyenfull.vn") -> "truyenfull"
                else -> null
            }
        }

        private fun extractStoryId(url: String): String? =
            try {
                val path =
                    url
                        .substringBefore("?")
                        .substringBefore("#")
                        .trimEnd('/')
                        .substringAfterLast("/")
                path.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }

        override fun observeStory(storyId: String): Flow<Story?> = storyDao.observeStory(storyId).map { it?.toDomain() }

        // ---- Chapter List ----

        /**
         * Merge scraped chapters with existing Room data (preserve downloaded content).
         * Uses IGNORE insert for new chapters + selective metadata update for existing ones.
         * NEVER overwrites downloaded content.
         */
        private suspend fun mergeAndInsertChapters(
            chapters: List<Chapter>,
            storyId: String,
        ): List<Chapter> =
            transactionRunner.withWriteTransaction {
                val existingMap =
                    chapterDao
                        .getChaptersByStoryOnce(storyId)
                        .associateBy { it.chapterNumber }

                // Insert only NEW chapters (IGNORE = skip if already exists)
                val newChapters = chapters.filter { ch -> existingMap[ch.chapterNumber] == null }
                if (newChapters.isNotEmpty()) {
                    val entities =
                        newChapters.map { ch ->
                            ChapterEntity(
                                storyId = storyId,
                                chapterNumber = ch.chapterNumber,
                                title = ch.title,
                                url = ch.url,
                                content = null,
                                isDownloaded = false,
                                downloadedTimestamp = null,
                            )
                        }
                    chapterDao.insertChaptersIgnore(entities)
                }

                // Update metadata (title, url) for existing chapters — do not touch content
                // Bảo toàn title của chương đã tải (isDownloaded == true), chỉ cập nhật url sang domain mới
                val existingChapters = chapters.filter { ch -> existingMap[ch.chapterNumber] != null }
                for (ch in existingChapters) {
                    val existing = existingMap[ch.chapterNumber] ?: continue
                    val merged = mergeChapterWithExisting(ch, existing, storyId)
                    if (merged.title != existing.title || merged.url != existing.url) {
                        chapterDao.updateChapterMetadata(storyId, ch.chapterNumber, merged.title, merged.url)
                    }
                }

                val highestChapterNumber = chapters.maxOfOrNull { it.chapterNumber } ?: 0
                val mergedCount = existingMap.size + newChapters.size
                val dbCountAfterMerge = chapterDao.getChapterCount(storyId)
                val actualTotalChapters = maxOf(dbCountAfterMerge, mergedCount, highestChapterNumber)
                if (actualTotalChapters > 0) {
                    storyDao.updateTotalChaptersIfGreater(storyId, actualTotalChapters)
                }

                chapters.map { ch ->
                    val existing = existingMap[ch.chapterNumber]
                    when {
                        existing != null -> mergeChapterWithExisting(ch, existing, storyId)
                        ch.storyId == storyId -> ch
                        else -> ch.copy(storyId = storyId)
                    }
                }
            }

        private fun mergeChapterWithExisting(
            ch: Chapter,
            existing: ChapterEntity,
            storyId: String,
        ): Chapter {
            val mergedTitle =
                if (existing.isDownloaded && existing.title.isNotBlank()) {
                    existing.title
                } else {
                    ch.title.ifBlank { existing.title }
                }
            return ch.copy(
                storyId = storyId,
                title = mergedTitle,
                url = ch.url.ifBlank { existing.url },
                isDownloaded = ch.isDownloaded || existing.isDownloaded,
            )
        }

        /**
         * Progressive loading — Phase 1: Get first page of chapters only.
         * Returns immediately (~0.5s) so UI can display story details + first batch.
         * Also returns totalPages for background crawling in Phase 2.
         */
        override suspend fun getFirstPageChapterList(
            storyUrl: String,
            storyId: String,
        ): Pair<List<Chapter>, Int> =
            try {
                val source = sourceFor(storyUrl)
                val result = source.getFirstPageChapters(storyUrl)
                val chapters = mergeAndInsertChapters(result.chapters, storyId)
                Pair(chapters, result.totalPages)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.tag("StoryRepo").w(e, "Failed to fetch first page chapters for %s", storyUrl)
                val cached = chapterDao.getChaptersByStoryOnce(storyId)
                if (cached.isNotEmpty()) {
                    Pair(cached.map { it.toDomain() }, 1)
                } else {
                    if (e is ScraperException) throw e
                    throw Exception("Không có kết nối mạng và chưa có dữ liệu cache", e)
                }
            }

        /**
         * Progressive loading — Phase 2: Crawl remaining chapter pages in background.
         * Inserts batches into Room progressively — observeChapters Flow auto-updates UI.
         */
        override suspend fun loadRemainingChapters(
            storyUrl: String,
            storyId: String,
            totalPages: Int,
        ) {
            if (totalPages <= 1) return
            val source = sourceFor(storyUrl)
            source.getRemainingChapters(storyUrl, totalPages) { batch ->
                mergeAndInsertChapters(batch, storyId)
            }
        }

        override suspend fun getChapterList(
            storyUrl: String,
            storyId: String,
        ): List<Chapter> =
            try {
                val source = sourceFor(storyUrl)
                val chapters = source.getChapterList(storyUrl)
                mergeAndInsertChapters(chapters, storyId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.tag("StoryRepo").w(e, "Failed to fetch chapter list for %s", storyUrl)
                val cached = chapterDao.getChaptersByStoryOnce(storyId)
                if (cached.isNotEmpty()) {
                    cached.map { it.toDomain() }
                } else {
                    if (e is ScraperException) throw e
                    throw Exception("Không có kết nối mạng và chưa có dữ liệu cache", e)
                }
            }

        override fun observeChapters(storyId: String): Flow<List<Chapter>> =
            chapterDao.getChaptersByStory(storyId).map { list ->
                list.map { it.toDomain() }
            }

        override suspend fun getChaptersPaged(
            storyId: String,
            limit: Int,
            offset: Int,
        ): List<Chapter> =
            chapterDao.getChaptersPaged(storyId, limit, offset).map {
                it.toDomain()
            }

        override suspend fun getChapterCount(storyId: String): Int = chapterDao.getChapterCount(storyId)

        // ---- Chapter Content ----

        override suspend fun getChapterContent(
            storyId: String,
            chapterNumber: Int,
            chapterUrl: String,
        ): ChapterContentResult {
            // Try offline first
            val cached = chapterDao.getChapter(storyId, chapterNumber)
            val hasBoilerplateFooter =
                cached?.content?.contains("Nếu truyện không hiện chữ", ignoreCase = true) == true
            val isCorruptedBoilerplate =
                hasBoilerplateFooter && (cached.content?.length ?: 0) < 200
            if (cached?.isDownloaded == true && !cached.content.isNullOrBlank() && !isCorruptedBoilerplate) {
                val finalContent =
                    if (hasBoilerplateFooter) {
                        val stripped = stripBoilerplateFooter(cached.content)
                        chapterDao.saveChapterContent(
                            storyId = storyId,
                            chapterNumber = chapterNumber,
                            content = stripped,
                            title = cached.title,
                            url = cached.url.ifBlank { chapterUrl },
                        )
                        stripped
                    } else {
                        cached.content
                    }
                return ChapterContentResult(content = finalContent, title = cached.title)
            }
            // Try fetching from web — route to correct source
            val cachedChapterUrl = cached?.url?.takeIf { it.isNotBlank() }
            val effectiveChapterUrl =
                if (cachedChapterUrl != null && (chapterUrl.isBlank() || !chapterUrl.contains("chuong", ignoreCase = true))) {
                    cachedChapterUrl
                } else {
                    cachedChapterUrl ?: chapterUrl
                }
            return try {
                val source = sourceFor(effectiveChapterUrl)
                val result = source.getChapterContentWithTitle(effectiveChapterUrl)

                if (cached?.isDownloaded == true && isCorruptedBoilerplate) {
                    chapterDao.saveChapterContent(
                        storyId = storyId,
                        chapterNumber = chapterNumber,
                        content = result.content,
                        title = result.title?.takeIf { it.isNotBlank() } ?: cached.title,
                        url = effectiveChapterUrl,
                    )
                }

                // Update chapter title in DB if a real title was extracted
                if (!result.title.isNullOrBlank()) {
                    val existing = cached?.title ?: ""
                    val isDummy = existing.matches(Regex("^Chương \\d+$"))
                    if (isDummy || existing.isBlank()) {
                        chapterDao.updateChapterMetadata(
                            storyId = storyId,
                            chapterNumber = chapterNumber,
                            title = result.title,
                            url = effectiveChapterUrl,
                        )
                    }
                }

                result
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // Offline fallback: if chapter has any cached content, use it
                if (!cached?.content.isNullOrBlank()) {
                    ChapterContentResult(content = cached.content, title = cached.title)
                } else if (e is ScraperException.ParseException && e.message?.contains("không còn hoạt động") == true) {
                    throw e
                } else {
                    throw Exception(
                        "Chương này chưa được tải. Vui lòng kết nối mạng hoặc tải chương trước khi đọc offline.",
                    )
                }
            }
        }

        private fun stripBoilerplateFooter(content: String): String =
            content
                .lines()
                .filter { line ->
                    val trimmed = line.trim()
                    trimmed.isNotBlank() &&
                        !trimmed.contains("Nếu truyện không hiện chữ", ignoreCase = true) &&
                        !trimmed.matches(Regex("^[=\\-*_~]{3,}$"))
                }.joinToString("\n\n")

        override suspend fun addToLibrary(storyId: String) {
            storyDao.addToLibrary(storyId)
        }

        // ---- Mappers ----

        private fun Story.toEntity() =
            StoryEntity(
                id = id,
                slug = slug,
                title = title,
                author = author,
                genres = genres.joinToString(","),
                description = description,
                url = url,
                totalChapters = totalChapters,
                coverImageUrl = coverImageUrl,
                sourceId = sourceId,
                status = status,
            )

        private fun com.personal.apptruyen.data.local.entity.ChapterEntity.toDomain() =
            Chapter(
                storyId = storyId,
                chapterNumber = chapterNumber,
                title = title,
                url = url,
                content = content,
                isDownloaded = isDownloaded,
            )

        // ---- Refresh ----

        override suspend fun refreshLibraryStories() =
            coroutineScope {
                val semaphore = Semaphore(3)
                val libraryStories = storyDao.getLibraryStoriesOnce()
                libraryStories
                    .map { story ->
                        launch {
                            semaphore.withPermit {
                                try {
                                    val source = sourceFor(story.url)
                                    val fresh = source.getStoryDetail(story.url)
                                    val latestInDb = storyDao.getStoryById(story.id)
                                    val dbChapterCount = chapterDao.getChapterCount(story.id)
                                    val safeTotalChapters =
                                        resolveSafeTotalChapters(
                                            freshTotal = fresh.totalChapters,
                                            existingTotal = maxOf(story.totalChapters, latestInDb?.totalChapters ?: 0),
                                            dbChapterCount = dbChapterCount,
                                        )
                                    val entity =
                                        fresh.toEntity().copy(
                                            id = story.id,
                                            totalChapters = safeTotalChapters,
                                            coverImageUrl = resolveSafeCoverUrl(fresh.coverImageUrl, story.coverImageUrl),
                                            isInLibrary = story.isInLibrary,
                                            addedTimestamp = story.addedTimestamp,
                                            storyReplacementsEnabled = story.storyReplacementsEnabled,
                                            storyCustomReplacements = story.storyCustomReplacements,
                                        )
                                    storyDao.insertStory(entity)
                                    if (safeTotalChapters > 0) {
                                        storyDao.updateTotalChaptersIfGreater(story.id, safeTotalChapters)
                                    }
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    // Offline — skip
                                }
                                delay(200)
                            }
                        }
                    }.joinAll()
            }
    }

/**
 * Download progress data.
 */
data class DownloadProgress(
    val current: Int,
    val total: Int,
    val currentChapterTitle: String = "",
    val errors: Int = 0,
) {
    val processed: Int
        get() = (current + errors).coerceAtMost(total)
}

internal fun StoryEntity.toDomain(): Story =
    Story(
        id = id,
        slug = slug,
        title = title,
        author = author,
        genres = genres.split(",").filter { it.isNotBlank() },
        description = description,
        url = url,
        totalChapters = totalChapters,
        coverImageUrl = upgradeToHttps(coverImageUrl),
        sourceId = sourceId,
        status = status,
    )

/**
 * Nâng cấp URL sang HTTPS và chuẩn hóa URL ảnh bìa Wikidich.
 * Khác với Scraper, StoryRepository xử lý truyện từ mọi nguồn truyện (TTV, SsTruyện, Wikidich, imgur...),
 * do đó việc loại bỏ tham số query 'o' trên '/photo/' chỉ được giới hạn nghiêm ngặt cho host 'wikicv.org'
 * để tránh làm sai lệch URL của các nguồn khác.
 */
internal fun upgradeToHttps(url: String): String {
    val trimmed = url.trim()
    val httpsUrl =
        when {
            trimmed.startsWith("https://", ignoreCase = true) -> "https://${trimmed.substring(8)}"
            BaseScraper.isLocalhostHttpUrl(trimmed) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> "https://${trimmed.substring(7)}"
            else -> trimmed
        }
    val httpUrl = httpsUrl.toHttpUrlOrNull() ?: return httpsUrl
    val host = httpUrl.host.lowercase(Locale.ROOT)
    val isWikidichPhoto =
        (host == "wikicv.org" || host.endsWith(".wikicv.org")) &&
            httpUrl.encodedPath.startsWith("/photo/")
    return if (isWikidichPhoto && httpUrl.queryParameter("o") != null) {
        httpUrl
            .newBuilder()
            .removeAllQueryParameters("o")
            .build()
            .toString()
    } else {
        httpsUrl
    }
}

internal fun resolveSafeCoverUrl(
    freshCoverUrl: String,
    existingCoverUrl: String?,
): String {
    val trimmedFresh = freshCoverUrl.trim()
    val isFreshValid =
        trimmedFresh.isNotEmpty() &&
            !trimmedFresh.startsWith("data:", ignoreCase = true) &&
            !trimmedFresh.contains("base64", ignoreCase = true)
    if (isFreshValid) return upgradeToHttps(trimmedFresh)

    val trimmedExisting = existingCoverUrl?.trim().orEmpty()
    val isExistingValid =
        trimmedExisting.isNotEmpty() &&
            !trimmedExisting.startsWith("data:", ignoreCase = true) &&
            !trimmedExisting.contains("base64", ignoreCase = true)
    return if (isExistingValid) upgradeToHttps(trimmedExisting) else ""
}

internal fun resolveSafeTotalChapters(
    freshTotal: Int,
    existingTotal: Int,
    dbChapterCount: Int = 0,
): Int = maxOf(freshTotal, existingTotal, dbChapterCount, 0)
