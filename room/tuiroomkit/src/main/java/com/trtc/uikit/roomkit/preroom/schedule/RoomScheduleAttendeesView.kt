package com.trtc.uikit.roomkit.preroom.schedule

import android.app.Activity
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.View.GONE
import android.view.View.VISIBLE
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.util.getDisplayName
import com.trtc.uikit.roomkit.preroom.RoomNavigationBar
import io.trtc.tuikit.atomicxcore.api.ListResultCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.GetRoomInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomListener
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.atomicxcore.api.room.RoomUser

class RoomScheduleAttendeesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    private val navigation: RoomNavigationBar
    private val searchInput: EditText
    private val emptyText: TextView
    private val adapter = AttendeeAdapter()
    private var roomID = ""
    private var roomInfo: RoomInfo? = null
    private var attendees: List<RoomUser> = emptyList()
    private var requestGeneration = 0
    private var isLoadingRoomInfo = false

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_schedule_attendees, this, true)
        navigation = findViewById(R.id.navigation)
        searchInput = findViewById(R.id.member_search_input)
        emptyText = findViewById(R.id.member_empty_text)
        val listView: RecyclerView = findViewById(R.id.member_list)
        listView.layoutManager = LinearLayoutManager(context)
        listView.adapter = adapter
        searchInput.doAfterTextChanged { updateMembers() }
    }

    fun init(roomID: String) {
        this.roomID = roomID
        isLoadingRoomInfo = false
        loadRoomInfo()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomStore.shared().addRoomListener(roomListener)
        if (roomInfo == null && roomID.isNotEmpty()) loadRoomInfo()
    }

    override fun onDetachedFromWindow() {
        requestGeneration++
        isLoadingRoomInfo = false
        RoomStore.shared().removeRoomListener(roomListener)
        super.onDetachedFromWindow()
    }

    private fun loadRoomInfo() {
        if (roomID.isEmpty() || isLoadingRoomInfo) return
        isLoadingRoomInfo = true
        val generation = ++requestGeneration
        RoomStore.shared().getRoomInfo(roomID, object : GetRoomInfoCompletionHandler {
            override fun onSuccess(roomInfo: RoomInfo) {
                if (generation == requestGeneration) isLoadingRoomInfo = false
                if (!isActive(generation)) return
                this@RoomScheduleAttendeesView.roomInfo = roomInfo
                attendees = roomInfo.scheduleAttendees
                updateMembers()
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

    private fun updateMembers() {
        val info = roomInfo ?: return
        val query = searchInput.text.toString().trim()
        val allMembers = listOf(info.roomOwner) + attendees.filter { it.userID != info.roomOwner.userID }
        val filtered = allMembers.filter {
            query.isEmpty() || it.getDisplayName().contains(query, ignoreCase = true)
        }
        navigation.title = context.getString(
            R.string.roomkit_schedule_participants_title,
            allMembers.size.toString(),
        )
        adapter.ownerID = info.roomOwner.userID
        adapter.updateData(filtered)
        emptyText.visibility = if (filtered.isEmpty()) VISIBLE else GONE
    }

    private fun isActive(generation: Int): Boolean = isAttachedToWindow && generation == requestGeneration

    private val roomListener = object : RoomListener() {
        override fun onScheduledRoomCancelled(roomInfo: RoomInfo, operator: RoomUser) {
            finishIfCurrent(roomInfo.roomID)
        }

        override fun onRemovedFromScheduledRoom(roomInfo: RoomInfo, operator: RoomUser) {
            finishIfCurrent(roomInfo.roomID)
        }
    }

    private fun finishIfCurrent(eventRoomID: String) {
        if (eventRoomID != roomID) return
        post {
            if (isAttachedToWindow && eventRoomID == roomID) (context as? Activity)?.finish()
        }
    }
}

private class AttendeeAdapter : RecyclerView.Adapter<AttendeeAdapter.AttendeeHolder>() {

    var ownerID = ""
    private val items = mutableListOf<RoomUser>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AttendeeHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.roomkit_schedule_attendee_item, parent, false)
        return AttendeeHolder(view)
    }

    override fun onBindViewHolder(holder: AttendeeHolder, position: Int) {
        holder.bind(items[position], items[position].userID == ownerID)
    }

    override fun getItemCount(): Int = items.size

    fun updateData(data: List<RoomUser>) {
        items.clear()
        items.addAll(data)
        notifyDataSetChanged()
    }

    class AttendeeHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val avatar: RoomAvatar = itemView.findViewById(R.id.item_avatar)
        private val nameText: TextView = itemView.findViewById(R.id.item_name)
        private val hostBadge: TextView = itemView.findViewById(R.id.item_host_badge)

        fun bind(item: RoomUser, isHost: Boolean) {
            avatar.text = item.getDisplayName()
            avatar.url = item.avatarURL
            nameText.text = item.getDisplayName()
            hostBadge.visibility = if (isHost) VISIBLE else GONE
        }
    }
}
