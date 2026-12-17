package com.trtc.uikit.roomkit.inroom.features.userpicker

import android.content.Context
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.avatar.RoomAvatar
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.popup.RoomPopup
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.dp
import com.trtc.uikit.roomkit.base.util.getDisplayName
import com.trtc.uikit.roomkit.core.RoomKitContact
import com.trtc.uikit.roomkit.core.impl.RoomKitManagerImpl
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.contact.ContactInfo
import io.trtc.tuikit.atomicxcore.api.contact.ContactStore
import io.trtc.tuikit.atomicxcore.api.room.RoomUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

class RoomUserPicker(context: Context) {

    interface Listener {
        fun onConfirm(attendees: List<RoomUser>)
    }

    internal var listener: Listener? = null

    private val popup = RoomPopup(context)
    private val root = LayoutInflater.from(context).inflate(R.layout.roomkit_user_picker, null, false)
    private val cancelButton: TextView = root.findViewById(R.id.cancel_button)
    private val backIcon: ImageView = root.findViewById(R.id.back_icon)
    private val titleText: TextView = root.findViewById(R.id.picker_title)
    private val confirmButton: TextView = root.findViewById(R.id.confirm_button)
    private val searchInput: EditText = root.findViewById(R.id.search_input)
    private val selectedSummary: View = root.findViewById(R.id.selected_summary)
    private val selectedDivider: View = root.findViewById(R.id.selected_divider)
    private val selectedCount: TextView = root.findViewById(R.id.selected_count)
    private val selectedFacesScroll: HorizontalScrollView = root.findViewById(R.id.selected_faces_scroll)
    private val selectedFaces: LinearLayout = root.findViewById(R.id.selected_faces)
    private val emptyText: TextView = root.findViewById(R.id.empty_view)
    private val adapter = RoomUserPickerAdapter { handleContactClick(it) }
    private val selected = mutableListOf<RoomUser>()
    private var contacts: List<RoomUser> = emptyList()
    private var subscribeJob: Job? = null
    private var isSelectedPage = false
    private var isOpen = false
    private var facesSize = 0

    init {
        val contactList: RecyclerView = root.findViewById(R.id.contact_list)
        contactList.layoutManager = LinearLayoutManager(context)
        contactList.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
                if (parent.getChildAdapterPosition(view) > 0) outRect.top = parent.context.dp(2)
            }
        })
        contactList.adapter = adapter
        selectedFacesScroll.isHorizontalFadingEdgeEnabled = true
        selectedFacesScroll.setFadingEdgeLength(root.context.dp(10))
        popup.setContentView(root, RoomPopup.ContentHeight.FILL)
        popup.onDismiss = { cleanup() }
        RoomTheme.bind(root, ::applyTheme)
        cancelButton.setOnClickListener { handleCancel() }
        confirmButton.setOnClickListener { confirm() }
        selectedSummary.setOnClickListener {
            isSelectedPage = true
            updateViews()
        }
        bindSelectedFacesTouch()
        searchInput.doAfterTextChanged { updateList() }
    }

    fun show(attendees: List<RoomUser>) {
        if (isOpen) return
        isOpen = true
        selected.clear()
        selected.addAll(attendees)
        isSelectedPage = false
        facesSize = 0
        searchInput.text.clear()
        val providedContacts = RoomKitManagerImpl.instance?.contactList?.value
        if (providedContacts == null) {
            observeFriendContacts()
        } else {
            contacts = providedContacts.map { it.toRoomUser() }
        }
        updateViews()
        popup.show()
    }

    private fun observeFriendContacts() {
        contacts = ContactStore.shared.state.friendList.value.map { it.toRoomUser() }
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            ContactStore.shared.state.friendList.collect { updateContacts(it) }
        }
        ContactStore.shared.loadFriends(object : CompletionHandler {
            override fun onSuccess() = Unit

            override fun onFailure(code: Int, desc: String) {
                if (isOpen) ErrorLocalized.show(root.context, code)
            }
        })
    }

    fun dismiss() {
        if (!isOpen) return
        cleanup()
        popup.dismiss()
    }

    private fun bindSelectedFacesTouch() {
        val touchSlop = ViewConfiguration.get(root.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var isTap = false
        selectedFacesScroll.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    isTap = true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) isTap = false
                }
                MotionEvent.ACTION_UP -> {
                    if (isTap && abs(event.x - downX) <= touchSlop && abs(event.y - downY) <= touchSlop) {
                        selectedSummary.performClick()
                    }
                }
                MotionEvent.ACTION_CANCEL -> isTap = false
            }
            false
        }
    }

    private fun updateContacts(contactList: List<ContactInfo>) {
        contacts = contactList.map { it.toRoomUser() }
        updateList()
    }

    private fun handleCancel() {
        if (isSelectedPage) {
            isSelectedPage = false
            updateViews()
        } else {
            dismiss()
        }
    }

    private fun confirm() {
        if (isSelectedPage) {
            isSelectedPage = false
            updateViews()
            return
        }
        listener?.onConfirm(selected.toList())
        dismiss()
    }

    private fun handleContactClick(user: RoomUser) {
        val index = selected.indexOfFirst { it.userID == user.userID }
        if (index >= 0) {
            selected.removeAt(index)
        } else if (!isSelectedPage) {
            selected.add(user)
        }
        if (isSelectedPage && selected.isEmpty()) isSelectedPage = false
        updateViews()
    }

    private fun updateViews() {
        backIcon.visibility = if (isSelectedPage) View.VISIBLE else View.GONE
        cancelButton.setPadding(
            root.context.dp(if (isSelectedPage) 34 else 16),
            0,
            root.context.dp(16),
            0,
        )
        cancelButton.text = root.context.getString(
            if (isSelectedPage) R.string.roomkit_common_back else R.string.roomkit_common_cancel,
        )
        titleText.text = if (isSelectedPage) {
            root.context.getString(R.string.roomkit_user_picker_selected_count, selected.size.toString())
        } else {
            root.context.getString(R.string.roomkit_user_picker_pick_contacts)
        }
        confirmButton.visibility = if (isSelectedPage) View.GONE else View.VISIBLE
        confirmButton.text = if (selected.isEmpty()) {
            root.context.getString(R.string.roomkit_common_confirm)
        } else {
            root.context.getString(R.string.roomkit_user_picker_confirm_with_count, selected.size.toString())
        }
        searchInput.visibility = if (isSelectedPage) View.GONE else View.VISIBLE
        updateSelectedSummary()
        updateList()
    }

    private fun updateSelectedSummary() {
        val isVisible = selected.isNotEmpty() && !isSelectedPage
        selectedSummary.visibility = if (isVisible) View.VISIBLE else View.GONE
        selectedDivider.visibility = if (isVisible) View.VISIBLE else View.GONE
        selectedCount.text = root.context.getString(R.string.roomkit_user_picker_selected_count, selected.size.toString())
        selectedFaces.removeAllViews()
        selected.forEachIndexed { index, user ->
            val avatar = RoomAvatar(root.context).apply {
                text = user.getDisplayName()
                url = user.avatarURL
            }
            val params = LinearLayout.LayoutParams(root.context.dp(28), root.context.dp(28)).apply {
                if (index > 0) marginStart = root.context.dp(6)
            }
            selectedFaces.addView(avatar, params)
        }
        if (selected.size > facesSize) {
            selectedFacesScroll.post { selectedFacesScroll.fullScroll(View.FOCUS_RIGHT) }
        }
        facesSize = selected.size
    }

    private fun updateList() {
        val query = searchInput.text.toString().trim()
        val data = if (isSelectedPage) {
            selected.toList()
        } else {
            contacts.filter { query.isEmpty() || it.getDisplayName().contains(query, ignoreCase = true) }
        }
        adapter.isRemoveMode = isSelectedPage
        adapter.selectedIDs = selected.map { it.userID }.toSet()
        adapter.updateData(data)
        emptyText.visibility = if (data.isEmpty()) View.VISIBLE else View.GONE
        emptyText.setText(if (query.isEmpty()) R.string.roomkit_user_picker_no_contacts else R.string.roomkit_user_picker_search_empty)
    }

    private fun applyTheme() {
        val context = root.context
        root.setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_surface))
        cancelButton.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        titleText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        confirmButton.setTextColor(ContextCompat.getColor(context, R.color.roomkit_accent))
        backIcon.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_back_small))
        searchInput.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_user_picker_search)
        searchInput.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        searchInput.setHintTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
        searchInput.setCompoundDrawablesRelativeWithIntrinsicBounds(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_search), null, null, null,
        )
        selectedCount.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        root.findViewById<ImageView>(R.id.selected_arrow).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_chevron_right_tertiary),
        )
        selectedDivider.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_divider_line)
        emptyText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_tertiary))
        adapter.notifyDataSetChanged()
        for (index in 0 until selectedFaces.childCount) selectedFaces.getChildAt(index).invalidate()
    }

    private fun cleanup() {
        isOpen = false
        subscribeJob?.cancel()
        subscribeJob = null
    }

    private fun ContactInfo.toRoomUser(): RoomUser = RoomUser(
        userID = userID,
        userName = friendRemark.orEmpty().ifBlank { nickname.orEmpty() }.ifBlank { userID },
        avatarURL = avatarURL.orEmpty(),
    )

    private fun RoomKitContact.toRoomUser(): RoomUser = RoomUser(
        userID = userID,
        userName = userName.orEmpty().ifBlank { userID },
        avatarURL = avatarUrl.orEmpty(),
    )
}

private class RoomUserPickerAdapter(
    private val onContactClick: (RoomUser) -> Unit,
) : RecyclerView.Adapter<RoomUserPickerAdapter.RoomUserPickerHolder>() {

    var isRemoveMode = false
    var selectedIDs: Set<String> = emptySet()
    private val items = mutableListOf<RoomUser>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RoomUserPickerHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.roomkit_user_picker_item, parent, false)
        return RoomUserPickerHolder(view)
    }

    override fun onBindViewHolder(holder: RoomUserPickerHolder, position: Int) {
        holder.bind(items[position], position == 0)
    }

    override fun getItemCount(): Int = items.size

    fun updateData(data: List<RoomUser>) {
        items.clear()
        items.addAll(data)
        notifyDataSetChanged()
    }

    inner class RoomUserPickerHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val avatar: RoomAvatar = itemView.findViewById(R.id.item_avatar)
        private val nameText: TextView = itemView.findViewById(R.id.item_name)
        private val checkIcon: ImageView = itemView.findViewById(R.id.item_check)
        private val removeButton: TextView = itemView.findViewById(R.id.item_remove)

        fun bind(item: RoomUser, isFirst: Boolean) {
            val context = itemView.context
            avatar.text = item.getDisplayName()
            avatar.url = item.avatarURL
            avatar.invalidate()
            nameText.text = item.getDisplayName()
            nameText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
            val isSelected = selectedIDs.contains(item.userID)
            checkIcon.visibility = if (isRemoveMode) View.GONE else View.VISIBLE
            checkIcon.isSelected = isSelected
            checkIcon.imageAlpha = if (isSelected) 255 else 0
            checkIcon.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_user_picker_check)
            checkIcon.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_check_on_accent))
            removeButton.visibility = if (isRemoveMode) View.VISIBLE else View.GONE
            removeButton.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_user_picker_remove)
            removeButton.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
            (itemView.layoutParams as ViewGroup.MarginLayoutParams).topMargin = if (isFirst) 0 else context.dp(2)
            itemView.setOnClickListener { onContactClick(item) }
        }
    }
}
