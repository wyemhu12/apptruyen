package com.personal.apptruyen.tts.vieneu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VieNeuTextChunkerTest {
    @Test
    fun `preprocessForVieNeu strips separators while preserving quotation marks`() {
        val raw = "---- \"Rồi sao nữa? Đi thôi!\" ***"
        val cleaned = VieNeuTextChunker.preprocessForVieNeu(raw)
        assertEquals("\"Rồi sao nữa? Đi thôi!\"", cleaned)
        assertEquals("", VieNeuTextChunker.preprocessForVieNeu("----- *** ====="))
    }

    @Test
    fun `splitIntoSentences keeps quoted dialogue intact and falls back on unbalanced quote`() {
        val quoted = "Hắn hỏi: \"Rồi sao nữa? Đi thôi!\", rồi quay bước."
        val sentences = VieNeuTextChunker.splitIntoSentences(quoted)
        assertEquals(1, sentences.size)
        assertEquals(quoted, sentences[0])

        val unbalanced = "Hắn nói: \"Câu một. Câu hai!"
        val fallback = VieNeuTextChunker.splitIntoSentences(unbalanced)
        assertEquals(2, fallback.size)
        assertEquals("Hắn nói: \"Câu một.", fallback[0])
        assertEquals("Câu hai!", fallback[1])
    }

    @Test
    fun `splitTextIntoChunks respects maxChars tail slack and avoids splitting number words`() {
        val longWithNumber =
            "Đoàn người đi qua ngọn núi lớn rồi đến hai nghìn không trăm ba mươi mốt " +
                "bước chân trước khi mặt trời lặn xuống phía tây xa xăm và yên bình"
        val chunks = VieNeuTextChunker.splitTextIntoChunks(longWithNumber, maxChars = 64)
        assertTrue(chunks.size >= 2)
        for (chunk in chunks) {
            assertTrue(chunk.length <= 64 + 8, "Chunk too long: '$chunk' (${chunk.length})")
        }
        // Adjacent number words ("hai nghìn không trăm ba mươi mốt") must not be cut in half
        val numberPhrase = "hai nghìn không trăm ba mươi mốt"
        assertTrue(
            chunks.any { it.contains(numberPhrase) },
            "Number phrase was split across chunks: $chunks",
        )
    }

    @Test
    fun `splitTextIntoChunksWithGaps classifies para, sentence, and minor gaps`() {
        val text = "Câu thứ nhất rất dài, có mệnh đề phụ.\nĐoạn thứ hai."
        val (chunks, gaps) = VieNeuTextChunker.splitTextIntoChunksWithGaps(text, maxChars = 256)
        assertEquals(2, chunks.size)
        assertEquals(listOf("para"), gaps)
        assertEquals(0.70f, VieNeuTextChunker.gapSilenceSeconds("para"))
        assertEquals(0.50f, VieNeuTextChunker.gapSilenceSeconds("sentence"))
        assertEquals(0.30f, VieNeuTextChunker.gapSilenceSeconds("minor"))
    }

    @Test
    fun `maxExpectedFrames and syllableCount enforce short-chunk cap and cue-only cap`() {
        assertEquals(1, VieNeuTextChunker.syllableCount("kwˈaːɜ"))
        assertEquals(2, VieNeuTextChunker.syllableCount("sˈɪn tɕˈaːw"))
        assertEquals(13, VieNeuTextChunker.maxExpectedFrames("kwˈaːɜ"))
        assertEquals(18, VieNeuTextChunker.maxExpectedFrames("sˈɪn tɕˈaːw"))
        assertTrue(VieNeuTextChunker.isCueOnly("<|emotion_1|>"))
        assertEquals(13, VieNeuTextChunker.maxExpectedFrames("<|emotion_1|>"))
        assertFalse(VieNeuTextChunker.isCueOnly("<|emotion_1|> sˈɪn"))
    }

    @Test
    fun `pausePadSamples accounts for existing tail and lead silence`() {
        val sr = 1_000
        // 200 ms speech followed by 100 ms silence
        val prev = FloatArray(300) { idx -> if (idx < 200) 0.5f else 0f }
        // 50 ms silence followed by 150 ms speech
        val next = FloatArray(200) { idx -> if (idx < 50) 0f else 0.5f }

        // Target 300 ms pause: 100 ms tail + 50 ms lead = 150 ms existing -> 150 samples pad
        assertEquals(150, VieNeuTextChunker.pausePadSamples(prev, next, sr, 0.30f))
        // Target 100 ms pause: already 150 ms existing -> 0 pad
        assertEquals(0, VieNeuTextChunker.pausePadSamples(prev, next, sr, 0.10f))
    }
}
