package com.trtc.uikit.roomkit.inroom.features.roominfo.leaveroombutton

import android.app.Activity
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.popup.RoomPopover
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.toast.RoomToast
import com.trtc.uikit.roomkit.base.util.dp
import com.trtc.uikit.roomkit.core.RoomKitExitReason
import com.trtc.uikit.roomkit.core.impl.RoomKitManagerImpl
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.ai.AITranscriberStore
import io.trtc.tuikit.atomicxcore.api.room.ParticipantRole
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class LeaveRoomButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private var roomID: String = ""
    private var isOwner = false
    private var popover: RoomPopover? = null
    private var roleJob: Job? = null
    private val trigger: View
    private val iconView: ImageView
    private val cancelLabel: TextView

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_leave_room_button, this, true)
        trigger = findViewById(R.id.leave_trigger)
        iconView = findViewById(R.id.leave_icon)
        cancelLabel = findViewById(R.id.leave_cancel_label)
        cancelLabel.visibility = VISIBLE
        cancelLabel.alpha = 0f
        trigger.setOnClickListener { handleTap() }
    }

    fun init(roomID: String) {
        this.roomID = roomID
        observeRole()
    }

    private fun observeRole() {
        if (roomID.isBlank()) return
        roleJob?.cancel()
        roleJob = CoroutineScope(Dispatchers.Main).launch {
            RoomParticipantStore.create(roomID).state.localParticipant.collect { local ->
                isOwner = local?.role == ParticipantRole.OWNER
                if (!isOwner) closePrompt(false)
            }
        }
    }

    private fun handleTap() {
        if (!isOwner) {
            leaveRoom(endAll = false)
            return
        }
        if (popover != null) closePrompt() else openPrompt()
    }

    private fun openPrompt() {
        if (roomID.isBlank() || RoomStore.shared().state.currentRoom.value?.roomID != roomID) return
        val activity = context as? Activity ?: return
        val host = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val created = RoomPopover(this)
        created.placement = RoomPopover.Placement.BOTTOM
        created.align = RoomPopover.Align.END
        created.showsArrow = false
        created.gap = context.dp(8)
        created.minWidth = context.dp(176)
        created.onClose = { closePrompt() }
        val content = LayoutInflater.from(context).inflate(R.layout.roomkit_leave_popover_content, created.contentView, false)
        content.findViewById<TextView>(R.id.btn_dismiss).setOnClickListener { leaveRoom(endAll = true) }
        content.findViewById<TextView>(R.id.btn_leave).setOnClickListener { leaveRoom(endAll = false) }
        RoomTheme.bind(content) { applyPopoverTheme(content) }
        applyPopoverTheme(content)
        created.contentView.addView(content)
        popover = created
        created.show(host)
        updateAppearance(animated = true)
    }

    private fun closePrompt(animated: Boolean = true) {
        popover?.close(animated)
        popover = null
        updateAppearance(animated)
    }

    private fun applyTheme() {
        cancelLabel.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        updateAppearance(animated = false)
    }

    private fun applyPopoverTheme(content: View) {
        content.findViewById<TextView>(R.id.btn_dismiss).apply {
            background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_menu_end)
            setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_on_danger))
        }
        content.findViewById<TextView>(R.id.btn_leave).apply {
            background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_menu_leave)
            setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        }
    }

    private fun updateAppearance(animated: Boolean) {
        val isOpen = popover != null
        trigger.background = AppCompatResources.getDrawable(
            context,
            if (isOpen) R.drawable.roomkit_bg_leave_pressed_pill else R.drawable.roomkit_bg_leave_danger_pill,
        )
        val duration = if (animated) 200L else 0L
        iconView.animate().alpha(if (isOpen) 0f else 1f).setDuration(duration).start()
        cancelLabel.animate().alpha(if (isOpen) 1f else 0f).setDuration(duration).start()
    }

    private fun leaveRoom(endAll: Boolean) {
        closePrompt()
        AITranscriberStore.create(roomID).stopTranscription(null)
        val completion = object : CompletionHandler {
            override fun onSuccess() {
                showLeaveToast(endAll)
                val reason = if (endAll) RoomKitExitReason.ROOM_DISMISS else RoomKitExitReason.ROOM_LEAVE
                RoomKitManagerImpl.instance?.onMeetingExited(roomID, reason)
                (context as? Activity)?.finish()
            }

            override fun onFailure(code: Int, desc: String) {
                ErrorLocalized.showError(context, code, desc)
                (context as? Activity)?.finish()
            }
        }
        if (endAll) RoomStore.shared().endRoom(completion) else RoomStore.shared().leaveRoom(completion)
    }

    private fun showLeaveToast(endAll: Boolean) {
        val textRes = if (endAll) R.string.roomkit_main_ended else R.string.roomkit_main_left
        RoomToast.show(context, context.getString(textRes))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        observeRole()
    }

    override fun onDetachedFromWindow() {
        roleJob?.cancel()
        roleJob = null
        closePrompt(false)
        super.onDetachedFromWindow()
    }
}
