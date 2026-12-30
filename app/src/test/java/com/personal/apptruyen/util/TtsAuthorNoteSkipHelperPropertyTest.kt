package com.personal.apptruyen.util

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TtsAuthorNoteSkipHelperPropertyTest {

    private val paragraphArb: Arb<String> =
        Arb.element(
            "Hắn bước vào đại điện cổ xưa.",
            "\"Ngươi định đi đâu?\" nàng hỏi khẽ.",
            "---",
            "***",
            "PS: Cầu nguyệt phiếu và đề cử!",
            "Tác giả có lời muốn nói: Cảm ơn mọi người.",
            "Bạn đang đọc truyện tại web ví dụ.",
            "Chúc các bạn đọc truyện vui vẻ.\nPS: Mai ra thêm chương.",
            "Hết chương này.",
            "Nội dung chương tiếp tục bình thường.",
        )

    private val markerArb: Arb<String> = Arb.element("  ", "a", "PS", "ps", "  PS  ", "Cầu phiếu", "cầu phiếu", "end")

    private val configArb: Arb<StoryTtsEndSkipConfig> =
        arbitrary {
            StoryTtsEndSkipConfig(
                enabled = Arb.boolean().bind(),
                skipLastParagraphs = Arb.int(-3..12).bind(),
                customMarkers = Arb.list(markerArb, range = 0..4).bind().toImmutableList(),
            )
        }

    @Test
    fun `computeTailScanStartIndex always protects paragraph index 0`() =
        runTest {
            checkAll(PropTestConfig(seed = 20261229L, iterations = 75), Arb.int(0..200)) { total ->
                val start = TtsAuthorNoteSkipHelper.computeTailScanStartIndex(total)
                assertTrue(start >= 1, "Expected start >= 1 for total=$total, got $start")
                if (total > 1) {
                    assertTrue(start < total, "Expected start < total for total=$total, got $start")
                }
            }
        }

    @Test
    fun `filterChapterForTts preserves bounds, speakable guarantee, and disabled no-op contract`() =
        runTest {
            checkAll(
                PropTestConfig(seed = 20261229L, iterations = 75),
                Arb.list(paragraphArb, range = 1..18),
                Arb.boolean(),
                configArb,
            ) { paragraphs, globalEnabled, rawConfig ->
                val joined = paragraphs.joinToString("\n\n")
                val result =
                    TtsAuthorNoteSkipHelper.filterChapterForTts(
                        processedContent = joined,
                        splitParagraphs = paragraphs,
                        globalSkipEnabled = globalEnabled,
                        storyConfig = rawConfig,
                    )
                assertTrue(result.ttsParagraphs.isNotEmpty(), "ttsParagraphs must never be empty")
                assertTrue(result.ttsParagraphs.size <= paragraphs.size)
                assertTrue(result.skippedParagraphCount >= 0)
                assertTrue(result.skippedInlineIndices.all { it in result.ttsParagraphs.indices })
                assertTrue(result.skippedInlineIndices.size < result.ttsParagraphs.size)

                val disabled =
                    TtsAuthorNoteSkipHelper.filterChapterForTts(
                        processedContent = joined,
                        splitParagraphs = paragraphs,
                        globalSkipEnabled = false,
                        storyConfig = StoryTtsEndSkipConfig(enabled = false, skipLastParagraphs = 5),
                    )
                assertSame(joined, disabled.ttsContent)
                assertEquals(paragraphs, disabled.ttsParagraphs)
                assertEquals(0, disabled.skippedParagraphCount)
                assertTrue(disabled.skippedInlineIndices.isEmpty())
            }
        }

    @Test
    fun `sanitizeCustomMarkers is idempotent and story config JSON round-trips with clamping and totality`() =
        runTest {
            checkAll(PropTestConfig(seed = 20261229L, iterations = 75), Arb.list(markerArb, range = 0..8)) { markers ->
                val clean = TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(markers)
                assertTrue(clean.all { it == it.trim() && it.length >= TtsAuthorNoteSkipHelper.MIN_CUSTOM_MARKER_LENGTH })
                assertEquals(clean, TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(clean))
            }

            checkAll(
                PropTestConfig(seed = 20261229L, iterations = 75),
                configArb,
                configArb,
            ) { c1, c2 ->
                val map = mapOf("s1" to c1, "s2" to c2)
                val serialized = TtsAuthorNoteSkipHelper.serializeAllStoryConfigs(map)
                val parsed = TtsAuthorNoteSkipHelper.parseAllStoryConfigs(serialized)
                for ((id, raw) in map) {
                    val norm = raw.normalized()
                    if (norm.isDefault) {
                        assertNull(parsed[id])
                    } else {
                        assertEquals(norm, parsed[id])
                        assertTrue(norm.skipLastParagraphs in 0..TtsAuthorNoteSkipHelper.MAX_SKIP_LAST_PARAGRAPHS)
                    }
                }
                val merged = TtsAuthorNoteSkipHelper.mergeStoryConfigsJson(serialized, serialized)
                assertEquals(parsed, TtsAuthorNoteSkipHelper.parseAllStoryConfigs(merged))
            }

            val fuzzedJsonArb =
                Arb.list(Arb.element("", "null", "[]", "{bad", "{\"s1\":123}"), range = 0..2).map { it.joinToString("") }
            checkAll(PropTestConfig(seed = 20261229L, iterations = 75), fuzzedJsonArb) { raw ->
                val parsed = TtsAuthorNoteSkipHelper.parseAllStoryConfigs(raw)
                assertTrue(parsed.size >= 0)
            }
        }
}
