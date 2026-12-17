package com.trtc.uikit.roomkit.inroom.features.setting

import android.app.Activity
import android.app.Dialog
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isNotEmpty
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.theme.themeDisplayName
import com.trtc.uikit.roomkit.base.util.applyTopWindowInsets
import com.trtc.uikit.roomkit.base.util.dp
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.device.MirrorType
import io.trtc.tuikit.atomicxcore.api.device.VideoQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class RoomSettingsDialog(context: Context, private val root: View? = null) : RoomSettingsView.NavigationHost {

    var onDismiss: (() -> Unit)? = null

    private val activity: Activity = requireNotNull(context as? Activity) {
        "RoomSettingsDialog requires an Activity context"
    }

    private val dialog = Dialog(activity, R.style.RoomKitFullScreenDialog)
    private val host = FrameLayout(activity)
    private val stack = ArrayDeque<View>()
    private val configurationCallback = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            host.post {
                if (dialog.isShowing) applyThemeToContent()
            }
        }

        override fun onLowMemory() = Unit
    }

    init {
        dialog.setContentView(
            host,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        dialog.window?.let { WindowCompat.setDecorFitsSystemWindows(it, false) }
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                finishCurrent()
                true
            } else {
                false
            }
        }
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                dismiss()
            }
        })
        push(root ?: RoomSettingsView(activity).apply { navigationHost = this@RoomSettingsDialog })
    }

    fun show(): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        if (activeDialog?.dialog?.isShowing == true) return false
        activeDialog = this
        dialog.setOnDismissListener {
            activity.unregisterComponentCallbacks(configurationCallback)
            RoomTheme.unregister(this)
            activeDialog = null
            onDismiss?.invoke()
        }
        dialog.show()
        activity.registerComponentCallbacks(configurationCallback)
        RoomTheme.register(this, RoomSettingsDialog::applyTheme)
        applyTheme()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        return true
    }

    fun dismiss() {
        RoomTheme.unregister(this)
        dialog.dismiss()
    }

    private fun applyTheme() {
        (activity as? AppCompatActivity)?.let(RoomTheme::apply)
        applyThemeToContent()
        host.post { applyThemeToContent() }
    }

    private fun applyThemeToContent() {
        dialog.window?.let(RoomTheme::applySystemBars)
        activity.window?.let { RoomTheme.applyToHierarchy(it.decorView) }
        RoomTheme.applyToHierarchy(host)
    }

    override fun pushOptions(mode: RoomSettingsOptionsView.Mode) {
        push(RoomSettingsOptionsView(activity, mode = mode).apply { navigationHost = this@RoomSettingsDialog })
    }

    override fun finishCurrent() {
        if (stack.size <= 1) {
            dismiss()
            return
        }
        host.removeView(stack.removeLast())
        stack.last().visibility = View.VISIBLE
    }

    private fun push(view: View) {
        stack.lastOrNull()?.visibility = View.GONE
        stack.addLast(view)
        host.addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    private companion object {
        private var activeDialog: RoomSettingsDialog? = null
    }
}

class RoomSettingsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    interface NavigationHost {
        fun pushOptions(mode: RoomSettingsOptionsView.Mode)
        fun finishCurrent()
    }

    var navigationHost: NavigationHost? = null

    private val navTitle: AppCompatTextView
    private val videoGroupLabel: AppCompatTextView
    private val generalGroupLabel: AppCompatTextView
    private val videoSection: RoomSettingsSection
    private val generalSection: RoomSettingsSection

    private val mirrorRow = RoomSettingsRow.toggle(context)
    private val resolutionRow = RoomSettingsRow.navigation(context)
    private val themeRow = RoomSettingsRow.navigation(context)

    private val deviceStore = DeviceStore.shared()
    private var observeJob: Job? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_settings_view, this, true)
        findViewById<View>(R.id.settings_nav_bar).applyTopWindowInsets()
        navTitle = findViewById(R.id.nav_title)
        videoGroupLabel = findViewById(R.id.video_group_label)
        generalGroupLabel = findViewById(R.id.general_group_label)
        videoSection = findViewById(R.id.video_section)
        generalSection = findViewById(R.id.general_section)

        applyTexts()
        setupViews()
        setupBindings()
        applyMirror(deviceStore.deviceState.isFrontCamera.value, deviceStore.deviceState.localMirrorType.value)
    }

    private fun setupViews() {
        navTitle.text = context.getString(R.string.roomkit_settings_title)
        findViewById<View>(R.id.nav_back_button).setOnClickListener { navigationHost?.finishCurrent() }

        resolutionRow.showsArrow = true
        themeRow.showsArrow = true

        videoSection.addRow(mirrorRow)
        videoSection.addRow(resolutionRow)
        generalSection.addRow(themeRow)
    }

    private fun setupBindings() {
        mirrorRow.onToggle = { isOn ->
            deviceStore.switchMirror(if (isOn) MirrorType.ENABLE else MirrorType.DISABLE)
        }
        resolutionRow.onTap = { navigationHost?.pushOptions(RoomSettingsOptionsView.Mode.RESOLUTION) }
        themeRow.onTap = { navigationHost?.pushOptions(RoomSettingsOptionsView.Mode.THEME) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        observeDeviceState()
    }

    override fun onDetachedFromWindow() {
        observeJob?.cancel()
        observeJob = null
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        getChildAt(0).setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_canvas))
        findViewById<View>(R.id.settings_nav_bar).background =
            AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_surface)
        navTitle.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        videoGroupLabel.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
        generalGroupLabel.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
        themeRow.value = context.getString(themeDisplayName(RoomTheme.mode))
        val backButton = findViewById<ViewGroup>(R.id.nav_back_button)
        (backButton.getChildAt(0) as AppCompatImageView).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_back),
        )
    }

    private fun observeDeviceState() {
        observeJob?.cancel()
        observeJob = CoroutineScope(Dispatchers.Main).launch {
            launch {
                deviceStore.deviceState.isFrontCamera.collect { isFrontCamera ->
                    applyMirror(isFrontCamera, deviceStore.deviceState.localMirrorType.value)
                }
            }
            launch {
                deviceStore.deviceState.localMirrorType.collect { mirrorType ->
                    applyMirror(deviceStore.deviceState.isFrontCamera.value, mirrorType)
                }
            }
            launch {
                deviceStore.deviceState.localVideoQuality.collect { quality ->
                    resolutionRow.value = context.getString(qualityDisplayName(quality))
                }
            }
        }
    }

    private fun applyMirror(isFrontCamera: Boolean, mirrorType: MirrorType) {
        mirrorRow.setEnabledState(isFrontCamera)
        mirrorRow.isOn = isFrontCamera && mirrorType != MirrorType.DISABLE
    }

    private fun applyTexts() {
        videoGroupLabel.text = context.getString(R.string.roomkit_settings_group_video)
        generalGroupLabel.text = context.getString(R.string.roomkit_settings_group_general)
        mirrorRow.title = context.getString(R.string.roomkit_settings_mirror)
        mirrorRow.desc = context.getString(R.string.roomkit_settings_mirror_desc)
        resolutionRow.title = context.getString(R.string.roomkit_settings_resolution)
        themeRow.title = context.getString(R.string.roomkit_settings_theme)
        themeRow.value = context.getString(themeDisplayName(RoomTheme.mode))
    }

    private companion object {
        fun qualityDisplayName(quality: VideoQuality): Int = when (quality) {
            VideoQuality.QUALITY_1080P -> R.string.roomkit_settings_quality1080_p
            VideoQuality.QUALITY_720P -> R.string.roomkit_settings_quality720_p
            VideoQuality.QUALITY_540P -> R.string.roomkit_settings_quality540_p
            else -> R.string.roomkit_settings_quality360_p
        }
    }
}

class RoomSettingsRow private constructor(
    context: Context,
    private val style: Style,
) : FrameLayout(context) {

    enum class Style { NAVIGATION, TOGGLE }

    companion object {
        fun navigation(context: Context): RoomSettingsRow = RoomSettingsRow(context, Style.NAVIGATION)
        fun toggle(context: Context): RoomSettingsRow = RoomSettingsRow(context, Style.TOGGLE)
    }

    var title: CharSequence?
        get() = titleView.text
        set(value) { titleView.text = value }

    var value: CharSequence?
        get() = valueView?.text
        set(value) { valueView?.text = value }

    var desc: CharSequence?
        get() = descView?.text
        set(value) { descView?.text = value }

    var isOn: Boolean
        get() = toggleView?.isChecked ?: false
        set(value) {
            toggleView?.setOnCheckedChangeListener(null)
            toggleView?.isChecked = value
            toggleView?.setOnCheckedChangeListener { _, isChecked -> onToggle?.invoke(isChecked) }
        }

    var isChecked: Boolean
        get() = checkView?.visibility == View.VISIBLE
        set(value) { checkView?.visibility = if (value) View.VISIBLE else View.GONE }

    var showsArrow: Boolean
        get() = arrowView?.visibility == View.VISIBLE
        set(value) { arrowView?.visibility = if (value) View.VISIBLE else View.GONE }

    var onTap: (() -> Unit)? = null
    var onToggle: ((Boolean) -> Unit)? = null

    private val titleView: AppCompatTextView
    private val valueView: AppCompatTextView?
    private val descView: AppCompatTextView?
    private val arrowView: AppCompatImageView?
    private val checkView: AppCompatImageView?
    private val toggleView: SwitchCompat?

    init {
        val layout = if (style == Style.NAVIGATION) {
            R.layout.roomkit_settings_row_navigation
        } else {
            R.layout.roomkit_settings_row_toggle
        }
        LayoutInflater.from(context).inflate(layout, this, true)
        titleView = findViewById(R.id.row_title)
        valueView = findViewById(R.id.row_value)
        descView = findViewById(R.id.row_desc)
        arrowView = findViewById(R.id.row_arrow)
        checkView = findViewById(R.id.row_check)
        toggleView = findViewById(R.id.row_switch)

        if (style == Style.NAVIGATION) {
            setOnClickListener { onTap?.invoke() }
        }
        toggleView?.setOnCheckedChangeListener { _, isChecked -> onToggle?.invoke(isChecked) }
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
    }

    private fun applyTheme() {
        val primary = ContextCompat.getColor(context, R.color.roomkit_fg_primary)
        val tertiary = ContextCompat.getColor(context, R.color.roomkit_fg_tertiary)
        titleView.setTextColor(primary)
        valueView?.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        descView?.setTextColor(tertiary)
        arrowView?.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_chevron_right_tertiary))
        checkView?.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_check_accent))
        toggleView?.setThumbResource(R.drawable.roomkit_switch_thumb)
        toggleView?.setTrackResource(R.drawable.roomkit_switch_track)
    }

    fun setEnabledState(enabled: Boolean) {
        alpha = if (enabled) 1f else 0.45f
        isEnabled = enabled
        toggleView?.isEnabled = enabled
    }
}

class RoomSettingsSection @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    init {
        orientation = VERTICAL
        clipToOutline = true
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
    }

    private fun applyTheme() {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dp(12).toFloat()
            setColor(ContextCompat.getColor(context, R.color.roomkit_bg_surface))
        }
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child !is RoomSettingsRow) {
                child.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_settings_row_divider)
            }
        }
    }

    fun addRow(row: RoomSettingsRow) {
        if (isNotEmpty()) {
            addView(
                View(context).apply {
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1))
                    background = AppCompatResources.getDrawable(context, R.drawable.roomkit_settings_row_divider)
                },
            )
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}
