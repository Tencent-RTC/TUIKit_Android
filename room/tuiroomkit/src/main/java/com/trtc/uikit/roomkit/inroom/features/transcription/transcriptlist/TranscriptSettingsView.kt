package com.trtc.uikit.roomkit.inroom.features.transcription.transcriptlist

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStore
import io.trtc.tuikit.atomicxcore.api.ai.SourceLanguage
import io.trtc.tuikit.atomicxcore.api.ai.TranscriptionConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class TranscriptSettingsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private var roomID = ""

    private val titleText: TextView
    private val mainContent: LinearLayout
    private val languageContent: LinearLayout
    private val languageList: LinearLayout
    private val sourceRow: View
    private val sourceLabel: TextView
    private val sourceValue: TextView
    private val sourceArrow: ImageView
    private val translationLabel: TextView
    private val translationSwitch: SwitchCompat
    private val backButton: View
    private val backIcon: ImageView
    private val backTitle: TextView
    private val divider: View
    private var selectedLanguage: SourceLanguage? = null
    private var subscribeJob: Job? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_caption_settings, this, true)
        titleText = findViewById(R.id.caption_settings_title)
        mainContent = findViewById(R.id.caption_settings_main)
        languageContent = findViewById(R.id.caption_settings_languages)
        languageList = findViewById(R.id.caption_language_list)
        sourceRow = findViewById(R.id.caption_source_row)
        sourceLabel = (sourceRow as ViewGroup).getChildAt(0) as TextView
        sourceValue = findViewById(R.id.caption_source_value)
        sourceArrow = (sourceRow as ViewGroup).getChildAt(2) as ImageView
        translationSwitch = findViewById(R.id.caption_bilingual_switch)
        translationLabel = (translationSwitch.parent as ViewGroup).getChildAt(0) as TextView
        backButton = findViewById(R.id.caption_settings_back)
        backIcon = (backButton as ViewGroup).getChildAt(0) as ImageView
        backTitle = (backButton as ViewGroup).getChildAt(1) as TextView
        divider = languageContent.getChildAt(1)
        sourceRow.setOnClickListener { showLanguages() }
        backButton.setOnClickListener { showMain() }
        translationSwitch.setOnCheckedChangeListener { _, checked ->
            updateTranslationEnabled(checked)
        }
        buildLanguageRows()
    }

    fun init(roomID: String) {
        this.roomID = roomID
        if (isAttachedToWindow) subscribe()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        subscribe()
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        super.onDetachedFromWindow()
    }

    private fun subscribe() {
        val transcriberState = AITranscriberStore.create(roomID).transcriberState
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            launch {
                transcriberState.selfLanguage.collect { language ->
                    selectedLanguage = language
                    sourceValue.text = languageLabel(language)
                    updateLanguageRows(language)
                }
            }
            launch {
                transcriberState.transcriptionConfig.collect { config ->
                    translationSwitch.isChecked = config.enableTranslation
                }
            }
        }
    }

    private fun applyTheme() {
        val primary = ContextCompat.getColor(context, R.color.roomkit_fg_primary)
        titleText.setTextColor(primary)
        sourceLabel.setTextColor(primary)
        sourceValue.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
        sourceArrow.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_chevron_right))
        translationLabel.setTextColor(primary)
        translationSwitch.setThumbResource(R.drawable.roomkit_switch_thumb)
        translationSwitch.setTrackResource(R.drawable.roomkit_switch_track)
        backIcon.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_back))
        ImageViewCompat.setImageTintList(backIcon, ColorStateList.valueOf(primary))
        backTitle.setTextColor(primary)
        divider.setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_border))
        updateLanguageRows(selectedLanguage)
    }

    private fun buildLanguageRows() {
        listOf(
            SourceLanguage.CHINESE,
            SourceLanguage.ENGLISH,
            SourceLanguage.JAPANESE,
            SourceLanguage.KOREAN,
        ).forEach { language ->
            val row = LayoutInflater.from(context).inflate(R.layout.roomkit_caption_language_item, languageList, false)
            row.findViewById<TextView>(R.id.caption_language_name).text = languageLabel(language)
            row.setOnClickListener {
                updateSourceLanguage(language)
                showMain()
            }
            row.tag = language
            languageList.addView(row)
        }
    }

    private fun updateLanguageRows(selectedLanguage: SourceLanguage?) {
        for (index in 0 until languageList.childCount) {
            val row = languageList.getChildAt(index)
            val selected = row.tag == selectedLanguage
            row.findViewById<TextView>(R.id.caption_language_name).apply {
                val color = ContextCompat.getColor(
                    context,
                    if (selected) R.color.roomkit_accent else R.color.roomkit_fg_primary,
                )
                setTextColor(color)
                typeface = Typeface.defaultFromStyle(if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
            row.findViewById<ImageView>(R.id.caption_language_check).apply {
                setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_check_accent))
                visibility = if (selected) VISIBLE else INVISIBLE
            }
        }
    }

    private fun updateSourceLanguage(language: SourceLanguage) {
        val transcriberStore = AITranscriberStore.create(roomID)
        transcriberStore.updateTranscription(
            language,
            transcriberStore.transcriberState.transcriptionConfig.value,
            object : CompletionHandler {
                override fun onSuccess() {}

                override fun onFailure(code: Int, desc: String) {
                    ErrorLocalized.showError(context, code, desc)
                }
            },
        )
    }

    private fun updateTranslationEnabled(enabled: Boolean) {
        val transcriberStore = AITranscriberStore.create(roomID)
        transcriberStore.updateTranscription(
            transcriberStore.transcriberState.selfLanguage.value,
            TranscriptionConfig(enableTranslation = enabled),
            object : CompletionHandler {
                override fun onSuccess() {}

                override fun onFailure(code: Int, desc: String) {
                    ErrorLocalized.showError(context, code, desc)
                }
            },
        )
    }

    private fun showLanguages() {
        mainContent.visibility = GONE
        languageContent.visibility = VISIBLE
    }

    private fun showMain() {
        mainContent.visibility = VISIBLE
        languageContent.visibility = GONE
    }

    private fun languageLabel(language: SourceLanguage): String = context.getString(
        when (language) {
            SourceLanguage.CHINESE -> R.string.roomkit_caption_language_zh
            SourceLanguage.ENGLISH -> R.string.roomkit_caption_language_en
            SourceLanguage.JAPANESE -> R.string.roomkit_caption_language_ja
            SourceLanguage.KOREAN -> R.string.roomkit_caption_language_ko
            else -> R.string.roomkit_caption_language_en
        },
    )
}
