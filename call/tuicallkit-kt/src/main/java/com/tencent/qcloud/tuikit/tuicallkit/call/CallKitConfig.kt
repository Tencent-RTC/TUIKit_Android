package com.tencent.qcloud.tuikit.tuicallkit.call

import android.content.Context
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class CallKitConfig private constructor(context: Context) {

    enum class TranscriptFontSize(
        val storeValue: String,
        val textSizeSp: Float,
        val textLineHeightDp: Int,
        val auxSizeSp: Float,
        val auxLineHeightDp: Int,
    ) {
        SM("sm", 14f, 20, 11f, 16),
        MD("md", 16f, 22, 13f, 18),
        LG("lg", 18f, 24, 15f, 20);

        companion object {
            fun fromStoreValue(value: String): TranscriptFontSize {
                return entries.firstOrNull { it.storeValue == value } ?: MD
            }
        }
    }

    val transcriptionChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var callingBellPath: String = ""
        private set
    var enableFloatWindow: Boolean = true
        private set
    var enableIncomingBanner: Boolean = true
        private set
    var enableVirtualBackground: Boolean = false
        private set
    var enableAITranscriber: Boolean = false
        private set
    private val transcriptionButtonVisibility = MutableStateFlow(false)
    val isTranscriptionButtonVisible = transcriptionButtonVisibility.asStateFlow()
    var screenOrientation: Int = 0
        private set

    var enableMuteMode: Boolean = false
        private set
    var showOriginalTranscript: Boolean = false
        private set
    var transcriptFontSize: TranscriptFontSize = TranscriptFontSize.MD
        private set
    var transcriptionTargetLanguage: String = ""
        private set

    var ccPresetEnabled: Boolean = true
        private set
    var simpleViewHintShown: Boolean = false
        private set

    init {
        enableMuteMode = preferences.getBoolean(KEY_MUTE_MODE, false)
        simpleViewHintShown = preferences.getBoolean(KEY_SIMPLE_VIEW_HINT_SHOWN, false)
        restoreTranscriptionPrefs()
    }

    private fun restoreTranscriptionPrefs() {
        when (preferences.getString(KEY_CC_PRESET_ENABLED, null)) {
            null, PRESET_ON -> {
                ccPresetEnabled = true
                showOriginalTranscript = preferences.getBoolean(KEY_SHOW_ORIGINAL_TRANSCRIPT, false)
                transcriptFontSize = TranscriptFontSize.fromStoreValue(preferences.getString(KEY_TRANSCRIPT_FONT_SIZE, "").orEmpty())
                transcriptionTargetLanguage = preferences.getString(KEY_TRANSCRIPTION_TARGET_LANGUAGE, null)
                    ?.takeIf { it in SUPPORTED_TRANSCRIPTION_LANGUAGES }
                    ?: defaultTargetLanguage()
            }
            else -> {
                ccPresetEnabled = false
                showOriginalTranscript = false
                transcriptFontSize = TranscriptFontSize.MD
                transcriptionTargetLanguage = defaultTargetLanguage()
            }
        }
    }

    fun markSimpleViewHintShown() {
        simpleViewHintShown = true
        preferences.edit().putBoolean(KEY_SIMPLE_VIEW_HINT_SHOWN, true).apply()
    }

    fun updateMuteMode(enable: Boolean) {
        enableMuteMode = enable
        preferences.edit().putBoolean(KEY_MUTE_MODE, enable).apply()
    }

    fun updateCallingBell(filePath: String) {
        callingBellPath = filePath
    }

    fun updateFloatWindow(enable: Boolean) {
        enableFloatWindow = enable
    }

    fun updateIncomingBanner(enable: Boolean) {
        enableIncomingBanner = enable
    }

    fun updateVirtualBackground(enable: Boolean) {
        enableVirtualBackground = enable
    }

    fun setTranscriptionButtonVisible(visible: Boolean) {
        transcriptionButtonVisibility.value = visible
    }

    fun updateCurrentCallAITranscriber(enable: Boolean) {
        if (enableAITranscriber == enable) return
        enableAITranscriber = enable
        transcriptionChanged.tryEmit(Unit)
    }

    fun resetCurrentCallAITranscriber() {
        enableAITranscriber = false
        if (!ccPresetEnabled) {
            showOriginalTranscript = false
            transcriptFontSize = TranscriptFontSize.MD
            transcriptionTargetLanguage = defaultTargetLanguage()
        }
    }

    fun updateScreenOrientation(orientation: Int) {
        screenOrientation = orientation
    }

    fun updateShowOriginalTranscript(show: Boolean) {
        showOriginalTranscript = show
        if (ccPresetEnabled) {
            preferences.edit().putBoolean(KEY_SHOW_ORIGINAL_TRANSCRIPT, show).apply()
        }
        transcriptionChanged.tryEmit(Unit)
    }

    fun updateTranscriptFontSize(size: TranscriptFontSize) {
        transcriptFontSize = size
        if (ccPresetEnabled) {
            preferences.edit().putString(KEY_TRANSCRIPT_FONT_SIZE, size.storeValue).apply()
        }
        transcriptionChanged.tryEmit(Unit)
    }

    fun updateTranscriptionLanguage(language: String) {
        transcriptionTargetLanguage = language
        if (ccPresetEnabled) {
            preferences.edit().putString(KEY_TRANSCRIPTION_TARGET_LANGUAGE, language).apply()
        }
        transcriptionChanged.tryEmit(Unit)
    }

    fun updateCcPresetEnabled(enabled: Boolean) {
        if (ccPresetEnabled == enabled) return
        ccPresetEnabled = enabled
        val editor = preferences.edit()
        editor.putString(KEY_CC_PRESET_ENABLED, if (enabled) PRESET_ON else PRESET_OFF)
        if (enabled) {
            editor.putBoolean(KEY_SHOW_ORIGINAL_TRANSCRIPT, showOriginalTranscript)
            editor.putString(KEY_TRANSCRIPT_FONT_SIZE, transcriptFontSize.storeValue)
            editor.putString(KEY_TRANSCRIPTION_TARGET_LANGUAGE, transcriptionTargetLanguage)
        } else {
            editor.remove(KEY_SHOW_ORIGINAL_TRANSCRIPT)
            editor.remove(KEY_TRANSCRIPT_FONT_SIZE)
            editor.remove(KEY_TRANSCRIPTION_TARGET_LANGUAGE)
        }
        editor.apply()
        transcriptionChanged.tryEmit(Unit)
    }

    private fun defaultTargetLanguage(): String {
        return if (Locale.getDefault().language == Locale.CHINESE.language) "zh" else "en"
    }

    companion object {
        private const val PREFS_NAME = "com.tencent.callkit.config"
        private const val KEY_MUTE_MODE = "com.tencent.callkit.config.muteMode"
        private const val KEY_SHOW_ORIGINAL_TRANSCRIPT = "com.tencent.callkit.config.showOriginalTranscript"
        private const val KEY_TRANSCRIPT_FONT_SIZE = "com.tencent.callkit.config.transcriptFontSize"
        private const val KEY_TRANSCRIPTION_TARGET_LANGUAGE = "com.tencent.callkit.config.transcriptionTargetLanguage"
        private const val KEY_CC_PRESET_ENABLED = "com.tencent.callkit.config.ccPresetEnabled"
        private const val KEY_SIMPLE_VIEW_HINT_SHOWN = "com.tencent.callkit.config.simpleViewHintShown"
        val SUPPORTED_TRANSCRIPTION_LANGUAGES = listOf("zh", "en", "ja", "ko")
        private const val PRESET_ON = "1"
        private const val PRESET_OFF = "0"

        @Volatile
        private var instance: CallKitConfig? = null

        fun install(context: Context): CallKitConfig {
            return instance ?: synchronized(this) {
                instance ?: CallKitConfig(context.applicationContext).also { instance = it }
            }
        }

        val shared: CallKitConfig
            get() = checkNotNull(instance) { "TUICallKit.createInstance(context) must be called before using the kit" }
    }
}
