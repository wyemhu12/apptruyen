# Plan: Fix List Scroll Jump on Back Navigation & Harden TTS Author Note / Site Credit Filtering

- **Status**: Completed
- **Revision**: 2
- **Date**: 2026-12-08
- **Planner**: @planner ([PLANNER_MODEL: inherit])

## Goal

Fix two user-reported UX defects in AppTruyen (`com.personal.apptruyen`, v3.1.0):

1. **Eliminate upward scroll-position jumping when returning via Back from `StoryDetailScreen` to `SearchScreen`, `ExploreScreen`, `HomeScreen`, and `DownloadsScreen`:**
   - Remove the `0 px` Frame-1 layout collapse caused by per-item `AnimatedVisibility(visible = visible)` + non-saveable `animatedKeys` in `LazyVerticalGrid` / `LazyColumn`.
   - Prevent premature `loadMore()` firing on Frame 0 (before first measure when `layoutInfo.totalItemsCount == 0`) on `ExploreScreen` and `SearchScreen`.
   - Prevent `SearchScreen`'s `LaunchedEffect(initialQuery)` from re-triggering `viewModel.search()` on Back navigation, and initialize `textFieldValue` from `state.query.ifEmpty { initialQuery }` to avoid a 1-frame blank search box flash.
   - Hoist `rememberLazyListState()` on `HomeScreen` and `DownloadsScreen` and add explicit `contentType` across all 4 lazy lists/grids.
2. **Eliminate rare TTS author-note filter leaks and add site embed / translation credit filtering (`Truyện được nhúng bởi...`, `Truyện được dịch bởi...`):**
   - Normalize zero-width/invisible characters (`\u200B-\u200F`, `\u202A-\u202E`, `\u2060`, `\uFEFF`, `\u00AD`), CJK ideographic spaces (`\u3000`), and fullwidth ASCII/punctuation (`ＰＳ．。：（），／`) before pattern matching.
   - Handle `TextFormatHelper`-spaced `p. s:` / `P. s:`, single-`\n` merged multi-line paragraphs, and `<br>`-flattened inline trailing `(PS: ...)` / `PS. ...` / `( tấu chương xong )` / site credits inside the tail window using cluster-tracked raw-offset mapping while preserving preceding story sentences and `ReaderScreen` 1:1 paragraph highlight alignment.
   - Add missing Group D VietPhrase idioms (`thời gian đổi mới`, `canh một đảng`, `sách mới kỳ`, `bảng truyện mới`, `lên khung lại tăng thêm`, `tăng thêm chương/canh`, `sách mới cái gì đều cầu`, and safe `CANH_CTX` extensions without bare `"tăng thêm"` or bare `"mỗi ngày"`).
   - Add two-tier Group A3 site embed / translation / convert / reup credit detection (`Truyện được nhúng bởi...`, `Truyện được dịch bởi...`, and related attribution verbs) at chapter tail (truncation/trimming) AND chapter start/middle via atomic, zero-desync `skippedInlineIndices` in `TtsPlaybackStateMachine` / `TtsService` / `TtsManager` / `ReaderViewModel`, with strict length, clause, and dialogue guards against false positives on story narrative.

## Out of Scope

- Modifying `Room` database schema (`AppDatabase` v9), migrations, DAOs, or Backup/Restore ZIP format.
- Modifying scraper CSS selectors, HTTP/DoH networking, or cookie/auth flows in `WikidichScraper.kt`, `SsTruyenScraper.kt`, or `BaseScraper.kt` (fixing inline/multi-line handling in `TtsAuthorNoteSkipHelper` protects both online and already-downloaded offline chapters across all active and deprecated sources).
- Changing `TextFormatHelper.kt` formatting rules for visual reading display.
- Upgrading any Gradle / AndroidX / Kotlin dependency versions in `app/build.gradle.kts`.
- Adding new `SettingsDataStore` preference keys or changing visual reader text (visual `ReaderScreen` continues to display 100% of chapter paragraphs unchanged).

## Skills Loaded & Applied

- `apptruyen-investigate`: Audited all callers and state contracts across `AppNavigation.kt`, `ExploreScreen.kt`, `ExploreViewModel.kt`, `SearchScreen.kt`, `SearchViewModel.kt`, `HomeScreen.kt`, `HomeViewModel.kt`, `DownloadsScreen.kt`, `DownloadsViewModel.kt`, `StoryDetailScreen.kt`, `ReaderScreen.kt`, `ReaderViewModel.kt`, `TtsAuthorNoteSkipHelper.kt`, `TtsManager.kt`, `TtsService.kt`, `TtsPlaybackStateMachine.kt`, `TtsTextPreprocessor.kt`, `TextFormatHelper.kt`, `WikidichScraper.kt`, `SsTruyenScraper.kt`, `BaseScraper.kt`, and matching JUnit 5 test suites. Verified MockK 2-arg `setContent` and 3-arg `updateContentPreservingState` expectations in `ReaderViewModelTest.kt` so existing tests stay 100% compatible.
- `apptruyen-debug`: Applied root-cause isolation from `docs/lessons-learned.md` (2026-11-08 TTS VietPhrase & `ttsSeekAndPlay` lessons and 2026-11-03 `animatedKeys` S4 lesson), resolved all Audit Run 1 adversarial timelines (active-TTS atomic reprocess, NFD/ZWSP cluster offset mapping, blank-paragraph placeholder alignment, and xianxia `"canh ... tăng thêm"` false-positive guard), and pattern-analyzed all 4 sibling list/grid screens.
- `apptruyen-audit`: Enforced Clean Architecture boundaries, `01-coding.md` file budgets (`util <= 450` lines — `TtsAuthorNoteSkipHelper.kt` is currently 445 lines, so regex/normalization/offset-mapping logic is extracted into `util/TtsAuthorNotePatterns.kt`), `03-ui.md` `key` + `contentType` + 100% Vietnamese UI rules, and `02-quality.md` anti-gaming test standards.
- `apptruyen-simplify`: Subtracted redundant per-item `AnimatedVisibility` + `animatedKeys` + `LaunchedEffect` wrappers across 4 list/grid screens instead of adding fragile scroll-offset hacks, and unified `TtsService` chapter-finish completion into a single helper.

## Assumptions & Dependencies

- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/explore/ExploreScreen.kt:41-59,330-365`: `gridState = rememberLazyGridState()` is saveable, but `val animatedKeys = remember { mutableSetOf<String>() }` resets to empty on Back navigation from `StoryDetailScreen`. Frame 1 composes items with `visible = false` (`AnimatedVisibility` = `0 px` height), triggering `LazyGridMeasure` backward-fill that pulls `firstVisibleItemIndex` upward and causes `shouldLoadMore` (`0 >= 0 - 4` before layout, or `lastVisibleItem >= totalItems - 4` at `0 px`) to fire prematurely.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchScreen.kt:59-97,526-556`: Identical `animatedKeys` + `AnimatedVisibility(visible = visible)` `0 px` collapse in `LazyColumn`; `shouldLoadMore` evaluates `0 >= -3` when `layoutInfo.totalItemsCount == 0`; `LaunchedEffect(initialQuery)` (`SearchScreen.kt:70-75`) unconditionally re-runs `viewModel.search()` on Back whenever `initialQuery` is non-blank; `textFieldValue` (`SearchScreen.kt:62`) initializes from `initialQuery` instead of `state.query.ifEmpty { initialQuery }`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt:124-182,330-395`: `ReadingListContent` uses the same `animatedKeys` + `AnimatedVisibility` pattern and does not hoist `rememberLazyListState()` above `HorizontalPager`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/downloads/DownloadsScreen.kt:158-314`: Uses the same `animatedKeys` + `AnimatedVisibility` pattern and does not hoist `rememberLazyListState()`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/navigation/AppNavigation.kt:127-230,266-320`: `NavHost` already provides `fadeIn(tween(250))` / `popEnterTransition = { fadeIn(tween(250)) }`; `showBottomBar` is `false` on both `SearchScreen` and `StoryDetailScreen`, confirming bottom-bar padding is not the cause of the `SearchScreen` scroll jump.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/util/TextFormatHelper.kt:18,25,72-99`: `ACRONYM_DOT_REGEX` only protects uppercase-dot-uppercase (`\p{Lu}.\p{Lu}`), so lowercase/mixed-case `p.s:` becomes `p. s:`; steps 6–7 (`QUOTED_DIALOGUE_REGEX`, `INLINE_DIALOGUE_END_REGEX`) insert single `\n`, whereas `TtsManager.splitIntoParagraphs` (`TtsManager.kt:334-346`) splits only on `\n\s*\n` and drops blank entries (`filter { it.isNotBlank() }`).
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/WikidichScraper.kt:338`: `bodyElement.select("p").map { it.text().trim() }` flattens `<br>` tags inside `<p>` to spaces, producing single-line tail paragraphs such as `"Hắn rớt xuống... (PS: Quyển sách này...)"`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt:40,46,56,71-72,107-124,145-148,219-237,317-319,371-372`: Currently 445 lines (near the 450-line `util` cap). `WHITESPACE_AND_NBSP_REGEX` omits `\u3000` and zero-width chars (`\u200B-\u200F`, `\u2060`, `\uFEFF`, `\u00AD`); `NFC` does not fold fullwidth ASCII (`ＰＳ．。：（），／`); `EXPLICIT_SHORT_PREFIX_REGEX` misses `p. s:`, `．`, `。`; `CANH_CTX` and `OTHER_CLOSING_AUTHOR_REGEX` miss Screenshot 2 VietPhrase idioms; line 317 rolls back `cutByMarkers -= 1` unconditionally (must run only on full-paragraph cuts, never partial inline/multi-line trims); line 372 returns unmodified `processedContent` whenever `skipped == 0` (must track `contentModified`).
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt:181-186,698-705`: Highlight (`index == ttsState.currentParagraph`) and auto-scroll (`currentParagraph + 2`) require strict 1:1 index alignment between `state.paragraphs` and `TtsService.paragraphs` for every paragraph before the tail cut.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:218-231,484-506,617-686,798-813`: `reprocessCurrentChapter` lines 654–659 compute `(paragraphs.size - appliedTtsParagraphCount)` when `!isTtsIdle`, which would zero out `ttsSkippedParagraphCount` for inline-skipped credits unless replaced with `if (wasFullContent) 0 else processedChapter.ttsSkippedParagraphCount`. `ReaderViewModelTest.kt:1070,1078` verifies 3-arg `ttsManager.updateContentPreservingState(text, title, index)`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt:109-136,157-208,311-326`: Unbound `setContent*` must clear stale `pendingSkippedParagraphIndices`, `pendingSeekParagraphIndex`, and `pendingSeekAndPlayIndex`; unbound `updateContentPreservingState` must clear `pendingAutoAdvanceContent`, `pendingPausedContent`, and `pendingSeekAndPlayIndex`; `shutdown()` must clear `pendingSkippedParagraphIndices` and `pendingSeekParagraphIndex`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:343-374,418-524,548-575,650-679`: `updateContentPreservingState` calls `speakCurrent()` immediately when `wasPlaying`, so a 4-arg overload accepting `skippedIndices` is required to set `skippedParagraphIndices` and advance `currentIndex` atomically before speaking; `onDone`, `play()`, `updateContentPreservingState`, and `speakCurrent()` must share a unified chapter-finish helper when no speakable/non-blank paragraph remains.
- `[SRC]` `app/src/test/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelperTest.kt:400,583-596`: Existing tests assert `computeTailScanStartIndex(20) == 15` (`TC-09`) and `assertSame(processedContent, result.ttsContent)` when unmodified (`TC-15`). Both invariants MUST be preserved.

### Product Decisions (`[NEEDS_PRODUCT_DECISION]`)

1. **`[NEEDS_PRODUCT_DECISION]` PD-1 — Toggle behavior for site embed/translation credits (`Truyện được nhúng bởi...`, `Truyện được dịch bởi...`):**
   - **Option A (Default Assumption):** Govern site credit skipping by the existing `"Bỏ qua lời tác giả cuối chương"` toggle (`globalSkipEnabled`, default `true`), giving users a single predictable switch to hear 100% verbatim text when disabled.
   - **Option B:** Always strip site credits unconditionally even when `ttsSkipAuthorNoteEnabled == false`.
   - **Default Assumption Applied:** Option A.
2. **`[NEEDS_PRODUCT_DECISION]` PD-2 — Per-item card entrance animations on list/grid screens:**
   - **Option A (Default Assumption):** Completely remove per-item `AnimatedVisibility` + `animatedKeys` + `LaunchedEffect` wrappers on `ExploreScreen`, `SearchScreen`, `HomeScreen`, and `DownloadsScreen`, relying on `NavHost`'s existing `fadeIn(tween(250))` screen transition for instant 0ms scroll restoration and smoother 60/120fps fling.
   - **Option B:** Replace `AnimatedVisibility` with a height-preserving `graphicsLayer { alpha }` animation backed by `rememberSaveable`.
   - **Default Assumption Applied:** Option A.

## Verified Versions

No dependency upgrades are proposed; versions below are read from `app/build.gradle.kts` and verified online on `2026-12-08`.

| Library | Current | Proposed | Latest Verified | Source URL | Compatible |
| :--- | :--- | :--- | :--- | :--- | :---: |
| `androidx.compose:compose-bom` | `2026.05.01` | `2026.05.01` | `2026.12.00` | https://developer.android.com/jetpack/compose/bom/bom-mapping | Yes |
| `androidx.navigation:navigation-compose` | `2.9.8` | `2.9.8` | `2.10.2` | https://developer.android.com/jetpack/androidx/releases/navigation | Yes |
| `androidx.media3:media3-session` | `1.11.1` | `1.11.1` | `1.11.1` | https://developer.android.com/jetpack/androidx/releases/media3 | Yes |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.11.0` | `1.11.0` | `1.11.0` | https://mvnrepository.com/artifact/org.jetbrains.kotlinx/kotlinx-coroutines-android | Yes |
| `org.junit.jupiter:junit-jupiter` | `5.11.4` | `5.11.4` | `6.1.3` (`5.14.5` on 5.x) | https://mvnrepository.com/artifact/org.junit.jupiter/junit-jupiter | Yes |
| `io.mockk:mockk` | `1.14.11` | `1.14.11` | `1.14.12` | https://mvnrepository.com/artifact/io.mockk/mockk | Yes |

## Caller-First Design Sketch

### Part 1 — Zero-Jump List/Grid Scroll Restoration

```kotlin
// ui/components/LazyScrollHelpers.kt
internal fun shouldTriggerLoadMore(
    lastVisibleItemIndex: Int?,
    totalItemsCount: Int,
    prefetchDistance: Int,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
): Boolean {
    if (totalItemsCount <= 0 || lastVisibleItemIndex == null) return false
    if (isLoading || isLoadingMore || !canLoadMore) return false
    return lastVisibleItemIndex >= totalItemsCount - prefetchDistance
}
```

- `ExploreScreen`, `SearchScreen`, `HomeScreen`, `DownloadsScreen` render `StoryCardGrid` / `StoryCardPremium` / downloaded `Card` directly inside `itemsIndexed(..., key = ..., contentType = ...)` with **no `AnimatedVisibility` wrapper**, so every item measures at its exact full height on Frame 1 upon `popBackStack()`.
- `SearchViewModel.initializeQueryIfNeeded(initialQuery: String)` tracks `private var appliedInitialQuery: String? = null` so `SearchScreen`'s `LaunchedEffect(initialQuery)` executes at most once per ViewModel lifecycle and never resets search results or scroll position on Back. `SearchScreen.kt:62` initializes `textFieldValue` with `TextFieldValue(state.query.ifEmpty { initialQuery })` so the search field does not flash blank for 1 frame on Back.
- `HomeScreen` hoists `val readingListState = rememberLazyListState()` above `HorizontalPager`; `DownloadsScreen` hoists `val listState = rememberLazyListState()` above the conditional branch.

### Part 2 — Hardened TTS Author Note & Site Credit Pipeline

#### 2.1 Pattern Matching & Cluster-Tracked Index Mapping (`util/TtsAuthorNotePatterns.kt`)

```kotlin
internal data class IndexedNormalizedText(
    val text: String,
    val normToRawStart: IntArray,
)

internal object TtsAuthorNotePatterns {
    const val MAX_SITE_CREDIT_LENGTH = 200
    fun normalizeForMatching(text: String): String
    fun buildIndexedNormalizedText(raw: String): IndexedNormalizedText
    fun isDialogueParagraph(paragraph: String): Boolean
    fun isStandaloneSeparatorLine(paragraph: String): Boolean
    fun isRawNoiseSeparatorLine(paragraph: String): Boolean
    fun isChapterEndMarkerParagraph(paragraph: String): Boolean
    fun isExplicitAuthorPrefixParagraph(paragraph: String): Boolean // includes p\s*\.\s*s[1-5]?, p\s*/\s*s, normalized fullwidth
    fun isTranslatorOrFootnoteParagraph(paragraph: String): Boolean
    fun isSiteAttributionCreditParagraph(paragraph: String, isTailWindow: Boolean): Boolean
    fun matchesGroupCOrD(paragraph: String): Boolean
    fun findInlineTrailingCutOffset(
        paragraph: String,
        allowExplicitPs: Boolean,
        allowChapterEnd: Boolean,
        allowSiteCredit: Boolean,
        isTailWindow: Boolean,
    ): Int?
}
```

Exact behavioral specifications (resolving `[MAJOR-03]` & `[MAJOR-04]`):

1. **Cluster-Tracked Offset Mapping (`buildIndexedNormalizedText`)**:
   - Iterates `raw` by base code point + trailing combining marks (`NON_SPACING_MARK`, `ENCLOSING_MARK`, `COMBINING_SPACING_MARK`), recording `clusterStart` in UTF-16 units of `raw`.
   - Strips invisible format chars (`\u200B-\u200F`, `\u202A-\u202E`, `\u2060`, `\uFEFF`, `\u00AD`) inside each cluster without altering subsequent clusters' `clusterStart`.
   - Normalizes each remaining cluster via `Normalizer.Form.NFC`, folds fullwidth ASCII (`U+FF01..U+FF5E` → `char - 0xFEE0`), maps `\u3002` → `.` and `\u3001` → `,`, maps every Unicode space (`\s`, `\u00A0`, `\u1680`, `\u2000-\u200A`, `\u202F`, `\u205F`, `\u3000`) **1:1 to `' '`** (do NOT collapse space runs before regex matching — regexes match `\s+`), and lowercases (`Locale.ROOT`).
   - Every emitted `Char` in `text` appends `clusterStart` to `normToRawStart`. A regex match at `normIdx` maps directly to `rawOffset = normToRawStart[normIdx]`, guaranteeing exact raw slicing even on NFD Vietnamese with multiple combining marks, leading `\u200B`, `\u3000`, and consecutive spaces.
2. **Quote Tracking & Inline `PS` Punctuation Guard (`findInlineTrailingCutOffset`)**:
   - Tracks quote depth on `normText` across paired quotes (`“...”`, `‘...’`, `「...」`, `『...』`, `«...»`), straight `"`, and straight `'` **ONLY when not a mid-word apostrophe** (ignore `'` whenever both adjacent characters are letters `\p{L}'\p{L}`, e.g., `It's`, `Kha'Zix`). Matches are accepted only when `quoteDepth == 0`.
   - Inline `PS` / `P.S` / `P/S` triggers (bracketed `[(（\[【]` or after sentence-ending `[.!?…。”"」』)\]]\s+`) **MUST** be followed by an explicit punctuation delimiter `[:.\-–—!~]` or closing bracket before space/punctuation (`(PS) ...`) — **NEVER** bare `\s` after `ps[1-5]?` (eliminating false matches like `(PS5 mới ra)`).
3. **Group D VietPhrase Idioms (False-Positive Safe)**:
   - **No bare `"tăng thêm"`** and **no bare `"mỗi ngày"`** or **bare `"đảng"`** in `CANH_CTX` (prevents false positives on `"Đến canh hai, quân địch bất ngờ tăng thêm viện binh."`, `"Đêm đã vào canh ba, gió lạnh càng tăng thêm vẻ thê lương."`, `"Mỗi ngày đến canh ba hắn đều tu luyện."`).
   - `CANH_CTX` adds only unambiguous web-novel release terms (`đổi mới|lên khung|sách mới|quyển sách`) alongside existing tokens.
   - `OTHER_CLOSING_AUTHOR_REGEX` adds unambiguous compound VietPhrase idioms: `thời gian đổi mới`, `(?:hôm nay|ngày mai|mai) đổi mới (?:\d+ )?(?:chương|canh)`, `(?:canh (?:một|1|hai|2)|(?:một|1|hai|2) canh) đảng`, `sách mới kỳ`, `bảng truyện mới|bảng sách mới|tân thư bảng`, `lên khung (?:lại |sẽ )?(?:tăng thêm|gia canh|bạo canh|đổi mới|cập nhật)`, `tăng thêm (?:\d+ )?(?:chương|canh)`, `(?:quyển sách|truyện) này mỗi ngày (?:đều là |ổn định )?(?:một|hai|ba|bốn|năm|\d+) canh`, `sách mới (?:cái gì đều cầu|cầu )`, `cái gì đều cầu`.
   - `CAU_VOTE_REQUEST_REGEX` adds `cất giữ|thu tàng|ủng hộ|duy trì` under existing negative-lookbehind & dialogue guards.
4. **Two-Tier Group A3 Site Attribution Credits (`isSiteAttributionCreditParagraph(paragraph, isTailWindow)`)**:
   - **Strict guards on both tiers**: `!isDialogueParagraph(candidate)`, normalized length `<= MAX_SITE_CREDIT_LENGTH` (`200` chars), and single-sentence credit guard (rejects multi-sentence narrative prose or story continuations like `kể rằng|kể về|ghi chép|nói về|miêu tả|lưu truyền|thất lạc|học giả|đời (?:đường|tống|minh|thanh|hán|tần)`).
   - **Tier 1 (Body + Tail, `isTailWindow = false` or `true`)**:
     - Unambiguous web-publishing verbs: `^(?:truyện|bộ truyện|chương(?: truyện)?(?: này)?|bản (?:dịch|convert|edit|biên tập))\s+(?:này\s+)?(?:được\s+)?(?:nhúng|chuyển ngữ|convert|biên tập|edit|đăng tải|đăng độc quyền|cập nhật|tổng hợp|reup|lấy nguồn)\s+(?:bởi|tại|ở|từ|trên|của)\b`
     - Translation credit: `^(?:truyện|bộ truyện|chương(?: truyện)?(?: này)?|bản dịch)\s+(?:này\s+)?(?:được\s+)?dịch\s+(?:bởi|tại|trên)\b` (subject to single-sentence & non-narrative guard, `<= 160` chars in body).
     - Ownership watermark: `^(?:bản (?:dịch|convert|edit)|truyện)\s+(?:độc quyền\s+)?(?:thuộc về|của nhóm|đăng độc quyền)\b`
   - **Tier 2 (Tail-window ONLY, `isTailWindow = true`, also requires `isValidTailSuffixFrom`)**:
     - Broader attribution verbs restricted to explicit credit prepositions `(?:bởi|tại|trên)` (explicitly excluding `từ` / `với` / `của` to block `"Truyện được sưu tầm từ dân gian kể rằng..."`):
       `^(?:truyện|bộ truyện|chương(?: truyện)?(?: này)?|tác phẩm)\s+(?:này\s+)?(?:được\s+)?(?:sưu tầm|chia sẻ|thực hiện|đăng|phát hành|cung cấp)\s+(?:bởi|tại|trên)\b`
   - `isAuthorNoteParagraph` & `isValidTailSuffixFrom` explicitly include `isSiteAttributionCreditParagraph(p, isTailWindow = true)` so trailing site credits never invalidate preceding Group C/D notes.

#### 2.2 Filtering, Alignment & Counting Semantics (`util/TtsAuthorNoteSkipHelper.kt`)

```kotlin
data class TtsFilteredChapterResult(
    val ttsContent: String,
    val ttsParagraphs: List<String>,
    val skippedParagraphCount: Int,
    val skippedInlineIndices: Set<Int> = emptySet(),
)
```

- **Tail window (`computeTailScanStartIndex`, `MAX_TAIL_PARAGRAPHS = 15`, keeping `total = 20 → 15`)**:
  - Full-paragraph match at `i` (Groups A1, A2, A3 Tier 1/2, B separator + anchor, C/D, chapter end marker, custom markers): sets `cutByMarkers = i`, `isPartialParagraphTrim = false`.
  - Multi-line (`\n`) match inside tail paragraph `i` at line `m`: if `m == 0`, full-paragraph cut (`cutByMarkers = i`); if `m > 0`, trims paragraph `i` to `lines.take(m).filter { it.isNotBlank() }.joinToString("\n")` (guaranteed non-blank and single-`\n` only), cuts paragraphs `i + 1 .. total - 1`, sets `isPartialParagraphTrim = true`, increments `inlineTrimmedSegmentCount`.
  - Single-line inline trailing cut inside tail paragraph `i` via `findInlineTrailingCutOffset` (with `isValidTailSuffixFrom` check): if trimmed prefix is non-blank, sets paragraph `i` to trimmed prefix, cuts `i + 1 .. total - 1`, sets `isPartialParagraphTrim = true`, increments `inlineTrimmedSegmentCount`.
  - **Separator rollback guard (`[MINOR-01]`)**: preceding-separator rollback (`cutByMarkers -= 1`) executes **ONLY** when `!isPartialParagraphTrim`, never rolling back over a paragraph that retained trimmed story text.
- **Body/Header (`0 until finalCutIndex`) when `globalSkipEnabled == true` — Zero-Desync Placeholder Rule (`[MAJOR-03]`)**:
  - Multi-line paragraph `i`: `val keptLines = lines.filterNot { it.isBlank() || isSiteAttributionCreditParagraph(it, isTailWindow = false) }`.
    - If `keptLines.isEmpty()`: **retain original non-blank `p` as placeholder in `ttsParagraphs[i]`** and add `i` to `skippedInlineIndices` (never emitting `""` or `\n\n`!).
    - Else if `keptLines.size < lines.size`: replace `ttsParagraphs[i]` with `keptLines.joinToString("\n")` (filtered before joining, so `\n\n` is never synthesized!), mark `contentModified = true`, increment `inlineTrimmedSegmentCount`.
  - Single-line paragraph `i`:
    - If `isSiteAttributionCreditParagraph(p, isTailWindow = false)`: retain original non-blank `p` in `ttsParagraphs[i]` and add `i` to `skippedInlineIndices`.
    - Else if `findInlineTrailingCutOffset(p, allowExplicitPs = false, allowChapterEnd = false, allowSiteCredit = true, isTailWindow = false)` finds `rawOffset`: if `p.substring(0, rawOffset).trimEnd()` is blank, retain original non-blank `p` and add `i` to `skippedInlineIndices`; else replace `ttsParagraphs[i]` with trimmed prefix, mark `contentModified = true`, increment `inlineTrimmedSegmentCount`.
  - **Speakable-floor & trailing-fold guard**: if `skippedInlineIndices.size >= finalCutIndex`, clear `skippedInlineIndices` so at least 1 paragraph remains speakable. Fold any contiguous trailing `skippedInlineIndices` at the end of `0 until finalCutIndex` into `finalCutIndex` (while keeping `finalCutIndex >= 1`) so the last paragraph of `ttsParagraphs` is never in `skippedInlineIndices`.
- **Counting & Reference Semantics**:
  - `skippedParagraphCount = tailDroppedParagraphCount + skippedInlineIndices.size + inlineTrimmedSegmentCount`.
  - `ttsContent = if (!contentModified && skippedInlineIndices.isEmpty() && tailDroppedParagraphCount == 0) processedContent else ttsParagraphs.joinToString("\n\n")` (preserving `TC-15` `assertSame` when nothing changed, while ensuring trimmed text is always emitted!).

#### 2.3 Atomic TTS Sync & Unified Chapter Finish (`TtsPlaybackStateMachine`, `TtsService`, `TtsManager`, `ReaderViewModel`)

- **`TtsPlaybackStateMachine.kt` (`companion object`)**:
  - `fun findNextSpeakableIndex(fromIndex: Int, totalParagraphs: Int, skippedIndices: Set<Int>): Int?`
  - `fun findPrevSpeakableIndex(fromIndex: Int, skippedIndices: Set<Int>): Int?`
- **`TtsService.kt`**:
  - Private `skippedParagraphIndices: Set<Int> = emptySet()`, cleared in `setContent`, `setContentForAutoAdvance`, `setContentPaused`, and replaced atomically in 4-arg `updateContentPreservingState`.
  - `fun setSkippedParagraphIndices(indices: Set<Int>)` stores `indices.filter { it in paragraphs.indices }.toSet()`.
  - Keep 3-arg `updateContentPreservingState(text, chapterTitle, targetIndex)` delegating to 4-arg `updateContentPreservingState(text, chapterTitle, targetIndex, skippedIndices: Set<Int>)`.
  - 4-arg `updateContentPreservingState` sets `skippedParagraphIndices` and resolves `findNextSpeakableIndex(clampedTarget, paragraphs.size, skippedParagraphIndices)` **BEFORE** calling `speakCurrent()` (resolving `[MAJOR-01]` Timeline 1!).
  - Unified helper `private fun finishChapterForAutoAdvance(chapterTitleOverride: String? = null)` sets `currentIndex = (paragraphs.size - 1).coerceAtLeast(0)`, updates `_state` (`currentParagraph = currentIndex`, `totalParagraphs = paragraphs.size`, `isPlaying = false`, `isPaused = false`, optional `chapterTitle`), calls `stateMachine.startAutoAdvanceBuffering()`, and calls `syncPlayerState()`. Invoked consistently by `onDone()`, `play()`, `updateContentPreservingState()` (when `wasPlaying` and no speakable paragraph remains), and `speakCurrent()` (when looping past blank `TtsTextPreprocessor.preprocess(...)` text reaches chapter end).
  - `seekAndPlay(index)` removes `index` from `skippedParagraphIndices` so explicitly long-pressing an inline-skipped credit plays it immediately; `nextParagraph()` / `prevParagraph()` use `findNextSpeakableIndex` / `findPrevSpeakableIndex`.
- **`TtsManager.kt`**:
  - Add `private var pendingSkippedParagraphIndices: Set<Int>? = null`, `fun setSkippedParagraphIndices(indices: Set<Int>)`, and 4-arg `updateContentPreservingState(text, chapterTitle, targetIndex, skippedIndices: Set<Int>)` (keeping 3-arg overload untouched for `ReaderViewModelTest.kt:1070,1078`).
  - Unbound `setContent`, `setContentForAutoAdvance`, `setContentPaused`: ALWAYS clear `pendingSkippedParagraphIndices = null`, `pendingSeekParagraphIndex = null`, and `pendingSeekAndPlayIndex = null` (plus the other two conflicting `pending*Content` slots).
  - Unbound 3-arg & 4-arg `updateContentPreservingState`: clear `pendingAutoAdvanceContent = null`, `pendingPausedContent = null`, `pendingSeekAndPlayIndex = null`; set `pendingContent = text to chapterTitle`, `pendingSeekParagraphIndex = targetIndex`, and `pendingSkippedParagraphIndices = skippedIndices.takeIf { it.isNotEmpty() }`.
  - `shutdown()`: clear `pendingSkippedParagraphIndices = null`, `pendingSeekParagraphIndex = null`, `pendingContent = null`, `pendingAutoAdvanceContent = null`, `pendingPausedContent = null`.
  - `onServiceConnected`: apply pending settings → pending content → `pendingSkippedParagraphIndices` → `pendingSeekParagraphIndex` → `pendingSeekAndPlayIndex` / `pendingPlay`.
- **`ReaderViewModel.kt`**:
  - Track `appliedTtsSkippedInlineIndices: Set<Int> = emptySet()` (reset on `loadChapter` and `wasFullContent` override).
  - In `reprocessCurrentChapter()` (`[MAJOR-02]`):
    - `val effectiveSkippedCount = if (wasFullContent) 0 else processedChapter.ttsSkippedParagraphCount`
    - `val effectiveSkippedInlineIndices = if (wasFullContent) emptySet() else processedChapter.ttsSkippedInlineIndices`
    - When `isTtsIdle`: call 2-arg `ttsManager.setContent(processedChapter.ttsContent, title)` and if `effectiveSkippedInlineIndices.isNotEmpty()` call `ttsManager.setSkippedParagraphIndices(effectiveSkippedInlineIndices)`.
    - When `!isTtsIdle`: if `effectiveSkippedInlineIndices.isEmpty()`, call 3-arg `ttsManager.updateContentPreservingState(textToLoad, title, targetParagraph)`; else call 4-arg `ttsManager.updateContentPreservingState(textToLoad, title, targetParagraph, effectiveSkippedInlineIndices)`.
  - In `loadChapter()`: call existing 2-arg `setContent*`, and if `processedChapter.ttsSkippedInlineIndices.isNotEmpty()` call `ttsManager.setSkippedParagraphIndices(...)` before `ttsManager.play()`.
  - In `ttsSeekAndPlay(index)`: if `index >= appliedTtsParagraphCount`, reload full content (clearing `appliedTtsSkippedInlineIndices`); else if `index in appliedTtsSkippedInlineIndices`, remove `index` from `appliedTtsSkippedInlineIndices` and decrement `state.ttsSkippedParagraphCount` without reloading unfiltered content or wiping the tail cut, then call `ttsManager.seekAndPlay(index)`.
- **Vietnamese UI Copy (`TtsAuthorNoteSkipSection.kt` & `SettingsScreen.kt`)**:
  - `SettingsScreen.kt:570`: `"Tự động bỏ phần PS, cảm ơn, cầu phiếu và chữ ký nhúng/dịch khi nghe TTS"`
  - `TtsAuthorNoteSkipSection.kt:60`: `"Tự động bỏ phần PS, cảm ơn, cầu phiếu và chữ ký nhúng/dịch khi nghe"`
  - `TtsAuthorNoteSkipSection.kt:76`: `"Đã tự động bỏ qua $skippedParagraphCount đoạn lời tác giả / chữ ký nguồn cho TTS"`

## Technical Plan

- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/components/LazyScrollHelpers.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/explore/ExploreScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/downloads/DownloadsScreen.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNotePatterns.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsPlaybackStateMachine.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/TtsAuthorNoteSkipSection.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/ui/components/LazyScrollHelpersTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/search/SearchViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelperTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/TtsManagerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/TtsPlaybackStateMachineTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt`
- `[MODIFY]` `docs/architecture.md`
- `[MODIFY]` `docs/changelog.md`
- `[MODIFY]` `docs/lessons-learned.md`
- `[MODIFY]` `docs/plans/README.md`

### Steps

- [ ] Step 1: Create `LazyScrollHelpers.kt` with `shouldTriggerLoadMore(...)` guarding `totalItemsCount <= 0` and `lastVisibleItemIndex == null`.
- [ ] Step 2: Update `ExploreScreen.kt`, `SearchScreen.kt`, `SearchViewModel.kt`, `HomeScreen.kt`, and `DownloadsScreen.kt` to remove per-item `AnimatedVisibility` + `animatedKeys` + `LaunchedEffect`, initialize `SearchScreen`'s `textFieldValue` from `state.query.ifEmpty { initialQuery }`, add explicit `contentType` and hoisted `LazyListState` where missing, wire `shouldTriggerLoadMore`, and guard `initialQuery` via `SearchViewModel.initializeQueryIfNeeded`.
- [ ] Step 3: Run Tier 1 compile check (`.\gradlew.bat compileDebugKotlin`).
- [ ] Step 4: Create `TtsAuthorNotePatterns.kt` with cluster-tracked `buildIndexedNormalizedText`, full Unicode/invisible/fullwidth normalization, `p\s*\.\s*s` / `p\s*/\s*s` matching, false-positive-safe Group D VietPhrase idioms (without bare `"tăng thêm"` / `"mỗi ngày"` in `CANH_CTX`), two-tier Group A3 site attribution credit matchers (`<= 200` chars + single-sentence/non-narrative guards), and apostrophe-safe / punctuation-delimited `findInlineTrailingCutOffset`.
- [ ] Step 5: Refactor `TtsAuthorNoteSkipHelper.kt` (`<= 350` lines) to delegate to `TtsAuthorNotePatterns`, include Group A3 inside `isValidTailSuffixFrom`, enforce full-paragraph-only separator rollback, support multi-line `\n` and inline trailing tail trimming with `contentModified` + accurate `skippedParagraphCount`, raise `MAX_TAIL_PARAGRAPHS` to `15`, and produce zero-desync `skippedInlineIndices` with strict non-blank placeholder preservation for body/header credits.
- [ ] Step 6: Add `findNextSpeakableIndex` / `findPrevSpeakableIndex` to `TtsPlaybackStateMachine.kt`; wire 4-arg atomic `updateContentPreservingState`, `skippedParagraphIndices`, and unified `finishChapterForAutoAdvance` into `TtsService.kt`; add 4-arg `updateContentPreservingState`, `pendingSkippedParagraphIndices`, and complete unbound/shutdown queue clearing into `TtsManager.kt`; integrate atomic active-TTS reprocessing, accurate `effectiveSkippedCount`, and updated Vietnamese UI strings into `ReaderViewModel.kt`, `TtsAuthorNoteSkipSection.kt`, and `SettingsScreen.kt`.
- [ ] Step 7: Write and run all JUnit 5 tests (`LazyScrollHelpersTest`, `SearchViewModelTest`, `TtsAuthorNoteSkipHelperTest`, `TtsManagerTest`, `TtsPlaybackStateMachineTest`, `ReaderViewModelTest`), then run full Tier 2 verification (`ktlintCheck`, `:app:lint`, `testDebugUnitTest`, `assembleDebug`).
- [ ] Step 8: Sync documentation (`docs/architecture.md`, `docs/changelog.md`, `docs/lessons-learned.md`, `docs/plans/README.md`) and run `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`.

## Risks → Technical Controls

| Risk | Severity | Technical Control |
| :--- | :---: | :--- |
| Active TTS playback in `reprocessCurrentChapter()` speaks a skipped credit before `setSkippedParagraphIndices` runs, or unbound chapter switch leaks stale `pendingSkippedParagraphIndices` | High | Add atomic 4-arg `updateContentPreservingState(text, title, targetIndex, skippedIndices)` on `TtsManager` & `TtsService` (applying `skippedParagraphIndices` and advancing `currentIndex` before `speakCurrent()`), keep 3-arg overload for `emptySet()`, and clear `pendingSkippedParagraphIndices`, `pendingSeekParagraphIndex`, and `pendingSeekAndPlayIndex` in unbound `setContent*` / `updateContentPreservingState` / `shutdown()`. |
| `reprocessCurrentChapter()` zeroes out `ttsSkippedParagraphCount` for inline-skipped credits while TTS is playing/paused | High | Compute `effectiveSkippedCount = if (wasFullContent) 0 else processedChapter.ttsSkippedParagraphCount` and `effectiveSkippedInlineIndices = if (wasFullContent) emptySet() else processedChapter.ttsSkippedInlineIndices`. |
| NFD Vietnamese or leading `\u200B` causes normalized inline offset to slice into story prose, or blank body credit shifts `ReaderScreen` highlight off by 1 | High | Use cluster-tracked `buildIndexedNormalizedText` (`normText` + `normToRawStart: IntArray` with 1:1 space mapping); exclude mid-word apostrophes (`\p{L}'\p{L}`) from quote tracking; require explicit punctuation after inline `PS`; keep original non-blank placeholder in `ttsParagraphs[i]` + add `i` to `skippedInlineIndices` whenever stripping body credit lines yields blank text; filter removed lines before `joinToString("\n")` so `\n\n` is never synthesized. |
| Bare `"tăng thêm"` in `CANH_CTX` or unbounded body-wide Group A3 matching false-positives on normal narrative/xianxia sentences | High | Remove bare `"tăng thêm"` / `"mỗi ngày"` / `"đảng"` from `CANH_CTX` (use compound VietPhrase idioms in `OTHER_CLOSING_AUTHOR_REGEX`); enforce `<= 200` char cap, single-sentence/non-narrative clause guards, and two-tier Group A3 (moving `sưu tầm`/`chia sẻ`/`thực hiện` to tail-only with `bởi|tại|trên`); include Group A3 inside `isValidTailSuffixFrom`. |
| All-skipped or blank-preprocessed tail stalls `TtsService` (`isPlaying = true` with WakeLock held) or breaks `observeTtsForAutoAdvance` | High | Route `onDone`, `play()`, `updateContentPreservingState`, and `speakCurrent()` through a single `finishChapterForAutoAdvance()` helper that sets `currentIndex = (paragraphs.size - 1).coerceAtLeast(0)`, `isPlaying = false, isPaused = false`, and `stateMachine.startAutoAdvanceBuffering()`; fold contiguous trailing skipped indices into `finalCutIndex` in `TtsAuthorNoteSkipHelper`. |
| Preceding separator rollback cuts into story prose on a partial inline/multi-line trim, or `contentModified` is ignored when `filtered.size == splitParagraphs.size` | Medium | Gate `cutByMarkers -= 1` with `!isPartialParagraphTrim`; track `contentModified: Boolean` separately in `filterChapterForTts` so `processedContent` is returned by reference only when unchanged. |
| `TtsAuthorNoteSkipHelper.kt` (445 lines) exceeds `<= 450` line `util` file budget | Medium | Extract regexes, Unicode/cluster normalization, and inline-offset helpers into `internal object TtsAuthorNotePatterns` (`util/TtsAuthorNotePatterns.kt`), keeping both files under 350 lines. |

## Verification Plan

- **Unit test suites**:
  - `app/src/test/java/com/personal/apptruyen/ui/components/LazyScrollHelpersTest.kt`
  - `app/src/test/java/com/personal/apptruyen/ui/search/SearchViewModelTest.kt`
  - `app/src/test/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelperTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/TtsManagerTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/TtsPlaybackStateMachineTest.kt`
  - `app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt`
- **Tier 1 command**: `.\gradlew.bat compileDebugKotlin`
- **Tier 2 Android commands (PowerShell 5.1)**:
  `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`
- **Tier 2 Governance/Docs commands**:
  `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`
- **Wiring Probe**:
  - Verify `ExploreScreen.kt`, `SearchScreen.kt`, `HomeScreen.kt`, and `DownloadsScreen.kt` contain zero `animatedKeys` / per-item `AnimatedVisibility` wrappers inside `LazyVerticalGrid` / `LazyColumn`, and that `ExploreScreen` & `SearchScreen` call `shouldTriggerLoadMore(...)`.
  - Verify `ReaderViewModel.reprocessCurrentChapter()` invokes 4-arg `ttsManager.updateContentPreservingState(..., effectiveSkippedInlineIndices)` when `effectiveSkippedInlineIndices.isNotEmpty()` and 3-arg overload when empty, and that `TtsService` invokes unified `finishChapterForAutoAdvance()` across all 4 termination paths.
- **Negative Probe**:
  - Verify `shouldTriggerLoadMore(lastVisibleItemIndex = null, totalItemsCount = 0, ...)` returns `false`.
  - Verify `TtsAuthorNoteSkipHelper` rejects `"Đến canh hai, quân địch bất ngờ tăng thêm viện binh."`, `"Đêm đã vào canh ba, gió lạnh càng tăng thêm vẻ thê lương."`, `"Mỗi ngày đến canh ba, hắn đều tu luyện."`, `"Hắn mua một chiếc máy (PS5 mới ra) cho em trai."`, `"Truyện được sưu tầm từ dân gian kể rằng có một vị tiên nhân."`, `"Truyện được dịch bởi một học giả đời Đường, lưu truyền qua nhiều thế hệ. Về sau bản thảo bị thất lạc."`, and `"\"Truyện được dịch bởi sư phụ ta.\""`.
  - Verify NFD Vietnamese + leading `\u200B` inline cut slices at exact raw boundary with zero story-character loss, and all-credit multi-line body paragraph retains non-blank placeholder + `skippedInlineIndices` with zero `\n\n` synthesis.
- **Manual Device QA Checklist (after build)**:
  1. Scroll down 40+ items on `SearchScreen` and `ExploreScreen`, tap a story to open `StoryDetailScreen`, press Back → exact story remains in view with zero upward jump, no 1-frame empty search box flash, and no unwanted `loadMore` spinner.
  2. Switch between `"Đang đọc"` and `"Thống kê"` on `HomeScreen` and return from `StoryDetailScreen` on `HomeScreen` & `DownloadsScreen` → exact scroll position preserved.
  3. Play TTS on chapters containing Screenshot 1/2 author notes (including merged lines) and `"Truyện được nhúng bởi..."` / `"Truyện được dịch bởi..."` at chapter start, middle, and tail, and toggle `"Bỏ qua lời tác giả cuối chương"` OFF → ON while actively playing → TTS skips notes/credits immediately without speaking them aloud, badge displays accurate count, `ReaderScreen` highlight stays 1:1 aligned, and chapter auto-advances cleanly.

## Test Contract

| # | Behavior | Input | Expected Outcome / Vietnamese Error |
| :--- | :--- | :--- | :--- |
| TC-01 | Frame-0 unmeasured lazy layout must not trigger `loadMore` | `shouldTriggerLoadMore(lastVisibleItemIndex = null, totalItemsCount = 0, prefetchDistance = 4, isLoading = false, isLoadingMore = false, canLoadMore = true)` | Returns `false` (prevents spurious pagination on Back navigation). |
| TC-02 | Measured lazy layout triggers `loadMore` only within threshold | `lastVisibleItemIndex = 16, totalItemsCount = 20, prefetchDistance = 4, canLoadMore = true` vs `lastVisibleItemIndex = 5` | Returns `true` at index 16, `false` at index 5, `false` when `isLoadingMore = true` or `canLoadMore = false`. |
| TC-03 | `SearchViewModel.initializeQueryIfNeeded` is idempotent on Back | Call `initializeQueryIfNeeded("tu tien")` twice (simulating Back re-entry) | `repository.searchStories` called exactly once; second call is a no-op preserving results and page state. Blank input triggers 0 calls. |
| TC-04 | Invisible / zero-width / fullwidth PS & author notes are cut | Tail paragraphs with `\u200BPS. Quyển sách này...`, `\uFEFF\u3000(PS: ...)`, `ＰＳ．Cà chua sửa lại...`, `PS。Cầu phiếu`, `PＳ. Mai bù`, `★ PS: ...` | All detected as explicit author notes and cut from TTS output. |
| TC-05 | `TextFormatHelper` `p.s:` → `p. s:` end-to-end pipeline cut | Raw chapter ending with `\n\np.s: Quyển sách này cho điểm vấn đề...` and `\n\nP.s. Mai hai canh` processed through `TextFormatHelper.formatChapter` → `TtsManager.splitIntoParagraphs` → `filterChapterForTts` | Author note paragraph cut (`skippedParagraphCount == 1`), `ttsContent` omits `p. s:`. |
| TC-06 | Single-`\n` merged tail paragraph preserves story line, strips note/credit, and does NOT roll back preceding separator | Tail paragraphs `[..., "---", "Hắn quát: \"Đồ khốn!\"\nPS. Quyển sách này cho điểm vấn đề..."]` and `"Hắn đóng cửa.\nTruyện được nhúng bởi Wikidich."` | Story line (`"Hắn quát: \"Đồ khốn!\""` / `"Hắn đóng cửa."`) preserved at exact same index (preceding `"---"` NOT rolled back onto story text); trailing note/credit stripped; `skippedParagraphCount == 1`; `ttsContent != processedContent`. |
| TC-07 | `<br>`-flattened inline trailing `(PS: ...)` / `PS. ...` / `( tấu chương xong )` / site credit trimmed with exact raw cluster mapping (including NFD + `\u200B` + apostrophe) | Tail paragraphs: (a) `"Hắn rớt xuống... (PS: Quyển sách này mỗi ngày đều là hai canh... )"`; (b) NFD-decomposed `"\u200B" + Normalizer.normalize("Kha'Zix nhẹ nhàng tiến lên phía trước...", NFD) + "  (PS: Mai hai canh)"`; (c) `"Hắn bước vào trận. Truyện được dịch bởi Nhóm ABC."` | Cluster-tracked mapping slices at exact raw boundary with ZERO lost characters from NFD Vietnamese prose or apostrophe word `Kha'Zix`; trailing note/credit stripped; `skippedParagraphCount == 1`; `ttsContent` updated. |
| TC-08 | Screenshot 2 VietPhrase Group D idioms without `(PS:` prefix are cut, and trailing site credit preserves preceding Group C/D suffix validity | (a) Tail paragraph `"Quyển sách này mỗi ngày đều là hai canh, đừng nói ta là canh một đảng, thời gian đổi mới là mười hai giờ rưỡi trưa... Sách mới kỳ đổi mới có thể sẽ chậm một chút, tại bảng truyện mới chờ lâu sẽ, lên khung lại tăng thêm, mặt khác sách mới cái gì đều cầu a..."`; (b) Group C thank-you paragraph followed by `"Truyện được nhúng bởi Wikidich."` | (a) Matched by Group D and cut; (b) `isValidTailSuffixFrom` recognizes trailing Group A3 credit so both the Group C note and the credit are cut. |
| TC-09 | Site embed / translation / attribution credits at tail are truncated | Tail paragraphs with `Truyện được nhúng bởi...`, `Truyện được dịch bởi...`, `Truyện được convert/biên tập/edit/đăng tải/cập nhật/sưu tầm/chia sẻ/tổng hợp/thực hiện bởi...`, `[Truyện được dịch bởi ABC]`, `Bản dịch thuộc về nhóm XYZ` | Cut cleanly at tail; `ttsParagraphs` excludes all credit lines. |
| TC-10 | Start/middle site credits use `skippedInlineIndices` without shifting paragraph indices or synthesizing `\n\n` | (a) 8-paragraph chapter with `"Truyện được nhúng bởi ABC."` at index `0` and `"Truyện được dịch bởi XYZ."` at index `3`; (b) body multi-line paragraph `"Truyện được nhúng bởi A.\nTruyện được dịch bởi B."` (all-credit lines) and `"Truyện được nhúng bởi A.\nHắn mở cửa.\nTruyện được dịch bởi B."` (mixed lines); (c) chapter containing only credits | (a) `ttsParagraphs.size == 8`, `skippedInlineIndices == setOf(0, 3)`, `skippedParagraphCount == 2`; (b) all-credit paragraph retains non-blank placeholder + adds index to `skippedInlineIndices`, mixed paragraph keeps `"Hắn mở cửa."` with zero `\n\n` (`TtsManager.splitIntoParagraphs(ttsContent).size == splitParagraphs.size`); (c) keeps `>= 1` speakable paragraph. |
| TC-11 | Zero false positives on normal dialogue, gaming/tech `(PS5 ...)`, xianxia `"canh ... tăng thêm"`, and narrative prose mentioning translation/collection | Tail & body paragraphs: `"\"Truyện được dịch bởi sư phụ ta.\""`, `"Hắn nhớ lại thời kỳ đổi mới của thành phố."`, `"Thợ mộc dựng lên khung gỗ mới."`, `"Hắn nói: \"PS là tên gọi tắt.\""`, `"Hắn mua một chiếc máy (PS5 mới ra) cho em trai."`, `"Đến canh hai, quân địch bất ngờ tăng thêm viện binh."`, `"Đêm đã vào canh ba, gió lạnh càng tăng thêm vẻ thê lương."`, `"Mỗi ngày đến canh ba, hắn đều ra sau núi tu luyện."`, `"Truyện được sưu tầm từ dân gian kể rằng có một vị tiên nhân."`, `"Truyện được dịch bởi một học giả đời Đường, lưu truyền qua nhiều thế hệ. Về sau bản thảo bị thất lạc."`, `"Hắn cầm bản dịch cũ trong tay."` | Zero paragraphs cut, zero inline trim, `skippedInlineIndices.isEmpty()`, `skippedParagraphCount == 0`, `assertSame(processedContent, result.ttsContent)`. |
| TC-12 | `TtsPlaybackStateMachine` speakable index helpers skip credit indices cleanly | `findNextSpeakableIndex` / `findPrevSpeakableIndex` with `skippedIndices = setOf(0, 3)` and trailing skip `{4}` on `total = 5` | `next(0) == 1`, `next(3) == 4` (or `null` when `4` skipped), `prev(3) == 2`, `prev(0) == null`. |
| TC-13 | `TtsManager` pending queue applies `skippedParagraphIndices` in order, clears stale pending state across unbound chapter switches & `shutdown()`, and supports 4-arg `updateContentPreservingState` | (a) Unbound `setContent(ch1)` + `setSkippedParagraphIndices(setOf(0))` + `play()` → bind; (b) unbound `setContent(ch1)` + `setSkippedParagraphIndices(setOf(0))` + `seekToParagraph(2)` then `setContent(ch2)` → bind; (c) unbound `setContentForAutoAdvance` then 4-arg `updateContentPreservingState(text, title, 1, setOf(0))` → bind; (d) bound 4-arg `updateContentPreservingState` delegates to 4-arg `svc.updateContentPreservingState`; (e) `shutdown()` clears pending queues | (a) `setContent` → `setSkippedParagraphIndices(setOf(0))` → `play()`; (b) `ch2` binds with ZERO calls to `setSkippedParagraphIndices` or `seekToParagraph` (stale Chapter 1 state cleared); (c) stale auto-advance cleared, `setSkippedParagraphIndices(setOf(0))` applied before `seekToParagraph(1)`; (d) 4-arg service overload invoked atomically; (e) no stale pending state survives `shutdown()`. |
| TC-14 | `ReaderViewModel` wires inline & tail credit skipping across initial load, active-TTS reprocessing, long-press seek, and toggle OFF/ON | Chapter with `"Truyện được nhúng bởi Wikidich."` at index `0` + tail `PS.` note: (a) initial load; (b) long-press normal index `2` and skipped index `0`; (c) toggle `ToggleTtsSkipAuthorNote` OFF → ON while TTS is actively playing index `0` (`isPlaying = true`) | (a) Visual `state.paragraphs` keeps all paragraphs, `setSkippedParagraphIndices(setOf(0))` called, `ttsSkippedParagraphCount == 2`; (b) seeking `2` preserves tail cut & inline skip, seeking `0` decrements count by 1 and plays `0` without wiping tail cut; (c) toggling OFF calls 3-arg `updateContentPreservingState` (`ttsSkippedParagraphCount == 0`), toggling ON while playing calls atomic 4-arg `updateContentPreservingState(..., setOf(0))` and immediately restores `ttsSkippedParagraphCount == 2` (badge remains visible!). |

## Audit History

<!-- Reviewer appends "### Audit Run N" below. Do not edit sections above. -->

### Audit Run 1

[REVIEWER_MODEL: inherit]

- **Date:** 2026-12-08
- **Target Revision:** Revision 1
- **Verifier Signal:** `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK` (orchestrator-supplied `verify-plan.mjs` output, independently corroborated against `[SRC]` `scripts/verify-plan.mjs:9-41` and `.agents/scripts/plan-scope.js:15-22`, where `TtsService` matches `CRITIC_TRIGGER_RE`).

#### 1. Prior Findings Verification

No prior Audit Runs exist (Audit Run 1).

#### 2. Fresh Findings (`Critic Floor >= 3`)

- **`[MAJOR-01]` — Playback race in `reprocessCurrentChapter` + `TtsService.updateContentPreservingState` and stale `pendingSkippedParagraphIndices` leak across unbound chapters**
  - **Evidence (`[SRC]`):**
    1. `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:487-509`: `updateContentPreservingState(text, chapterTitle, targetIndex)` calls `tts?.stop()`, replaces `paragraphs`, sets `currentIndex`, and **immediately invokes `speakCurrent()` when `wasPlaying == true`** before returning.
    2. Under the plan (`Caller-First Design Sketch`, lines 148–149), `TtsService.updateContentPreservingState` clears `skippedParagraphIndices`, while `ReaderViewModel` (`ReaderViewModel.kt:676-680`) only calls `ttsManager.setSkippedParagraphIndices(indices)` *after* `updateContentPreservingState` returns. Consequently, toggling `ToggleTtsSkipAuthorNote` (OFF → ON), `ToggleAutoFormat`, or `ToggleTextReplacement` while TTS is actively playing on (or shifted onto) an inline site credit index immediately speaks the credit aloud with `skippedParagraphIndices` empty, and `setSkippedParagraphIndices` does not even define re-advancing active playback.
    3. `app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt:109-136,157-208`: Because `ReaderViewModel` only calls `ttsManager.setSkippedParagraphIndices(indices)` when `indices.isNotEmpty()` (plan line 148), switching while unbound from Chapter 1 (has inline credit at index `0` → `pendingSkippedParagraphIndices = setOf(0)`) to Chapter 2 (0 inline credits → `setSkippedParagraphIndices` not called) will apply Chapter 1's stale `setOf(0)` onto Chapter 2 during `onServiceConnected` unless `setContent` / `setContentForAutoAdvance` / `setContentPaused` / `updateContentPreservingState` explicitly clear `pendingSkippedParagraphIndices = null` (as well as stale `pendingSeekParagraphIndex = null` and `pendingSeekAndPlayIndex = null` in `setContent*` and `shutdown()`).
  - **Required Plan Fix:**
    1. Keep the 3-arg `updateContentPreservingState(text, chapterTitle, targetIndex)` overload for `skippedIndices.isEmpty()` (preserving 100% MockK compatibility with `ReaderViewModelTest.kt:1070,1078`), and add a 4-arg overload `updateContentPreservingState(text, chapterTitle, targetIndex, skippedIndices: Set<Int>)` on `TtsManager` and `TtsService` that sets `skippedParagraphIndices = skippedIndices` and advances `currentIndex` to the first speakable index `>= targetIndex` (or finishes the chapter if none) **before** calling `speakCurrent()`.
    2. Explicitly require clearing `pendingSkippedParagraphIndices = null`, `pendingSeekParagraphIndex = null`, and `pendingSeekAndPlayIndex = null` in unbound `setContent` / `setContentForAutoAdvance` / `setContentPaused` (and clearing `pendingSkippedParagraphIndices = null` in `shutdown()`), and expand `TC-13` / `TC-14` to verify both unbound chapter-switch clearing and active-playback reprocessing.

- **`[MAJOR-02]` — `ReaderViewModel.reprocessCurrentChapter()` zeroes out `ttsSkippedParagraphCount` for inline-skipped credits whenever TTS is playing or paused**
  - **Evidence (`[SRC]`):**
    1. `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:643-666`:
       `val effectiveSkippedCount = if (isTtsIdle) processedChapter.ttsSkippedParagraphCount else (processedChapter.paragraphs.size - appliedTtsParagraphCount).coerceAtLeast(0)`
    2. Start/middle site credits are intentionally retained inside `ttsParagraphs` so `ttsParagraphs.size == paragraphs.size` (preserving 1:1 `ReaderScreen.kt:184,704` alignment, plan line 146 & `TC-10`). When TTS is playing or paused (`!isTtsIdle && !wasFullContent`), `paragraphs.size - appliedTtsParagraphCount` evaluates to `0` for chapters with inline-skipped credits, silently wiping `state.ttsSkippedParagraphCount` to `0` and hiding the UI badge in `TtsAuthorNoteSkipSection.kt:70-82`.
  - **Required Plan Fix:**
    1. Specify updating `ReaderViewModel.reprocessCurrentChapter()` to compute `val effectiveSkippedCount = if (wasFullContent) 0 else processedChapter.ttsSkippedParagraphCount` and `val effectiveSkippedInlineIndices = if (wasFullContent) emptySet() else processedChapter.ttsSkippedInlineIndices`.
    2. Cover active-TTS reprocessing on a chapter with inline site credits in `TC-14`.

- **`[MAJOR-03]` — Unspecified raw-to-normalized char-offset mapping, apostrophe/PS5 inline traps, and blank-paragraph index-desync risk in `findInlineTrailingCutOffset` & body multi-line stripping**
  - **Evidence (`[SRC]`):**
    1. `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt:145-148` & plan lines 107, 116–121: `normalizeForMatching` strips invisible chars (`\u200B-\u200F`, `\u2060`, `\uFEFF`, `\u00AD`), applies `Normalizer.Form.NFC` + lowercase, and normalizes spaces, yet `findInlineTrailingCutOffset` only states `// char-index mapped onto raw string` without defining the mapping algorithm. On NFD Vietnamese paragraphs (where NFC shrinks UTF-16 length per diacritic) or paragraphs containing leading `\u200B` / multiple spaces before the note, a normalized offset slices into the middle of story text when applied to `raw`.
    2. `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt:59-60,71-72`: `DIALOGUE_OPEN_QUOTES` / `DIALOGUE_CLOSE_QUOTES` include ASCII `'`, and `EXPLICIT_SHORT_PREFIX_REGEX` allows trailing `\s` after `ps[1-5]?`. Reusing `'` as a quote toggle inside `findInlineTrailingCutOffset` breaks on contractions/apostrophes (`It's`, `Kha'Zix`), while allowing bare whitespace after `ps[1-5]?` inline risks false-matching gaming/tech text like `(PS5 mới ra)`.
    3. `app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt:334-346`: `splitIntoParagraphs` splits on `\n\s*\n` and drops blank entries (`filter { it.isNotBlank() }`). In body/header processing (`0 until finalCutIndex`, plan lines 143–146), if a multi-line paragraph contains *only* site-credit lines (0 story lines left) or an inline body credit leaves a blank prefix, setting `ttsParagraphs[i] = ""` (or replacing a middle line with `""` creating `\n\n`) causes `TtsService`'s `splitIntoParagraphs(ttsContent)` to drop/split paragraphs and shift every subsequent index off by 1 (`ReaderScreen.kt:184,704`).
  - **Required Plan Fix:**
    1. Specify a cluster-tracked index map (`normText` + `normToRawIndex: IntArray`, normalizing per base+combining-mark cluster via NFC, skipping invisible chars without shifting mapped raw start indices, and mapping Unicode spaces 1:1 to `' '` rather than collapsing before regex `\s+`) and add an NFD + leading-`\u200B` inline-cut test to `TC-07`.
    2. Exclude mid-word apostrophes (`\p{L}'\p{L}`) from inline quote tracking, and require explicit punctuation separators (`[:.\-–—!~]`, never bare `\s`) for inline `PS` / `P.S` / `P/S` triggers in `findInlineTrailingCutOffset`.
    3. Explicitly specify that if stripping credit lines or an inline credit from body paragraph `i` yields blank text, paragraph `i` MUST keep its original non-blank placeholder in `ttsParagraphs[i]` and add `i` to `skippedInlineIndices` (and multi-line filtering must filter removed lines before `joinToString("\n")`, never producing `\n\n`).

- **`[MAJOR-04]` — False-positive risk from bare `"tăng thêm"` in `CANH_CTX` and unbounded body-wide Group A3 site-credit matching**
  - **Evidence (`[SRC]`):**
    1. `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt:118-124` and `app/src/test/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelperTest.kt:310-315`: `CANH_UPDATE_CONTEXT_REGEX` matches any `CANH_TOKEN` (`canh một/hai/ba/tư/năm`, `canh 1..5`, `đệ nhất..ngũ canh`) within 30 chars of `CANH_CTX`. Adding bare `"tăng thêm"` to `CANH_CTX` (plan line 20) causes false positives on ordinary xianxia/historical sentences combining night-watch time with the common verb `"tăng thêm"` (e.g., `"Đến canh hai, quân địch bất ngờ tăng thêm viện binh."` or `"Đêm đã vào canh ba, gió lạnh càng tăng thêm vẻ thê lương."`).
    2. Unlike Groups A1/A2/B/C/D (tail-window only), Group A3 (`isSiteAttributionCreditParagraph` + inline body credits) scans every body paragraph (`0 until finalCutIndex`, plan lines 143–146), yet defines no max-length cap, includes broad narrative verbs (`sưu tầm`, `chia sẻ`, `thực hiện`) paired with `từ`/`của`/`bởi` (plan line 114), and does not clarify whether `isSiteAttributionCreditParagraph` is recognized inside `isValidTailSuffixFrom` (`TtsAuthorNoteSkipHelper.kt:219-237`) so tail credits do not invalidate preceding Group C/D notes.
  - **Required Plan Fix:**
    1. Remove bare `"tăng thêm"` from `CANH_CTX` (match compound idioms `"lên khung lại tăng thêm"`, `"tăng thêm chương"`, `"tăng thêm canh"` instead) and add historical `"canh hai/ba ... tăng thêm"` negative cases to `TC-11`.
    2. Add a strict length guard (`<= 200` chars) and tighter body-wide clause constraints for Group A3 (restricting broad narrative verbs like `sưu tầm`/`chia sẻ`/`thực hiện` away from general story prose such as `"Truyện được sưu tầm từ dân gian kể rằng..."` or long multi-sentence narrative paragraphs starting with `"Truyện được dịch bởi một học giả đời Đường..."`), explicitly include `isSiteAttributionCreditParagraph` in `isValidTailSuffixFrom`, and add those negative prose cases to `TC-11`.

- **`[MINOR-01]` — Advisory polish: `TtsService.speakCurrent()`/`play()` termination on all-blank/all-skipped tails, separator rollback boundary, `SearchScreen` 1-frame query flash, and Vietnamese UI copy**
  - **Evidence (`[SRC]`):**
    1. `TtsService.kt:511-523,665-679`: When `speakCurrent()` loops past blank preprocessed text (e.g., `"---"` as the last paragraph) or `play()` starts with no remaining speakable index, it must invoke the same chapter-finish path (`currentIndex = (paragraphs.size - 1).coerceAtLeast(0)`, `isPlaying = false, isPaused = false`, `stateMachine.startAutoAdvanceBuffering()`, `syncPlayerState()`) rather than leaving `isPlaying = true` with WakeLock/SilentPlayer held indefinitely.
    2. `TtsAuthorNoteSkipHelper.kt:317-319`: Ensure preceding-separator rollback (`cutByMarkers -= 1`) runs only on full-paragraph cuts, never when paragraph `i` keeps trimmed story text (`cutIndex = i + 1`).
    3. `TtsAuthorNoteSkipSection.kt:58-82` & `SettingsScreen.kt:568-573`: Specify exact updated Vietnamese copy covering both end-of-chapter author notes and site embed/translation credits (replacing `"đoạn cuối chương"` in the badge when inline credits are skipped), and clarify whether inline/multi-line tail trimming increments `skippedParagraphCount`.
    4. `SearchScreen.kt:62`: Initialize `textFieldValue` with `TextFieldValue(state.query.ifEmpty { initialQuery })` to avoid a 1-frame empty search box flash on Back navigation.

#### 3. Mental Simulation Matrix (S1–S6)

| Scenario | Verdict | Evidence | Summary |
| :--- | :---: | :--- | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:20-27,106,126,153,165,171,173`; `01-coding.md:28`; `TtsAuthorNoteSkipHelper.kt:1-445` | No dependency upgrades, XML layouts, or banned APIs; extracting `TtsAuthorNotePatterns.kt` keeps both `util/` files under the `<= 450` line cap, while `ExploreScreen.kt` (393L), `SearchScreen.kt` (1057L), `HomeScreen.kt` (659L), and `DownloadsScreen.kt` (414L) all net-shrink. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `FAIL` | `[SRC]` `TtsService.kt:487-523,665-679`; `TtsManager.kt:109-136,157-208` | Fails on `[MAJOR-01]` (active playback in `updateContentPreservingState` speaks skipped paragraph before `setSkippedParagraphIndices`, and unbound chapter switch can leak stale `pendingSkippedParagraphIndices`) and `[MINOR-01]` (blank-text/all-skipped termination must invoke `startAutoAdvanceBuffering()`). |
| **S3 — Room 3 DB, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` `TtsAuthorNoteSkipHelper.kt:376-444`; `docs/architecture.md:202-253` | Zero changes to `AppDatabase` v9 schema, DAOs, `SettingsDataStore` keys, or `StoryTtsEndSkipConfig` JSON/ZIP backup format. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `FAIL` | `[SRC]` `ReaderViewModel.kt:643-681`; `ReaderScreen.kt:181-186,698-705`; `TtsManager.kt:334-368`; `ExploreScreen.kt:41-59,330-365`; `SearchScreen.kt:59-97,526-556`; `HomeScreen.kt:124-182,330-395`; `DownloadsScreen.kt:158-314`; `AppNavigation.kt:127-134,169-173,227-230` | Part 1 lazy-list scroll restoration design is verified sound across all 4 screens + `AppNavigation`. Part 2 fails S4 on `[MAJOR-01]` (non-atomic TTS update/pending queue), `[MAJOR-02]` (`effectiveSkippedCount` drops inline skips during active TTS reprocess), `[MAJOR-03]` (NFD/ZWSP offset drift & blank-paragraph desync breaking 1:1 `ReaderScreen` highlight), and `[MAJOR-04]` (false positives on `"canh ... tăng thêm"` and unbounded body-wide Group A3). |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `app/src/main/AndroidManifest.xml:25,35,42` | `usesCleartextTraffic="false"` and `TtsService`/`DownloadService` `exported="false"` remain untouched; no cookie/WebView/auth/manifest files modified. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `WikidichScraper.kt:338`; `ReaderViewModel.kt:565-615` | In-memory filtering in `processRawChapterContent` protects both online and already-downloaded offline chapters across active and deprecated Room sources without touching DB content or network/DoH layers. |

#### 4. Adversarial Timelines

```text
Timeline 1 (S2/S4 — Active-TTS Reprocess Audio Leak [MAJOR-01] & Zeroed Badge [MAJOR-02]):
T1: Chapter starts with index 0 = "Truyện được nhúng bởi Wikidich." while ttsSkipAuthorNoteEnabled == false; TTS is actively playing index 0.
T2: User toggles ToggleTtsSkipAuthorNote ON -> ReaderViewModel.reprocessCurrentChapter() runs (!isTtsIdle == true).
T3: ReaderViewModel computes effectiveSkippedCount = (paragraphs.size - appliedTtsParagraphCount) = 0 (hiding UI badge), then calls 3-arg ttsManager.updateContentPreservingState(ttsContent, title, 0).
T4: TtsService.updateContentPreservingState clears skippedParagraphIndices and immediately executes speakCurrent() on index 0 ("Truyện được nhúng bởi Wikidich.") BEFORE ReaderViewModel calls setSkippedParagraphIndices(setOf(0)).
Outcome: Skipped site credit is spoken aloud AND skip badge shows 0 -> FAIL.
```

```text
Timeline 2 (S4 — NFD Vietnamese Offset Drift & Body Multi-Line Credit Desync [MAJOR-03]):
T1: Tail paragraph is NFD Vietnamese text (60 UTF-16 chars raw, 44 chars NFC) ending with " (PS: Mai hai canh)" at raw index 60 (norm index 44).
T2: findInlineTrailingCutOffset returns norm index 44 without cluster-tracked raw mapping -> raw.substring(0, 44) truncates 16 chars of actual story prose.
T3: Separately, body paragraph 2 is "Truyện được nhúng bởi A.\nTruyện được dịch bởi B."; stripping credit lines yields "" -> TtsManager.splitIntoParagraphs drops blank entry -> TtsService paragraphs 3..N shift left by 1, misaligning ReaderScreen highlight & long-press seek for the entire chapter.
Outcome: Story truncation + 1:1 highlight desync -> FAIL.
```

```text
Timeline 3 (S4 — Xianxia False Positive on "canh ... tăng thêm" [MAJOR-04]):
T1: Tail paragraph 19 of a 20-paragraph xianxia chapter reads: "Đêm đã vào canh ba, linh khí trong động phủ càng tăng thêm nồng đậm."
T2: CANH_UPDATE_CONTEXT_REGEX matches "canh ba" within 30 chars of bare "tăng thêm" in CANH_CTX; isValidTailSuffixFrom(19) is trivially true at the final paragraph.
T3: Final story sentence of the chapter is silently cut from TTS playback.
Outcome: Normal narrative cut -> FAIL.
```

#### 5. Commands Executed

- **Note:** This read-only subagent environment has file-inspection tools only (no shell execution tool).
- Orchestrator-supplied verification command recorded: `node scripts/verify-plan.mjs docs/plans/2026-12-08-fix-scroll-jump-and-tts-author-note-filter-implementation-plan.md` → `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK` (corroborated via `[SRC]` `scripts/verify-plan.mjs:9-56` and `.agents/scripts/plan-scope.js:15-22`).
- Direct `[SRC]` inspections completed across 23 files (`ExploreScreen.kt`, `ExploreViewModel.kt`, `SearchScreen.kt`, `SearchViewModel.kt`, `HomeScreen.kt`, `HomeViewModel.kt`, `DownloadsScreen.kt`, `DownloadsViewModel.kt`, `AppNavigation.kt`, `StoryCardPremium.kt`, `TtsAuthorNoteSkipHelper.kt`, `TextFormatHelper.kt`, `TtsPlaybackStateMachine.kt`, `TtsService.kt`, `TtsManager.kt`, `TtsTextPreprocessor.kt`, `ReaderViewModel.kt`, `ReaderScreen.kt`, `TtsAuthorNoteSkipSection.kt`, `SettingsScreen.kt`, `WikidichScraper.kt`, `AndroidManifest.xml`, `app/build.gradle.kts`, plus unit test suites `TtsAuthorNoteSkipHelperTest.kt`, `ReaderViewModelTest.kt`, `TtsManagerTest.kt`, `SearchViewModelTest.kt`, `TtsTextPreprocessorTest.kt`).

**Verdict:** `BLOCKER 0 · MAJOR 4 · MINOR 1`

[CHANGES_REQUESTED]

### Audit Run 2

[REVIEWER_MODEL: inherit]

- **Date:** 2026-12-08
- **Target Revision:** Revision 2
- **Verifier Signal:** `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK` (orchestrator-supplied `verify-plan.mjs` output, corroborated via `[SRC]` `scripts/verify-plan.mjs:9-41` and `.agents/scripts/plan-scope.js:15-22`).

#### 1. Verification of Audit Run 1 Findings

| Finding | Status | Verification Evidence (`[SRC]`) |
| :--- | :---: | :--- |
| **`[MAJOR-01]`** | `FIXED` | Revision 2 lines 50–51, 193–213, 254, 262, 312–313 (`TC-13`, `TC-14`) verified against `[SRC]` `TtsService.kt:487-509`, `TtsManager.kt:109-136,157-208,311-326`, `ReaderViewModel.kt:669-681`, `ReaderViewModelTest.kt:1070,1078`: adds atomic 4-arg `updateContentPreservingState(..., skippedIndices)` (resolving `currentIndex` before `speakCurrent()`), preserves 3-arg overload for `emptySet()`, and clears `pendingSkippedParagraphIndices`, `pendingSeekParagraphIndex`, and `pendingSeekAndPlayIndex` in unbound `setContent*` / `updateContentPreservingState` / `shutdown()`. |
| **`[MAJOR-02]`** | `FIXED` | Revision 2 lines 49, 207–214, 254, 263, 313 (`TC-14`) verified against `[SRC]` `ReaderViewModel.kt:643-666` and `TtsAuthorNoteSkipSection.kt:70-82`: replaces `(paragraphs.size - appliedTtsParagraphCount)` with `if (wasFullContent) 0 else processedChapter.ttsSkippedParagraphCount` and tracks `appliedTtsSkippedInlineIndices` (including decrementing count on explicit `ttsSeekAndPlay` of an inline-skipped index). |
| **`[MAJOR-03]`** | `FIXED` | Revision 2 lines 107–115, 136–143, 176–186, 252–253, 264, 306 (`TC-07`), 309 (`TC-10`), 310 (`TC-11`) verified against `[SRC]` `TtsAuthorNoteSkipHelper.kt:59-60,71-72,145-148`, `TtsManager.kt:334-346`, `ReaderScreen.kt:181-186,698-705`: specifies cluster-tracked `buildIndexedNormalizedText` (`normText` + `normToRawStart: IntArray` with 1:1 space mapping), excludes mid-word apostrophes `\p{L}'\p{L}`, requires explicit punctuation after inline `PS`, preserves non-blank placeholder + `skippedInlineIndices` when body credit stripping yields blank text, and filters removed lines before `joinToString("\n")` (zero `\n\n` synthesis). |
| **`[MAJOR-04]`** | `FIXED` | Revision 2 lines 20–21, 144–158, 252–253, 265, 307 (`TC-08`), 310 (`TC-11`) verified against `[SRC]` `TtsAuthorNoteSkipHelper.kt:118-124,219-237` and `TtsAuthorNoteSkipHelperTest.kt:310-315`: removes bare `"tăng thêm"` / `"mỗi ngày"` / `"đảng"` from `CANH_CTX`, establishes two-tier Group A3 (`<= 200`/`<= 160` char cap, single-sentence + non-narrative guard, moving `sưu tầm`/`chia sẻ`/`thực hiện` to tail-only `bởi|tại|trên`), integrates Group A3 into `isValidTailSuffixFrom`, and locks all negative prose cases in `TC-11`. |
| **`[MINOR-01]`** | `FIXED` | Revision 2 lines 15, 41, 47, 99, 172–175, 185, 198, 215–218, 250, 266–267, 305 (`TC-06`) verified against `[SRC]` `TtsService.kt:511-523,665-679`, `TtsAuthorNoteSkipHelper.kt:317-319`, `TtsAuthorNoteSkipSection.kt:58-82`, `SettingsScreen.kt:568-573`, `SearchScreen.kt:62`: adds unified `finishChapterForAutoAdvance()`, gates separator rollback with `!isPartialParagraphTrim`, initializes `SearchScreen` `textFieldValue` from `state.query.ifEmpty { initialQuery }`, and defines exact Vietnamese UI copy + `skippedParagraphCount` formula. |

#### 2. Fresh Findings (`BLOCKER: 0 · MAJOR: 0 · MINOR: 3`)

- **`[MINOR-01]` — Lock inclusive `fromIndex` semantics for `findNextSpeakableIndex` / `findPrevSpeakableIndex` (`[SRC]` `TtsService.kt:359-364,496-508,548-574`; Plan lines 191–192, 197, 199, 311):**
  - Line 197 calls `findNextSpeakableIndex(clampedTarget, ...)` in `updateContentPreservingState`, which requires **inclusive** (`>= fromIndex`) lookup so a non-skipped `clampedTarget` returns itself, whereas `onDone()`, `nextParagraph()`, `speakCurrent()` blank-skip, and `prevParagraph()` must pass `currentIndex + 1` / `currentIndex - 1`. Because `TC-12` only tests `fromIndex` values inside `skippedIndices` (`0`, `3`), include non-skipped boundary assertions (`findNextSpeakableIndex(1, 5, setOf(0, 3)) == 1`, `findPrevSpeakableIndex(2, setOf(0, 3)) == 2`) in `TtsPlaybackStateMachineTest` during Step 7.
- **`[MINOR-02]` — Trailing space inside `OTHER_CLOSING_AUTHOR_REGEX` alternation (`[SRC]` `TtsAuthorNoteSkipHelper.kt:107-117`; Plan line 147):**
  - `OTHER_CLOSING_AUTHOR_REGEX` ends with `(?![\p{L}\p{N}])`. In Plan line 147, `sách mới (?:cái gì đều cầu|cầu )` has a trailing space after `cầu` that would fail `(?![\p{L}\p{N}])` before a following word (e.g., `"sách mới cầu phiếu"`). Drop the trailing space (`sách mới (?:cái gì đều cầu|cầu)`) and prefer keeping `cái gì đều cầu` anchored to `sách mới` during Step 4.
- **`[MINOR-03]` — Domain dots inside single-sentence Group A3 credit guard (`[SRC]` `TextFormatHelper.kt:19-22`; Plan line 150):**
  - Implement the single-sentence guard using sentence-ending punctuation followed by whitespace + letter (`[.!?]\s+\p{L}`) rather than counting raw `.`, so domain credits like `"Truyện được nhúng bởi wikicv.org"` or `"Truyện được đăng tải tại sstruyen.pics"` are never rejected as multi-sentence.

#### 3. Attempted Attack Vectors (Critic Floor >= 3, Zero BLOCKER/MAJOR Remaining)

1. **Paused-state `updateContentPreservingState` with all-skipped target (`[SRC]` `TtsService.kt:487-509`, Plan line 198):** Checked whether reprocessing while `wasPaused == true` (`wasPlaying == false`) on an all-skipped edge case could accidentally enter `BufferingAutoAdvance` and trigger auto-advance while paused. Verified safe: Plan line 198 explicitly restricts `finishChapterForAutoAdvance()` in `updateContentPreservingState` to `when wasPlaying`, keeping paused playback paused.
2. **Unbound `autoPlay` chapter transition ordering (`[SRC]` `ReaderViewModel.kt:800-813`, `TtsManager.kt:109-136,170-182`, Plan lines 202–205, 213):** Traced `setContentForAutoAdvance` → `setSkippedParagraphIndices` → `play()` when unbound, plus `setContent(ch1)` + `setSkippedParagraphIndices(setOf(0))` → `setContent(ch2)` without credits. Verified safe: `onServiceConnected` runs settings → content → `pendingSkippedParagraphIndices` → `pendingSeekParagraphIndex` → `pendingSeekAndPlayIndex` / `pendingPlay`, and unbound `setContent*` clears all stale pending skip/seek slots.
3. **Existing test compatibility & `HomeViewModel` / `DownloadsViewModel` `WhileSubscribed(5000)` Back-return (`[SRC]` `TtsAuthorNoteSkipHelperTest.kt:400,583-596`, `ReaderViewModelTest.kt:214,891,1070,1207`, `HomeViewModel.kt:86-114`, `DownloadsViewModel.kt:36-43`):** Verified `computeTailScanStartIndex(20) == 15` (`MAX_TAIL_PARAGRAPHS = 15`), `assertSame` on unmodified chapters (`!contentModified && skippedInlineIndices.isEmpty() && tailDroppedParagraphCount == 0`), 2-arg `setContent*` / 3-arg `updateContentPreservingState` MockK signatures, and `SharingStarted.WhileSubscribed(5000)` (`replayExpirationMillis = Long.MAX_VALUE`) retaining last `StateFlow` values across >5s visits to `StoryDetailScreen`.
4. **Bracketed Group A3 credit vs `isDialogueParagraph` (`[SRC]` `TtsAuthorNoteSkipHelper.kt:56,59-60,156-162`, Plan lines 150–158, 308):** Verified `[Truyện được dịch bởi ABC]` is not treated as dialogue (`[` not in `DIALOGUE_OPEN_QUOTES`) and unwraps via `LEADING_WRAPPERS_REGEX` before matching `^(?:truyện|...)`.

#### 4. Mental Simulation Matrix (S1–S6)

| Scenario | Verdict | Evidence | Summary |
| :--- | :---: | :--- | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:20-27,106,126,153,165,171,173`; `01-coding.md:28`; `TtsAuthorNoteSkipHelper.kt:1-445` | Zero dependency/XML/banned-API changes; `TtsAuthorNotePatterns.kt` extraction keeps both `util/` files under `<= 450` lines; all 4 modified lazy-list screens net-shrink. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `PASS` | `[SRC]` `TtsService.kt:343-374,418-524,548-575,650-679`; `TtsManager.kt:109-136,157-208,311-326` | Atomic 4-arg `updateContentPreservingState`, complete unbound/`shutdown()` queue clearing, and unified `finishChapterForAutoAdvance()` eliminate both audio-leak and WakeLock-hang risks. |
| **S3 — Room 3 DB, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` `TtsAuthorNoteSkipHelper.kt:376-444`; `docs/architecture.md:202-253` | Room v9 schema, DAOs, DataStore keys, and `StoryTtsEndSkipConfig` ZIP backup JSON are untouched. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `PASS` | `[SRC]` `ReaderViewModel.kt:218-231,484-506,617-686,798-813`; `ReaderScreen.kt:181-186,698-705`; `TtsManager.kt:334-368`; `ExploreScreen.kt:41-59,330-365`; `SearchScreen.kt:59-97,526-556`; `HomeScreen.kt:124-182,330-395`; `DownloadsScreen.kt:158-314`; `AppNavigation.kt:127-134,169-173,227-230` | Part 1 eliminates `0 px` Frame-1 collapse, Frame-0 `loadMore`, and Back-retriggered `initialQuery`; Part 2 preserves 1:1 `ReaderScreen` highlight alignment (cluster-tracked offsets, non-blank placeholders, zero `\n\n` synthesis), accurate `effectiveSkippedCount`, and false-positive-safe Group D / Group A3 rules. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `app/src/main/AndroidManifest.xml:25,35,42` | `usesCleartextTraffic="false"` and `TtsService`/`DownloadService` `exported="false"` remain intact; zero security/auth/cookie/WebView files modified. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `WikidichScraper.kt:338`; `ReaderViewModel.kt:565-615` | Pure in-memory filtering in `processRawChapterContent` protects online and offline Room chapters across active and deprecated sources without touching network/DoH or cached DB text. |

#### 5. Commands Executed

- **Note:** Read-only subagent environment (no shell tool).
- Orchestrator-supplied command recorded: `node scripts/verify-plan.mjs docs/plans/2026-12-08-fix-scroll-jump-and-tts-author-note-filter-implementation-plan.md` → `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK` (verified via `[SRC]` `scripts/verify-plan.mjs:9-56` and `.agents/scripts/plan-scope.js:15-22`).
- Re-verified Revision 2 (`422` lines) against live source files read in this audit (`TtsService.kt`, `TtsManager.kt`, `TtsPlaybackStateMachine.kt`, `ReaderViewModel.kt`, `ReaderScreen.kt`, `TtsAuthorNoteSkipHelper.kt`, `TextFormatHelper.kt`, `TtsAuthorNoteSkipSection.kt`, `SettingsScreen.kt`, `ExploreScreen.kt`, `SearchScreen.kt`, `SearchViewModel.kt`, `HomeScreen.kt`, `HomeViewModel.kt`, `DownloadsScreen.kt`, `DownloadsViewModel.kt`, `AppNavigation.kt`, `AndroidManifest.xml`, `app/build.gradle.kts`, and matching JUnit 5 test suites).

**Verdict:** `BLOCKER 0 · MAJOR 0 · MINOR 3 · CRITIC_REQUIRED yes`

[AWAITING_CRITIC]

### Audit Run 3 (Independent Critic Pass)

[REVIEWER_MODEL: inherit]

- **Date:** 2026-12-08
- **Target Revision:** Revision 2 (independent adversarial check against Audit Run 2 and live codebase)
- **Verifier Signal:** `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK` (orchestrator-supplied `verify-plan.mjs` output independently corroborated against `[SRC]` `scripts/verify-plan.mjs:9-41` and `.agents/scripts/plan-scope.js:15-22`, matching `TtsService`).

#### 1. Independent Re-Verification of High-Risk Areas (`[SRC]`)

| Area | Status | Independent `[SRC]` Evidence |
| :--- | :---: | :--- |
| **TTS Service / Manager / StateMachine / ReaderViewModel Sync** | `PASS` | `[SRC]` `TtsService.kt:343-374,418-524,548-575,638-679`, `TtsManager.kt:80-137,157-230,311-368`, `TtsPlaybackStateMachine.kt:53-146`, `ReaderViewModel.kt:218-231,484-506,617-686,798-813`, `ReaderViewModelTest.kt:214,891,1070,1078,1207`: 4-arg atomic `updateContentPreservingState` eliminates active-playback audio leak while 3-arg overload preserves MockK compatibility; unbound `setContent*`/`updateContentPreservingState`/`shutdown()` clear stale `pending*` queues; `reprocessCurrentChapter` preserves `ttsSkippedParagraphCount` for inline credits; `ttsSeekAndPlay` handles both tail-cut (`>= appliedTtsParagraphCount`) and inline-skipped (`in appliedTtsSkippedInlineIndices`) without corrupting tail cuts. |
| **Author Note & Site Credit Filtering / Cluster Offsets / Alignment** | `PASS` | `[SRC]` `TtsAuthorNoteSkipHelper.kt:40-125,145-237,255-374`, `TextFormatHelper.kt:16-30,72-135`, `WikidichScraper.kt:338`, `ReaderScreen.kt:181-186,698-705`, `TtsAuthorNoteSkipHelperTest.kt:300-436,583-667`: Cluster-tracked `buildIndexedNormalizedText` (`normToRawStart: IntArray`, 1:1 Unicode space mapping) prevents NFD/ZWSP/surrogate offset drift; body all-credit placeholder retention + pre-join line filtering preserves 1:1 `TtsManager.splitIntoParagraphs` count alignment with `ReaderScreen`; trailing-fold + speakable-floor guards keep the last TTS paragraph speakable; bare `"tăng thêm"`/`"mỗi ngày"`/`"đảng"` removed from `CANH_CTX`; two-tier Group A3 length/clause/dialogue guards protect Vietnamese prose and preserve existing `TC-07`, `TC-09`, `TC-10`, and `TC-15`. |
| **Zero-Jump Scroll Restoration & Vietnamese UI** | `PASS` | `[SRC]` `ExploreScreen.kt:41-59,330-385`, `SearchScreen.kt:59-97,526-575`, `SearchViewModel.kt:101-126,210-269`, `HomeScreen.kt:48,124-182,324-402`, `HomeViewModel.kt:86-114`, `DownloadsScreen.kt:38-44,145-318`, `DownloadsViewModel.kt:27-43`, `StoryCardPremium.kt:89-94,350-356`, `AppNavigation.kt:127-134,166-206,227-230`, `TtsAuthorNoteSkipSection.kt:58-82`, `SettingsScreen.kt:568-573`: Removing per-item `AnimatedVisibility` + `animatedKeys` removes Frame-1 `0 px` collapse; `StoryCardGrid`/`StoryCardPremium` have fixed cover dimensions; `shouldTriggerLoadMore` blocks Frame-0 pagination (`totalItemsCount <= 0 || lastVisibleItemIndex == null`); `initializeQueryIfNeeded` + `state.query.ifEmpty { initialQuery }` prevent Back re-search and blank flash; hoisted `LazyListState` + `WhileSubscribed(5000)` (`replayExpirationMillis = Long.MAX_VALUE`) preserve scroll across tabs and Back navigation; UI copy is 100% Vietnamese. |

#### 2. Fresh Advisory Findings (`BLOCKER: 0 · MAJOR: 0 · MINOR: 3`)

- **`[MINOR-C1]` — `StateFlow` conflation if `play()` invokes `finishChapterForAutoAdvance()` synchronously (`[SRC]` `TtsService.kt:511-523,665-679`, `TtsManager.kt:80-85`, `ReaderViewModel.kt:484-506`; Plan lines 198, 266):**
  - `ReaderViewModel.observeTtsForAutoAdvance()` requires `prevPlaying == true -> !isPlaying && !isPaused` to fire `autoNextChapter()`. While `onDone()` and `updateContentPreservingState(wasPlaying = true)` already have `prevPlaying == true`, calling `finishChapterForAutoAdvance()` synchronously from `play()` (only reachable on a degenerate 1-paragraph all-punctuation/all-quote chapter like `"---"` where `TtsTextPreprocessor.preprocess` returns `""`) transitions `isPlaying` `false -> true -> false` within one synchronous frame, which `MutableStateFlow` conflates before `TtsManager`'s collector runs (causing a 10s `BufferingAutoAdvance` timeout instead of immediate auto-advance; WakeLock still releases cleanly at timeout). During Step 6, either stop cleanly via `stop()` when `play()` starts with zero non-blank speakable paragraphs, or post `finishChapterForAutoAdvance()` via `mainHandler.post` when transitioning from `isPlaying = false` after `setContentForAutoAdvance`.
- **`[MINOR-C2]` — Avoid double-counting `inlineTrimmedSegmentCount` when `cutByFixedCount` or `rawAnchorCut` cuts earlier (`[SRC]` `TtsAuthorNoteSkipHelper.kt:267-273,320-323`; Plan lines 173–179, 185):**
  - If a tail paragraph `i` receives a partial multi-line/inline trim before `minOf(cutByMarkers, cutByFixedCount)` or `findRawSeparatorCutIndex` drops `i` completely, count `inlineTrimmedSegmentCount` only for trimmed indices strictly `< finalCutIndex`, and in body multi-line filtering count only credit lines removed (not incidental blank lines).
- **`[MINOR-C3]` — Invisible characters (`\u200B`/`\uFEFF`/`\u2060`/`\u00AD`) in `isDialogueParagraph`, body inline prefix blankness check, and `★` wrapper (`[SRC]` `TtsAuthorNoteSkipHelper.kt:56,156-162`; Plan lines 138, 182, 303):**
  - Kotlin `String.trimEnd()` / `isBlank()` does not treat Unicode format chars (`\u200B`, `\uFEFF`, `\u2060`, `\u00AD`) as whitespace. During Steps 4–5: (a) strip invisible chars in `isDialogueParagraph` before checking opening/closing quote chars, (b) check `normalizeForMatching(prefix).isEmpty()` (not only `trimEnd().isBlank()`) before deciding whether an inline body cut leaves a blank prefix, and (c) include `★☆◆●•※` in `LEADING_WRAPPERS_REGEX` for `TC-04` (`"★ PS: ..."`).

#### 3. Independent Attempted Attack Vectors (Critic Floor >= 3)

1. **Cross-boundary body site credit right before a tail cut (`[SRC]` `TtsAuthorNoteSkipHelper.kt:126-130,267-273`, Plan line 183):** Attacked a 10-paragraph chapter (`scanStartIndex = 7`) with a body site credit at index `6` followed by `PS:` at index `7`. Verified safe: trailing-fold reduces `finalCutIndex` `7 -> 6`, removes `6` from `skippedInlineIndices`, and prevents `ttsParagraphs.lastIndex` from ever being skipped.
2. **Long-press `ttsSeekAndPlay` on inline-skipped credit (`index = 0`) vs tail-cut paragraph (`index >= appliedTtsParagraphCount`) while TTS is playing (`[SRC]` `ReaderViewModel.kt:218-231,484-506`, `TtsService.kt:650-663`, Plan lines 199, 214):** Traced both paths: seeking index `0` removes `0` from `appliedTtsSkippedInlineIndices` and `TtsService.skippedParagraphIndices` without resetting `isPlaying` to `false` (no spurious `autoNextChapter`) or wiping the tail cut; seeking a tail-cut index reloads full content with `isReloadingTtsForSeek = true`, clearing `appliedTtsSkippedInlineIndices` and `skippedParagraphIndices` atomically.
3. **Unbound `TtsManager` interleaved chapter switch + `seekAndPlay(0)` + `ToggleTtsSkipAuthorNote` OFF (`[SRC]` `TtsManager.kt:109-136,157-208,311-326`, `TtsService.kt:487-509`, Plan lines 196, 201–205, 212):** Traced `loadChapter(ch1, skipped={0})` → `seekAndPlay(0)` while unbound (`onServiceConnected` runs `setContent` → `setSkippedParagraphIndices({0})` → `seekAndPlay(0)` which un-skips `0` and plays it) and active-TTS `ToggleTtsSkipAuthorNote` OFF (calls 3-arg `updateContentPreservingState`, which delegates to 4-arg with `emptySet()` and clears `skippedParagraphIndices`). Verified safe.
4. **Mid-paragraph narrative sentence containing `"Truyện được nhúng bởi ..."` followed by story continuation (`[SRC]` `TextFormatHelper.kt:19-22`, Plan lines 150–153, 182):** Verified safe: `findInlineTrailingCutOffset` validates the entire suffix to paragraph end via `isSiteAttributionCreditParagraph`, so the single-sentence guard (`[.!?]\s+\p{L}`) rejects mid-paragraph narrative occurrences and never amputates trailing story sentences.

#### 4. Independent Mental Simulation Matrix (S1–S6)

| Scenario | Verdict | Evidence (`[SRC]`) | Summary |
| :--- | :---: | :--- | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:20-29,106,126,153,165,171,173`; `01-coding.md:28`; `TtsAuthorNoteSkipHelper.kt:1-445` | No dependency/XML/banned-API changes; splitting `TtsAuthorNotePatterns.kt` preserves `<= 450` line `util/` budget; all 4 lazy-list screens net-shrink. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `PASS` | `[SRC]` `TtsService.kt:250-274,343-374,418-524,638-679,863-961`; `TtsManager.kt:109-137,157-230,311-326`; `TtsPlayer.kt:49-108` | Atomic 4-arg `updateContentPreservingState`, complete pending queue cleanup, and bounded WakeLock/AudioFocus/PocketMode transitions have zero `[BLOCKER]`/`[MAJOR]` lifecycle regressions (`[MINOR-C1]` advisory noted). |
| **S3 — Room 3 DB, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` `TtsAuthorNoteSkipHelper.kt:376-444` | Zero Room schema, DAO, DataStore key, or `StoryTtsEndSkipConfig` JSON/ZIP format changes. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `PASS` | `[SRC]` `ReaderViewModel.kt:218-231,484-506,565-686,798-813`; `ReaderScreen.kt:181-186,698-705`; `ExploreScreen.kt:41-59,330-385`; `SearchScreen.kt:59-97,526-575`; `HomeScreen.kt:124-182,324-402`; `DownloadsScreen.kt:145-318` | Part 1 scroll restoration and Part 2 1:1 paragraph alignment, `effectiveSkippedCount`, and false-positive guards are consistent across all flows (`[MINOR-C2]`/`[MINOR-C3]` advisory noted). |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `app/src/main/AndroidManifest.xml:25,35,42` | `usesCleartextTraffic="false"` and `TtsService`/`DownloadService` `exported="false"` untouched; zero auth/cookie/WebView modifications. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `WikidichScraper.kt:338`; `ReaderViewModel.kt:565-615` | In-memory filtering protects online and already-downloaded offline Room chapters across active and deprecated sources without touching network/DoH or stored DB text. |

#### 5. Commands Executed

- Read-only subagent session (no shell execution tool); independently inspected 21 live source/test/config files (`TtsService.kt`, `TtsManager.kt`, `TtsPlaybackStateMachine.kt`, `TtsPlayer.kt`, `TtsTextPreprocessor.kt`, `TtsAuthorNoteSkipHelper.kt`, `TextFormatHelper.kt`, `ReaderViewModel.kt`, `ReaderScreen.kt`, `TtsAuthorNoteSkipSection.kt`, `SettingsScreen.kt`, `ExploreScreen.kt`, `SearchScreen.kt`, `SearchViewModel.kt`, `HomeScreen.kt`, `HomeViewModel.kt`, `DownloadsScreen.kt`, `DownloadsViewModel.kt`, `StoryCardPremium.kt`, `AppNavigation.kt`, `WikidichScraper.kt`, `AndroidManifest.xml`, `app/build.gradle.kts`, `scripts/verify-plan.mjs`, `.agents/scripts/plan-scope.js`, plus `TtsAuthorNoteSkipHelperTest.kt`, `ReaderViewModelTest.kt`, `TtsManagerTest.kt`, `SearchViewModelTest.kt`, `TtsTextPreprocessorTest.kt`).

**Critic Verdict:** `BLOCKER 0 · MAJOR 0 · MINOR 3`

CRITIC_VERDICT: AGREE

[PLAN_APPROVED]
