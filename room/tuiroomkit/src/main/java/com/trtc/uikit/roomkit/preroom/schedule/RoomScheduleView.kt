package com.trtc.uikit.roomkit.preroom.schedule

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.theme.RoomNavigationBar
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.toast.RoomToast
import com.trtc.uikit.roomkit.base.util.applyBottomWindowInsets
import com.trtc.uikit.roomkit.base.util.generateRoomID
import com.trtc.uikit.roomkit.base.util.getDisplayName
import com.trtc.uikit.roomkit.base.theme.RoomWheelPicker
import com.trtc.uikit.roomkit.inroom.features.userpicker.RoomUserPicker
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.ListResultCompletionHandler
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.GetRoomInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomListener
import io.trtc.tuikit.atomicxcore.api.room.RoomStatus
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.atomicxcore.api.room.RoomUser
import io.trtc.tuikit.atomicxcore.api.room.ScheduleRoomOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.security.SecureRandom
import java.util.TimeZone

class RoomScheduleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr), RoomUserPicker.Listener {

    private val navigation: RoomNavigationBar
    private val nameInput: EditText
    private val startTimeText: TextView
    private val durationText: TextView
    private val timezoneText: TextView
    private val membersPlaceholder: TextView
    private val membersCount: TextView
    private val membersRow: View
    private val memberAvatars: List<RoomAvatar>
    private val memberAvatarsContainer: View
    private val securityCard: View
    private val deviceOptionsCard: View
    private val passwordSwitch: SwitchCompat
    private val passwordRow: View
    private val passwordInput: EditText
    private val microphoneSwitch: SwitchCompat
    private val cameraSwitch: SwitchCompat
    private val submitButton: Button
    private val wheelPicker = RoomWheelPicker(context)
    private val userPicker = RoomUserPicker(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var roomID = ""
    private var isEditMode = false
    var isShowDetailPage = true
    private var editingRoomInfo: RoomInfo? = null
    private var startTimeMillis = 0L
    private var durationMinutes = 60
    private var timeZoneValue = "UTC+08:00"
    private var attendees: List<RoomUser> = emptyList()
    private var originalAttendeeIDs: Set<String> = emptySet()
    private var subscribeJob: Job? = null
    private var isSubmitting = false
    private var isLoadingRoomInfo = false
    private var isLoadingAttendees = false
    private var loadGeneration = 0

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_schedule_view, this, true)
        navigation = findViewById(R.id.navigation)
        nameInput = findViewById(R.id.meeting_name_input)
        startTimeText = findViewById(R.id.start_time_text)
        durationText = findViewById(R.id.duration_text)
        timezoneText = findViewById(R.id.timezone_text)
        membersPlaceholder = findViewById(R.id.members_placeholder)
        membersCount = findViewById(R.id.members_count)
        membersRow = findViewById(R.id.members_row)
        memberAvatarsContainer = findViewById(R.id.member_avatars)
        memberAvatars = listOf(
            findViewById(R.id.member_avatar_1),
            findViewById(R.id.member_avatar_2),
            findViewById(R.id.member_avatar_3),
        )
        securityCard = findViewById(R.id.security_card)
        deviceOptionsCard = findViewById(R.id.device_options_card)
        passwordSwitch = findViewById(R.id.password_switch)
        passwordRow = findViewById(R.id.password_row)
        passwordInput = findViewById(R.id.password_input)
        microphoneSwitch = findViewById(R.id.microphone_switch)
        cameraSwitch = findViewById(R.id.camera_switch)
        submitButton = findViewById(R.id.submit_button)
        findViewById<View>(R.id.form_footer).applyBottomWindowInsets()
        userPicker.listener = this
        bindActions()
    }

    fun init(roomID: String, isEditMode: Boolean) {
        this.roomID = roomID
        this.isEditMode = isEditMode
        editingRoomInfo = null
        isSubmitting = false
        isLoadingRoomInfo = false
        isLoadingAttendees = false
        submitButton.isEnabled = !isEditMode
        resetForm()
        if (isEditMode) loadRoomInfo()
        if (isAttachedToWindow) subscribe()
    }

    override fun onConfirm(attendees: List<RoomUser>) {
        if (isLoadingAttendees) return
        this.attendees = attendees.filter { it.userID != localUserID() }
        updateMembers()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        RoomStore.shared().addRoomListener(roomListener)
        subscribe()
        if (isEditMode && editingRoomInfo == null && !isLoadingRoomInfo) loadRoomInfo()
    }

    override fun onDetachedFromWindow() {
        loadGeneration++
        isLoadingRoomInfo = false
        isLoadingAttendees = false
        RoomStore.shared().removeRoomListener(roomListener)
        subscribeJob?.cancel()
        subscribeJob = null
        wheelPicker.dismiss()
        userPicker.dismiss()
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        val primary = ContextCompat.getColor(context, R.color.roomkit_fg_primary)
        val secondary = ContextCompat.getColor(context, R.color.roomkit_fg_secondary)
        val tertiary = ContextCompat.getColor(context, R.color.roomkit_fg_tertiary)
        getChildAt(0).setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas))
        findViewById<View>(R.id.form_footer).setBackgroundColor(
            ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas),
        )
        listOf(R.id.basic_info_card, R.id.security_card, R.id.device_options_card).forEach { id ->
            findViewById<View>(id).background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_form_card)
        }
        listOf(
            R.id.meeting_name_label,
            R.id.start_time_label,
            R.id.duration_label,
            R.id.timezone_label,
            R.id.members_label,
            R.id.password_option_label,
            R.id.password_label,
            R.id.microphone_option_label,
            R.id.camera_option_label,
        ).forEach { id -> findViewById<TextView>(id).setTextColor(primary) }
        listOf(nameInput, startTimeText, durationText, timezoneText, membersCount, passwordInput)
            .forEach { textView -> textView.setTextColor(secondary) }
        nameInput.setHintTextColor(tertiary)
        passwordInput.setHintTextColor(tertiary)
        membersPlaceholder.setTextColor(tertiary)
        listOf(R.id.start_time_arrow, R.id.duration_arrow, R.id.timezone_arrow, R.id.members_arrow)
            .forEach { id ->
                findViewById<android.widget.ImageView>(id).setImageDrawable(
                    AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_chevron_right_tertiary),
                )
            }
        listOf(passwordSwitch, microphoneSwitch, cameraSwitch).forEach { switch ->
            switch.thumbDrawable = AppCompatResources.getDrawable(context, R.drawable.roomkit_switch_thumb)
            switch.trackDrawable = AppCompatResources.getDrawable(context, R.drawable.roomkit_switch_track)
        }
        submitButton.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_schedule_primary)
        submitButton.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_on_accent))
        memberAvatars.forEach(View::invalidate)
    }

    private fun bindActions() {
        findViewById<View>(R.id.start_time_row).setOnClickListener { showStartTimePicker() }
        findViewById<View>(R.id.duration_row).setOnClickListener { showDurationPicker() }
        findViewById<View>(R.id.timezone_row).setOnClickListener { showTimeZonePicker() }
        membersRow.setOnClickListener { userPicker.show(attendees) }
        nameInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && nameInput.text.isBlank()) nameInput.setText(defaultRoomName())
        }
        passwordSwitch.setOnCheckedChangeListener { _, isChecked -> updatePasswordState(isChecked, true) }
        submitButton.setOnClickListener { submit() }
    }

    private fun resetForm() {
        val now = System.currentTimeMillis()
        val defaultZone = TimeZone.getDefault()
        startTimeMillis = RoomScheduleUtil.defaultStartTime(now, defaultZone)
        durationMinutes = 60
        timeZoneValue = RoomScheduleUtil.currentTimeZoneValue(defaultZone, now)
        attendees = emptyList()
        originalAttendeeIDs = emptySet()
        membersRow.isEnabled = true
        nameInput.setText(defaultRoomName())
        passwordSwitch.isChecked = false
        passwordInput.setText("")
        passwordRow.visibility = GONE
        microphoneSwitch.isChecked = false
        cameraSwitch.isChecked = false
        securityCard.visibility = if (isEditMode) GONE else VISIBLE
        deviceOptionsCard.visibility = if (isEditMode) GONE else VISIBLE
        updateMode()
        updateForm()
    }

    private fun subscribe() {
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            RoomStore.shared().state.scheduledRoomList.collect { roomList ->
                if (editingRoomInfo == null && isEditMode) {
                    roomList.firstOrNull { it.roomID == roomID }?.let { fillFromRoomInfo(it) }
                }
            }
        }
    }

    private fun loadRoomInfo() {
        if (isLoadingRoomInfo) return
        isLoadingRoomInfo = true
        val generation = ++loadGeneration
        RoomStore.shared().getRoomInfo(roomID, object : GetRoomInfoCompletionHandler {
            override fun onSuccess(roomInfo: RoomInfo) {
                if (generation == loadGeneration) isLoadingRoomInfo = false
                if (isActive(generation)) fillFromRoomInfo(roomInfo)
            }

            override fun onFailure(code: Int, desc: String) {
                if (generation == loadGeneration) isLoadingRoomInfo = false
                if (isActive(generation)) ErrorLocalized.show(context, code)
            }
        })
    }

    private fun fillFromRoomInfo(info: RoomInfo) {
        editingRoomInfo = info
        nameInput.setText(info.roomName)
        startTimeMillis = info.scheduledStartTime * 1000L
        durationMinutes = RoomScheduleUtil.durationMinutes(info.scheduledStartTime, info.scheduledEndTime)
        timeZoneValue = RoomScheduleUtil.currentTimeZoneValue(timestampMillis = startTimeMillis)
        attendees = info.scheduleAttendees.filter { it.userID != localUserID() }
        originalAttendeeIDs = info.scheduleAttendees.map { it.userID }.toSet()
        isLoadingAttendees = true
        membersRow.isEnabled = false
        submitButton.isEnabled = false
        securityCard.visibility = GONE
        deviceOptionsCard.visibility = GONE
        updateMode()
        updateForm()
        loadAttendees()
    }

    private fun loadAttendees() {
        val generation = loadGeneration
        val allAttendees = mutableListOf<RoomUser>()
        val cursors = mutableSetOf<String>()
        fun loadPage(cursor: String?) {
            RoomStore.shared().getScheduledAttendees(roomID, cursor, object : ListResultCompletionHandler<RoomUser> {
                override fun onSuccess(result: List<RoomUser>, cursor: String) {
                    if (!isActive(generation)) return
                    allAttendees.addAll(result)
                    if (cursor.isNotEmpty() && cursors.add(cursor)) {
                        loadPage(cursor)
                    } else {
                        attendees = allAttendees.filter { it.userID != localUserID() }
                        originalAttendeeIDs = allAttendees.map { it.userID }.toSet()
                        finishAttendeesLoading()
                        updateMembers()
                    }
                }

                override fun onFailure(code: Int, desc: String) {
                    if (!isActive(generation)) return
                    finishAttendeesLoading()
                    ErrorLocalized.show(context, code)
                }
            })
        }
        loadPage(null)
    }

    private fun finishAttendeesLoading() {
        isLoadingAttendees = false
        membersRow.isEnabled = true
        submitButton.isEnabled = true
    }

    private fun updateMode() {
        navigation.title = context.getString(
            if (isEditMode) R.string.roomkit_pre_room_edit_meeting_info else R.string.roomkit_schedule_title,
        )
        submitButton.setText(if (isEditMode) R.string.roomkit_pre_room_save_meeting else R.string.roomkit_schedule_title)
    }

    private fun updateForm() {
        startTimeText.text = RoomScheduleUtil.formatDateTime(
            context,
            startTimeMillis,
            RoomScheduleUtil.timeZone(timeZoneValue),
        )
        durationText.text = RoomScheduleUtil.formatDuration(context, durationMinutes)
        timezoneText.text = RoomScheduleUtil.formatTimeZone(context, timeZoneValue)
        updateMembers()
    }

    private fun updateMembers() {
        val hasAttendees = attendees.isNotEmpty()
        membersPlaceholder.visibility = if (hasAttendees) GONE else VISIBLE
        memberAvatarsContainer.visibility = if (hasAttendees) VISIBLE else GONE
        membersCount.visibility = if (hasAttendees) VISIBLE else GONE
        if (!hasAttendees) return
        val allMembers = listOf(localRoomUser()) + attendees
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

    private fun showStartTimePicker() {
        val currentDate = RoomScheduleUtil.dateValue(startTimeMillis, timeZoneValue)
        val dates = (RoomScheduleUtil.dateOptions(
            System.currentTimeMillis(),
            RoomScheduleUtil.timeZone(timeZoneValue),
        ) + currentDate).distinct().sorted()
        val currentHour = RoomScheduleUtil.hour(startTimeMillis, timeZoneValue)
        val currentMinute = RoomScheduleUtil.minute(startTimeMillis, timeZoneValue)
        val columns = listOf(
            RoomWheelPicker.Column(
                dates.map {
                    RoomWheelPicker.Item(it, RoomScheduleUtil.formatPickerDate(context, it, timeZoneValue))
                },
                currentDate,
                flex = 1.45f,
            ),
            RoomWheelPicker.Column(
                (0..23).map { RoomWheelPicker.Item(it.toString(), "%02d".format(it)) },
                currentHour.toString(),
                context.getString(R.string.roomkit_schedule_hour_unit),
                0.7f,
            ),
            RoomWheelPicker.Column(
                (0..55 step 5).map { RoomWheelPicker.Item(it.toString(), "%02d".format(it)) },
                (currentMinute / 5 * 5).toString(),
                context.getString(R.string.roomkit_schedule_minute_unit),
                0.7f,
            ),
        )
        wheelPicker.onConfirm = { values ->
            val picked = RoomScheduleUtil.toEpochMillis(values[0], values[1].toInt(), values[2].toInt(), timeZoneValue)
            if (picked <= System.currentTimeMillis()) {
                RoomToast.show(context, context.getString(R.string.roomkit_schedule_start_before_now))
            } else {
                startTimeMillis = picked
                updateForm()
            }
        }
        wheelPicker.show(context.getString(R.string.roomkit_schedule_start_time), columns)
    }

    private fun showDurationPicker() {
        val options = (RoomScheduleUtil.durationOptions + durationMinutes).distinct().sorted()
        wheelPicker.onConfirm = { values ->
            durationMinutes = values[0].toInt()
            updateForm()
        }
        wheelPicker.show(
            context.getString(R.string.roomkit_schedule_duration),
            listOf(RoomWheelPicker.Column(
                options.map {
                    RoomWheelPicker.Item(it.toString(), RoomScheduleUtil.formatDuration(context, it))
                },
                durationMinutes.toString(),
            )),
        )
    }

    private fun showTimeZonePicker() {
        wheelPicker.onConfirm = { values ->
            val date = RoomScheduleUtil.dateValue(startTimeMillis, timeZoneValue)
            val hour = RoomScheduleUtil.hour(startTimeMillis, timeZoneValue)
            val minute = RoomScheduleUtil.minute(startTimeMillis, timeZoneValue)
            timeZoneValue = values[0]
            startTimeMillis = RoomScheduleUtil.toEpochMillis(date, hour, minute, timeZoneValue)
            updateForm()
        }
        wheelPicker.show(
            context.getString(R.string.roomkit_schedule_timezone),
            listOf(RoomWheelPicker.Column(
                (RoomScheduleUtil.timeZones + timeZoneValue).distinct().map {
                    RoomWheelPicker.Item(it, RoomScheduleUtil.formatTimeZone(context, it))
                },
                timeZoneValue,
            )),
        )
    }

    private fun updatePasswordState(isEnabled: Boolean, generatePassword: Boolean) {
        passwordRow.visibility = if (isEnabled) VISIBLE else GONE
        if (!isEnabled) {
            passwordInput.setText("")
        } else if (generatePassword && passwordInput.text.isBlank()) {
            passwordInput.setText((100_000 + SecureRandom().nextInt(900_000)).toString())
            passwordInput.postDelayed({
                passwordInput.requestFocus()
                passwordInput.setSelection(passwordInput.text.length)
            }, 50)
        }
    }

    private fun submit() {
        if (isSubmitting || isLoadingAttendees) return
        val roomName = nameInput.text.toString().trim().ifEmpty { defaultRoomName() }
        if (roomName.length > 15) {
            RoomToast.show(context, context.getString(R.string.roomkit_schedule_error_topic, "1", "15"))
            return
        }
        val password = if (passwordSwitch.isChecked) passwordInput.text.toString().trim() else ""
        if (!isEditMode && passwordSwitch.isChecked && !password.matches(Regex("\\d{6}"))) {
            RoomToast.show(context, context.getString(R.string.roomkit_schedule_password_hint))
            return
        }
        if (startTimeMillis <= System.currentTimeMillis()) {
            RoomToast.show(context, context.getString(R.string.roomkit_schedule_start_before_now))
            return
        }
        if (!isEditMode) {
            createRoom(roomName, password)
            return
        }
        val original = editingRoomInfo ?: return
        if (original.roomStatus == RoomStatus.RUNNING) return
        updateRoom(roomName, original)
    }

    private fun createRoom(roomName: String, password: String) {
        isSubmitting = true
        submitButton.isEnabled = false
        val createdRoomID = generateRoomID()
        val options = buildOptions(roomName, password)
        RoomStore.shared().scheduleRoom(createdRoomID, options, object : CompletionHandler {
            override fun onSuccess() {
                if (!isAttachedToWindow) return
                val activity = context as? Activity
                if (isShowDetailPage) {
                    val intent = Intent(context, RoomScheduleDetailActivity::class.java).apply {
                        putExtra(RoomScheduleDetailActivity.EXTRA_ROOM_ID, createdRoomID)
                    }
                    context.startActivity(intent)
                } else {
                    activity?.setResult(
                        Activity.RESULT_OK,
                        Intent().putExtra(RoomScheduleActivity.EXTRA_ROOM_ID, createdRoomID),
                    )
                }
                activity?.finish()
            }

            override fun onFailure(code: Int, desc: String) {
                handleSubmitFailure(code)
            }
        })
    }

    private fun updateRoom(roomName: String, original: RoomInfo) {
        isSubmitting = true
        submitButton.isEnabled = false
        val options = buildOptions(roomName, "")
        val flags = RoomScheduleUtil.modifyFlags(
            original.roomName,
            original.scheduledStartTime,
            original.scheduledEndTime,
            roomName,
            options.scheduleStartTime,
            options.scheduleEndTime,
        )
        val updatedIDs = attendees.map { it.userID }.toSet()
        val toAdd = (updatedIDs - originalAttendeeIDs).toList()
        val toRemove = (originalAttendeeIDs - updatedIDs - setOf(localUserID())).toList()
        if (flags.isEmpty() && toAdd.isEmpty() && toRemove.isEmpty()) {
            isSubmitting = false
            (context as? Activity)?.finish()
            return
        }
        submitUpdate(options, flags, toAdd, toRemove)
    }

    private fun submitUpdate(
        options: ScheduleRoomOptions,
        flags: List<ScheduleRoomOptions.ModifyFlag>,
        toAdd: List<String>,
        toRemove: List<String>,
    ) {
        if (flags.isEmpty()) {
            submitAddAttendees(toAdd, toRemove)
            return
        }
        RoomStore.shared().updateScheduledRoom(roomID, options, flags, object : CompletionHandler {
            override fun onSuccess() = submitAddAttendees(toAdd, toRemove)
            override fun onFailure(code: Int, desc: String) = handleSubmitFailure(code)
        })
    }

    private fun submitAddAttendees(toAdd: List<String>, toRemove: List<String>) {
        if (toAdd.isEmpty()) {
            submitRemoveAttendees(toRemove)
            return
        }
        RoomStore.shared().addScheduledAttendees(roomID, toAdd, object : CompletionHandler {
            override fun onSuccess() = submitRemoveAttendees(toRemove)
            override fun onFailure(code: Int, desc: String) = handleSubmitFailure(code)
        })
    }

    private fun submitRemoveAttendees(toRemove: List<String>) {
        if (toRemove.isEmpty()) {
            finishUpdate()
            return
        }
        RoomStore.shared().removeScheduledAttendees(roomID, toRemove, object : CompletionHandler {
            override fun onSuccess() = finishUpdate()
            override fun onFailure(code: Int, desc: String) = handleSubmitFailure(code)
        })
    }

    private fun finishUpdate() {
        if (!isAttachedToWindow) return
        isSubmitting = false
        RoomToast.show(context, context.getString(R.string.roomkit_pre_room_edit_meeting_success))
        (context as? Activity)?.finish()
    }

    private fun handleSubmitFailure(code: Int) {
        if (!isAttachedToWindow) return
        isSubmitting = false
        submitButton.isEnabled = true
        ErrorLocalized.show(context, code)
    }

    private fun buildOptions(roomName: String, password: String): ScheduleRoomOptions = ScheduleRoomOptions(
        roomName = roomName,
        password = password,
        scheduleStartTime = (startTimeMillis / 1000L).toInt(),
        scheduleEndTime = (startTimeMillis / 1000L + durationMinutes * 60L).toInt(),
        reminderSecondsBeforeStart = 300,
        scheduleAttendees = attendees.map { it.userID },
        isAllMicrophoneDisabled = microphoneSwitch.isChecked,
        isAllCameraDisabled = cameraSwitch.isChecked,
    )

    private fun defaultRoomName(): String {
        val displayName = LoginStore.shared.loginState.loginUserInfo.value?.getDisplayName().orEmpty()
        val name = context.getString(R.string.roomkit_schedule_default_topic, displayName)
        return if (name.length > 15) name.substring(0, name.offsetByCodePoints(0, 15)) else name
    }

    private fun localUserID(): String = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()

    private fun localRoomUser(): RoomUser {
        val profile = LoginStore.shared.loginState.loginUserInfo.value
        return RoomUser(
            userID = profile?.userID.orEmpty(),
            userName = profile?.getDisplayName().orEmpty(),
            avatarURL = profile?.avatarURL.orEmpty(),
        )
    }

    private fun isActive(generation: Int): Boolean = isAttachedToWindow && generation == loadGeneration

    private val roomListener = object : RoomListener() {
        override fun onScheduledRoomCancelled(roomInfo: RoomInfo, operator: RoomUser) {
            handleRemovedEvent(roomInfo.roomID)
        }

        override fun onRemovedFromScheduledRoom(roomInfo: RoomInfo, operator: RoomUser) {
            handleRemovedEvent(roomInfo.roomID)
        }
    }

    private fun handleRemovedEvent(eventRoomID: String) {
        if (eventRoomID != roomID || roomID.isEmpty()) return
        mainHandler.post {
            if (!isAttachedToWindow) return@post
            RoomToast.show(context, context.getString(R.string.roomkit_schedule_meeting_cancelled))
            (context as? Activity)?.finish()
        }
    }
}
