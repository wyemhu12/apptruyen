package com.personal.apptruyen.tts.vieneu

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Lifecycle state of the on-demand VieNeu-TTS v3 Turbo model bundle on local storage.
 */
@Immutable
sealed interface VieNeuModelDownloadState {
    data object NotDownloaded : VieNeuModelDownloadState

    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val currentFileLabel: String,
    ) : VieNeuModelDownloadState {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data object Verifying : VieNeuModelDownloadState

    data class Ready(
        val totalSizeBytes: Long,
        val voiceCount: Int,
        val isNativeG2pAvailable: Boolean,
    ) : VieNeuModelDownloadState

    data object Deleting : VieNeuModelDownloadState

    data class Error(
        val message: String,
    ) : VieNeuModelDownloadState
}

@Serializable
data class VieNeuVoiceManifest(
    val default: String = "minh_quan_pro",
    val voices: List<VieNeuVoiceEntry> = emptyList(),
)

@Immutable
@Serializable
data class VieNeuVoiceEntry(
    val id: String,
    val name: String = "",
    val label: String = "",
    val frames: Int = 0,
) {
    fun displayLabel(): String =
        when {
            label.isNotBlank() -> label
            name.isNotBlank() -> name
            else -> id
        }
}

data class VieNeuLoadedVoice(
    val id: String,
    val label: String,
    val speakerEmbedding: FloatArray,
    val refCodes: Array<IntArray>,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VieNeuLoadedVoice) return false
        return id == other.id &&
            label == other.label &&
            speakerEmbedding.contentEquals(other.speakerEmbedding) &&
            refCodes.contentDeepEquals(other.refCodes)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + speakerEmbedding.contentHashCode()
        result = 31 * result + refCodes.contentDeepHashCode()
        return result
    }
}

@Serializable
data class VieNeuModelConfig(
    @SerialName("n_vq") val numQuantizers: Int = 16,
    @SerialName("hidden_size") val hiddenSize: Int = 768,
    @SerialName("num_hidden_layers") val numHiddenLayers: Int = 12,
    @SerialName("local_num_hidden_layers") val localNumHiddenLayers: Int = 1,
    @SerialName("local_num_attention_heads") val localNumAttentionHeads: Int = 8,
    @SerialName("audio_sample_rate") val audioSampleRate: Int = 48_000,
    @SerialName("audio_vocab_size") val audioVocabSize: Int = 1024,
    @SerialName("audio_pad_token_id") val audioPadTokenId: Int = 1024,
    @SerialName("text_prompt_start_token_id") val textPromptStartTokenId: Int = 3,
    @SerialName("text_prompt_end_token_id") val textPromptEndTokenId: Int = 4,
    @SerialName("speech_generation_start_token_id") val speechGenerationStartTokenId: Int = 5,
    @SerialName("speech_generation_end_token_id") val speechGenerationEndTokenId: Int = 6,
    @SerialName("audio_ref_slot_token_id") val audioRefSlotTokenId: Int = 7,
    @SerialName("default_style_token_id") val defaultStyleTokenId: Int = 16,
    @SerialName("text_vocab_size") val textVocabSize: Int = 419,
    @SerialName("unk_token_id") val unkTokenId: Int = 43,
    @SerialName("use_speaker_embedding") val useSpeakerEmbedding: Boolean = true,
    @SerialName("speaker_embedding_dim") val speakerEmbeddingDim: Int = 192,
) {
    val localHeadDim: Int
        get() = hiddenSize / localNumAttentionHeads.coerceAtLeast(1)
}

data class VieNeuArtifactSpec(
    val relativePath: String,
    val url: String,
    val expectedSizeBytes: Long,
    val expectedSha256: String?,
    val displayLabel: String,
)

/**
 * Exact verified upstream inventory for VieNeu-TTS v3 Turbo INT8 + MOSS Streaming Codec + sea-g2p v0.11.0.
 */
object VieNeuArtifactCatalog {
    const val MODEL_DIR_NAME = "tts_models/vieneu_v3_turbo"
    const val VOICES_DIR_NAME = "voices"
    const val VOICES_MANIFEST_RELATIVE_PATH = "voices/manifest.json"
    const val CONFIG_RELATIVE_PATH = "onnx_int8/config.json"
    const val TOKENIZER_RELATIVE_PATH = "onnx_int8/tokenizer.json"
    const val HEADS_RELATIVE_PATH = "onnx_int8/vieneu_v3_heads.npz"
    const val PREFILL_ONNX_RELATIVE_PATH = "onnx_int8/vieneu_prefill.onnx"
    const val DECODE_STEP_ONNX_RELATIVE_PATH = "onnx_int8/vieneu_decode_step.onnx"
    const val ACOUSTIC_ONNX_RELATIVE_PATH = "onnx_int8/vieneu_acoustic_cached.onnx"
    const val CODEC_ONNX_RELATIVE_PATH = "codec/moss_audio_tokenizer_decode_step.onnx"
    const val CODEC_META_RELATIVE_PATH = "codec/codec_browser_onnx_meta.json"
    const val SEA_G2P_DICT_RELATIVE_PATH = "g2p/sea_g2p.bin"

    const val ENCODER_PAD_CODE = 455
    const val CODEC_SAMPLES_PER_FRAME = 3840
    const val SAMPLE_RATE = 48_000
    const val TOTAL_BINARY_BYTES = 272_851_808L

    const val HF_VIENEU_BASE = "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/"
    const val HF_MOSS_BASE = "https://huggingface.co/OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX/resolve/main/"
    const val GH_SEA_G2P_DICT_URL =
        "https://github.com/pnnbao97/sea-g2p/releases/download/v0.11.0/sea_g2p.bin"

    val SAFE_VOICE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,64}$")

    /**
     * All 8 SHA-256 + byte-size verified binary artifacts (272,851,808 bytes total).
     */
    val VERIFIED_BINARY_ARTIFACTS: List<VieNeuArtifactSpec> =
        listOf(
            VieNeuArtifactSpec(
                relativePath = PREFILL_ONNX_RELATIVE_PATH,
                url = "${HF_VIENEU_BASE}onnx_int8/vieneu_prefill.onnx",
                expectedSizeBytes = 1_090_823L,
                expectedSha256 = "c6a80dabf67c820de798f8deb7d4e0f37d81b5d76e33fbe20ab5a67f2d371f4e",
                displayLabel = "Đang tải mô hình Prefill...",
            ),
            VieNeuArtifactSpec(
                relativePath = DECODE_STEP_ONNX_RELATIVE_PATH,
                url = "${HF_VIENEU_BASE}onnx_int8/vieneu_decode_step.onnx",
                expectedSizeBytes = 1_062_040L,
                expectedSha256 = "2c5b30bd8ccb751c58d651f44c074df10c4113efd08719adaa8e3dec6a6ce2ca",
                displayLabel = "Đang tải mô hình Decode...",
            ),
            VieNeuArtifactSpec(
                relativePath = ACOUSTIC_ONNX_RELATIVE_PATH,
                url = "${HF_VIENEU_BASE}onnx_int8/vieneu_acoustic_cached.onnx",
                expectedSizeBytes = 7_207_223L,
                expectedSha256 = "f631e3387c788c3d8b9a5ac5df94952af5bc4c4d1049ff8a751e76a246fff2d4",
                displayLabel = "Đang tải bộ giải mã âm học...",
            ),
            VieNeuArtifactSpec(
                relativePath = "onnx_int8/vieneu_backbone_shared.data",
                url = "${HF_VIENEU_BASE}onnx_int8/vieneu_backbone_shared.data",
                expectedSizeBytes = 103_891_968L,
                expectedSha256 = "bb683925f7c8d826fadca4f8a0252ae4d5fc5b7837c14f6857e18f4c6666588d",
                displayLabel = "Đang tải trọng số chính VieNeu...",
            ),
            VieNeuArtifactSpec(
                relativePath = HEADS_RELATIVE_PATH,
                url = "${HF_VIENEU_BASE}onnx_int8/vieneu_v3_heads.npz",
                expectedSizeBytes = 52_219_622L,
                expectedSha256 = "fb22484baa424bbb775133a6e5f0d00d6299b2b256fbe3312a864b85b9aed01e",
                displayLabel = "Đang tải bảng embedding...",
            ),
            VieNeuArtifactSpec(
                relativePath = CODEC_ONNX_RELATIVE_PATH,
                url = "${HF_MOSS_BASE}moss_audio_tokenizer_decode_step.onnx",
                expectedSizeBytes = 351_400L,
                expectedSha256 = "9527c86a29e1837edec1f74db57d5eeaadb3a715af3382703566460afed25855",
                displayLabel = "Đang tải bộ giải mã âm thanh MOSS...",
            ),
            VieNeuArtifactSpec(
                relativePath = "codec/moss_audio_tokenizer_decode_shared.data",
                url = "${HF_MOSS_BASE}moss_audio_tokenizer_decode_shared.data",
                expectedSizeBytes = 44_198_912L,
                expectedSha256 = "e69d52e0f4e84ca27850557ee54face46632d3a5a16c89bd246c7c408466dcad",
                displayLabel = "Đang tải trọng số âm thanh MOSS...",
            ),
            VieNeuArtifactSpec(
                relativePath = SEA_G2P_DICT_RELATIVE_PATH,
                url = GH_SEA_G2P_DICT_URL,
                expectedSizeBytes = 62_829_820L,
                expectedSha256 = "4346e690d0711ebc5231e7a42c5c88aaf6e40377e894b4617c018fd81c6f4096",
                displayLabel = "Đang tải từ điển phát âm tiếng Việt...",
            ),
        )

    val CONFIG_ARTIFACTS: List<VieNeuArtifactSpec> =
        listOf(
            VieNeuArtifactSpec(
                relativePath = CONFIG_RELATIVE_PATH,
                url = "${HF_VIENEU_BASE}onnx_int8/config.json",
                expectedSizeBytes = 2_152L,
                expectedSha256 = null,
                displayLabel = "Đang tải cấu hình mô hình...",
            ),
            VieNeuArtifactSpec(
                relativePath = TOKENIZER_RELATIVE_PATH,
                url = "${HF_VIENEU_BASE}onnx_int8/tokenizer.json",
                expectedSizeBytes = 22_320L,
                expectedSha256 = null,
                displayLabel = "Đang tải bộ tách token...",
            ),
            VieNeuArtifactSpec(
                relativePath = CODEC_META_RELATIVE_PATH,
                url = "${HF_MOSS_BASE}codec_browser_onnx_meta.json",
                expectedSizeBytes = 17_036L,
                expectedSha256 = null,
                displayLabel = "Đang tải siêu dữ liệu MOSS...",
            ),
            VieNeuArtifactSpec(
                relativePath = VOICES_MANIFEST_RELATIVE_PATH,
                url = "${HF_VIENEU_BASE}gguf/voices/manifest.json",
                expectedSizeBytes = 3_855L,
                expectedSha256 = null,
                displayLabel = "Đang tải danh sách giọng đọc...",
            ),
        )

    val CORE_ARTIFACTS: List<VieNeuArtifactSpec> = VERIFIED_BINARY_ARTIFACTS + CONFIG_ARTIFACTS

    fun voiceSpeakerEmbUrl(voiceId: String): String = "${HF_VIENEU_BASE}gguf/voices/$voiceId/speaker.emb.txt"

    fun voiceRefCodesUrl(voiceId: String): String = "${HF_VIENEU_BASE}gguf/voices/$voiceId/ref_codes.txt"

    fun voiceSpeakerEmbRelativePath(voiceId: String): String = "$VOICES_DIR_NAME/$voiceId/speaker.emb.txt"

    fun voiceRefCodesRelativePath(voiceId: String): String = "$VOICES_DIR_NAME/$voiceId/ref_codes.txt"

    /**
     * Strips trailing encoder-padded frame (codebook-0 == 455) from saved reference codes
     * per upstream `core_utils.py:125-134` (issue #198).
     */
    fun stripEncoderPadFrame(codes: Array<IntArray>): Array<IntArray> {
        if (codes.size > 1 && codes.last().isNotEmpty() && codes.last()[0] == ENCODER_PAD_CODE) {
            return codes.copyOfRange(0, codes.size - 1)
        }
        return codes
    }
}
