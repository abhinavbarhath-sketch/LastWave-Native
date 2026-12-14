package com.lastwave.app.data.otherworldly

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

/**
 * Voice-Host DJ voice (2.1): the system's on-device TTS. No voice cloning,
 * no fake performers — a plain system voice reads lines the DJ composed
 * from the listener's own history and stories.
 */
class VoiceHost(private val context: Context) {

    private val _available = MutableStateFlow(false)
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    private var tts: TextToSpeech? = null
    @Volatile private var onDone: (() -> Unit)? = null

    fun init() {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            _available.value = status == TextToSpeech.SUCCESS
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { _speaking.value = true }
                    override fun onDone(id: String?) { finish() }
                    @Deprecated("deprecated in Java")
                    override fun onError(id: String?) { finish() }
                    override fun onError(id: String?, code: Int) { finish() }
                    private fun finish() {
                        _speaking.value = false
                        val cb = onDone; onDone = null
                        cb?.invoke()
                    }
                })
            }
        }
    }

    fun speak(text: String, done: (() -> Unit)? = null) {
        val engine = tts ?: run { init(); return }
        if (!_available.value || text.isBlank()) { done?.invoke(); return }
        onDone = done
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, UUID.randomUUID().toString()) }
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
        if (result == TextToSpeech.ERROR) { onDone = null; done?.invoke() }
    }

    fun stop() {
        runCatching { tts?.stop() }
        _speaking.value = false
        val cb = onDone; onDone = null
        cb?.invoke()
    }

    fun shutdown() {
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        _available.value = false
        _speaking.value = false
    }
}
