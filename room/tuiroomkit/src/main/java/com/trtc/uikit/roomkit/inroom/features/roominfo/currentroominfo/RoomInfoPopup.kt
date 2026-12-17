package com.trtc.uikit.roomkit.inroom.features.roominfo.currentroominfo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.ContextCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.core.impl.RoomKitManagerImpl
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import java.util.IdentityHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class RoomInfoPopup(context: Context) : LinearLayout(context) {

    private val roomStore = RoomStore.shared()
    private val titleText: TextView
    private val hostName: TextView
    private val idValue: TextView
    private val passwordRow: View
    private val passwordValue: TextView
    private val linkRow: View
    private val linkValue: TextView
    private val invite: TextView
    private val copyIcons: List<AppCompatImageView>
    private val secondaryLabels: List<TextView>
    private var roomID: String = ""
    private var invitationText: String = ""
    private var subscribeJob: Job? = null
    private val copyHandler = Handler(Looper.getMainLooper())
    private val restoreTasks = IdentityHashMap<View, Runnable>()

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_room_info_popup, this, true)
        titleText = findViewById(R.id.info_title)
        hostName = findViewById(R.id.host_name)
        idValue = findViewById(R.id.id_value)
        passwordRow = findViewById(R.id.password_row)
        passwordValue = findViewById(R.id.password_value)
        linkRow = findViewById(R.id.link_row)
        linkValue = findViewById(R.id.link_value)
        invite = findViewById(R.id.info_invite)
        copyIcons = listOf(
            findViewById(R.id.id_copy_icon),
            findViewById(R.id.password_copy_icon),
            findViewById(R.id.link_copy_icon),
        )
        secondaryLabels = listOf(
            findViewById(R.id.info_host_label),
            findViewById(R.id.info_id_label),
            findViewById(R.id.info_password_label),
            findViewById(R.id.info_link_label),
        )

        bindCopyIcon(copyIcons[0], idValue)
        bindCopyIcon(copyIcons[1], passwordValue)
        bindCopyIcon(copyIcons[2], linkValue)
        invite.setOnClickListener { handleInviteTap() }
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
    }

    private fun applyTheme() {
        val primary = ContextCompat.getColor(context, R.color.roomkit_fg_primary)
        listOf(titleText, hostName, idValue, passwordValue, linkValue).forEach { it.setTextColor(primary) }
        secondaryLabels.forEach {
            it.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        }
        findViewById<View>(R.id.info_divider).background =
            AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_info_divider)
        copyIcons.forEach { icon ->
            val copied = restoreTasks.containsKey(icon)
            icon.setImageDrawable(
                AppCompatResources.getDrawable(
                    context,
                    if (copied) R.drawable.roomkit_icon_check_success else R.drawable.roomkit_icon_copy_accent,
                ),
            )
            icon.background = AppCompatResources.getDrawable(
                context,
                if (copied) R.drawable.roomkit_bg_info_copy_copied else R.drawable.roomkit_bg_info_copy,
            )
        }
        val inviteCopied = restoreTasks.containsKey(invite)
        invite.setTextColor(
            ContextCompat.getColor(
                context,
                if (inviteCopied) R.color.roomkit_copy_success_fg else R.color.roomkit_fg_on_accent,
            ),
        )
        invite.background = AppCompatResources.getDrawable(
            context,
            if (inviteCopied) R.drawable.roomkit_bg_info_invite_copied else R.drawable.roomkit_bg_info_invite,
        )
    }

    fun init(roomID: String) {
        this.roomID = roomID
        observeRoom()
    }

    private fun observeRoom() {
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            roomStore.state.currentRoom.collect { room ->
                if (room == null || room.roomID != roomID) return@collect
                updateRoomInfo(room)
            }
        }
    }

    private fun updateRoomInfo(room: RoomInfo) {
        titleText.text = room.roomName.ifEmpty { roomID }
        idValue.text = room.roomID
        val password = room.password
        passwordRow.visibility = if (password.isNullOrEmpty()) View.GONE else View.VISIBLE
        passwordValue.text = password.orEmpty()
        hostName.text = room.roomOwner.userName.ifEmpty { room.roomOwner.userID }
        val shareLink = RoomKitManagerImpl.instance?.shareLinkFor(roomID).orEmpty()
        linkRow.visibility = if (shareLink.isEmpty()) View.GONE else View.VISIBLE
        linkValue.text = shareLink
        invitationText = buildString {
            append(room.roomName)
            append('\n').append(context.getString(R.string.roomkit_invitation_room_id))
            append(": ").append(room.roomID)
            if (!password.isNullOrEmpty()) {
                append('\n').append(context.getString(R.string.roomkit_schedule_password))
                append(": ").append(password)
            }
            if (shareLink.isNotEmpty()) {
                append('\n').append(context.getString(R.string.roomkit_room_info_invitation_link, shareLink))
            }
        }
    }

    private fun bindCopyIcon(icon: AppCompatImageView, value: TextView) {
        icon.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_info_copy)
        icon.clipToOutline = true
        icon.setOnClickListener {
            copyToClipboard(value.text.toString())
            markCopied(
                icon,
                onCopied = {
                    icon.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_check_success))
                    icon.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_info_copy_copied)
                },
                onRestore = {
                    icon.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_copy_accent))
                    icon.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_info_copy)
                }
            )
        }
    }

    private fun handleInviteTap() {
        copyToClipboard(invitationText)
        markCopied(
            invite,
            onCopied = {
                invite.text = context.getString(R.string.roomkit_room_common_copied)
                invite.setTextColor(ContextCompat.getColor(context, R.color.roomkit_copy_success_fg))
                invite.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_info_invite_copied)
            },
            onRestore = {
                invite.setText(R.string.roomkit_room_info_invitation)
                invite.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_on_accent))
                invite.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_info_invite)
            }
        )
    }

    private fun markCopied(target: View, onCopied: () -> Unit, onRestore: () -> Unit) {
        restoreTasks[target]?.let { copyHandler.removeCallbacks(it) }
        val restore = Runnable {
            onRestore()
            restoreTasks.remove(target)
        }
        restoreTasks[target] = restore
        onCopied()
        copyHandler.postDelayed(restore, COPIED_MILLIS)
    }

    private fun copyToClipboard(text: String) {
        if (text.isEmpty()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("room", text))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        subscribeJob?.cancel()
        subscribeJob = null
        restoreAllCopied()
    }

    private fun restoreAllCopied() {
        val tasks = restoreTasks.values.toList()
        restoreTasks.clear()
        tasks.forEach { task ->
            copyHandler.removeCallbacks(task)
            task.run()
        }
    }

    private companion object {
        const val COPIED_MILLIS = 2000L
    }
}
