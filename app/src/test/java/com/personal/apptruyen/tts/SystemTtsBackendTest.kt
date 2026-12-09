package com.personal.apptruyen.tts

import android.speech.tts.TextToSpeech
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

class SystemTtsBackendTest {
    private class FakeSystemTtsHandle(
        val enginePackage: String,
        var langResult: Int = TextToSpeech.LANG_AVAILABLE,
        var voices: List<TtsVoiceOption> = listOf(TtsVoiceOption("vi-vn-x-gda-local", "Nữ Việt 1 (vi-vn-x-gda-local)")),
        var currentVoice: String = "vi-vn-x-gda-local",
    ) : SystemTtsHandle {
        val spokenTexts = mutableListOf<Pair<String, String>>()
        var shutdownCount = 0
        var stopCount = 0
        var appliedSpeed = 1.0f
        var appliedPitch = 1.0f
        var listener: SystemUtteranceListener? = null

        override fun setLanguage(locale: Locale): Int = langResult

        override fun getOfflineVietnameseVoices(): List<TtsVoiceOption> = voices

        override fun getCurrentVoiceName(): String = currentVoice

        override fun setVoiceByName(voiceName: String): Boolean {
            if (voices.any { it.id == voiceName }) {
                currentVoice = voiceName
                return true
            }
            return false
        }

        override fun setSpeechRate(speed: Float) {
            appliedSpeed = speed
        }

        override fun setPitch(pitch: Float) {
            appliedPitch = pitch
        }

        override fun setUtteranceListener(listener: SystemUtteranceListener) {
            this.listener = listener
        }

        override fun speak(
            text: String,
            utteranceId: String,
        ): Int {
            spokenTexts += text to utteranceId
            return TextToSpeech.SUCCESS
        }

        override fun stop() {
            stopCount += 1
        }

        override fun shutdown() {
            shutdownCount += 1
        }
    }

    private class RecordingCallbacks : TtsEngineCallbacks {
        data class ReadyEvent(
            val hasVi: Boolean,
            val voices: List<TtsVoiceOption>,
            val currentVoiceId: String,
            val errorMessage: String?,
        )

        val readyEvents = mutableListOf<ReadyEvent>()
        val startedIds = mutableListOf<String>()
        val doneIds = mutableListOf<String>()
        val errors = mutableListOf<Triple<String?, String, Boolean>>()

        override fun onReady(
            hasVietnameseVoice: Boolean,
            availableVoices: List<TtsVoiceOption>,
            currentVoiceId: String,
            errorMessage: String?,
        ) {
            readyEvents += ReadyEvent(hasVietnameseVoice, availableVoices, currentVoiceId, errorMessage)
        }

        override fun onStart(utteranceId: String) {
            startedIds += utteranceId
        }

        override fun onDone(utteranceId: String) {
            doneIds += utteranceId
        }

        override fun onError(
            utteranceId: String?,
            message: String,
            shouldFallbackToSystem: Boolean,
        ) {
            errors += Triple(utteranceId, message, shouldFallbackToSystem)
        }
    }

    @Test
    fun `rebindEngine rejects stale init callbacks and shuts down stale handle`() {
        val pendingInits = mutableListOf<Triple<String, FakeSystemTtsHandle, (SystemTtsHandle, Int) -> Unit>>()
        val factory =
            SystemTtsFactory { pkg, onInit ->
                val handle = FakeSystemTtsHandle(pkg)
                pendingInits += Triple(pkg, handle, onInit)
                handle
            }
        val callbacks = RecordingCallbacks()
        val backend = SystemTtsBackend(factory)

        backend.setEnginePackage("com.google.android.tts")
        backend.initialize(callbacks)
        backend.rebindEngine("com.k2fsa.sherpa.onnx.tts.engine")

        assertEquals(2, pendingInits.size)
        val (_, firstHandle, firstOnInit) = pendingInits[0]
        val (_, secondHandle, secondOnInit) = pendingInits[1]

        // Late callback from first (stale) engine must be ignored and shut down
        firstOnInit(firstHandle, TextToSpeech.SUCCESS)
        assertTrue(callbacks.readyEvents.isEmpty())
        assertTrue(firstHandle.shutdownCount >= 1)

        // Current engine callback succeeds
        secondOnInit(secondHandle, TextToSpeech.SUCCESS)
        assertEquals(1, callbacks.readyEvents.size)
        assertEquals("com.k2fsa.sherpa.onnx.tts.engine", backend.activeEnginePackage())
        assertTrue(callbacks.readyEvents[0].hasVi)
        assertNull(callbacks.readyEvents[0].errorMessage)
    }

    @Test
    fun `uninstalled or failing system engine package falls back automatically to device default`() {
        val requestedPackages = mutableListOf<String>()
        val factory =
            SystemTtsFactory { pkg, onInit ->
                requestedPackages += pkg
                val handle = FakeSystemTtsHandle(pkg)
                if (pkg == "com.removed.tts.engine") {
                    onInit(handle, TextToSpeech.ERROR)
                } else {
                    onInit(handle, TextToSpeech.SUCCESS)
                }
                handle
            }
        val callbacks = RecordingCallbacks()
        val backend = SystemTtsBackend(factory)

        backend.setEnginePackage("com.removed.tts.engine")
        backend.initialize(callbacks)

        assertEquals(listOf("com.removed.tts.engine", ""), requestedPackages)
        assertEquals("", backend.activeEnginePackage())
        assertEquals(1, callbacks.readyEvents.size)
        assertTrue(callbacks.readyEvents[0].hasVi)
        assertTrue(callbacks.errors.isEmpty())
    }

    @Test
    fun `speak preprocesses quotes for system TTS and advances blank separator paragraphs via onDone`() {
        lateinit var activeHandle: FakeSystemTtsHandle
        val factory =
            SystemTtsFactory { pkg, onInit ->
                FakeSystemTtsHandle(pkg).also { handle ->
                    activeHandle = handle
                    onInit(handle, TextToSpeech.SUCCESS)
                }
            }
        val callbacks = RecordingCallbacks()
        val backend = SystemTtsBackend(factory)
        backend.initialize(callbacks)

        backend.speak("\"Xin chào Dr.Bach!\"", "p_0")
        assertEquals(1, activeHandle.spokenTexts.size)
        assertEquals("Xin chào Dr Bach!", activeHandle.spokenTexts[0].first)
        assertEquals("p_0", activeHandle.spokenTexts[0].second)

        // Quote/separator-only paragraph becomes blank after preprocessing and advances via onDone
        backend.speak("\"---\"", "p_1")
        assertEquals(1, activeHandle.spokenTexts.size)
        assertEquals(listOf("p_1"), callbacks.doneIds)
        assertFalse(callbacks.errors.isNotEmpty())
    }
}
