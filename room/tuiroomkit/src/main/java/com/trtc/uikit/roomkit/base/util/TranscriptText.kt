package com.trtc.uikit.roomkit.base.util

import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStore
import io.trtc.tuikit.atomicxcore.api.ai.TranscriberMessage
import io.trtc.tuikit.atomicxcore.api.ai.TranslationLanguage

fun translatedText(message: TranscriberMessage, roomID: String): String {
    val selfLanguage = AITranscriberStore.create(roomID).transcriberState.selfLanguage.value
    val language = TranslationLanguage.entries.firstOrNull { it.value == selfLanguage.value }
    return language?.let { message.translationTexts[it] }.orEmpty()
}
