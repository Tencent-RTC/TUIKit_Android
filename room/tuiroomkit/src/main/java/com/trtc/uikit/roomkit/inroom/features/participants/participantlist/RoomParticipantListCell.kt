package com.trtc.uikit.roomkit.inroom.features.participants.participantlist

import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.getDisplayName
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.ParticipantRole
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant

class RoomParticipantListCell(view: View) : RecyclerView.ViewHolder(view) {

    private val avatar: RoomAvatar = view.findViewById(R.id.item_avatar)
    private val nameText: AppCompatTextView = view.findViewById(R.id.item_name)
    private val selfTag: AppCompatTextView = view.findViewById(R.id.item_self_tag)
    private val ownerTag: AppCompatTextView = view.findViewById(R.id.item_owner_tag)
    private val adminTag: AppCompatTextView = view.findViewById(R.id.item_admin_tag)
    private val sharingTag: View = view.findViewById(R.id.item_sharing_tag)
    private val sharingText: AppCompatTextView = view.findViewById(R.id.item_sharing_text)
    private val micStatus: AppCompatImageView = view.findViewById(R.id.item_mic_status)
    private val camStatus: AppCompatImageView = view.findViewById(R.id.item_cam_status)
    private var micIconRes = R.drawable.roomkit_icon_microphone_on_tertiary
    private var camIconRes = R.drawable.roomkit_icon_camera_on_tertiary

    init {
        RoomTheme.bind(itemView, ::applyTheme)
    }

    fun bind(
        participant: RoomParticipant,
        isActionable: Boolean,
        onTap: () -> Unit,
    ) {
        avatar.url = participant.avatarURL
        avatar.text = participant.getDisplayName()
        nameText.text = participant.getDisplayName()
        val isSelf = participant.userID == LoginStore.shared.loginState.loginUserInfo.value?.userID
        selfTag.visibility = if (isSelf) View.VISIBLE else View.GONE
        ownerTag.visibility = if (participant.role == ParticipantRole.OWNER) View.VISIBLE else View.GONE
        adminTag.visibility = if (participant.role == ParticipantRole.ADMIN) View.VISIBLE else View.GONE
        sharingTag.visibility = if (participant.screenShareStatus == DeviceStatus.ON) View.VISIBLE else View.GONE
        micIconRes = if (participant.microphoneStatus == DeviceStatus.ON) {
            R.drawable.roomkit_icon_microphone_on_tertiary
        } else {
            R.drawable.roomkit_icon_microphone_off_tertiary
        }
        camIconRes = if (participant.cameraStatus == DeviceStatus.ON) {
            R.drawable.roomkit_icon_camera_on_tertiary
        } else {
            R.drawable.roomkit_icon_camera_off_tertiary
        }
        if (isActionable) {
            itemView.setOnClickListener { onTap() }
        } else {
            itemView.setOnClickListener(null)
            itemView.isClickable = false
        }
        applyTheme()
    }

    private fun applyTheme() {
        val context = itemView.context
        avatar.invalidate()
        nameText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        selfTag.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        selfTag.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tag_self)
        ownerTag.setTextColor(ContextCompat.getColor(context, R.color.roomkit_role_owner_fg))
        ownerTag.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tag_owner)
        adminTag.setTextColor(ContextCompat.getColor(context, R.color.roomkit_role_admin_fg))
        adminTag.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tag_admin)
        sharingTag.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tag_owner)
        sharingText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_role_owner_fg))
        itemView.findViewById<AppCompatImageView>(R.id.item_sharing_icon).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_screen_share_tag),
        )
        micStatus.setImageDrawable(AppCompatResources.getDrawable(context, micIconRes))
        camStatus.setImageDrawable(AppCompatResources.getDrawable(context, camIconRes))
    }
}
