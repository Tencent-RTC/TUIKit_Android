package com.tencent.uikit.app.room

import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.tencent.uikit.app.R
import com.trtc.uikit.roomkit.base.toast.RoomToast
import com.trtc.uikit.roomkit.base.util.applyBottomWindowInsets
import com.trtc.uikit.roomkit.base.util.applyTopWindowInsets

class RoomJoinView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val roomIDInput: EditText
    private val microphoneSwitch: SwitchCompat
    private val speakerSwitch: SwitchCompat
    private val cameraSwitch: SwitchCompat

    var onBack: (() -> Unit)? = null
    var onJoin: ((String, Boolean, Boolean, Boolean) -> Unit)? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.app_join_view, this, true)

        roomIDInput = findViewById(R.id.room_id_input)
        microphoneSwitch = findViewById(R.id.microphone_switch)
        speakerSwitch = findViewById(R.id.speaker_switch)
        cameraSwitch = findViewById(R.id.camera_switch)

        findViewById<View>(R.id.toolbar).applyTopWindowInsets()
        findViewById<View>(R.id.nav_back_button).setOnClickListener {
            onBack?.invoke()
        }
        findViewById<View>(R.id.submit_button).setOnClickListener {
            joinWithCurrentInput()
        }
    }

    internal fun applyTheme() {
        getChildAt(0).background = AppCompatResources.getDrawable(context, R.drawable.app_bg_page)
        findViewById<View>(R.id.toolbar).background =
            AppCompatResources.getDrawable(context, R.drawable.app_bg_surface)
        findViewById<View>(R.id.room_id_card).background =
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
            R.id.room_id_label,
            R.id.microphone_label,
            R.id.speaker_label,
            R.id.video_label,
        ).forEach { findViewById<TextView>(it).setTextColor(primary) }
        roomIDInput.setTextColor(ContextCompat.getColor(context, R.color.app_fg_secondary))
        roomIDInput.setHintTextColor(ContextCompat.getColor(context, R.color.app_fg_tertiary))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            roomIDInput.textCursorDrawable = AppCompatResources.getDrawable(context, R.drawable.app_cursor_accent)
        }
        findViewById<TextView>(R.id.submit_label).setTextColor(
            ContextCompat.getColor(context, R.color.app_fg_on_accent),
        )
        listOf(microphoneSwitch, speakerSwitch, cameraSwitch).forEach {
            it.setThumbResource(R.drawable.app_switch_thumb)
            it.setTrackResource(R.drawable.app_switch_track)
        }
    }

    private fun joinWithCurrentInput() {
        val roomID = roomIDInput.text?.toString()?.trim().orEmpty()
        if (roomID.isEmpty()) {
            RoomToast.show(context, context.getString(com.tencent.uikit.app.R.string.app_pre_room_room_id_empty))
            return
        }
        onJoin?.invoke(
            roomID,
            microphoneSwitch.isChecked,
            speakerSwitch.isChecked,
            cameraSwitch.isChecked,
        )
    }
}
