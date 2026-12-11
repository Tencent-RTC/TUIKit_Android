package com.trtc.uikit.roomkit.inroom.features.roomview

import androidx.core.content.ContextCompat
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.widget.ImageViewCompat
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.dp
import com.trtc.uikit.roomkit.base.util.dpF
import com.trtc.uikit.roomkit.inroom.features.device.micbutton.RoomMicLevelView
import com.trtc.uikit.roomkit.base.util.getDisplayName
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.device.NetworkQuality
import io.trtc.tuikit.atomicxcore.api.room.ParticipantRole
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant
import io.trtc.tuikit.atomicxcore.api.view.VideoStreamType

class RoomParticipantOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val avatar: RoomAvatar
    private val shareWho: View
    private val shareWhoIcon: AppCompatImageView
    private val shareWhoText: TextView
    private val tileFooter: View
    private val microphone: AppCompatImageView
    private val micLevel: RoomMicLevelView
    private val nameLabel: TextView
    private val localBadge: TextView
    private val roleBadge: AppCompatImageView
    private val speakingBorder: View
    private val flipCamera: AppCompatImageView
    private val netMark: LinearLayout
    private var role: ParticipantRole? = null
    private var isLocal = false
    private var isCameraOn = false
    private var isMicrophoneOn = false
    private val deviceStore = DeviceStore.shared()

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_room_participant_overlay, this, true)
        flipCamera = findViewById(R.id.flip_camera)
        avatar = findViewById(R.id.tile_avatar)
        shareWho = findViewById(R.id.share_who)
        shareWhoIcon = findViewById(R.id.share_who_icon)
        shareWhoText = findViewById(R.id.share_who_text)
        tileFooter = findViewById(R.id.tile_footer)
        microphone = findViewById(R.id.microphone_icon)
        micLevel = findViewById(R.id.mic_level)
        nameLabel = findViewById(R.id.tv_name)
        localBadge = findViewById(R.id.local_badge)
        roleBadge = findViewById(R.id.role_badge)
        speakingBorder = findViewById(R.id.speaking_border)
        netMark = findViewById(R.id.net_mark)
        buildNetBars()
        isClickable = false
        isFocusable = false
        flipCamera.setOnClickListener {
            deviceStore.switchCamera(!deviceStore.deviceState.isFrontCamera.value)
        }
    }

    fun bind(
        participant: RoomParticipant,
        streamType: VideoStreamType,
        isLocal: Boolean,
        volume: Int,
        hasVideoStream: Boolean,
        networkQuality: NetworkQuality? = null,
    ) {
        this.isLocal = isLocal
        role = participant.role
        updateNetworkMark(networkQuality)
        isCameraOn = participant.cameraStatus == DeviceStatus.ON
        val isMicrophoneOn = participant.microphoneStatus == DeviceStatus.ON
        val isSpeaking = isMicrophoneOn && volume > 0
        speakingBorder.visibility = if (isSpeaking) VISIBLE else GONE
        updateParticipantInfo(participant)
        updateMicrophone(participant.microphoneStatus)
        micLevel.visibility = if (isMicrophoneOn) VISIBLE else GONE
        micLevel.setVolume(if (isMicrophoneOn) volume else 0)
        updateBadges()
        updatePlaceholder(streamType, hasVideoStream)
    }

    fun updateVolume(volume: Int, microphoneOn: Boolean) {
        speakingBorder.visibility = if (microphoneOn && volume > 0) VISIBLE else GONE
        micLevel.setVolume(if (microphoneOn) volume else 0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
    }

    private fun applyTheme() {
        avatar.invalidate()
        flipCamera.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_flip_camera_button))
        shareWho.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tile_footer)
        shareWhoIcon.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_screen_share))
        val shareColor = ContextCompat.getColor(context, R.color.roomkit_fg_on_media_muted)
        ImageViewCompat.setImageTintList(shareWhoIcon, ColorStateList.valueOf(shareColor))
        shareWhoText.setTextColor(shareColor)
        tileFooter.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tile_footer)
        nameLabel.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_on_media))
        speakingBorder.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tile_border)
        updateMicrophone(if (isMicrophoneOn) DeviceStatus.ON else DeviceStatus.OFF)
        updateBadges()
        micLevel.invalidate()
        val danger = ContextCompat.getColor(context, R.color.roomkit_danger)
        for (index in 0 until netMark.childCount) {
            (netMark.getChildAt(index).background as? GradientDrawable)?.setColor(danger)
        }
        netMark.invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        updateBadges(View.MeasureSpec.getSize(widthMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun reset() {
        isLocal = false
        isCameraOn = false
        isMicrophoneOn = false
        role = null
        flipCamera.visibility = GONE
        avatar.url = null
        avatar.text = null
        avatar.visibility = VISIBLE
        nameLabel.text = null
        shareWhoText.text = null
        shareWho.visibility = GONE
        tileFooter.visibility = VISIBLE
        microphone.setImageDrawable(null)
        micLevel.visibility = GONE
        micLevel.reset()
        microphone.contentDescription = null
        speakingBorder.visibility = GONE
        localBadge.visibility = GONE
        roleBadge.visibility = GONE
        roleBadge.setImageDrawable(null)
        roleBadge.contentDescription = null
        netMark.visibility = GONE
    }

    private fun updateParticipantInfo(participant: RoomParticipant) {
        val displayName = participant.getDisplayName()
        avatar.text = displayName
        avatar.url = participant.avatarURL
        nameLabel.text = displayName
        shareWhoText.text = if (displayName.isEmpty()) {
            context.getString(R.string.roomkit_room_view_sharing_screen)
        } else {
            context.getString(R.string.roomkit_room_view_sharing_by, displayName)
        }
    }

    private fun updateMicrophone(status: DeviceStatus) {
        isMicrophoneOn = status == DeviceStatus.ON
        val iconResource = if (isMicrophoneOn) {
            R.drawable.roomkit_icon_microphone_on_roomview
        } else {
            R.drawable.roomkit_icon_microphone_off_roomview
        }
        val descriptionResource = if (isMicrophoneOn) {
            R.string.roomkit_participants_mic_on_hint
        } else {
            R.string.roomkit_participants_mic_off_hint
        }
        microphone.setImageDrawable(AppCompatResources.getDrawable(context, iconResource))
        microphone.contentDescription = context.getString(descriptionResource)
    }

    private fun updateBadges(availableWidth: Int = width) {
        val showLocalBadge = isLocal && availableWidth >= context.dp(96)
        val hasPrivilegedRole = role != null && role != ParticipantRole.GENERAL_USER
        val showRoleBadge = hasPrivilegedRole
        localBadge.visibility = if (showLocalBadge) VISIBLE else GONE
        roleBadge.visibility = if (showRoleBadge) VISIBLE else GONE
        flipCamera.visibility = if (isLocal && isCameraOn) VISIBLE else GONE
        localBadge.text = context.getString(R.string.roomkit_participants_me)
        localBadge.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_on_media))
        localBadge.background = chip(ContextCompat.getColor(context, R.color.roomkit_bg_press_on_media))
        if (role == ParticipantRole.OWNER) {
            roleBadge.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_role_owner))
        } else {
            roleBadge.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_role_admin))
        }
        updateNameMaxWidth(availableWidth)
    }

    private fun updateNameMaxWidth(availableWidth: Int) {
        if (availableWidth <= 0) return
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        var used = dp(6 + 6 + 4 + 6)
        used += dp(12)
        var visibleCount = 2
        if (roleBadge.visibility == VISIBLE) {
            used += dp(16)
            visibleCount++
        }
        if (localBadge.visibility == VISIBLE) {
            localBadge.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            used += localBadge.measuredWidth
            visibleCount++
        }
        used += dp(4) * (visibleCount - 1)
        nameLabel.maxWidth = (availableWidth - used).coerceAtLeast(0)
    }

    private fun chip(color: Int): GradientDrawable = chipCache.getOrPut(color) {
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    private fun updatePlaceholder(streamType: VideoStreamType, hasVideoStream: Boolean) {
        val isScreenShare = streamType == VideoStreamType.SCREEN
        avatar.visibility = if (!isScreenShare && !hasVideoStream) VISIBLE else GONE
        shareWho.visibility = if (isScreenShare) VISIBLE else GONE
        tileFooter.visibility = if (isScreenShare) GONE else VISIBLE
    }

    private fun updateNetworkMark(quality: NetworkQuality?) {
        netMark.visibility = when (quality) {
            NetworkQuality.BAD, NetworkQuality.VERY_BAD, NetworkQuality.DOWN -> VISIBLE
            else -> GONE
        }
    }

    private fun buildNetBars() {
        val danger = ContextCompat.getColor(context, R.color.roomkit_danger)
        NET_BAR_HEIGHTS_DP.forEachIndexed { index, height ->
            val params = LinearLayout.LayoutParams(context.dp(NET_BAR_WIDTH_DP), context.dp(height))
            if (index > 0) params.marginStart = context.dp(NET_BAR_GAP_DP)
            params.gravity = android.view.Gravity.BOTTOM
            netMark.addView(
                View(context).apply {
                    layoutParams = params
                    alpha = if (index == 0) 1f else NET_BAR_DIM_ALPHA
                    background = GradientDrawable().apply {
                        cornerRadius = context.dpF(NET_BAR_CORNER_RADIUS_DP)
                        setColor(danger)
                    }
                },
            )
        }
    }

    private val chipCache = mutableMapOf<Int, GradientDrawable>()

    private companion object {
        val NET_BAR_HEIGHTS_DP = listOf(4, 8, 12)
        const val NET_BAR_WIDTH_DP = 3
        const val NET_BAR_GAP_DP = 2
        const val NET_BAR_CORNER_RADIUS_DP = 1f
        const val NET_BAR_DIM_ALPHA = 0.18f
    }
}
