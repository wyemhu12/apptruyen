package com.personal.apptruyen.tts.vieneu

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Per-codebook sliding repetition history window matching upstream `RepetitionHistory`
 * (`window = 64` frames across `n_vq = 16` codebooks) with zero per-step allocations.
 */
class RepetitionHistory(
    private val numQuantizers: Int = 16,
    private val window: Int = DEFAULT_WINDOW,
    private val vocabSize: Int = 1024,
) {
    private val rings = Array(numQuantizers) { IntArray(window) { -1 } }
    private val heads = IntArray(numQuantizers)
    private val counts = Array(numQuantizers) { IntArray(vocabSize) }

    fun add(
        codebook: Int,
        token: Int,
    ) {
        if (window <= 0 || token !in 0 until vocabSize) return
        val ring = rings[codebook]
        val head = heads[codebook]
        val evicted = ring[head]
        if (evicted in 0 until vocabSize) {
            counts[codebook][evicted] = (counts[codebook][evicted] - 1).coerceAtLeast(0)
        }
        ring[head] = token
        counts[codebook][token] += 1
        heads[codebook] = (head + 1) % window
    }

    fun isPenalized(
        codebook: Int,
        token: Int,
    ): Boolean = token in 0 until vocabSize && counts[codebook][token] > 0

    fun activeTokens(codebook: Int): IntArray {
        val freq = counts[codebook]
        var count = 0
        for (i in 0 until vocabSize) {
            if (freq[i] > 0) count += 1
        }
        val result = IntArray(count)
        var idx = 0
        for (i in 0 until vocabSize) {
            if (freq[i] > 0) {
                result[idx++] = i
            }
        }
        return result
    }

    fun reset() {
        for (q in 0 until numQuantizers) {
            rings[q].fill(-1)
            heads[q] = 0
            counts[q].fill(0)
        }
    }

    companion object {
        const val DEFAULT_WINDOW = 64
    }
}

/**
 * Pure-Kotlin numerical ops matching `onnx_runtime_lite.py`:
 * speaker-anchor Linear + LayerNorm, multi-codebook prompt embedding, tied-head projection,
 * sign-aware repetition penalty, and top-k / top-p nucleus sampling.
 */
object VieNeuSampler {
    fun computeSpeakerAnchor(
        speakerEmb: FloatArray,
        xvecW: FloatArray,
        xvecB: FloatArray,
        xvecLnW: FloatArray,
        xvecLnB: FloatArray,
        xvecLnEps: Float,
        hiddenSize: Int,
        speakerDim: Int,
    ): FloatArray {
        require(speakerEmb.size == speakerDim) {
            "Expected speakerEmb size $speakerDim, got ${speakerEmb.size}"
        }
        require(speakerEmb.any { it != 0f }) {
            "speakerEmb must not be all-zero"
        }

        // Linear: out[h] = dot(speakerEmb, xvecW[h, :]) + xvecB[h]
        val projected = FloatArray(hiddenSize)
        var sum = 0.0
        for (h in 0 until hiddenSize) {
            val rowOffset = h * speakerDim
            var acc = xvecB[h].toDouble()
            for (d in 0 until speakerDim) {
                acc += speakerEmb[d].toDouble() * xvecW[rowOffset + d].toDouble()
            }
            val v = acc.toFloat()
            projected[h] = v
            sum += v.toDouble()
        }

        // LayerNorm: (v - mean) / sqrt(var + eps) * lnW + lnB
        val mean = sum / hiddenSize.toDouble()
        var varSum = 0.0
        for (h in 0 until hiddenSize) {
            val diff = projected[h].toDouble() - mean
            varSum += diff * diff
        }
        val invStd = 1.0 / sqrt(varSum / hiddenSize.toDouble() + xvecLnEps.toDouble())
        for (h in 0 until hiddenSize) {
            val normed = (projected[h].toDouble() - mean) * invStd
            projected[h] = (normed * xvecLnW[h].toDouble() + xvecLnB[h].toDouble()).toFloat()
        }
        return projected
    }

    /**
     * Embeds `[T, numQuantizers + 1]` prompt/step rows into flattened `[T * hiddenSize]` float32 array.
     * Masks `audioPadTokenId` (1024) entries identically to `onnx_runtime_lite.py:247-257`.
     */
    fun embedRows(
        rows: Array<IntArray>,
        textEmb: FloatArray,
        audioEmb: Array<FloatArray>,
        hiddenSize: Int,
        numQuantizers: Int,
        audioPadTokenId: Int,
        speakerAnchor: FloatArray?,
    ): FloatArray {
        val numRows = rows.size
        val out = FloatArray(numRows * hiddenSize)
        for (t in 0 until numRows) {
            val row = rows[t]
            val outBase = t * hiddenSize
            val textOffset = row[0] * hiddenSize
            for (h in 0 until hiddenSize) {
                out[outBase + h] = textEmb[textOffset + h]
            }
            for (ch in 0 until numQuantizers) {
                val code = row[ch + 1]
                if (code != audioPadTokenId) {
                    val embTable = audioEmb[ch]
                    val codeOffset = code * hiddenSize
                    for (h in 0 until hiddenSize) {
                        out[outBase + h] += embTable[codeOffset + h]
                    }
                }
            }
            if (speakerAnchor != null) {
                for (h in 0 until hiddenSize) {
                    out[outBase + h] += speakerAnchor[h]
                }
            }
        }
        return out
    }

    /**
     * Computes `outLogits[r] = dot(vec, matrix[r, :])` for `r in 0 until numRows`.
     */
    fun matVecTranspose(
        vec: FloatArray,
        matrix: FloatArray,
        numRows: Int,
        cols: Int,
        outLogits: FloatArray,
    ) {
        for (r in 0 until numRows) {
            val base = r * cols
            var acc = 0f
            var c = 0
            val limit = cols - 3
            while (c < limit) {
                acc +=
                    vec[c] * matrix[base + c] +
                    vec[c + 1] * matrix[base + c + 1] +
                    vec[c + 2] * matrix[base + c + 2] +
                    vec[c + 3] * matrix[base + c + 3]
                c += 4
            }
            while (c < cols) {
                acc += vec[c] * matrix[base + c]
                c += 1
            }
            outLogits[r] = acc
        }
    }

    fun argmax(logits: FloatArray): Int {
        var bestIdx = 0
        var bestVal = Float.NEGATIVE_INFINITY
        for (i in logits.indices) {
            val v = logits[i]
            if (v > bestVal) {
                bestVal = v
                bestIdx = i
            }
        }
        return bestIdx
    }

    /**
     * Exact match to `onnx_runtime_lite.py:259-286`:
     * sign-aware repetition penalty -> greedy if temperature <= 0 -> temperature scale ->
     * top-k -> descending sort -> softmax -> top-p nucleus -> categorical sample.
     */
    fun sample(
        logits: FloatArray,
        temperature: Float = 0.8f,
        topK: Int = 25,
        topP: Float = 0.95f,
        repetitionPenalty: Float = 1.2f,
        penalizedTokens: IntArray? = null,
        random: Random = Random.Default,
    ): Int {
        val vSize = logits.size
        require(vSize > 0) { "logits must not be empty" }

        val work = logits.copyOf()
        if (abs(repetitionPenalty - 1.0f) > 1e-6f && penalizedTokens != null && penalizedTokens.isNotEmpty()) {
            for (idx in penalizedTokens) {
                if (idx in 0 until vSize) {
                    val v = work[idx]
                    work[idx] = if (v < 0f) v * repetitionPenalty else v / repetitionPenalty
                }
            }
        }

        if (temperature <= 0f) {
            return argmax(work)
        }

        val invTemp = 1.0f / temperature
        for (i in 0 until vSize) {
            work[i] *= invTemp
        }

        val k = if (topK in 1 until vSize) topK else vSize
        // Select top-k indices sorted descending by logit value
        val topIdx = IntArray(k)
        val topVal = FloatArray(k) { Float.NEGATIVE_INFINITY }
        var filled = 0

        for (i in 0 until vSize) {
            val score = work[i]
            if (filled < k) {
                var pos = filled
                while (pos > 0 && score > topVal[pos - 1]) {
                    topVal[pos] = topVal[pos - 1]
                    topIdx[pos] = topIdx[pos - 1]
                    pos -= 1
                }
                topVal[pos] = score
                topIdx[pos] = i
                filled += 1
            } else if (score > topVal[k - 1]) {
                var pos = k - 1
                while (pos > 0 && score > topVal[pos - 1]) {
                    topVal[pos] = topVal[pos - 1]
                    topIdx[pos] = topIdx[pos - 1]
                    pos -= 1
                }
                topVal[pos] = score
                topIdx[pos] = i
            }
        }

        val maxLogit = topVal[0]
        val probs = DoubleArray(k)
        var probSum = 0.0
        for (i in 0 until k) {
            val e = exp((topVal[i] - maxLogit).toDouble())
            probs[i] = e
            probSum += e
        }
        if (probSum <= 0.0 || !probSum.isFinite()) {
            return topIdx[0]
        }
        for (i in 0 until k) {
            probs[i] /= probSum
        }

        var keptCount = k
        if (topP > 0f && topP < 1.0f) {
            var cumSum = 0.0
            var keptSum = 0.0
            keptCount = 0
            for (i in 0 until k) {
                val p = probs[i]
                if (cumSum < topP.toDouble() || i == 0) {
                    keptSum += p
                    keptCount = i + 1
                } else {
                    break
                }
                cumSum += p
            }
            if (keptSum > 0.0) {
                for (i in 0 until keptCount) {
                    probs[i] /= keptSum
                }
            }
        }

        val r = random.nextDouble()
        var acc = 0.0
        for (i in 0 until keptCount) {
            acc += probs[i]
            if (r <= acc) {
                return topIdx[i]
            }
        }
        return topIdx[keptCount - 1]
    }
}
