package com.trtc.uikit.roomkit.inroom.features.setting

import android.content.Context
import android.graphics.Outline
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomSlider
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.applyBottomWindowInsets
import com.trtc.uikit.roomkit.base.util.applyTopWindowInsets
import com.trtc.uikit.roomkit.base.util.dpF
import io.trtc.tuikit.atomicxcore.api.device.BaseBeautyStore
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.room.ParticipantRole
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantState
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.atomicxcore.api.view.CameraView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class RoomVideoEffectView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var navigationHost: RoomSettingsView.NavigationHost? = null

    private val preview: FrameLayout
    private val cameraView: CameraView
    private val resetButton: FrameLayout
    private val beautySwitch: SwitchCompat
    private val smoothRow: View
    private val whiteningRow: View
    private val ruddyRow: View
    private val smoothSlider: RoomSlider
    private val whiteningSlider: RoomSlider
    private val ruddySlider: RoomSlider
    private val smoothValue: TextView
    private val whiteningValue: TextView
    private val ruddyValue: TextView

    private val beautyStore = BaseBeautyStore.shared()
    private val deviceStore = DeviceStore.shared()
    private var roomID: String = ""
    private var participantState: RoomParticipantState? = null
    private var localParticipant: RoomParticipant? = null
    private var isCameraTestRunning = false
    private var isCameraOnBeforeTest = false
    private var isFrontCameraBeforeTest = true
    private var hasSyncedBeauty = false
    private var isBeautyEnabled = false
    private var smoothLevel = 0
    private var whiteningLevel = 0
    private var ruddyLevel = 0
    private var observeJob: Job? = null
    private val startPreviewRunnable = Runnable { startPreview() }

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_video_effect_view, this, true)
        preview = findViewById(R.id.preview)
        cameraView = findViewById(R.id.camera_view)
        resetButton = findViewById(R.id.reset_button)
        beautySwitch = findViewById(R.id.beauty_switch)
        smoothRow = findViewById(R.id.smooth_row)
        whiteningRow = findViewById(R.id.whitening_row)
        ruddyRow = findViewById(R.id.ruddy_row)
        smoothSlider = findViewById(R.id.smooth_slider)
        whiteningSlider = findViewById(R.id.whitening_slider)
        ruddySlider = findViewById(R.id.ruddy_slider)
        smoothValue = findViewById(R.id.smooth_value)
        whiteningValue = findViewById(R.id.whitening_value)
        ruddyValue = findViewById(R.id.ruddy_value)

        preview.clipToOutline = true
        preview.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, context.dpF(PREVIEW_CORNER_RADIUS_DP))
            }
        }

        findViewById<View>(R.id.video_effect_nav_bar).applyTopWindowInsets()
        findViewById<View>(R.id.video_effect_content).applyBottomWindowInsets()
        findViewById<View>(R.id.nav_back_button).setOnClickListener { navigationHost?.finishCurrent() }
        resetButton.setOnClickListener { resetBeauty() }
        beautySwitch.setOnCheckedChangeListener { _, isChecked -> setBeautyEnabled(isChecked) }
        smoothSlider.onProgressChanged = { level ->
            smoothLevel = level
            if (isBeautyEnabled) beautyStore.setSmoothLevel(toSdkLevel(level))
            updateBeautyControls()
        }
        whiteningSlider.onProgressChanged = { level ->
            whiteningLevel = level
            if (isBeautyEnabled) beautyStore.setWhitenessLevel(toSdkLevel(level))
            updateBeautyControls()
        }
        ruddySlider.onProgressChanged = { level ->
            ruddyLevel = level
            if (isBeautyEnabled) beautyStore.setRuddyLevel(toSdkLevel(level))
            updateBeautyControls()
        }
        updateBeautyControls()
    }

    fun init(roomID: String) {
        this.roomID = roomID
        participantState = RoomParticipantStore.create(roomID).state
        if (isAttachedToWindow) observeState()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        observeState()
        post(startPreviewRunnable)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(startPreviewRunnable)
        stopPreview()
        observeJob?.cancel()
        observeJob = null
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        getChildAt(0).setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_canvas))
        findViewById<View>(R.id.video_effect_nav_bar).background =
            AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_surface)
        findViewById<AppCompatTextView>(R.id.nav_title).setTextColor(
            ContextCompat.getColor(context, R.color.roomkit_fg_primary),
        )
        findViewById<AppCompatImageView>(R.id.nav_back_icon).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_back_primary),
        )
        preview.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_video_preview)
        findViewById<AppCompatTextView>(R.id.beauty_label).setTextColor(
            ContextCompat.getColor(context, R.color.roomkit_fg_primary),
        )
        resetButton.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_video_effect_reset)
        (resetButton.getChildAt(0) as AppCompatImageView).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_reset),
        )
        listOf<AppCompatTextView>(
            findViewById(R.id.smooth_label),
            findViewById(R.id.whitening_label),
            findViewById(R.id.ruddy_label),
        ).forEach { it.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary)) }
        listOf<AppCompatTextView>(
            findViewById(R.id.smooth_value),
            findViewById(R.id.whitening_value),
            findViewById(R.id.ruddy_value),
        ).forEach { it.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary)) }
    }

    private fun observeState() {
        val state = participantState ?: return
        observeJob?.cancel()
        observeJob = CoroutineScope(Dispatchers.Main).launch {
            val beautyState = beautyStore.baseBeautyState
            launch {
                combine(beautyState.smoothLevel, beautyState.whitenessLevel, beautyState.ruddyLevel) {
                    smooth, whitening, ruddy -> Triple(smooth, whitening, ruddy)
                }.collect { (smooth, whitening, ruddy) -> updateBeauty(smooth, whitening, ruddy) }
            }
            launch {
                state.localParticipant.collect { localParticipant = it }
            }
        }
    }

    private fun updateBeauty(smoothLevel: Float, whiteningLevel: Float, ruddyLevel: Float) {
        if (!hasSyncedBeauty) {
            hasSyncedBeauty = true
            isBeautyEnabled = smoothLevel > 0f || whiteningLevel > 0f || ruddyLevel > 0f
        }
        if (!isBeautyEnabled) return
        this.smoothLevel = toSliderLevel(smoothLevel)
        this.whiteningLevel = toSliderLevel(whiteningLevel)
        this.ruddyLevel = toSliderLevel(ruddyLevel)
        updateBeautyControls()
    }

    private fun setBeautyEnabled(enabled: Boolean) {
        if (!hasSyncedBeauty || isBeautyEnabled == enabled) return
        isBeautyEnabled = enabled
        if (enabled) {
            beautyStore.setSmoothLevel(toSdkLevel(smoothLevel))
            beautyStore.setWhitenessLevel(toSdkLevel(whiteningLevel))
            beautyStore.setRuddyLevel(toSdkLevel(ruddyLevel))
        } else {
            beautyStore.reset()
        }
        updateBeautyControls()
    }

    private fun resetBeauty() {
        if (!isBeautyEnabled) return
        smoothLevel = 0
        whiteningLevel = 0
        ruddyLevel = 0
        beautyStore.reset()
        updateBeautyControls()
    }

    private fun updateBeautyControls() {
        beautySwitch.setOnCheckedChangeListener(null)
        beautySwitch.isChecked = isBeautyEnabled
        beautySwitch.setOnCheckedChangeListener { _, isChecked -> setBeautyEnabled(isChecked) }
        resetButton.isEnabled = isBeautyEnabled
        resetButton.alpha = if (isBeautyEnabled) 1f else DISABLED_ALPHA
        updateBeautyRow(smoothRow, smoothSlider, smoothValue, smoothLevel)
        updateBeautyRow(whiteningRow, whiteningSlider, whiteningValue, whiteningLevel)
        updateBeautyRow(ruddyRow, ruddySlider, ruddyValue, ruddyLevel)
    }

    private fun updateBeautyRow(row: View, slider: RoomSlider, valueView: TextView, level: Int) {
        row.alpha = if (isBeautyEnabled) 1f else DISABLED_ALPHA
        slider.isEnabled = isBeautyEnabled
        slider.value = level
        valueView.text = level.toString()
    }

    private fun startPreview() {
        if (!isAttachedToWindow || isCameraTestRunning || !canOpenCamera()) return
        isCameraTestRunning = true
        isCameraOnBeforeTest = deviceStore.deviceState.cameraStatus.value == DeviceStatus.ON
        isFrontCameraBeforeTest = deviceStore.deviceState.isFrontCamera.value
        deviceStore.startCameraTest(cameraView, null)
    }

    private fun stopPreview() {
        if (!isCameraTestRunning) return
        isCameraTestRunning = false
        deviceStore.stopCameraTest()
        if (isCameraOnBeforeTest && isStillInRoom()) {
            deviceStore.openLocalCamera(isFrontCameraBeforeTest, null)
        }
    }

    private fun canOpenCamera(): Boolean {
        val isCameraDisabled = RoomStore.shared().state.currentRoom.value?.isAllCameraDisabled == true
        if (!isCameraDisabled) return true
        val role = localParticipant?.role
        return role == ParticipantRole.OWNER || role == ParticipantRole.ADMIN
    }

    private fun isStillInRoom(): Boolean =
        RoomStore.shared().state.currentRoom.value?.roomID == roomID

    private fun toSdkLevel(level: Int): Float = level.toFloat() / MAX_SLIDER_LEVEL * MAX_SDK_LEVEL

    private fun toSliderLevel(level: Float): Int = (level / MAX_SDK_LEVEL * MAX_SLIDER_LEVEL).roundToInt()

    private companion object {
        const val MAX_SLIDER_LEVEL = 100f
        const val MAX_SDK_LEVEL = 9f
        const val PREVIEW_CORNER_RADIUS_DP = 12f
        const val DISABLED_ALPHA = 0.4f
    }
}
