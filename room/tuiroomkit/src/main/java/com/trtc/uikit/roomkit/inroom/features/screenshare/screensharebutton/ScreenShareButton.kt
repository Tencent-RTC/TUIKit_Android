package com.trtc.uikit.roomkit.inroom.features.screenshare.screensharebutton

import android.content.Context
import android.content.Intent
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.net.toUri
import androidx.core.view.isVisible
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.dialog.RoomDialog
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.toast.RoomToast
import com.trtc.uikit.roomkit.base.util.getDisplayName
import com.trtc.uikit.roomkit.core.RoomKitInterceptorAction
import com.trtc.uikit.roomkit.core.impl.RoomKitManagerImpl
import com.trtc.uikit.roomkit.inroom.views.TitleDisplaying
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.room.ParticipantRole
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ScreenShareButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr), TitleDisplaying {

    var onRequestDismiss: (() -> Unit)? = null

    override var showsTitle: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            labelView.isVisible = value
        }

    private var roomID = ""
    private var isSharing = false
    private var isShareRestricted = false
    private var isAllShareDisabled = false
    private var isPrivileged = false
    private var subscribeJob: Job? = null

    private val iconView: AppCompatImageView
    private val labelView: AppCompatTextView

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_screen_share_button, this, true)
        iconView = findViewById(R.id.icon)
        labelView = findViewById(R.id.label)
        setOnClickListener { handleTap() }
    }

    fun bind(roomID: String) {
        this.roomID = roomID
        if (isAttachedToWindow) subscribe() else {
            subscribeJob?.cancel()
            subscribeJob = null
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        if (roomID.isNotEmpty() && subscribeJob == null) subscribe()
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        super.onDetachedFromWindow()
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        val scale = if (pressed) PRESSED_SCALE else 1f
        animate().setDuration(PRESSED_DURATION.toLong()).scaleX(scale).scaleY(scale)
    }

    private fun subscribe() {
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            launch {
                RoomParticipantStore.create(roomID).state.localParticipant.collect { local ->
                    val sharing = local?.screenShareStatus == DeviceStatus.ON
                    if (sharing != isSharing) {
                        isSharing = sharing
                        render(sharing)
                    }
                    val role = local?.role
                    isPrivileged = role == ParticipantRole.OWNER || role == ParticipantRole.ADMIN
                    updateRestriction()
                }
            }
            launch {
                RoomStore.shared().state.currentRoom.collect { room ->
                    isAllShareDisabled = room?.isAllScreenShareDisabled == true
                    updateRestriction()
                }
            }
        }
    }

    private fun updateRestriction() {
        val restricted = isAllShareDisabled && !isPrivileged
        if (restricted == isShareRestricted) return
        isShareRestricted = restricted
        alpha = if (restricted) RESTRICTED_ALPHA else 1f
    }

    private fun applyTheme() {
        (iconView.parent as View).background =
            AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_toolbar_button)
        labelView.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        render(isSharing)
    }

    private fun render(sharing: Boolean) {
        iconView.setImageDrawable(
            AppCompatResources.getDrawable(
                context,
                if (sharing) R.drawable.roomkit_icon_screen_share_stop else R.drawable.roomkit_icon_screen_share_start,
            ),
        )
        labelView.setText(
            if (sharing) R.string.roomkit_screen_share_stop else R.string.roomkit_more_screen_share
        )
    }

    private fun handleTap() {
        if (isSharing) {
            confirmStopSharing()
            return
        }
        CoroutineScope(Dispatchers.Main).launch {
            val isIntercepted =
                RoomKitManagerImpl.instance?.isIntercepted(RoomKitInterceptorAction.START_SCREEN_SHARE) == true
            if (!isIntercepted) startScreenShare()
        }
    }

    private fun startScreenShare() {
        if (isShareRestricted) {
            RoomToast.show(context, context.getString(R.string.roomkit_screen_share_owner_admin_only))
            return
        }
        val sharer = RoomParticipantStore.create(roomID).state.participantWithScreen.value
            ?.takeIf { it.userID.isNotBlank() }
            ?.getDisplayName()
        if (!sharer.isNullOrBlank()) {
            RoomToast.show(context, context.getString(R.string.roomkit_screen_share_failure_remotemsharing))
            return
        }
        requestScreenShareTip()
    }

    /**
     * Check if screen share is banned and show appropriate dialog.
     * If banned, show forbidden dialog; otherwise, show share tip dialog.
     */
    private fun requestScreenShareTip() {
        val sharedPreferences = context.getSharedPreferences("rtcube_module_permission", Context.MODE_PRIVATE)
        val bannedFeatureIds = sharedPreferences.getStringSet("bannedFeatureIds", emptySet()) ?: emptySet()

        if ("screen_share" in bannedFeatureIds) {
            showScreenShareForbiddenDialog()
        } else {
            requestStartSharing()
        }
    }

    private fun showScreenShareForbiddenDialog() {
        RoomDialog.Builder(context)
            .title(context.getString(R.string.roomkit_tips))
            .message(context.getString(R.string.roomkit_unable_to_shared_screen))
            .secondaryAction(context.getString(R.string.roomkit_room_common_cancel))
            .primaryAction(context.getString(R.string.roomkit_contact_us)) {
                try {
                    val intent =
                        Intent(Intent.ACTION_VIEW, "https://im.cloud.tencent.com/s/cWSPGIIM62CC/cFUPGIIM62CF".toUri())
                    context.startActivity(intent)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            .show()
    }

    private fun requestStartSharing() {
        RoomDialog.Builder(context)
            .title(context.getString(R.string.roomkit_screen_share_safety_title))
            .message(context.getString(R.string.roomkit_screen_share_safety_message))
            .secondaryAction(context.getString(R.string.roomkit_room_common_cancel)) {}
            .primaryAction(context.getString(R.string.roomkit_screen_share_continue)) {
                onRequestDismiss?.invoke()
                DeviceStore.shared().startScreenShare()
            }
            .show()
    }

    private fun confirmStopSharing() {
        onRequestDismiss?.invoke()
        RoomDialog.Builder(context)
            .title(context.getString(R.string.roomkit_screen_share_stop_title))
            .message(context.getString(R.string.roomkit_screen_share_stop_message))
            .secondaryAction(context.getString(R.string.roomkit_room_common_cancel)) {}
            .primaryAction(
                context.getString(R.string.roomkit_screen_share_stop_confirm),
                RoomDialog.Variant.DANGER,
            ) {
                DeviceStore.shared().stopScreenShare()
            }
            .show()
    }

    private companion object {
        const val PRESSED_SCALE = 0.92f
        const val PRESSED_DURATION = 80
        const val RESTRICTED_ALPHA = 0.45f
    }
}
