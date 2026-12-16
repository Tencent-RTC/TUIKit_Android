package com.tencent.uikit.app.room

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.tencent.uikit.app.R
import com.trtc.uikit.roomkit.base.util.applyBottomWindowInsets
import com.trtc.uikit.roomkit.base.util.applyTopWindowInsets
import com.trtc.uikit.roomkit.base.util.generateRoomID
import com.trtc.uikit.roomkit.base.util.getDisplayName
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.GetRoomInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomStore

class RoomQuickStartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val nameInput: TextView
    private val microphoneSwitch: SwitchCompat
    private val speakerSwitch: SwitchCompat
    private val cameraSwitch: SwitchCompat
    private var isGeneratingRoomID = false

    var onBack: (() -> Unit)? = null
    var onCreateMeeting: ((String, String, Boolean, Boolean, Boolean) -> Unit)? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.app_quick_start_view, this, true)

        nameInput = findViewById(R.id.meeting_name_input)
        microphoneSwitch = findViewById(R.id.microphone_switch)
        speakerSwitch = findViewById(R.id.speaker_switch)
        cameraSwitch = findViewById(R.id.camera_switch)

        LoginStore.shared.loginState.loginUserInfo.value?.let { profile ->
            nameInput.text = context.getString(
                com.tencent.uikit.app.R.string.app_pre_room_quick_meeting_name,
                profile.getDisplayName().take(DISPLAY_NAME_MAX_LENGTH),
            )
        }

        findViewById<View>(R.id.toolbar).applyTopWindowInsets()
        findViewById<View>(R.id.nav_back_button).setOnClickListener {
            onBack?.invoke()
        }
        findViewById<View>(R.id.submit_button).setOnClickListener {
            startMeeting(
                roomName = nameInput.text.toString().trim(),
                isMicrophoneOn = microphoneSwitch.isChecked,
                isSpeakerOn = speakerSwitch.isChecked,
                isCameraOn = cameraSwitch.isChecked,
            )
        }
    }

    internal fun applyTheme() {
        getChildAt(0).background = AppCompatResources.getDrawable(context, R.drawable.app_bg_page)
        findViewById<View>(R.id.toolbar).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_surface)
        findViewById<View>(R.id.meeting_name_card).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_form_card)
        findViewById<View>(R.id.device_card).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_form_card)
        findViewById<View>(R.id.submit_button).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_submit_button)
        findViewById<ImageView>(R.id.nav_back_icon).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.app_icon_back),
        )
        val primary = ContextCompat.getColor(context, R.color.app_fg_primary)
        listOf(
            R.id.nav_title,
            R.id.meeting_name_label,
            R.id.microphone_label,
            R.id.speaker_label,
            R.id.video_label,
        ).forEach { findViewById<TextView>(it).setTextColor(primary) }
        nameInput.setTextColor(ContextCompat.getColor(context, R.color.app_fg_secondary))
        findViewById<TextView>(R.id.submit_label).setTextColor(
            ContextCompat.getColor(context, R.color.app_fg_on_accent),
        )
        listOf(microphoneSwitch, speakerSwitch, cameraSwitch).forEach {
            it.setThumbResource(R.drawable.app_switch_thumb)
            it.setTrackResource(R.drawable.app_switch_track)
        }
    }

    private fun startMeeting(roomName: String, isMicrophoneOn: Boolean, isSpeakerOn: Boolean, isCameraOn: Boolean) {
        if (isGeneratingRoomID) return
        isGeneratingRoomID = true
        generateUnusedRoomID(remainingAttempts = 5) { roomID ->
            isGeneratingRoomID = false
            onCreateMeeting?.invoke(
                roomID,
                roomName.ifEmpty { roomID },
                isMicrophoneOn,
                isSpeakerOn,
                isCameraOn,
            )
        }
    }

    private fun generateUnusedRoomID(remainingAttempts: Int, onReady: (String) -> Unit) {
        val roomID = generateRoomID()
        RoomStore.shared().getRoomInfo(roomID, object : GetRoomInfoCompletionHandler {
            override fun onSuccess(roomInfo: RoomInfo) {
                if (remainingAttempts > 0) {
                    generateUnusedRoomID(remainingAttempts - 1, onReady)
                } else {
                    onReady(roomID + "-" + System.currentTimeMillis().toString().take(6))
                }
            }

            override fun onFailure(code: Int, desc: String) {
                if (code == ROOM_NOT_FOUND_CODE) {
                    onReady(roomID)
                } else {
                    onReady(roomID + "-" + System.currentTimeMillis().toString().take(6))
                }
            }
        })
    }

    private companion object {
        const val ROOM_NOT_FOUND_CODE = 100004
        const val DISPLAY_NAME_MAX_LENGTH = 10
    }
}
