package com.trtc.uikit.roomkit.preroom.schedule

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.View.GONE
import android.view.View.VISIBLE
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.inroom.views.MeetingActivity
import io.trtc.tuikit.atomicxcore.api.ListResultCompletionHandler
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomStatus
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.TimeZone

class RoomScheduleListView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val listView: RecyclerView
    private val loadingView: View
    private val emptyView: View
    private val emptyText: TextView
    private val emptyArt: ImageView
    private val adapter = RoomScheduleListAdapter(::openDetail, ::enterRoom)
    private var subscribeJob: Job? = null
    private var rooms: List<RoomInfo> = emptyList()
    private var isLoggedIn = LoginStore.shared.loginState.loginUserInfo.value != null
    private var isLoading = false
    private var hasLoaded = false
    private var requestGeneration = 0

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_schedule_list, this, true)
        listView = findViewById(R.id.schedule_list)
        loadingView = findViewById(R.id.loading_view)
        emptyView = findViewById(R.id.empty_view)
        emptyText = findViewById(R.id.empty_text)
        emptyArt = findViewById(R.id.empty_art)
        listView.layoutManager = LinearLayoutManager(context)
        listView.adapter = adapter
        updateVisibility()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        subscribe()
        refresh()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && isAttachedToWindow) refresh()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) applyTheme()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val available = w - emptyView.paddingLeft - emptyView.paddingRight
        val width = minOf(EMPTY_ART_MAX_DP * resources.displayMetrics.density, available * EMPTY_ART_WIDTH_FRACTION).toInt()
        if (emptyArt.layoutParams.width == width) return
        emptyArt.layoutParams = emptyArt.layoutParams.apply { this.width = width }
        emptyArt.requestLayout()
    }

    override fun onDetachedFromWindow() {
        requestGeneration++
        subscribeJob?.cancel()
        subscribeJob = null
        isLoading = false
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyTheme()
    }

    private fun applyTheme() {
        findViewById<TextView>(R.id.loading_text).setTextColor(
            ContextCompat.getColor(context, R.color.roomkit_fg_secondary),
        )
        findViewById<android.widget.ProgressBar>(R.id.loading_progress).indeterminateTintList =
            ContextCompat.getColorStateList(context, R.color.roomkit_accent)
        emptyText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        emptyArt.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_illustration_agenda_empty))
        adapter.notifyDataSetChanged()
    }

    private fun subscribe() {
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            launch {
                LoginStore.shared.loginState.loginUserInfo.collect {
                    val wasLoggedIn = isLoggedIn
                    isLoggedIn = it != null
                    if (wasLoggedIn && !isLoggedIn) {
                        requestGeneration++
                        isLoading = false
                        hasLoaded = false
                        rooms = emptyList()
                        adapter.updateData(emptyList())
                    }
                    if (!wasLoggedIn && isLoggedIn) refresh()
                    updateVisibility()
                }
            }
            launch {
                RoomStore.shared().state.scheduledRoomList.collect { updateRooms(it) }
            }
        }
    }

    private fun refresh() {
        if (isLoading || !isLoggedIn) {
            updateVisibility()
            return
        }
        isLoading = true
        hasLoaded = false
        updateVisibility()
        val generation = ++requestGeneration
        val cursors = mutableSetOf<String>()
        fun loadPage(cursor: String?) {
            RoomStore.shared().getScheduledRoomList(cursor, object : ListResultCompletionHandler<RoomInfo> {
                override fun onSuccess(result: List<RoomInfo>, cursor: String) {
                    if (generation != requestGeneration || !isAttachedToWindow) return
                    if (cursor.isNotEmpty() && cursors.add(cursor)) {
                        loadPage(cursor)
                    } else {
                        isLoading = false
                        hasLoaded = true
                        updateVisibility()
                    }
                }

                override fun onFailure(code: Int, desc: String) {
                    if (generation != requestGeneration || !isAttachedToWindow) return
                    isLoading = false
                    hasLoaded = true
                    updateVisibility()
                    ErrorLocalized.show(context, code)
                }
            })
        }
        loadPage(null)
    }

    private fun updateRooms(roomList: List<RoomInfo>) {
        val nowSeconds = System.currentTimeMillis() / 1000L
        rooms = roomList.filter {
            it.roomStatus == RoomStatus.RUNNING || it.scheduledEndTime.toLong() > nowSeconds
        }.sortedBy { it.scheduledStartTime }
        if (rooms.isNotEmpty()) hasLoaded = true
        adapter.updateData(buildRows(rooms))
        updateVisibility()
    }

    private fun updateVisibility() {
        val showLoading = isLoggedIn && (isLoading || !hasLoaded) && rooms.isEmpty()
        val showList = isLoggedIn && rooms.isNotEmpty()
        loadingView.visibility = if (showLoading) VISIBLE else GONE
        listView.visibility = if (showList) VISIBLE else GONE
        emptyView.visibility = if (!showLoading && !showList) VISIBLE else GONE
        emptyText.setText(if (isLoggedIn) R.string.roomkit_calendar_empty_recent else R.string.roomkit_calendar_login_to_view)
    }

    private fun buildRows(roomList: List<RoomInfo>): List<Row> {
        val rows = mutableListOf<Row>()
        var date = ""
        roomList.forEach { room ->
            val roomDate = RoomScheduleUtil.dateValue(room.scheduledStartTime * 1000L, TimeZone.getDefault())
            if (roomDate != date) {
                date = roomDate
                rows.add(Row.DateHeader(room.scheduledStartTime * 1000L, rows.isNotEmpty()))
            }
            rows.add(Row.Meeting(room))
        }
        return rows
    }

    private fun openDetail(roomInfo: RoomInfo) {
        val intent = Intent(context, RoomScheduleDetailActivity::class.java).apply {
            putExtra(RoomScheduleDetailActivity.EXTRA_ROOM_ID, roomInfo.roomID)
        }
        context.startActivity(intent)
    }

    private fun enterRoom(roomInfo: RoomInfo) {
        val intent = Intent(context, MeetingActivity::class.java).apply {
            putExtra(MeetingActivity.EXTRA_ROOM_ID, roomInfo.roomID)
            putExtra(MeetingActivity.EXTRA_ROOM_NAME, roomInfo.roomName)
            putExtra(MeetingActivity.EXTRA_IS_CREATE, false)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_MICROPHONE, true)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_CAMERA, false)
            putExtra(MeetingActivity.EXTRA_AUTO_ENABLE_SPEAKER, true)
        }
        context.startActivity(intent)
    }
}

private sealed interface Row {
    data class DateHeader(val timestampMillis: Long, val showDivider: Boolean) : Row
    data class Meeting(val roomInfo: RoomInfo) : Row
}

private const val EMPTY_ART_MAX_DP = 232f
private const val EMPTY_ART_WIDTH_FRACTION = 0.78f

private class RoomScheduleListAdapter(
    private val onDetail: (RoomInfo) -> Unit,
    private val onJoin: (RoomInfo) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val rows = mutableListOf<Row>()

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is Row.DateHeader -> DATE_HEADER
        is Row.Meeting -> MEETING
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val layout = if (viewType == DATE_HEADER) {
            R.layout.roomkit_schedule_date_item
        } else {
            R.layout.roomkit_schedule_room_item
        }
        val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        return if (viewType == DATE_HEADER) DateHolder(view) else MeetingHolder(view)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.DateHeader -> (holder as DateHolder).bind(row)
            is Row.Meeting -> (holder as MeetingHolder).bind(row.roomInfo)
        }
    }

    override fun getItemCount(): Int = rows.size

    fun updateData(data: List<Row>) {
        rows.clear()
        rows.addAll(data)
        notifyDataSetChanged()
    }

    private class DateHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val divider: View = itemView.findViewById(R.id.item_group_divider)
        private val dateText: TextView = itemView.findViewById(R.id.item_date_text)

        fun bind(row: Row.DateHeader) {
            divider.visibility = if (row.showDivider) VISIBLE else GONE
            divider.background = AppCompatResources.getDrawable(itemView.context, R.drawable.roomkit_bg_divider_line)
            dateText.text = RoomScheduleUtil.formatDateGroup(itemView.context, row.timestampMillis)
            dateText.setTextColor(ContextCompat.getColor(itemView.context, R.color.roomkit_fg_tertiary))
        }
    }

    private inner class MeetingHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val startTime: TextView = itemView.findViewById(R.id.item_start_time)
        private val status: TextView = itemView.findViewById(R.id.item_status)
        private val roomName: TextView = itemView.findViewById(R.id.item_room_name)
        private val hostBadge: TextView = itemView.findViewById(R.id.item_host_badge)
        private val hostSeparator: View = itemView.findViewById(R.id.item_host_separator)
        private val roomSeparator: View = itemView.findViewById(R.id.item_room_separator)
        private val timeRange: TextView = itemView.findViewById(R.id.item_time_range)
        private val roomIDText: TextView = itemView.findViewById(R.id.item_room_id)
        private val enterButton: TextView = itemView.findViewById(R.id.item_enter_button)

        fun bind(roomInfo: RoomInfo) {
            val context = itemView.context
            val isRunning = roomInfo.roomStatus == RoomStatus.RUNNING
            val isOwner = roomInfo.roomOwner.userID == LoginStore.shared.loginState.loginUserInfo.value?.userID
            val start = RoomScheduleUtil.formatTime(context, roomInfo.scheduledStartTime * 1000L)
            val end = RoomScheduleUtil.formatTime(context, roomInfo.scheduledEndTime * 1000L)
            startTime.text = start
            status.setText(if (isRunning) R.string.roomkit_calendar_status_live else R.string.roomkit_calendar_status_soon)
            roomName.text = roomInfo.roomName
            hostBadge.visibility = if (isOwner) VISIBLE else GONE
            hostSeparator.visibility = if (isOwner) VISIBLE else GONE
            timeRange.text = "$start–$end"
            roomIDText.text = roomInfo.roomID
            updateRunningStyle(isRunning)
            itemView.setOnClickListener { onDetail(roomInfo) }
            enterButton.setOnClickListener { onJoin(roomInfo) }
        }

        private fun updateRunningStyle(isRunning: Boolean) {
            val context = itemView.context
            val color = ContextCompat.getColor(
                context,
                if (isRunning) R.color.roomkit_accent else R.color.roomkit_fg_tertiary,
            )
            startTime.setTextColor(ContextCompat.getColor(
                context,
                if (isRunning) R.color.roomkit_accent else R.color.roomkit_fg_primary,
            ))
            status.setTextColor(color)
            roomName.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
            hostBadge.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tag_host)
            hostBadge.setTextColor(ContextCompat.getColor(context, R.color.roomkit_accent))
            hostSeparator.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_schedule_meta_dot)
            roomSeparator.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_schedule_meta_dot)
            timeRange.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
            roomIDText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
            val weightTypeface = if (isRunning) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-medium", Typeface.NORMAL)
            status.typeface = weightTypeface
            enterButton.typeface = weightTypeface
            enterButton.setTextColor(ContextCompat.getColor(
                context,
                if (isRunning) R.color.roomkit_accent else R.color.roomkit_fg_secondary,
            ))
            enterButton.background = AppCompatResources.getDrawable(
                context,
                if (isRunning) R.drawable.roomkit_bg_schedule_enter_live else R.drawable.roomkit_bg_schedule_enter,
            )
        }
    }

    private companion object {
        const val DATE_HEADER = 0
        const val MEETING = 1
    }
}
