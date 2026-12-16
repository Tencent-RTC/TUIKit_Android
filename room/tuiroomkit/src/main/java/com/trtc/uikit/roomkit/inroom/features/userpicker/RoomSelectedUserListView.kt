package com.trtc.uikit.roomkit.inroom.features.userpicker

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.View.GONE
import android.view.View.VISIBLE
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.popup.RoomPopup
import com.trtc.uikit.roomkit.base.theme.RoomNavigationBar
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.getDisplayName
import io.trtc.tuikit.atomicxcore.api.room.RoomUser

class RoomSelectedUserListView(
    context: Context,
    private val members: List<RoomUser>,
    hostID: String,
) : LinearLayout(context) {

    private val popup = RoomPopup(context)
    private val navigation: RoomNavigationBar
    private val searchInput: EditText
    private val memberList: RecyclerView
    private val memberListScroll: View
    private val emptyText: TextView
    private val adapter = RoomSelectedUserListAdapter(hostID)

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_selected_user_list, this, true)
        navigation = findViewById(R.id.navigation)
        searchInput = findViewById(R.id.member_search_input)
        emptyText = findViewById(R.id.member_empty_text)
        memberListScroll = findViewById(R.id.member_list_scroll)
        memberList = findViewById(R.id.member_list)
        memberList.layoutManager = LinearLayoutManager(context)
        memberList.isNestedScrollingEnabled = false
        memberList.adapter = adapter
        searchInput.doAfterTextChanged { updateMembers() }
        navigation.onBack = { dismiss() }
        popup.showsHandleBar = false
        popup.heightFraction = 1f
        popup.closeOnMask = false
        popup.dragDismiss = false
        popup.panelBorderWidth = 0
        popup.panelBackgroundColor = ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas)
        popup.setContentView(this, RoomPopup.ContentHeight.FILL)
        RoomTheme.bind(this, ::applyTheme)
        updateMembers()
    }

    fun show() {
        popup.show()
    }

    fun dismiss() {
        popup.dismiss()
    }

    private fun applyTheme() {
        getChildAt(0).setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas))
        popup.panelBackgroundColor = ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas)
        searchInput.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_selected_user_list_search)
        searchInput.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        searchInput.setHintTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
        searchInput.setCompoundDrawablesRelativeWithIntrinsicBounds(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_search), null, null, null,
        )
        memberList.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_button_secondary)
        emptyText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
        adapter.notifyDataSetChanged()
    }

    private fun updateMembers() {
        val query = searchInput.text.toString().trim()
        val filteredMembers = members.filter {
            query.isEmpty() || it.getDisplayName().contains(query, ignoreCase = true)
        }
        navigation.title = context.getString(
            R.string.roomkit_selected_user_list_title,
            members.size.toString(),
        )
        adapter.updateData(filteredMembers)
        memberListScroll.visibility = if (filteredMembers.isEmpty()) GONE else VISIBLE
        emptyText.visibility = if (filteredMembers.isEmpty()) VISIBLE else GONE
    }
}

private class RoomSelectedUserListAdapter(private val ownerID: String) :
    RecyclerView.Adapter<RoomSelectedUserListAdapter.RoomSelectedUserListHolder>() {

    private val items = mutableListOf<RoomUser>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RoomSelectedUserListHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.roomkit_selected_user_list_item, parent, false)
        return RoomSelectedUserListHolder(view)
    }

    override fun onBindViewHolder(holder: RoomSelectedUserListHolder, position: Int) {
        holder.bind(items[position], items[position].userID == ownerID)
    }

    override fun getItemCount(): Int = items.size

    fun updateData(data: List<RoomUser>) {
        items.clear()
        items.addAll(data)
        notifyDataSetChanged()
    }

    class RoomSelectedUserListHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val avatar: RoomAvatar = itemView.findViewById(R.id.item_avatar)
        private val nameText: TextView = itemView.findViewById(R.id.item_name)
        private val hostBadge: TextView = itemView.findViewById(R.id.item_host_badge)

        fun bind(item: RoomUser, isHost: Boolean) {
            val context = itemView.context
            avatar.text = item.getDisplayName()
            avatar.url = item.avatarURL
            avatar.invalidate()
            nameText.text = item.getDisplayName()
            nameText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
            hostBadge.visibility = if (isHost) VISIBLE else GONE
            hostBadge.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_tag_host)
            hostBadge.setTextColor(ContextCompat.getColor(context, R.color.roomkit_accent))
        }
    }
}
