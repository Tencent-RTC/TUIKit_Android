package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * 变声玩法「试听 / 试说」本地发声（⚠️ 纯演示）。
 * 用系统 [TextToSpeech] 朗读角色台词，并按音调 · 厚薄把参数映射到 TTS 的
 * pitch · speechRate 上，模拟不同声线；没有真实变声链路，只让 Demo 能出声。
 */
internal object VoiceLoungePreviewTts {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: (() -> Unit)? = null

    fun prepare(context: Context) {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.CHINESE
                pending?.invoke()
            }
            pending = null
        }
    }

    /**
     * @param pitch  音调半音（-12..12），正值更尖、负值更沉
     * @param formant 厚薄（-1..1），越厚语速越慢
     */
    fun speak(context: Context, text: String, pitch: Float = 0f, formant: Float = 0f) {
        prepare(context)
        val action: () -> Unit = {
            tts?.apply {
                setPitch((1f + pitch / 12f * 0.9f).coerceIn(0.4f, 2.0f))
                setSpeechRate((1f - formant * 0.25f).coerceIn(0.6f, 1.6f))
                speak(text, TextToSpeech.QUEUE_FLUSH, null, "voice_changer_preview")
            }
            Unit
        }
        if (ready) action() else pending = action
    }

    fun stop() {
        tts?.stop()
        pending = null
    }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
        pending = null
    }
}
