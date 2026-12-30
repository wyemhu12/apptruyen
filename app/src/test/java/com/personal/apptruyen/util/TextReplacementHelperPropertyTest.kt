package com.personal.apptruyen.util

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TextReplacementHelperPropertyTest {

    private val tokenArb: Arb<String> =
        Arb
            .list(
                Arb.element("a", "A", "b", "c", "đ", "Đ", "ê", "ô", "1", "\"", "\\", " ", "·", "•", "⋅", "中"),
                range = 0..8,
            ).map { it.joinToString("") }

    private val itemArb: Arb<TextReplacementItem> =
        arbitrary {
            TextReplacementItem(
                from = tokenArb.bind(),
                to = tokenArb.bind(),
                caseSensitive = Arb.boolean().bind(),
            )
        }

    private val fuzzedJsonArb: Arb<String> =
        Arb
            .list(
                Arb.element("", "null", "[]", "{}", "[{\"from\":1}]", "[invalid", "{\"a\":\"b\"}", "  "),
                range = 0..3,
            ).map { it.joinToString("") }

    @Test
    fun `replacement item JSON serialization round-trips and parser is total`() =
        runTest {
            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), Arb.list(itemArb, range = 0..10)) { items ->
                val json = TextReplacementHelper.serializeReplacementItems(items)
                val parsed = TextReplacementHelper.parseReplacementItems(json)
                assertEquals(items, parsed)
            }

            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), fuzzedJsonArb) { raw ->
                val parsed = TextReplacementHelper.parseReplacementItems(raw)
                assertTrue(parsed.isEmpty(), "Malformed JSON must fall back to empty list for: $raw")
            }
        }

    @Test
    fun `applyReplacementItems enforces disabled no-op, dot stripping, blank-from skip, and case sensitivity`() =
        runTest {
            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), tokenArb, Arb.list(itemArb, range = 0..6)) { text, items ->
                assertEquals(text, TextReplacementHelper.applyReplacementItems(text, enabled = false, customReplacements = items))

                val dotOnlyResult = TextReplacementHelper.applyReplacementItems(text, enabled = true, customReplacements = emptyList())
                assertFalse(dotOnlyResult.contains('·'))
                assertFalse(dotOnlyResult.contains('•'))
                assertFalse(dotOnlyResult.contains('⋅'))

                val blankItems = listOf(TextReplacementItem("", "X", false), TextReplacementItem("   ", "Y", true))
                assertEquals(
                    dotOnlyResult,
                    TextReplacementHelper.applyReplacementItems(text, enabled = true, customReplacements = blankItems),
                )
            }

            val csItems = listOf(TextReplacementItem("Abc", "XYZ", caseSensitive = true))
            val ciItems = listOf(TextReplacementItem("Abc", "XYZ", caseSensitive = false))
            assertEquals("abc XYZ", TextReplacementHelper.applyReplacementItems("abc Abc", true, csItems))
            assertEquals("XYZ XYZ", TextReplacementHelper.applyReplacementItems("abc Abc", true, ciItems))
        }

    @Test
    fun `applyAllReplacementItems composes global before per-story`() =
        runTest {
            checkAll(
                PropTestConfig(seed = 20261229L, iterations = 100),
                tokenArb,
                Arb.boolean(),
                Arb.boolean(),
                Arb.list(itemArb, range = 0..4),
                Arb.list(itemArb, range = 0..4),
            ) { text, globalEnabled, storyEnabled, globalItems, storyItems ->
                val actual =
                    TextReplacementHelper.applyAllReplacementItems(
                        text = text,
                        globalEnabled = globalEnabled,
                        globalCustomReplacements = globalItems,
                        storyEnabled = storyEnabled,
                        storyCustomReplacements = storyItems,
                    )
                val afterGlobal = TextReplacementHelper.applyReplacementItems(text, globalEnabled, globalItems)
                val expected =
                    if (!storyEnabled) {
                        afterGlobal
                    } else {
                        storyItems.fold(afterGlobal) { acc, item ->
                            if (item.from.isNotBlank()) acc.replace(item.from, item.to, ignoreCase = !item.caseSensitive) else acc
                        }
                    }
                assertEquals(expected, actual)
            }
        }
}
