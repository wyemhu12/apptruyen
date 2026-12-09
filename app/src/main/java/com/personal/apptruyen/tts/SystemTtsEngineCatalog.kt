package com.personal.apptruyen.tts

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.MissingResourceException
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Queries installed Android System TTS engines (Google TTS, SherpaTTS, Samsung TTS, etc.)
 * and probes offline Vietnamese voices without starting [TtsService].
 */
@Singleton
class SystemTtsEngineCatalog
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ISystemTtsInspector {
        override fun getInstalledEngines(): List<SystemTtsEngineInfo> {
            val pm = context.packageManager
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            val resolvedServices =
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.queryIntentServices(intent, 0)
                    }
                } catch (e: Exception) {
                    Timber.w(e, "Failed to query installed TTS services")
                    emptyList()
                }

            val defaultPackage = resolveDefaultEnginePackage()
            val seen = LinkedHashSet<String>()
            val engines = mutableListOf<SystemTtsEngineInfo>()

            for (resolveInfo in resolvedServices) {
                val serviceInfo = resolveInfo.serviceInfo ?: continue
                val pkg = serviceInfo.packageName ?: continue
                if (!seen.add(pkg)) continue
                val label =
                    try {
                        resolveInfo
                            .loadLabel(pm)
                            .toString()
                            .trim()
                            .ifBlank { pkg }
                    } catch (_: Exception) {
                        pkg
                    }
                engines +=
                    SystemTtsEngineInfo(
                        packageName = pkg,
                        label = label,
                        isSystemDefault = pkg == defaultPackage,
                    )
            }

            return engines.sortedWith(
                compareByDescending<SystemTtsEngineInfo> { it.isSystemDefault }
                    .thenBy { it.label.lowercase() },
            )
        }

        override suspend fun getOfflineVietnameseVoices(enginePackage: String): List<TtsVoiceOption> {
            val probeRef = AtomicReference<TextToSpeech?>(null)
            val deferred = CompletableDeferred<List<TtsVoiceOption>>()

            return try {
                withTimeoutOrNull(VOICE_PROBE_TIMEOUT_MS) {
                    withContext(Dispatchers.Main.immediate) {
                        val listener =
                            TextToSpeech.OnInitListener { status ->
                                val instance = probeRef.get()
                                if (status != TextToSpeech.SUCCESS || instance == null) {
                                    deferred.complete(emptyList())
                                    return@OnInitListener
                                }
                                val voices = extractOfflineVietnameseVoices(instance)
                                deferred.complete(voices)
                            }

                        val created =
                            try {
                                if (enginePackage.isBlank()) {
                                    TextToSpeech(context, listener)
                                } else {
                                    TextToSpeech(context, listener, enginePackage)
                                }
                            } catch (e: Exception) {
                                Timber.w(e, "Failed to construct probe TextToSpeech for engine=%s", enginePackage)
                                deferred.complete(emptyList())
                                null
                            }

                        if (created != null) {
                            probeRef.set(created)
                        }
                    }
                    deferred.await()
                } ?: emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Failed probing offline Vietnamese voices for engine=%s", enginePackage)
                emptyList()
            } finally {
                probeRef.getAndSet(null)?.let { probe ->
                    try {
                        probe.stop()
                    } catch (_: Exception) {
                    }
                    try {
                        probe.shutdown()
                    } catch (_: Exception) {
                    }
                }
            }
        }

        private fun resolveDefaultEnginePackage(): String =
            try {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH).orEmpty()
            } catch (_: Exception) {
                ""
            }

        private fun extractOfflineVietnameseVoices(tts: TextToSpeech): List<TtsVoiceOption> =
            try {
                tts.voices
                    ?.filter { voice ->
                        val iso3 =
                            try {
                                voice.locale.isO3Language
                            } catch (_: MissingResourceException) {
                                null
                            }
                        isVietnameseLanguageTag(voice.locale.language, iso3) &&
                            !voice.isNetworkConnectionRequired
                    }?.map { voice ->
                        TtsVoiceOption(
                            id = voice.name,
                            label = formatSystemVoiceLabel(voice.name),
                        )
                    }?.sortedBy { it.id }
                    ?: emptyList()
            } catch (e: Exception) {
                Timber.w(e, "Failed reading voices from probe TextToSpeech")
                emptyList()
            }

        companion object {
            private const val VOICE_PROBE_TIMEOUT_MS = 4_000L
        }
    }
