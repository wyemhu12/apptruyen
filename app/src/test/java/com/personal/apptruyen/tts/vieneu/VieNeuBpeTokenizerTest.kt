package com.personal.apptruyen.tts.vieneu

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VieNeuBpeTokenizerTest {
    private val sampleTokenizerJsonPairArray =
        """
        {
          "version": "1.0",
          "added_tokens": [
            { "id": 8, "content": "<|emotion_0|>", "special": true },
            { "id": 43, "content": "<|unk|>", "special": true }
          ],
          "normalizer": { "type": "NFC" },
          "pre_tokenizer": {
            "type": "Sequence",
            "pretokenizers": [
              {
                "type": "Split",
                "pattern": {
                  "Regex": "(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\\r\\n\\p{L}\\p{N}]?\\p{L}+|\\p{N}| ?[^\\s\\p{L}\\p{N}]+[\\r\\n]*|\\s*[\\r\\n]+|\\s+(?!\\S)|\\s+"
                },
                "behavior": "Isolated",
                "invert": false
              },
              { "type": "ByteLevel", "add_prefix_space": false }
            ]
          },
          "model": {
            "type": "BPE",
            "unk_token": "<|unk|>",
            "vocab": {
              "<|emotion_0|>": 8,
              "<|unk|>": 43,
              "a": 50,
              "b": 51,
              "ab": 52,
              "Ġ": 60,
              "Ġa": 61,
              "Ã": 70,
              "¡": 71,
              "Ã¡": 72
            },
            "merges": [
              ["a", "b"],
              ["Ġ", "a"],
              ["Ã", "¡"]
            ]
          }
        }
        """.trimIndent()

    @Test
    fun `encode applies NFC, splits special tokens literally, merges pair-array BPE, and maps unk to 43`() {
        val tokenizer = VieNeuBpeTokenizer.fromJsonString(sampleTokenizerJsonPairArray)

        // "a\u0301" (NFD) normalizes to "á" (UTF-8 C3 A1 -> ByteLevel "Ã¡" -> merged to 72).
        // GPT-2 regex splits "<|emotion_0|>ab a a\u0301z" into:
        // <|emotion_0|>(8), "ab"(52), " a" -> Ġa(61), " áz" -> Ġ(60), Ã¡(72), z(unk=43).
        val nfdInput = "<|emotion_0|>ab a a\u0301z"
        val ids = tokenizer.encode(nfdInput)
        assertArrayEquals(intArrayOf(8, 52, 61, 60, 72, 43), ids)
    }

    @Test
    fun `encode supports legacy string-format merges as well as pair-array merges`() {
        val stringMergesJson =
            sampleTokenizerJsonPairArray.replace(
                """
                ["a", "b"],
                ["Ġ", "a"],
                ["Ã", "¡"]
                """.trimIndent(),
                """"a b", "Ġ a", "Ã ¡"""",
            )
        val tokenizer = VieNeuBpeTokenizer.fromJsonString(stringMergesJson)
        val ids = tokenizer.encode("ab a")
        assertArrayEquals(intArrayOf(52, 61), ids)
        assertEquals(0, tokenizer.encode("").size)
    }
}
