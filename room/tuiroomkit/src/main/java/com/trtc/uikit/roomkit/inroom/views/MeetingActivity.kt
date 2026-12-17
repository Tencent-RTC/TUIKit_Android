package com.trtc.uikit.roomkit.inroom.views

import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.core.impl.RoomKitManagerImpl
import io.trtc.tuikit.atomicxcore.api.room.CreateRoomOptions

class MeetingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ROOM_ID = "room_id"
        const val EXTRA_ROOM_NAME = "room_name"
        const val EXTRA_IS_CREATE = "is_create"
        const val EXTRA_AUTO_ENABLE_MICROPHONE = "auto_enable_microphone"
        const val EXTRA_AUTO_ENABLE_CAMERA = "auto_enable_camera"
        const val EXTRA_AUTO_ENABLE_SPEAKER = "auto_enable_speaker"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_IS_ALL_MICROPHONE_DISABLED = "is_all_microphone_disabled"
        const val EXTRA_IS_ALL_CAMERA_DISABLED = "is_all_camera_disabled"
        const val EXTRA_IS_ALL_SCREEN_SHARE_DISABLED = "is_all_screen_share_disabled"
        const val EXTRA_IS_ALL_MESSAGE_DISABLED = "is_all_message_disabled"
    }

    private lateinit var meetingView: MeetingView

    override fun onCreate(savedInstanceState: Bundle?) {
        RoomTheme.apply(this)
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this) { }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val roomID = intent.getStringExtra(EXTRA_ROOM_ID) ?: return
        RoomKitManagerImpl.instance?.attachMeeting(this, roomID)
        meetingView = MeetingView(this)
        setContentView(meetingView)
        RoomTheme.register(this, MeetingActivity::applyTheme)
        applyTheme()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val roomName = intent.getStringExtra(EXTRA_ROOM_NAME) ?: roomID
        val password = intent.getStringExtra(EXTRA_PASSWORD).orEmpty()
        val behavior = if (intent.getBooleanExtra(EXTRA_IS_CREATE, false)) {
            MeetingView.RoomBehavior.CreateAndJoinRoom(
                CreateRoomOptions(
                    roomName = roomName,
                    password = password,
                    isAllMicrophoneDisabled = intent.getBooleanExtra(EXTRA_IS_ALL_MICROPHONE_DISABLED, false),
                    isAllCameraDisabled = intent.getBooleanExtra(EXTRA_IS_ALL_CAMERA_DISABLED, false),
                    isAllScreenShareDisabled = intent.getBooleanExtra(EXTRA_IS_ALL_SCREEN_SHARE_DISABLED, false),
                    isAllMessageDisabled = intent.getBooleanExtra(EXTRA_IS_ALL_MESSAGE_DISABLED, false),
                )
            )
        } else {
            MeetingView.RoomBehavior.Join
        }
        val config = MeetingView.ConnectConfig(
            autoEnableMicrophone = intent.getBooleanExtra(EXTRA_AUTO_ENABLE_MICROPHONE, false),
            autoEnableCamera = intent.getBooleanExtra(EXTRA_AUTO_ENABLE_CAMERA, false),
            autoEnableSpeaker = intent.getBooleanExtra(EXTRA_AUTO_ENABLE_SPEAKER, false),
        )
        meetingView.init(roomID, behavior, config, password)
    }

    private fun applyTheme() {
        RoomTheme.apply(this)
        RoomTheme.applySystemBars(window)
        RoomTheme.applyToHierarchy(window.decorView)
    }

    override fun onDestroy() {
        RoomKitManagerImpl.instance?.detachMeeting(this)
        RoomTheme.unregister(this)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        RoomTheme.applySystemBars(window)
        RoomTheme.dispatchThemeChanged()
    }
}
