package com.personal.apptruyen.tts.vieneu

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VieNeuTextChunkerPropertyTest {

    private val separatorRegex = Regex("[-_+=*~]{3,}")
    private val validGaps = setOf("para", "sentence", "minor")

    private val textArb: Arb<String> =
        Arb
            .list(
                Arb.element(
                    "Xin chào.",
                    "Hôm nay trời đẹp!",
                    "\"Ngươi đi đâu thế?\"",
                    "Có thật không?",
                    "---",
                    "***",
                    "  ",
                    "\n",
                    "Một, hai; ba: bốn.",
                    "Tiếng Việt có dấu.",
                ),
                range = 0..10,
            ).map { it.joinToString(" ") }

    private val phonemeArb: Arb<String> =
        Arb
            .list(
                Arb.element("a", "e", "i", "o", "u", "t", "n", "k", " ", "ˈ", "ː", "1", "<|emotion_0|>"),
                range = 0..16,
            ).map { it.joinToString("") }

    @Test
    fun `preprocessForVieNeu is idempotent and strips separators and double spaces`() =
        runTest {
            checkAll(PropTestConfig(seed = 20261229L, iterations = 75), textArb) { text ->
                val cleaned = VieNeuTextChunker.preprocessForVieNeu(text)
                assertFalse(separatorRegex.containsMatchIn(cleaned), "Separator remained: $cleaned")
                assertFalse(cleaned.contains("  "), "Double space remained: $cleaned")
                assertEquals(cleaned, VieNeuTextChunker.preprocessForVieNeu(cleaned))
            }
        }

    @Test
    fun `sentence splitting and chunk gap invariants hold across bounded maxChars`() =
        runTest {
            checkAll(
                PropTestConfig(seed = 20261229L, iterations = 75),
                textArb,
                Arb.int(16..256),
            ) { text, maxChars ->
                val sentences = VieNeuTextChunker.splitIntoSentences(text)
                assertTrue(sentences.all { it.isNotBlank() && it == it.trim() })
                val expectedNonWs = text.filterNot { it.isWhitespace() }
                val actualNonWs = sentences.joinToString("").filterNot { it.isWhitespace() }
                assertEquals(expectedNonWs, actualNonWs)

                val plainChunks = VieNeuTextChunker.splitTextIntoChunks(text, maxChars)
                val (chunks, gaps) = VieNeuTextChunker.splitTextIntoChunksWithGaps(text, maxChars)
                assertEquals(plainChunks, chunks)
                assertEquals((chunks.size - 1).coerceAtLeast(0), gaps.size)
                assertTrue(gaps.all { it in validGaps }, "Unexpected gap label in $gaps")
            }
        }

    @Test
    fun `phoneme syllable counts, maxExpectedFrames, edgeSilence, and pausePadSamples stay bounded`() =
        runTest {
            checkAll(PropTestConfig(seed = 20261229L, iterations = 75), phonemeArb) { phonemes ->
                assertTrue(VieNeuTextChunker.syllableCount(phonemes) >= 0)
                assertTrue(VieNeuTextChunker.maxExpectedFrames(phonemes) >= 13)
            }

            val pcmArb =
                Arb
                    .list(Arb.element(0f, 0.0001f, 0.5f, -0.5f), range = 0..48)
                    .map { it.toFloatArray() }

            checkAll(
                PropTestConfig(seed = 20261229L, iterations = 75),
                pcmArb,
                pcmArb,
                Arb.element(800, 1600, 2400),
                Arb.element(0f, 0.1f, 0.3f, 0.5f, 0.7f, 1.0f, 1.5f),
            ) { prevWav, nextWav, sampleRate, pauseSeconds ->
                val (lead, tail) = VieNeuTextChunker.edgeSilence(prevWav, sampleRate = sampleRate)
                assertTrue(lead >= 0)
                assertTrue(tail >= 0)
                assertTrue(lead + tail <= prevWav.size)

                val pad =
                    VieNeuTextChunker.pausePadSamples(
                        prevWav = prevWav,
                        nextWav = nextWav,
                        sampleRate = sampleRate,
                        pauseSeconds = pauseSeconds,
                    )
                val upperBound = (pauseSeconds * sampleRate).toInt()
                assertTrue(pad in 0..upperBound, "Expected pad in 0..$upperBound, got $pad")
            }
        }
}
