package com.personal.apptruyen.tts.vieneu

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.sqrt
import kotlin.random.Random

class VieNeuSamplerTest {
    @Test
    fun `RepetitionHistory evicts oldest token after 64-frame window`() {
        val history = RepetitionHistory(numQuantizers = 16, window = 64, vocabSize = 1024)
        history.add(codebook = 0, token = 7)
        assertTrue(history.isPenalized(0, 7))

        for (i in 1..63) {
            history.add(codebook = 0, token = 100 + i)
        }
        assertTrue(history.isPenalized(0, 7))

        // 65th addition evicts token 7
        history.add(codebook = 0, token = 500)
        assertFalse(history.isPenalized(0, 7))
        assertTrue(history.isPenalized(0, 500))
    }

    @Test
    fun `sample applies sign-aware repetition penalty and greedy vs seeded nucleus sampling`() {
        // Positive penalized logit 2.4 / 1.2 = 2.0 < unpenalized 2.1 -> picks index 1
        val posLogits = floatArrayOf(2.4f, 2.1f, 0.5f)
        assertEquals(
            1,
            VieNeuSampler.sample(
                logits = posLogits,
                temperature = 0f,
                repetitionPenalty = 1.2f,
                penalizedTokens = intArrayOf(0),
            ),
        )

        // Negative penalized logit -1.0 * 1.2 = -1.2 < unpenalized -1.1 -> picks index 1
        val negLogits = floatArrayOf(-1.0f, -1.1f, -5.0f)
        assertEquals(
            1,
            VieNeuSampler.sample(
                logits = negLogits,
                temperature = 0f,
                repetitionPenalty = 1.2f,
                penalizedTokens = intArrayOf(0),
            ),
        )

        // Seeded nucleus sampling only picks within topK/topP candidates
        val nucleusLogits = floatArrayOf(10.0f, 9.8f, -10.0f, -12.0f)
        val rng = Random(42)
        val samples =
            (1..20).map {
                VieNeuSampler.sample(
                    logits = nucleusLogits,
                    temperature = 0.8f,
                    topK = 2,
                    topP = 0.95f,
                    repetitionPenalty = 1.0f,
                    random = rng,
                )
            }
        assertTrue(samples.all { it == 0 || it == 1 })
    }

    @Test
    fun `computeSpeakerAnchor matches Linear + LayerNorm reference within 1e-5`() {
        val speakerEmb = floatArrayOf(1.0f, 2.0f)
        val xvecW = floatArrayOf(1.0f, 0.0f, 0.0f, 1.0f, 1.0f, 1.0f) // (3, 2)
        val xvecB = floatArrayOf(0.5f, -0.5f, 0.0f) // projected = [1.5, 1.5, 3.0]
        val xvecLnW = floatArrayOf(1.0f, 2.0f, 0.5f)
        val xvecLnB = floatArrayOf(0.1f, -0.1f, 0.2f)
        val eps = 1e-5f

        val anchor =
            VieNeuSampler.computeSpeakerAnchor(
                speakerEmb = speakerEmb,
                xvecW = xvecW,
                xvecB = xvecB,
                xvecLnW = xvecLnW,
                xvecLnB = xvecLnB,
                xvecLnEps = eps,
                hiddenSize = 3,
                speakerDim = 2,
            )

        // Reference: projected = [1.5, 1.5, 3.0], mean = 2.0, var = ((0.25 + 0.25 + 1.0) / 3) = 0.5
        val invStd = 1.0f / sqrt(0.5f + eps)
        val expected =
            floatArrayOf(
                (-0.5f * invStd) * 1.0f + 0.1f,
                (-0.5f * invStd) * 2.0f - 0.1f,
                (1.0f * invStd) * 0.5f + 0.2f,
            )
        assertArrayEquals(expected, anchor, 1e-5f)
    }

    @Test
    fun `embedRows masks audioPadTokenId and stripEncoderPadFrame removes trailing 455`() {
        val textEmb = floatArrayOf(1f, 2f, 3f, 4f) // vocab=2, H=2
        val audioEmb = arrayOf(floatArrayOf(10f, 20f, 30f, 40f)) // q=1, Va=2, H=2
        val anchor = floatArrayOf(0.5f, 0.5f)
        val rows =
            arrayOf(
                intArrayOf(0, 1024), // pad masked -> text[0] + anchor = [1.5, 2.5]
                intArrayOf(1, 1), // text[1] + audio[0][1] + anchor = [33.5, 44.5]
            )
        val embedded =
            VieNeuSampler.embedRows(
                rows = rows,
                textEmb = textEmb,
                audioEmb = audioEmb,
                hiddenSize = 2,
                numQuantizers = 1,
                audioPadTokenId = 1024,
                speakerAnchor = anchor,
            )
        assertArrayEquals(floatArrayOf(1.5f, 2.5f, 33.5f, 44.5f), embedded, 1e-6f)

        val paddedCodes =
            arrayOf(
                IntArray(16) { 10 },
                IntArray(16) { 20 },
                IntArray(16) { if (it == 0) VieNeuArtifactCatalog.ENCODER_PAD_CODE else 99 },
            )
        val stripped = VieNeuArtifactCatalog.stripEncoderPadFrame(paddedCodes)
        assertEquals(2, stripped.size)
        assertEquals(20, stripped.last()[0])

        // Non-pad trailing frame is preserved untouched
        val cleanCodes = arrayOf(IntArray(16) { 10 }, IntArray(16) { 20 })
        assertEquals(2, VieNeuArtifactCatalog.stripEncoderPadFrame(cleanCodes).size)
    }
}
