package com.trtc.uikit.roomkit.inroom.features.setting

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import com.trtc.uikit.roomkit.R
import android.view.View
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.theme.RoomThemeMode
import com.trtc.uikit.roomkit.base.theme.themeDisplayName
import com.trtc.uikit.roomkit.base.util.applyTopWindowInsets
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.device.VideoQuality
import java.util.Locale

class RoomSettingsOptionsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    private val mode: Mode,
) : FrameLayout(context, attrs, defStyleAttr) {

    enum class Mode { RESOLUTION, LANGUAGE, THEME }

    var navigationHost: RoomSettingsView.NavigationHost? = null

    private val navTitle: android.widget.TextView
    private val section: RoomSettingsSection
    private val deviceStore = DeviceStore.shared()
    private val autoReturn = RoomSettingsAutoReturn(
        schedule = { runnable, delayMillis -> postDelayed(runnable, delayMillis) },
        cancel = { removeCallbacks(it) },
    )
    private var navInsetsApplied = false

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_settings_options_view, this, true)
        navTitle = findViewById(R.id.nav_title)
        section = findViewById(R.id.options_section)

        navTitle.text = context.getString(
            when (mode) {
                Mode.RESOLUTION -> R.string.roomkit_settings_resolution
                Mode.LANGUAGE -> R.string.roomkit_settings_language
                Mode.THEME -> R.string.roomkit_settings_theme
            }
        )
        findViewById<View>(R.id.nav_back_button).setOnClickListener {
            autoReturn.cancel()
            navigationHost?.finishCurrent()
        }

        buildRows()
        refreshSelected()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        if (!navInsetsApplied) {
            navInsetsApplied = true
            findViewById<View>(R.id.options_nav_bar).applyTopWindowInsets()
        }
    }

    override fun onDetachedFromWindow() {
        autoReturn.cancel()
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        getChildAt(0).setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_canvas))
        findViewById<View>(R.id.options_nav_bar).background =
            AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_surface)
        navTitle.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        val backButton = findViewById<View>(R.id.nav_back_button) as android.view.ViewGroup
        (backButton.getChildAt(0) as android.widget.ImageView).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_back),
        )
    }

    private fun buildRows() {
        when (mode) {
            Mode.RESOLUTION -> RESOLUTION_OPTIONS.forEach { quality ->
                val row = RoomSettingsRow.navigation(context).apply {
                    title = context.getString(qualityDisplayName(quality))
                    onTap = { selectResolution(quality) }
                }
                row.tag = quality
                section.addRow(row)
            }
            Mode.LANGUAGE -> LanguageOption.entries.forEach { option ->
                val row = RoomSettingsRow.navigation(context).apply {
                    title = context.getString(option.displayNameRes)
                    onTap = { selectLanguage(option) }
                }
                row.tag = option
                section.addRow(row)
            }
            Mode.THEME -> RoomThemeMode.entries.forEach { themeMode ->
                val row = RoomSettingsRow.navigation(context).apply {
                    title = context.getString(themeDisplayName(themeMode))
                    onTap = { selectTheme(themeMode) }
                }
                row.tag = themeMode
                section.addRow(row)
            }
        }
    }

    private fun selectResolution(quality: VideoQuality) {
        deviceStore.updateVideoQuality(quality)
        finishAfterSelection()
    }

    private fun selectLanguage(option: LanguageOption) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(option.tag))
        finishAfterSelection()
    }

    private fun selectTheme(themeMode: RoomThemeMode) {
        RoomTheme.setMode(themeMode)
        finishAfterSelection()
    }

    private fun finishAfterSelection() {
        refreshSelected()
        autoReturn.schedule(AUTO_RETURN_DELAY_MS) { navigationHost?.finishCurrent() }
    }

    private fun refreshSelected() {
        for (index in 0 until section.childCount) {
            val child = section.getChildAt(index)
            if (child !is RoomSettingsRow) continue
            child.isChecked = when (mode) {
                Mode.RESOLUTION -> child.tag == deviceStore.deviceState.localVideoQuality.value
                Mode.LANGUAGE -> child.tag == currentLanguageOption()
                Mode.THEME -> child.tag == RoomTheme.mode
            }
        }
    }

    enum class LanguageOption(val tag: String, val displayNameRes: Int) {
        ZH_HANS("zh-Hans", R.string.roomkit_settings_language_zh_cn),
        EN_US("en-US", R.string.roomkit_settings_language_en_us),
    }

    companion object {
        private const val AUTO_RETURN_DELAY_MS = 180L

        fun currentLanguageOption(): LanguageOption {
            val tag = currentLocaleTag()
            return LanguageOption.entries.firstOrNull { tag.startsWith(it.tag) }
                ?: if (tag.startsWith("zh")) LanguageOption.ZH_HANS else LanguageOption.EN_US
        }

        private fun currentLocaleTag(): String {
            val locales = AppCompatDelegate.getApplicationLocales()
            return if (locales.isEmpty) {
                Locale.getDefault().toLanguageTag()
            } else {
                locales[0]?.toLanguageTag().orEmpty()
            }
        }

        private val RESOLUTION_OPTIONS = listOf(
            VideoQuality.QUALITY_1080P,
            VideoQuality.QUALITY_720P,
            VideoQuality.QUALITY_540P,
            VideoQuality.QUALITY_360P,
        )
        private fun qualityDisplayName(quality: VideoQuality): Int = when (quality) {
            VideoQuality.QUALITY_1080P -> R.string.roomkit_settings_quality1080_p
            VideoQuality.QUALITY_720P -> R.string.roomkit_settings_quality720_p
            VideoQuality.QUALITY_540P -> R.string.roomkit_settings_quality540_p
            else -> R.string.roomkit_settings_quality360_p
        }
    }
}

internal class RoomSettingsAutoReturn(
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
) {
    private var pending: Runnable? = null

    fun schedule(delayMillis: Long, action: () -> Unit) {
        cancel()
        lateinit var callback: Runnable
        callback = Runnable {
            if (pending !== callback) return@Runnable
            pending = null
            action()
        }
        pending = callback
        schedule(callback, delayMillis)
    }

    fun cancel() {
        pending?.let(cancel)
        pending = null
    }
}
