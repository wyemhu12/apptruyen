package com.personal.apptruyen.di

import com.personal.apptruyen.tts.ISystemTtsInspector
import com.personal.apptruyen.tts.SystemTtsEngineCatalog
import com.personal.apptruyen.tts.vieneu.AndroidSynthesisPerformanceHint
import com.personal.apptruyen.tts.vieneu.ISeaG2pPhonemizer
import com.personal.apptruyen.tts.vieneu.ISynthesisPerformanceHint
import com.personal.apptruyen.tts.vieneu.IVieNeuModelManager
import com.personal.apptruyen.tts.vieneu.IVieNeuSynthesizer
import com.personal.apptruyen.tts.vieneu.SeaG2pPhonemizer
import com.personal.apptruyen.tts.vieneu.VieNeuModelManager
import com.personal.apptruyen.tts.vieneu.VieNeuOnnxSynthesizer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module binding System TTS inspection and VieNeu-TTS v3 Turbo singleton components.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class TtsModule {
    @Binds
    @Singleton
    abstract fun bindSystemTtsInspector(impl: SystemTtsEngineCatalog): ISystemTtsInspector

    @Binds
    @Singleton
    abstract fun bindSeaG2pPhonemizer(impl: SeaG2pPhonemizer): ISeaG2pPhonemizer

    @Binds
    @Singleton
    abstract fun bindVieNeuSynthesizer(impl: VieNeuOnnxSynthesizer): IVieNeuSynthesizer

    @Binds
    @Singleton
    abstract fun bindVieNeuModelManager(impl: VieNeuModelManager): IVieNeuModelManager

    @Binds
    @Singleton
    abstract fun bindSynthesisPerformanceHint(impl: AndroidSynthesisPerformanceHint): ISynthesisPerformanceHint
}
