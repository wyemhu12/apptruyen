package com.personal.apptruyen.tts.vieneu

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.Normalizer
import java.util.regex.Pattern

/**
 * Pure-Kotlin HuggingFace ByteLevel BPE tokenizer implementing the exact pipeline
 * in VieNeu-TTS v3 Turbo `onnx_int8/tokenizer.json`:
 * NFC normalization -> added/special token split -> GPT-2 regex split ->
 * ByteLevel `bytes_to_unicode` -> rank-ordered BPE merges -> vocab lookup (`unk_token_id = 43`).
 */
class VieNeuBpeTokenizer private constructor(
    private val vocab: Map<String, Int>,
    private val mergeRanks: Map<Pair<String, String>, Int>,
    private val addedTokens: Map<String, Int>,
    private val addedTokenPattern: Pattern?,
    private val splitPattern: Pattern,
    private val unkTokenId: Int,
) {
    private val bpeCache = HashMap<String, List<String>>(256)

    fun encode(text: String): IntArray {
        if (text.isEmpty()) return IntArray(0)
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
        val ids = ArrayList<Int>(normalized.length)

        val specialPattern = addedTokenPattern
        if (specialPattern == null) {
            encodeNormalSegment(normalized, ids)
        } else {
            val matcher = specialPattern.matcher(normalized)
            var lastEnd = 0
            while (matcher.find()) {
                if (matcher.start() > lastEnd) {
                    encodeNormalSegment(normalized.substring(lastEnd, matcher.start()), ids)
                }
                val tokenText = matcher.group()
                ids += (addedTokens[tokenText] ?: unkTokenId)
                lastEnd = matcher.end()
            }
            if (lastEnd < normalized.length) {
                encodeNormalSegment(normalized.substring(lastEnd), ids)
            }
        }

        return ids.toIntArray()
    }

    private fun encodeNormalSegment(
        segment: String,
        outIds: MutableList<Int>,
    ) {
        if (segment.isEmpty()) return
        val matcher = splitPattern.matcher(segment)
        while (matcher.find()) {
            val piece = matcher.group()
            if (piece.isEmpty()) continue
            val byteEncoded = toByteLevelString(piece)
            val bpeTokens = bpe(byteEncoded)
            for (tok in bpeTokens) {
                outIds += (vocab[tok] ?: unkTokenId)
            }
        }
    }

    private fun bpe(token: String): List<String> {
        bpeCache[token]?.let { return it }
        if (token.isEmpty()) return emptyList()

        var word = ArrayList<String>(token.length)
        for (ch in token) {
            word += ch.toString()
        }
        if (word.size == 1) {
            bpeCache[token] = word
            return word
        }

        while (word.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestFirst = ""
            var bestSecond = ""
            for (i in 0 until word.size - 1) {
                val pair = word[i] to word[i + 1]
                val rank = mergeRanks[pair]
                if (rank != null && rank < bestRank) {
                    bestRank = rank
                    bestFirst = pair.first
                    bestSecond = pair.second
                }
            }
            if (bestRank == Int.MAX_VALUE) break

            val nextWord = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == bestFirst && word[i + 1] == bestSecond) {
                    nextWord += (bestFirst + bestSecond)
                    i += 2
                } else {
                    nextWord += word[i]
                    i += 1
                }
            }
            word = nextWord
        }

        if (bpeCache.size < MAX_CACHE_ENTRIES) {
            bpeCache[token] = word
        }
        return word
    }

    companion object {
        private const val DEFAULT_UNK_ID = 43
        private const val MAX_CACHE_ENTRIES = 4_096
        private const val DEFAULT_GPT2_REGEX =
            "(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\\r\\n\\p{L}\\p{N}]?\\p{L}+|\\p{N}| ?[^\\s\\p{L}\\p{N}]+[\\r\\n]*|\\s*[\\r\\n]+|\\s+(?!\\S)|\\s+"

        private val json = Json { ignoreUnknownKeys = true }

        private val BYTE_TO_CHAR: CharArray = buildBytesToUnicode()

        fun fromFile(file: File): VieNeuBpeTokenizer = fromJsonString(file.readText(Charsets.UTF_8))

        fun fromJsonString(jsonText: String): VieNeuBpeTokenizer {
            val root = json.parseToJsonElement(jsonText).jsonObject
            val model = root["model"]?.jsonObject ?: error("Missing 'model' object in tokenizer.json")

            val vocabObj = model["vocab"]?.jsonObject ?: error("Missing 'model.vocab' in tokenizer.json")
            val vocab = HashMap<String, Int>(vocabObj.size * 2)
            for ((k, v) in vocabObj) {
                vocab[k] = v.jsonPrimitive.int
            }

            val addedTokens = LinkedHashMap<String, Int>()
            root["added_tokens"]?.jsonArray?.forEach { elem ->
                val obj = elem.jsonObject
                val content = obj["content"]?.jsonPrimitive?.content
                val id = obj["id"]?.jsonPrimitive?.int
                if (!content.isNullOrEmpty() && id != null) {
                    addedTokens[content] = id
                    vocab.putIfAbsent(content, id)
                }
            }

            val mergesElem = model["merges"]?.jsonArray
            val mergeRanks = HashMap<Pair<String, String>, Int>((mergesElem?.size ?: 0) * 2)
            mergesElem?.forEachIndexed { index, elem ->
                val pair =
                    when (elem) {
                        is JsonArray -> {
                            if (elem.size >= 2) {
                                elem[0].jsonPrimitive.content to elem[1].jsonPrimitive.content
                            } else {
                                null
                            }
                        }
                        is JsonPrimitive -> {
                            val parts = elem.content.split(' ', limit = 2)
                            if (parts.size == 2) parts[0] to parts[1] else null
                        }
                        else -> null
                    }
                if (pair != null) {
                    mergeRanks[pair] = index
                }
            }

            val unkTokenName = model["unk_token"]?.jsonPrimitive?.content ?: "<|unk|>"
            val unkTokenId = vocab[unkTokenName] ?: DEFAULT_UNK_ID

            val regexStr = extractSplitRegex(root["pre_tokenizer"]?.jsonObject) ?: DEFAULT_GPT2_REGEX
            val splitPattern = Pattern.compile(regexStr)

            val addedPattern =
                if (addedTokens.isEmpty()) {
                    null
                } else {
                    val alt =
                        addedTokens.keys
                            .sortedByDescending { it.length }
                            .joinToString("|") { Pattern.quote(it) }
                    Pattern.compile(alt)
                }

            return VieNeuBpeTokenizer(
                vocab = vocab,
                mergeRanks = mergeRanks,
                addedTokens = addedTokens,
                addedTokenPattern = addedPattern,
                splitPattern = splitPattern,
                unkTokenId = unkTokenId,
            )
        }

        internal fun toByteLevelString(input: String): String {
            val bytes = input.toByteArray(Charsets.UTF_8)
            val sb = StringBuilder(bytes.size)
            for (b in bytes) {
                sb.append(BYTE_TO_CHAR[b.toInt() and 0xFF])
            }
            return sb.toString()
        }

        private fun extractSplitRegex(preTokenizer: JsonObject?): String? {
            if (preTokenizer == null) return null
            val type = preTokenizer["type"]?.jsonPrimitive?.content
            if (type == "Split") {
                return preTokenizer["pattern"]
                    ?.jsonObject
                    ?.get("Regex")
                    ?.jsonPrimitive
                    ?.content
            }
            if (type == "Sequence") {
                val list = preTokenizer["pretokenizers"]?.jsonArray ?: return null
                for (item in list) {
                    val found = extractSplitRegex(item.jsonObject)
                    if (found != null) return found
                }
            }
            return null
        }

        private fun buildBytesToUnicode(): CharArray {
            val bs = ArrayList<Int>(256)
            for (b in '!'.code..'~'.code) bs += b
            for (b in '\u00A1'.code..'\u00AC'.code) bs += b
            for (b in '\u00AE'.code..'\u00FF'.code) bs += b
            val cs = ArrayList<Int>(bs)
            val present = BooleanArray(256)
            for (b in bs) present[b] = true

            var n = 0
            for (b in 0..255) {
                if (!present[b]) {
                    bs += b
                    cs += (256 + n)
                    n += 1
                }
            }

            val table = CharArray(256)
            for (i in bs.indices) {
                table[bs[i]] = cs[i].toChar()
            }
            return table
        }
    }
}
