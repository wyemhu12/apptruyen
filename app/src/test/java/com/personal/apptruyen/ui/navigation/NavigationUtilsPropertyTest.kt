package com.personal.apptruyen.ui.navigation

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NavigationUtilsPropertyTest {

    private val urlSafeRegex = Regex("^[A-Za-z0-9_-]+$")

    private val safeUnicodeCharArb: Arb<String> =
        Arb.element(
            "a",
            "Z",
            "0",
            "/",
            "+",
            "=",
            "?",
            "#",
            "&",
            "%",
            ":",
            " ",
            "-",
            "_",
            ".",
            "đ",
            "Đ",
            "ế",
            "ộ",
            "ữ",
            "ể",
            "ă",
            "ư",
            "ơ",
            "中",
            "文",
            "本",
            "📖",
            "🚀",
        )

    private val nonBlankUnicodeArb: Arb<String> =
        Arb
            .list(safeUnicodeCharArb, range = 1..30)
            .map { it.joinToString("") }
            .let { base ->
                base.map { if (it.isBlank()) "truyện$it" else it }
            }

    private val fuzzedInputArb: Arb<String> =
        Arb
            .list(
                Arb.element("", "_", "b64_", "b64_!!!", "%%%bad", "http://a", "https://b/c", "/", "+", "=", "đ", "🚀"),
                range = 0..6,
            ).map { it.joinToString("") }

    @Test
    fun `encodeUrl and decodeUrl round-trip non-blank Unicode with URL-safe output`() =
        runTest {
            assertEquals("_", NavigationUtils.encodeUrl(""))
            assertEquals("_", NavigationUtils.encodeUrl("   "))
            assertEquals("", NavigationUtils.decodeUrl(""))
            assertEquals("", NavigationUtils.decodeUrl("_"))

            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), nonBlankUnicodeArb) { input ->
                val encoded = NavigationUtils.encodeUrl(input)
                assertTrue(urlSafeRegex.matches(encoded), "Encoded URL not URL-safe: $encoded")
                assertEquals(input, NavigationUtils.decodeUrl(encoded))
            }
        }

    @Test
    fun `encodeRouteParam and decodeRouteParam round-trip non-blank Unicode with URL-safe output`() =
        runTest {
            assertEquals("_", NavigationUtils.encodeRouteParam(""))
            assertEquals("_", NavigationUtils.encodeRouteParam("   "))
            assertEquals("", NavigationUtils.decodeRouteParam(""))
            assertEquals("", NavigationUtils.decodeRouteParam("_"))

            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), nonBlankUnicodeArb) { input ->
                val encoded = NavigationUtils.encodeRouteParam(input)
                assertTrue(encoded.startsWith("b64_"), "Missing b64_ prefix: $encoded")
                assertTrue(urlSafeRegex.matches(encoded), "Encoded route param not URL-safe: $encoded")
                assertEquals(input, NavigationUtils.decodeRouteParam(encoded))
            }
        }

    @Test
    fun `decoders are total and never throw on arbitrary fuzzed strings`() =
        runTest {
            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), fuzzedInputArb) { raw ->
                val urlDecoded = NavigationUtils.decodeUrl(raw)
                val paramDecoded = NavigationUtils.decodeRouteParam(raw)
                if (raw.isBlank() || raw == "_") {
                    assertEquals("", urlDecoded)
                    assertEquals("", paramDecoded)
                }
            }
        }
}
