package com.trtc.uikit.roomkit.preroom.schedule

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.popup.RoomPopover
import com.trtc.uikit.roomkit.base.theme.RoomNavigationBar
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.toast.RoomToast
import com.trtc.uikit.roomkit.base.util.applyBottomWindowInsets
import com.trtc.uikit.roomkit.base.util.dp
import com.trtc.uikit.roomkit.base.util.getDisplayName
import com.trtc.uikit.roomkit.inroom.features.userpicker.RoomSelectedUserListView
import com.trtc.uikit.roomkit.inroom.views.MeetingActivity
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.ListResultCompletionHandler
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.GetRoomInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomListener
import io.trtc.tuikit.atomicxcore.api.room.RoomStatus
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.atomicxcore.api.room.RoomUser

class RoomScheduleDetailView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val navigation: RoomNavigationBar
    private val roomNameText: TextView
    private val hostAvatar: RoomAvatar
    private val hostNameText: TextView
    private val startTimeText: TextView
    private val durationText: TextView
    private val timezoneText: TextView
    private val membersRow: View
    private val memberAvatars: List<RoomAvatar>
    private val membersCount: TextView
    private val roomIDText: TextView
    private val passwordRow: View
    private val passwordText: TextView
    private val copyRoomIDButton: ImageView
    private val copyPasswordButton: ImageView
    private val copyInviteButton: Button
    private val enterRoomButton: Button
    private val mainHandler = Handler(Looper.getMainLooper())
    private var roomID = ""
    private var roomInfo: RoomInfo? = null
    private var attendees: List<RoomUser> = emptyList()
    private var allMembers: List<RoomUser> = emptyList()
    private var memberList: RoomSelectedUserListView? = null
    private var requestGeneration = 0
    private var isCancelling = false
    private var isLoadingRoomInfo = false
    private var popover: RoomPopover? = null
    private var flashedCopyIcon: ImageView? = null
    private var resetCopyIconTask: Runnable? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_schedule_detail, this, true)
        navigation = findViewById(R.id.navigation)
        roomNameText = findViewById(R.id.detail_room_name)
        hostAvatar = findViewById(R.id.host_avatar)
        hostNameText = findViewById(R.id.host_name)
        startTimeText = findViewById(R.id.detail_start_time)
        durationText = findViewById(R.id.detail_duration)
        timezoneText = findViewById(R.id.detail_timezone)
        membersRow = findViewById(R.id.detail_members_row)
        memberAvatars = listOf(
            findViewById(R.id.detail_member_avatar_1),
            findViewById(R.id.detail_member_avatar_2),
            findViewById(R.id.detail_member_avatar_3),
        )
        membersCount = findViewById(R.id.detail_members_count)
        roomIDText = findViewById(R.id.detail_room_id)
        passwordRow = findViewById(R.id.detail_password_row)
        passwordText = findViewById(R.id.detail_password)
        copyRoomIDButton = findViewById(R.id.copy_room_id_button)
        copyPasswordButton = findViewById(R.id.copy_password_button)
        copyInviteButton = findViewById(R.id.copy_invite_button)
        enterRoomButton = findViewById(R.id.enter_room_button)
        navigation.title = context.getString(R.string.roomkit_schedule_share_title_detail)
        findViewById<View>(R.id.detail_footer).applyBottomWindowInsets()
        bindActions()
    }

    fun init(roomID: String) {
        this.roomID = roomID
        roomInfo = null
        attendees = emptyList()
        isCancelling = false
        isLoadingRoomInfo = false
        setActionsEnabled(true)
        loadRoomInfo()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        RoomStore.shared().addRoomListener(roomListener)
        if (roomInfo == null && roomID.isNotEmpty()) loadRoomInfo()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && isAttachedToWindow && roomID.isNotEmpty() && !isCancelling) {
            loadRoomInfo()
        }
    }

    override fun onDetachedFromWindow() {
        requestGeneration++
        isLoadingRoomInfo = false
        RoomStore.shared().removeRoomListener(roomListener)
        popover?.close(false)
        popover = null
        memberList?.dismiss()
        mainHandler.removeCallbacksAndMessages(null)
        flashedCopyIcon?.let { updateCopyIcon(it, false) }
        flashedCopyIcon = null
        resetCopyIconTask = null
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        val primary = ContextCompat.getColor(context, R.color.roomkit_fg_primary)
        val secondary = ContextCompat.getColor(context, R.color.roomkit_fg_secondary)
        getChildAt(0).setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas))
        findViewById<View>(R.id.detail_footer).setBackgroundColor(
            ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas),
        )
        listOf(R.id.detail_info_card, R.id.detail_security_card).forEach { id ->
            findViewById<View>(id).background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_form_card)
        }
        listOf(
            R.id.detail_room_name_label,
            R.id.detail_host_label,
            R.id.detail_start_time_label,
            R.id.detail_duration_label,
            R.id.detail_timezone_label,
            R.id.detail_members_label,
            R.id.detail_room_id_label,
            R.id.detail_password_label,
        ).forEach { id -> findViewById<TextView>(id).setTextColor(primary) }
        listOf(roomNameText, hostNameText, startTimeText, durationText, timezoneText, membersCount, roomIDText, passwordText)
            .forEach { textView -> textView.setTextColor(secondary) }
        findViewById<ImageView>(R.id.detail_members_arrow).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_chevron_right_tertiary),
        )
        copyInviteButton.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_button_secondary)
        copyInviteButton.setTextColor(primary)
        enterRoomButton.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_schedule_primary)
        enterRoomButton.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_on_accent))
        updateCopyIcon(copyRoomIDButton, false)
        updateCopyIcon(copyPasswordButton, false)
        flashedCopyIcon?.let { updateCopyIcon(it, true) }
        hostAvatar.invalidate()
        memberAvatars.forEach(View::invalidate)
    }

    private fun bindActions() {
        navigation.moreButton.setOnClickListener { showMoreMenu() }
        membersRow.setOnClickListener { openAttendees() }
        copyRoomIDButton.setOnClickListener { copyField(roomID, copyRoomIDButton) }
        copyPasswordButton.setOnClickListener {
            copyField(roomInfo?.password.orEmpty(), copyPasswordButton)
        }
        copyInviteButton.setOnClickListener { copyInvitation() }
        enterRoomButton.setOnClickListener { enterRoom() }
    }

    private fun loadRoomInfo() {
        if (roomID.isEmpty() || isLoadingRoomInfo) return
        isLoadingRoomInfo = true
        val generation = ++requestGeneration
        RoomStore.shared().getRoomInfo(roomID, object : GetRoomInfoCompletionHandler {
            override fun onSuccess(roomInfo: RoomInfo) {
                if (generation == requestGeneration) isLoadingRoomInfo = false
                if (!isActive(generation)) return
                this@RoomScheduleDetailView.roomInfo = roomInfo
                attendees = roomInfo.scheduleAttendees
                updateRoomInfo()
                loadAttendees(generation)
            }

            override fun onFailure(code: Int, desc: String) {
                if (generation == requestGeneration) isLoadingRoomInfo = false
                if (isActive(generation)) ErrorLocalized.show(context, code)
            }
        })
    }

    private fun loadAttendees(generation: Int) {
        val resultAttendees = mutableListOf<RoomUser>()
        val cursors = mutableSetOf<String>()
        fun loadPage(cursor: String?) {
            RoomStore.shared().getScheduledAttendees(roomID, cursor, object : ListResultCompletionHandler<RoomUser> {
                override fun onSuccess(result: List<RoomUser>, cursor: String) {
                    if (!isActive(generation)) return
                    resultAttendees.addAll(result)
                    if (cursor.isNotEmpty() && cursors.add(cursor)) {
                        loadPage(cursor)
                    } else {
                        attendees = resultAttendees.distinctBy { it.userID }
                        updateMembers()
                    }
                }

                override fun onFailure(code: Int, desc: String) {
                    if (isActive(generation)) ErrorLocalized.show(context, code)
                }
            })
        }
        loadPage(null)
    }

    private fun updateRoomInfo() {
        val info = roomInfo ?: return
        val startTimeMillis = info.scheduledStartTime * 1000L
        roomNameText.text = info.roomName
        hostAvatar.text = info.roomOwner.getDisplayName()
        hostAvatar.url = info.roomOwner.avatarURL
        hostNameText.text = info.roomOwner.getDisplayName()
        startTimeText.text = RoomScheduleUtil.formatDateTime(context, startTimeMillis)
        durationText.text = RoomScheduleUtil.formatDuration(
            context,
            RoomScheduleUtil.durationMinutes(info.scheduledStartTime, info.scheduledEndTime),
        )
        val timeZone = RoomScheduleUtil.currentTimeZoneValue(timestampMillis = startTimeMillis)
        timezoneText.text = RoomScheduleUtil.formatTimeZone(context, timeZone)
        roomIDText.text = RoomScheduleUtil.formatRoomID(info.roomID)
        passwordRow.visibility = if (info.password.isNullOrEmpty()) GONE else VISIBLE
        passwordText.text = info.password.orEmpty()
        navigation.moreButton.visibility = if (canManage(info)) VISIBLE else GONE
        updateMembers()
    }

    private fun updateMembers() {
        val info = roomInfo ?: return
        allMembers = listOf(info.roomOwner) + attendees.filter { it.userID != info.roomOwner.userID }
        membersRow.visibility = if (allMembers.size <= 1) GONE else VISIBLE
        memberAvatars.forEachIndexed { index, avatar ->
            val user = allMembers.getOrNull(index)
            avatar.visibility = if (user == null) GONE else VISIBLE
            avatar.text = user?.getDisplayName()
            avatar.url = user?.avatarURL
        }
        membersCount.text = context.getString(
            if (allMembers.size > 3) R.string.roomkit_schedule_members_more else R.string.roomkit_schedule_members_count,
            allMembers.size.toString(),
        )
    }

    private fun canManage(info: RoomInfo): Boolean =
        info.roomOwner.userID == LoginStore.shared.loginState.loginUserInfo.value?.userID &&
            info.roomStatus == RoomStatus.SCHEDULED

    private fun showMoreMenu() {
        val info = roomInfo ?: return
        if (!canManage(info) || isCancelling) return
        popover?.close(false)
        val menu = LayoutInflater.from(context).inflate(R.layout.roomkit_schedule_detail_menu, null, false)
        val popup = RoomPopover(navigation.moreButton).apply {
            placement = RoomPopover.Placement.BOTTOM
            align = RoomPopover.Align.END
            minWidth = context.dp(136)
            contentInset = 0
            gap = context.dp(4)
            onClose = { close() }
        }
        popup.contentView.addView(menu)
        RoomTheme.bind(menu, ::applyMenuTheme)
        menu.findViewById<View>(R.id.edit_meeting_button).setOnClickListener {
            popup.close()
            val intent = Intent(context, RoomScheduleActivity::class.java).apply {
                putExtra(RoomScheduleActivity.EXTRA_ROOM_ID, info.roomID)
                putExtra(RoomScheduleActivity.EXTRA_IS_EDIT_MODE, true)
            }
            context.startActivity(intent)
        }
        menu.findViewById<View>(R.id.cancel_meeting_button).setOnClickListener {
            popup.close()
            cancelRoom()
        }
        popover = popup
        popup.show(this)
    }

    private fun applyMenuTheme() {
        val menu = popover?.contentView?.getChildAt(0) ?: return
        listOf(R.id.edit_meeting_button, R.id.cancel_meeting_button).forEach { id ->
            menu.findViewById<View>(id).background =
                AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_schedule_menu_item)
        }
        menu.findViewById<ImageView>(R.id.edit_meeting_icon).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_edit_meeting),
        )
        menu.findViewById<ImageView>(R.id.cancel_meeting_icon).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_calendar_cancel),
        )
        menu.findViewById<TextView>(R.id.edit_meeting_text).setTextColor(
            ContextCompat.getColor(context, R.color.roomkit_fg_primary),
        )
        menu.findViewById<TextView>(R.id.cancel_meeting_text).setTextColor(
            ContextCompat.getColor(context, R.color.roomkit_danger),
        )
    }

    private fun cancelRoom() {
        if (isCancelling) return
        isCancelling = true
        setActionsEnabled(false)
        RoomStore.shared().cancelScheduledRoom(roomID, object : CompletionHandler {
            override fun onSuccess() {
                if (!isAttachedToWindow) return
                RoomToast.show(context, context.getString(R.string.roomkit_schedule_meeting_cancelled))
                mainHandler.postDelayed({ (context as? Activity)?.finish() }, 500)
            }

            override fun onFailure(code: Int, desc: String) {
                if (!isAttachedToWindow) return
                isCancelling = false
                setActionsEnabled(true)
                ErrorLocalized.show(context, code)
            }
        })
    }

    private fun setActionsEnabled(isEnabled: Boolean) {
        navigation.moreButton.isEnabled = isEnabled
        membersRow.isEnabled = isEnabled
        copyRoomIDButton.isEnabled = isEnabled
        copyPasswordButton.isEnabled = isEnabled
        copyInviteButton.isEnabled = isEnabled
        enterRoomButton.isEnabled = isEnabled
    }

    private fun openAttendees() {
        val info = roomInfo ?: return
        memberList = RoomSelectedUserListView(context, allMembers, info.roomOwner.userID)
        memberList?.show()
    }

    private fun copyField(value: String, icon: ImageView) {
        if (value.isEmpty()) return
        if (!setClipboard(value)) {
            RoomToast.show(context, context.getString(R.string.roomkit_schedule_copy_failed))
            return
        }
        resetCopyIconTask?.let(mainHandler::removeCallbacks)
        flashedCopyIcon?.let { updateCopyIcon(it, false) }
        flashedCopyIcon = icon
        updateCopyIcon(icon, true)
        val task = Runnable {
            updateCopyIcon(icon, false)
            if (flashedCopyIcon === icon) flashedCopyIcon = null
            resetCopyIconTask = null
        }
        resetCopyIconTask = task
        mainHandler.postDelayed(task, 1_800)
    }

    private fun updateCopyIcon(icon: ImageView, isSuccess: Boolean) {
        icon.setImageDrawable(AppCompatResources.getDrawable(
            context,
            if (isSuccess) R.drawable.roomkit_icon_check_success else R.drawable.roomkit_icon_copy,
        ))
        icon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(
            context,
            if (isSuccess) R.color.roomkit_copy_success_fg else R.color.roomkit_fg_tertiary,
        ))
    }

    private fun copyInvitation() {
        val info = roomInfo ?: return
        val text = RoomScheduleUtil.invitationText(context, info, roomID)
        val message = if (setClipboard(text)) {
            context.getString(R.string.roomkit_pre_room_invite_copied)
        } else {
            context.getString(R.string.roomkit_schedule_copy_failed)
        }
        RoomToast.show(context, message)
    }

    private fun setClipboard(value: String): Boolean = try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("room", value))
        true
    } catch (_: SecurityException) {
        false
    }

    private fun enterRoom() {
        val info = roomInfo ?: return
        val intent = Intent(context, MeetingActivity::class.java).apply {
            putExtra(MeetingActivity.EXTRA_ROOM_ID, info.roomID)
            putExtra(MeetingActivity.EXTRA_ROOM_NAME, info.roomName)
            putExtra(MeetingActivity.EXTRA_IS_CREATE, false)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_MICROPHONE, true)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_CAMERA, false)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_SPEAKER, true)
        }
        context.startActivity(intent)
        (context as? Activity)?.finish()
    }

    private fun isActive(generation: Int): Boolean =
        isAttachedToWindow && generation == requestGeneration && !isCancelling

    private val roomListener = object : RoomListener() {
        override fun onScheduledRoomCancelled(roomInfo: RoomInfo, operator: RoomUser) {
            handleRemovedEvent(roomInfo.roomID)
        }

        override fun onRemovedFromScheduledRoom(roomInfo: RoomInfo, operator: RoomUser) {
            handleRemovedEvent(roomInfo.roomID)
        }
    }

    private fun handleRemovedEvent(eventRoomID: String) {
        if (eventRoomID != roomID || isCancelling) return
        mainHandler.post {
            if (!isAttachedToWindow) return@post
            RoomToast.show(context, context.getString(R.string.roomkit_schedule_meeting_cancelled))
            (context as? Activity)?.finish()
        }
    }
}
