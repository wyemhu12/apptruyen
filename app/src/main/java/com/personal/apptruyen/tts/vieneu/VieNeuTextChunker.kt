package com.personal.apptruyen.tts.vieneu

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow

/**
 * Pure-Kotlin port of VieNeu-TTS v3 Turbo `core_utils.py` text chunking,
 * phoneme syllable/frame capping, and edge-silence pause calculation.
 */
object VieNeuTextChunker {
    const val DEFAULT_MAX_CHARS = 256
    private const val CHUNK_TAIL_SLACK = 15
    private const val MAX_FRAMES_PER_PHONE = 2.0
    private const val FRAME_CAP_SLACK = 24
    private const val SINGLE_WORD_MAX_FRAMES = 13
    private const val SYLLABLE_CAP_PER_EXTRA = 5
    private const val SYLLABLE_CAP_MAX_SYL = 4
    private const val SINGLE_WORD_MAX_PHONES = 24
    private const val EDGE_THRESH_DB = -45.0f

    private val RE_NEWLINE = Regex("[\\r\\n]+")
    private val RE_MINOR_PUNCT = Regex("(?<=[,;:\\-\u2013\u2014])\\s+")
    private val RE_TOKEN_KEEP_EN = Regex("<en>.*?</en>|\\S+", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val RE_FRAME_MARKUP = Regex("<\\|emotion_\\d+\\|>|</?en>")
    private val RE_SEPARATORS = Regex("[-_+=*~]{3,}")
    private val RE_MULTI_SPACES = Regex(" {2,}")

    private val OPENERS = setOf('(', '[', '{', '\u201C', '\u2018', '\u00AB', '\u2039', '\u300C', '\u300E')
    private val CLOSERS = setOf(')', ']', '}', '\u201D', '\u2019', '\u00BB', '\u203A', '\u300D', '\u300F')
    private const val SYMMETRIC_QUOTE = '"'
    private val SENT_END_CHARS = setOf('.', '!', '?', '\u2026')
    private val TRAILING_CLOSE = CLOSERS + setOf('"', '\'', '\u2019', '\u201D')

    private val CONN_WORDS =
        setOf("và", "nhưng", "hoặc", "song", "rồi", "nên", "vì", "nếu", "khi", "để", "do", "bởi")

    private val CONN_PAIRS =
        setOf(
            "sau" to "khi",
            "trước" to "khi",
            "trong" to "khi",
            "mỗi" to "khi",
            "đến" to "khi",
            "tới" to "khi",
            "cho" to "nên",
            "cho" to "đến",
            "bởi" to "vì",
            "nếu" to "như",
            "tuy" to "nhiên",
            "thế" to "nhưng",
            "vì" to "vậy",
            "vì" to "thế",
            "do" to "đó",
            "sau" to "đó",
        )

    private val CONN_STRIP_CHARS = setOf('"', '\'', '\u201C', '\u201D', '\u2018', '\u2019', '(', ')', '[', ']', '\u00AB', '\u00BB', '\u2026')

    private val NUMBER_WORDS =
        setOf(
            "không",
            "một",
            "mốt",
            "hai",
            "ba",
            "bốn",
            "tư",
            "năm",
            "lăm",
            "sáu",
            "bảy",
            "tám",
            "chín",
            "mười",
            "mươi",
            "trăm",
            "nghìn",
            "ngàn",
            "triệu",
            "tỷ",
            "tỉ",
            "linh",
            "lẻ",
            "phẩy",
            "chấm",
        )

    private val IPA_VOWELS =
        setOf(
            'a',
            'e',
            'i',
            'o',
            'u',
            'y',
            'æ',
            'ɐ',
            'ɑ',
            'ɒ',
            'ɔ',
            'ə',
            'ɘ',
            'ɛ',
            'ɜ',
            'ɤ',
            'ɯ',
            'ɵ',
            'ø',
            'œ',
            'ʉ',
            'ʊ',
            'ʌ',
            'ɪ',
            'ɨ',
            'ɚ',
            'ɝ',
            'ᵻ',
            'ᵿ',
        )

    private val V3_GAP_SILENCE =
        mapOf(
            "para" to 0.70f,
            "sentence" to 0.50f,
            "minor" to 0.30f,
        )

    /**
     * Quote-preserving lightweight cleanup for VieNeu-TTS:
     * removes decorative separator lines (`---`, `***`) while preserving quotation marks
     * so [splitIntoSentences] keeps quoted dialogue intact.
     */
    fun preprocessForVieNeu(text: String): String {
        val cleaned =
            RE_SEPARATORS
                .replace(text, " ")
                .replace(RE_MULTI_SPACES, " ")
                .trim()
        return if (cleaned.any { it.isLetterOrDigit() }) cleaned else ""
    }

    fun gapSilenceSeconds(gapType: String): Float = V3_GAP_SILENCE[gapType] ?: V3_GAP_SILENCE.getValue("sentence")

    fun splitIntoSentences(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val (sentences, balanced) = scanSentences(text, quoteAware = true)
        return if (balanced) sentences else scanSentences(text, quoteAware = false).first
    }

    fun packSentencesIntoChunks(
        sentences: List<String>,
        maxChars: Int = DEFAULT_MAX_CHARS,
    ): List<String> {
        val finalChunks = mutableListOf<String>()
        var buffer = ""

        for (rawSentence in sentences) {
            val sentence = rawSentence.trim()
            if (sentence.isEmpty()) continue

            if (sentence.length > maxChars) {
                if (buffer.isNotEmpty()) {
                    finalChunks += buffer
                    buffer = ""
                }
                val subParts = RE_MINOR_PUNCT.split(sentence)
                for (rawPart in subParts) {
                    val part = rawPart.trim()
                    if (part.isEmpty()) continue
                    if (fits(buffer.length, part.length, maxChars)) {
                        buffer = if (buffer.isNotEmpty()) "$buffer $part" else part
                    } else {
                        if (buffer.isNotEmpty()) {
                            finalChunks += buffer
                        }
                        buffer = part
                        if (buffer.length > maxChars) {
                            val pieces = splitLongPart(buffer, maxChars)
                            if (pieces.size > 1) {
                                finalChunks.addAll(pieces.subList(0, pieces.size - 1))
                            }
                            buffer = pieces.lastOrNull().orEmpty()
                        }
                    }
                }
            } else {
                if (buffer.isNotEmpty() && !fits(buffer.length, sentence.length, maxChars)) {
                    finalChunks += buffer
                    buffer = sentence
                } else {
                    buffer = if (buffer.isNotEmpty()) "$buffer $sentence" else sentence
                }
            }
        }

        if (buffer.isNotEmpty()) {
            finalChunks += buffer
        }
        return finalChunks.map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun splitTextIntoChunks(
        text: String,
        maxChars: Int = DEFAULT_MAX_CHARS,
    ): List<String> {
        if (text.isBlank()) return emptyList()
        val finalChunks = mutableListOf<String>()
        for (rawPara in RE_NEWLINE.split(text.trim())) {
            val para = rawPara.trim()
            if (para.isNotEmpty()) {
                finalChunks.addAll(packSentencesIntoChunks(splitIntoSentences(para), maxChars))
            }
        }
        return finalChunks
    }

    fun splitTextIntoChunksWithGaps(
        text: String,
        maxChars: Int = DEFAULT_MAX_CHARS,
    ): Pair<List<String>, List<String>> {
        if (text.isBlank()) return emptyList<String>() to emptyList()
        val paragraphs = RE_NEWLINE.split(text.trim())
        val chunks = mutableListOf<String>()
        val gaps = mutableListOf<String>()
        for (rawPara in paragraphs) {
            val para = rawPara.trim()
            if (para.isEmpty()) continue
            val paraChunks = splitTextIntoChunks(para, maxChars)
            if (paraChunks.isEmpty()) continue
            if (chunks.isNotEmpty()) {
                gaps += "para"
            }
            paraChunks.forEachIndexed { index, chunk ->
                if (index > 0) {
                    gaps += classifyGap(paraChunks[index - 1])
                }
                chunks += chunk
            }
        }
        return chunks to gaps
    }

    fun isCueOnly(phonemes: String): Boolean =
        phonemes.contains("<|emotion_") &&
            RE_FRAME_MARKUP.replace(phonemes, "").none { it.isLetter() }

    fun syllableCount(phonemes: String): Int {
        val stripped = RE_FRAME_MARKUP.replace(phonemes, "")
        var total = 0
        for (tok in stripped.split(Regex("\\s+"))) {
            if (tok.isEmpty()) continue
            var groups = 0
            var inVowel = false
            var consonantSeen = true
            for (ch in tok) {
                when {
                    ch in IPA_VOWELS -> {
                        if (!inVowel && consonantSeen) {
                            groups += 1
                        }
                        inVowel = true
                        consonantSeen = false
                    }
                    ch == '\u02D0' || ch == '\u02C8' || ch == '\u02CC' || ch.isDigit() -> {
                        if ((ch == '\u02C8' || ch == '\u02CC') && groups > 0) {
                            inVowel = false
                            consonantSeen = true
                        } else {
                            inVowel = false
                        }
                    }
                    else -> {
                        inVowel = false
                        consonantSeen = true
                    }
                }
            }
            if (tok.any { it.isLetter() }) {
                total += maxOf(1, groups)
            }
        }
        return total
    }

    fun maxExpectedFrames(phonemes: String): Int {
        val stripped = RE_FRAME_MARKUP.replace(phonemes, "")
        val effLen = stripped.length
        var cap = FRAME_CAP_SLACK + ceil(MAX_FRAMES_PER_PHONE * effLen).toInt()
        if (isCueOnly(phonemes)) {
            return minOf(cap, SINGLE_WORD_MAX_FRAMES)
        }
        if (!phonemes.contains("<|emotion_")) {
            val syl = maxOf(1, syllableCount(phonemes))
            if (syl <= SYLLABLE_CAP_MAX_SYL && effLen <= SINGLE_WORD_MAX_PHONES * syl) {
                cap = minOf(cap, SINGLE_WORD_MAX_FRAMES + SYLLABLE_CAP_PER_EXTRA * (syl - 1))
            }
        }
        return cap
    }

    fun edgeSilence(
        wav: FloatArray,
        sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
        threshDb: Float = EDGE_THRESH_DB,
        winSeconds: Float = 0.01f,
    ): Pair<Int, Int> {
        val nSamp = wav.size
        val win = maxOf(1, (winSeconds * sampleRate).toInt())
        val nWin = nSamp / win
        if (nWin == 0) return nSamp to 0

        val thresh = 10.0.pow(threshDb / 20.0).toFloat()
        var firstAbove = -1
        var lastAbove = -1
        for (w in 0 until nWin) {
            var sum = 0f
            val base = w * win
            for (k in 0 until win) {
                sum += abs(wav[base + k])
            }
            if (sum / win > thresh) {
                if (firstAbove == -1) firstAbove = w
                lastAbove = w
            }
        }
        if (firstAbove == -1) return nSamp to 0
        val lead = firstAbove * win
        val tail = nSamp - (lastAbove + 1) * win
        return lead to tail
    }

    fun pausePadSamples(
        prevWav: FloatArray,
        nextWav: FloatArray,
        sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
        pauseSeconds: Float,
    ): Int {
        val (leadPrev, rawTail) = edgeSilence(prevWav, sampleRate)
        val tail = if (leadPrev == prevWav.size) prevWav.size else rawTail
        val (leadNext, _) = edgeSilence(nextWav, sampleRate)
        return maxOf(0, (pauseSeconds * sampleRate).toInt() - tail - leadNext)
    }

    private fun scanSentences(
        text: String,
        quoteAware: Boolean,
    ): Pair<List<String>, Boolean> {
        val sentences = mutableListOf<String>()
        val n = text.length
        var start = 0
        var i = 0
        var depth = 0
        var inQuote = false

        while (i < n) {
            val ch = text[i]
            when {
                quoteAware && ch == SYMMETRIC_QUOTE -> {
                    inQuote = !inQuote
                    i += 1
                }
                quoteAware && ch in OPENERS -> {
                    depth += 1
                    i += 1
                }
                quoteAware && ch in CLOSERS -> {
                    if (depth > 0) depth -= 1
                    i += 1
                }
                ch in SENT_END_CHARS && depth == 0 && !inQuote -> {
                    var j = i + 1
                    while (j < n && text[j] in SENT_END_CHARS) j += 1
                    while (j < n && text[j] in TRAILING_CLOSE) j += 1
                    if (j >= n || text[j].isWhitespace()) {
                        sentences += text.substring(start, j)
                        start = j
                        i = j
                    } else {
                        i = j
                    }
                }
                else -> i += 1
            }
        }

        if (start < n) {
            sentences += text.substring(start)
        }
        val cleaned = sentences.map { it.trim() }.filter { it.isNotEmpty() }
        return cleaned to (depth == 0 && !inQuote)
    }

    private fun tailSlack(maxChars: Int): Int = minOf(CHUNK_TAIL_SLACK, maxChars / 8)

    private fun fits(
        curLen: Int,
        addLen: Int,
        maxChars: Int,
    ): Boolean {
        val total = if (curLen > 0) curLen + 1 + addLen else addLen
        val slack = tailSlack(maxChars)
        return total <= maxChars || (addLen <= slack && total <= maxChars + slack)
    }

    private fun connKey(token: String): String = token.trim { it in CONN_STRIP_CHARS }.lowercase()

    private fun isNumberWord(token: String): Boolean {
        val key = connKey(token)
        return key in NUMBER_WORDS || (key.isNotEmpty() && key.all { it.isDigit() })
    }

    private fun spanLen(
        words: List<String>,
        start: Int,
        end: Int,
    ): Int {
        if (end <= start) return 0
        var sum = 0
        for (idx in start until end) {
            sum += words[idx].length
        }
        return sum + (end - start - 1)
    }

    private fun balancedCut(
        words: List<String>,
        start: Int,
        target: Double,
        maxChars: Int,
        minLeft: Int,
    ): Int {
        var bestNatDist = Double.POSITIVE_INFINITY
        var bestNatIdx = -1
        var bestPlainDist = Double.POSITIVE_INFINITY
        var bestPlainIdx = -1
        var endCap = start + 1

        for (j in (start + 1) until words.size) {
            val left = spanLen(words, start, j)
            if (left > maxChars) break
            endCap = j
            val key = connKey(words[j])
            val prev = connKey(words[j - 1])
            val nxt = if (j + 1 < words.size) connKey(words[j + 1]) else ""
            val dist = abs(left - target)
            val insidePair = (prev to key) in CONN_PAIRS
            val natural = (key in CONN_WORDS || (key to nxt) in CONN_PAIRS) && prev !in CONN_WORDS
            if (natural && !insidePair && left >= minLeft && dist < bestNatDist) {
                bestNatDist = dist
                bestNatIdx = j
            }
            val plainOk = !insidePair && !(isNumberWord(words[j - 1]) && isNumberWord(words[j]))
            if (plainOk && dist < bestPlainDist) {
                bestPlainDist = dist
                bestPlainIdx = j
            }
        }

        if (bestNatIdx != -1) return bestNatIdx
        if (bestPlainIdx != -1) return bestPlainIdx

        var end = endCap
        while (end > start + 1 && (connKey(words[end - 1]) to connKey(words[end])) in CONN_PAIRS) {
            end -= 1
        }
        return end
    }

    private fun splitLongPart(
        part: String,
        maxChars: Int,
    ): List<String> {
        val words = RE_TOKEN_KEEP_EN.findAll(part).map { it.value }.toList()
        if (words.isEmpty()) return emptyList()
        val minLeft = maxChars / 3
        val pieces = mutableListOf<String>()
        var start = 0

        while (start < words.size) {
            val rest = spanLen(words, start, words.size)
            if (rest <= maxChars) {
                pieces += words.subList(start, words.size).joinToString(" ")
                break
            }
            var full = start + 1
            while (full < words.size && spanLen(words, start, full + 1) <= maxChars) {
                full += 1
            }
            if (fits(spanLen(words, start, full), spanLen(words, full, words.size), maxChars)) {
                pieces += words.subList(start, words.size).joinToString(" ")
                break
            }
            val nPieces = (rest + maxChars - 1) / maxChars
            val end = balancedCut(words, start, rest.toDouble() / nPieces.toDouble(), maxChars, minLeft)
            pieces += words.subList(start, end).joinToString(" ")
            start = end
        }
        return pieces
    }

    private fun classifyGap(chunk: String): String {
        val trimmed = chunk.trimEnd()
        return if (trimmed.isNotEmpty() && trimmed.last() in setOf('.', '!', '?')) "sentence" else "minor"
    }
}
