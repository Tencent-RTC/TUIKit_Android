package io.trtc.tuikit.chat.uikit.components.room

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.widget.ImageView
import com.tencent.imsdk.v2.V2TIMFriendInfo
import com.tencent.imsdk.v2.V2TIMGroupMemberInfoResult
import com.tencent.imsdk.v2.V2TIMManager
import com.tencent.imsdk.v2.V2TIMValueCallback
import io.trtc.tuikit.atomicxcore.api.conversation.ConversationListStore
import io.trtc.tuikit.chat.uikit.R
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import io.trtc.tuikit.atomicxcore.api.login.LoginStatus
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatFont
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import io.trtc.tuikit.chat.uikit.components.userpicker.adapter.SelectionCheckBoxView
import io.trtc.tuikit.chat.uikit.components.userpicker.model.UserPickerData
import io.trtc.tuikit.chat.uikit.components.userpicker.ui.UserPickerView
import io.trtc.tuikit.chat.uikit.components.widgets.Avatar
import io.trtc.tuikit.chat.uikit.components.widgets.SearchBar
import io.trtc.tuikit.chat.uikit.components.widgets.SearchBarConfig
import io.trtc.tuikit.chat.uikit.components.widgets.azorderedlist.pinyinhelper.Pinyin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.text.Collator
import java.text.Normalizer

public class ChatMeetingInviteActivity : AppCompatActivity() {
    public companion object {
        public const val EXTRA_MESSAGE: String = "demo_meeting_message"
        private const val INVITATION_LIMIT = 20
        private const val RECENT_LIMIT = 5
        private const val NAV_HEIGHT = ChatMetrics.NAV_BAR_HEIGHT
        private const val TAB_HEIGHT = 48
        private const val BAR_HEIGHT = 56
        private const val HEADER_HEIGHT = 40
        private const val CHECK_SIZE = ChatMetrics.LIST_ICON_SIZE
        private const val AVATAR_SIZE = ChatMetrics.CONTACT_AVATAR
        private const val INSET = ChatMetrics.SCREEN_PADDING_H
        private const val GAP = ChatMetrics.CHAT_BUBBLE_PADDING_H
        private const val SMALL_GAP = ChatMetrics.GROUP_GAP
        private const val INDICATOR_HEIGHT = 2

        private const val EXTRA_ROOM_ID = "demo_meeting_invite_room"
        private const val EXTRA_MEETING_ID = "demo_meeting_invite_meeting"
        private const val EXTRA_GENERATION = "demo_meeting_invite_generation"

        public fun intent(context: Context, message: ChatMeetingMessage): Intent =
            Intent(context, ChatMeetingInviteActivity::class.java).apply {
                if (message.conversationID.isEmpty()) {
                    putExtra(EXTRA_ROOM_ID, message.roomID)
                    putExtra(EXTRA_MEETING_ID, message.meetingID)
                    putExtra(EXTRA_GENERATION, ChatMeetingCoordinator.accountGeneration)
                } else {
                    putExtra(EXTRA_MESSAGE, message.encoded())
                }
            }

        public fun start(activity: android.app.Activity, message: ChatMeetingMessage) {
            activity.startActivity(intent(activity, message))
        }
    }

    private enum class Source { GROUP, CONTACTS }

    private lateinit var message: ChatMeetingMessage
    private var generation = 0L
    private var ownID = ""
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val themeStore by lazy { ChatThemeStore.shared(this) }
    private val colors get() = themeStore.themeState.value.colors
    private val fonts get() = themeStore.themeState.value.fonts
    private val checkboxColors get() = colors.copy(
        checkboxColorSelected = colors.textColorLink,
        buttonColorPrimaryDisabled = colors.textColorLinkDisabled,
        textColorDisable = colors.scrollbarColorDefault
    )
    private val members = linkedMapOf<String, ChatMeetingPerson>()
    private val contacts = linkedMapOf<String, ChatMeetingPerson>()
    private val selected = linkedMapOf<String, ChatMeetingPerson>()
    private var excluded = emptySet<String>()
    private var recentIDs = emptyList<String>()
    private var source = Source.GROUP
    private var nextSequence = 0L
    private val visitedSequences = mutableSetOf<Long>()
    private var hasMore = true
    private var loadingMembers = false
    private var loadingContacts = false
    private var contactsLoaded = false
    private var sending = false
    private var visiblePeople = emptyList<ChatMeetingPerson>()
    private lateinit var root: LinearLayout
    private lateinit var navigation: LinearLayout
    private lateinit var closeButton: ImageButton
    private lateinit var searchButton: ImageButton
    private lateinit var groupTab: TextView
    private lateinit var contactsTab: TextView
    private lateinit var groupIndicator: View
    private lateinit var contactsIndicator: View
    private lateinit var search: SearchBar
    private lateinit var selectAllRow: LinearLayout
    private lateinit var selectAllCheck: SelectionCheckBoxView
    private lateinit var selectAllLabel: TextView
    private lateinit var status: TextView
    private lateinit var empty: TextView
    private lateinit var peoplePicker: UserPickerView
    private lateinit var loadMore: TextView
    private lateinit var bottom: LinearLayout
    private lateinit var selectedAvatars: LinearLayout
    private lateinit var confirmButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (LoginStore.shared.loginState.loginStatus.value != LoginStatus.LOGINED) { finish(); return }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        generation = savedInstanceState?.getLong("generation") ?: ChatMeetingCoordinator.accountGeneration
        val decoded = if (intent.hasExtra(EXTRA_MESSAGE)) {
            ChatMeetingMessage.decode(intent.getStringExtra(EXTRA_MESSAGE))
        } else {
            ChatMeetingCoordinator.sessionMessage?.takeIf {
                it.conversationID.isEmpty() && it.meetingID == intent.getStringExtra(EXTRA_MEETING_ID) &&
                    it.roomID == intent.getStringExtra(EXTRA_ROOM_ID) && intent.getLongExtra(EXTRA_GENERATION, -1L) == generation
            }
        }
        if (decoded == null || decoded.businessID != ChatMeetingMessage.INVITATION_ID) { finish(); return }
        message = decoded
        source = if (message.hasGroupContext) Source.GROUP else Source.CONTACTS
        ownID = V2TIMManager.getInstance().loginUser.orEmpty()
        val savedOwnID = savedInstanceState?.getString("ownID", ownID) ?: ownID
        if (ownID.isEmpty() || ownID != savedOwnID || !isCurrent()) { finish(); return }
        val ids = savedInstanceState?.getStringArrayList("selectedIDs").orEmpty()
        val names = savedInstanceState?.getStringArrayList("selectedNames").orEmpty()
        val avatars = savedInstanceState?.getStringArrayList("selectedAvatars").orEmpty()
        ids.take(INVITATION_LIMIT).forEachIndexed { index, id ->
            selected[id] = ChatMeetingPerson(id, names.getOrNull(index).orEmpty(), avatars.getOrNull(index).orEmpty())
        }
        setupPage()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (!sending) finish() }
        })
        scope.launch { ChatMeetingCoordinator.changes.collect { refreshMeeting() } }
        scope.launch { themeStore.themeState.collect { rebuild() } }
        scope.launch {
            ConversationListStore.create().state.conversationList.collect { conversations ->
                recentIDs = conversations.filter { it.conversationID.startsWith("c2c_") && it.lastMessage != null }
                    .sortedByDescending { it.lastMessage?.timestamp ?: 0L }
                    .map { it.conversationID.removePrefix("c2c_") }.distinct()
                rebuild()
            }
        }
        refreshMeeting()
        load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::message.isInitialized) return
        outState.putLong("generation", generation)
        outState.putString("ownID", ownID)
        outState.putStringArrayList("selectedIDs", ArrayList(selected.keys))
        outState.putStringArrayList("selectedNames", ArrayList(selected.values.map { it.name }))
        outState.putStringArrayList("selectedAvatars", ArrayList(selected.values.map { it.avatar }))
    }

    override fun onStart() {
        super.onStart()
        updateSystemBarAppearance()
    }

    private fun updateSystemBarAppearance() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        window.setBackgroundDrawable(ColorDrawable(colors.bgColorDefault))
        controller.isAppearanceLightStatusBars = ColorUtils.calculateLuminance(colors.bgColorTopBar) > 0.5
        controller.isAppearanceLightNavigationBars = ColorUtils.calculateLuminance(colors.bgColorDefault) > 0.5
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
    }

    override fun onDestroy() {
        scope.cancel()
        if (::search.isInitialized) search.hideKeyboard()
        super.onDestroy()
    }

    private fun isCurrent(): Boolean {
        val current = ChatMeetingCoordinator.sessionMessage ?: return false
        return !isFinishing && !isDestroyed && ownID == V2TIMManager.getInstance().loginUser
            && ChatMeetingCoordinator.accountGeneration == generation
            && current.meetingID == message.meetingID && current.roomID == message.roomID
            && current.conversationID == message.conversationID && current.creatorID == message.creatorID
            && ChatMeetingCoordinator.snapshot(message).status != ChatMeetingStatus.ENDED
    }

    private fun refreshMeeting() {
        if (!isCurrent()) { finish(); return }
        excluded = ChatMeetingCoordinator.getExcluded(message) + ownID
        if (!sending) selected.keys.removeAll(excluded)
        rebuild()
    }

    private fun setupPage() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        setContentView(root)
        setupNavigation()
        setupHeader()
        setupList()
        setupBottom()
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val system = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val bottomInset = if (keyboardVisible) 0 else system.bottom
            view.setPadding(system.left, 0, system.right, if (keyboardVisible) keyboard.bottom else 0)
            navigation.setPadding(0, system.top, 0, 0)
            val navigationHeight = dp(NAV_HEIGHT) + system.top
            if (navigation.layoutParams.height != navigationHeight) {
                navigation.layoutParams = navigation.layoutParams.apply { height = navigationHeight }
            }
            bottom.setPaddingRelative(dp(GAP), 0, dp(GAP), bottomInset)
            val bottomHeight = dp(BAR_HEIGHT) + bottomInset
            if (bottom.layoutParams.height != bottomHeight) {
                bottom.layoutParams = bottom.layoutParams.apply { height = bottomHeight }
            }
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun setupNavigation() {
        navigation = horizontal()
        closeButton = iconButton(R.drawable.demo_meeting_close, R.string.demo_meeting_cancel)
        searchButton = iconButton(R.drawable.demo_meeting_search, R.string.demo_meeting_search_participants)
        navigation.addView(closeButton, LinearLayout.LayoutParams(dp(NAV_HEIGHT), dp(NAV_HEIGHT)))
        val title = label(getString(R.string.demo_meeting_select_participants), fonts.medium18).apply {
            gravity = Gravity.CENTER
        }
        navigation.addView(title, LinearLayout.LayoutParams(0, dp(NAV_HEIGHT), 1f))
        navigation.addView(searchButton, LinearLayout.LayoutParams(dp(NAV_HEIGHT), dp(NAV_HEIGHT)))
        root.addView(navigation, LinearLayout.LayoutParams(-1, dp(NAV_HEIGHT)))
        closeButton.setOnClickListener { if (!sending) finish() }
        searchButton.setOnClickListener { toggleSearch() }
    }

    private fun setupHeader() {
        if (message.hasGroupContext) setupSourceTabs()
        search = SearchBar(this).configure(SearchBarConfig(hint = getString(R.string.demo_meeting_search_loaded),
            paddingHorizontalDp = INSET, paddingVerticalDp = SMALL_GAP, onSurface = true)).apply {
            visibility = View.GONE
            onQueryChanged = { if (!sending) rebuild() }
        }
        root.addView(search)
        selectAllRow = horizontal().apply { setPaddingRelative(dp(INSET), 0, dp(INSET), 0) }
        selectAllCheck = SelectionCheckBoxView(this)
        selectAllRow.addView(selectAllCheck, LinearLayout.LayoutParams(dp(CHECK_SIZE), dp(CHECK_SIZE)))
        selectAllLabel = label("", fonts.regular18)
        selectAllRow.addView(selectAllLabel, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(INSET) })
        selectAllRow.setOnClickListener { toggleAll() }
        root.addView(selectAllRow, LinearLayout.LayoutParams(-1, dp(BAR_HEIGHT)))
        status = label("", fonts.caption).apply {
            gravity = Gravity.CENTER
            setPadding(dp(INSET), dp(SMALL_GAP), dp(INSET), dp(SMALL_GAP))
        }
        root.addView(status)
    }

    private fun setupSourceTabs() {
        val tabs = horizontal()
        val group = tab(R.string.demo_meeting_group_people) { changeSource(Source.GROUP) }
        val contact = tab(R.string.demo_meeting_other_contacts) { changeSource(Source.CONTACTS) }
        groupTab = group.first
        groupIndicator = group.second
        contactsTab = contact.first
        contactsIndicator = contact.second
        tabs.addView(group.first.parent as View, LinearLayout.LayoutParams(0, dp(TAB_HEIGHT), 1f))
        tabs.addView(View(this).apply { setBackgroundColor(colors.strokeColorPrimary) },
            LinearLayout.LayoutParams(1, dp(CHECK_SIZE)))
        tabs.addView(contact.first.parent as View, LinearLayout.LayoutParams(0, dp(TAB_HEIGHT), 1f))
        root.addView(tabs)
        root.addView(divider())
    }

    private fun setupList() {
        val container = FrameLayout(this)
        peoplePicker = UserPickerView(this).apply {
            onItemTap = { id -> visiblePeople.firstOrNull { it.id == id }?.let(::toggle) }
            onUserScroll = { search.hideKeyboard() }
        }
        container.addView(peoplePicker, FrameLayout.LayoutParams(-1, -1))
        empty = label("", fonts.subBody).apply { gravity = Gravity.CENTER }
        container.addView(empty, FrameLayout.LayoutParams(-1, -1))
        root.addView(container, LinearLayout.LayoutParams(-1, 0, 1f))
        loadMore = label("", fonts.summary).apply {
            gravity = Gravity.CENTER
            setOnClickListener { load() }
        }
        root.addView(loadMore, LinearLayout.LayoutParams(-1, dp(HEADER_HEIGHT)))
    }

    private fun setupBottom() {
        root.addView(divider())
        bottom = horizontal().apply { setPaddingRelative(dp(GAP), 0, dp(GAP), 0) }
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        selectedAvatars = horizontal()
        scroll.addView(selectedAvatars, ViewGroup.LayoutParams(-2, dp(AVATAR_SIZE)))
        bottom.addView(scroll, LinearLayout.LayoutParams(0, dp(AVATAR_SIZE), 1f).apply { marginEnd = dp(GAP) })
        confirmButton = label("", fonts.subBody).apply {
            gravity = Gravity.CENTER
            setPaddingRelative(dp(INSET), 0, dp(INSET), 0)
            minWidth = dp(72)
            setOnClickListener { confirm() }
        }
        bottom.addView(confirmButton, LinearLayout.LayoutParams(-2, dp(AVATAR_SIZE)))
        root.addView(bottom, LinearLayout.LayoutParams(-1, dp(BAR_HEIGHT)))
    }

    private fun load() {
        if (sending || !isCurrent()) return
        if (source == Source.GROUP) loadMembers() else loadContacts()
    }

    private fun loadMembers() {
        if (!hasMore || loadingMembers) return
        loadingMembers = true
        rebuild()
        val requested = nextSequence
        V2TIMManager.getGroupManager().getGroupMemberList(message.conversationID.removePrefix("group_"), 0,
            requested, object : V2TIMValueCallback<V2TIMGroupMemberInfoResult> {
                override fun onSuccess(result: V2TIMGroupMemberInfoResult?) = onMain {
                    loadingMembers = false
                    val sequence = result?.nextSeq ?: 0L
                    hasMore = sequence != 0L && sequence != requested && sequence !in visitedSequences
                    visitedSequences.add(sequence)
                    nextSequence = sequence
                    result?.memberInfoList.orEmpty().forEach { member ->
                        val id = member.userID.orEmpty()
                        if (id.isNotEmpty()) merge(members, ChatMeetingPerson(id,
                            listOf(member.nameCard.orEmpty(), member.nickName.orEmpty(), id)
                                .first { it.isNotBlank() }, member.faceUrl.orEmpty()))
                    }
                    status.text = ""
                    rebuild()
                    if (source == Source.GROUP && hasMore) load()
                }
                override fun onError(code: Int, desc: String?) = onMain {
                    loadingMembers = false
                    if (source == Source.GROUP) status.setText(R.string.demo_meeting_query_failed)
                    rebuild()
                }
            })
    }

    private fun loadContacts() {
        if (contactsLoaded || loadingContacts) return
        loadingContacts = true
        rebuild()
        V2TIMManager.getFriendshipManager().getFriendList(object : V2TIMValueCallback<List<V2TIMFriendInfo>> {
            override fun onSuccess(result: List<V2TIMFriendInfo>?) = onMain {
                loadingContacts = false
                contactsLoaded = true
                result.orEmpty().forEach { friend ->
                    val id = friend.userID.orEmpty()
                    if (id.isNotEmpty()) merge(contacts, ChatMeetingPerson(id,
                        listOf(friend.friendRemark.orEmpty(), friend.userProfile?.nickName.orEmpty(), id)
                            .first { it.isNotBlank() }, friend.userProfile?.faceUrl.orEmpty()))
                }
                if (!message.hasGroupContext) selected.keys.retainAll(contacts.keys)
                status.text = ""
                rebuild()
            }
            override fun onError(code: Int, desc: String?) = onMain {
                loadingContacts = false
                if (source == Source.CONTACTS) status.setText(R.string.demo_meeting_query_failed)
                rebuild()
            }
        })
    }

    private fun merge(destination: MutableMap<String, ChatMeetingPerson>, person: ChatMeetingPerson) {
        destination[person.id] = person
        if (person.id in selected) selected[person.id] = person
    }

    private fun onMain(action: () -> Unit) {
        runOnUiThread {
            if (!isCurrent()) { if (!isDestroyed) finish(); return@runOnUiThread }
            action()
        }
    }

    private fun changeSource(next: Source) {
        if (sending || source == next) return
        source = next
        status.text = ""
        rebuild()
        peoplePicker.scrollToTop()
        load()
    }

    private fun toggleSearch() {
        if (sending) return
        val show = search.visibility != View.VISIBLE
        search.visibility = if (show) View.VISIBLE else View.GONE
        if (show) search.requestFocusAndShowKeyboard() else {
            search.hideKeyboard()
            search.setQuery("")
            rebuild()
        }
    }

    private fun isLocked(person: ChatMeetingPerson): Boolean = person.id in excluded || person.id == ownID

    private fun toggle(person: ChatMeetingPerson) {
        if (sending || isLocked(person) || !isCurrent()) return
        if (selected.remove(person.id) == null) {
            if (selected.size < INVITATION_LIMIT) selected[person.id] = person else showLimit()
        }
        rebuild()
    }

    private fun toggleAll() {
        if (sending || !isCurrent()) return
        val selectable = visiblePeople.filterNot(::isLocked)
        if (selectable.all { it.id in selected }) selectable.forEach { selected.remove(it.id) }
        else {
            selectable.filter { it.id !in selected }.forEach {
                if (selected.size < INVITATION_LIMIT) selected[it.id] = it
            }
            if (selectable.any { it.id !in selected }) showLimit()
        }
        rebuild()
    }

    private fun showLimit() { status.text = getString(R.string.demo_meeting_limit_format, INVITATION_LIMIT) }

    private fun confirm() {
        if (sending || selected.isEmpty() || !isCurrent()) return
        refreshMeeting()
        if (selected.isEmpty() || !isCurrent()) return
        search.hideKeyboard()
        sending = true
        rebuild()
        val invited = selected.keys.toList()
        ChatMeetingCoordinator.invitePeople(message, invited) { failed -> onMain {
            sending = false
            excluded = ChatMeetingCoordinator.getExcluded(message) + ownID
            selected.keys.retainAll(failed.intersect(invited.toSet()) - excluded)
            if (selected.isEmpty()) finish() else {
                status.text = getString(R.string.demo_meeting_partial_failure_format, selected.size)
                rebuild()
            }
        } }
    }

    private fun rebuild() {
        if (!::root.isInitialized) return
        root.setBackgroundColor(colors.bgColorOperate)
        navigation.setBackgroundColor(colors.bgColorTopBar)
        updateSystemBarAppearance()
        for (index in 0 until navigation.childCount) {
            (navigation.getChildAt(index) as? TextView)?.setTextColor(colors.textColorPrimary)
        }
        closeButton.imageTintList = ColorStateList.valueOf(colors.textColorPrimary)
        searchButton.imageTintList = ColorStateList.valueOf(colors.textColorPrimary)
        if (message.hasGroupContext) {
            groupTab.setTextColor(if (source == Source.GROUP) colors.textColorLink else colors.textColorPrimary)
            contactsTab.setTextColor(if (source == Source.CONTACTS) colors.textColorLink else colors.textColorPrimary)
            groupIndicator.setBackgroundColor(if (source == Source.GROUP) colors.textColorLink else colors.bgColorOperate)
            contactsIndicator.setBackgroundColor(if (source == Source.CONTACTS) colors.textColorLink else colors.bgColorOperate)
            groupTab.isEnabled = !sending
            contactsTab.isEnabled = !sending
        }
        rebuildRows()
        val selectable = visiblePeople.filterNot(::isLocked)
        selectAllCheck.setCheckedState(visiblePeople.isNotEmpty() && visiblePeople.all {
            isLocked(it) || it.id in selected }, sending || selectable.isEmpty(), checkboxColors)
        selectAllLabel.text = getString(if (source == Source.GROUP && hasMore)
            R.string.demo_meeting_select_all_loaded_format else R.string.demo_meeting_select_all_format, visiblePeople.size)
        selectAllLabel.setTextColor(colors.textColorPrimary)
        status.setTextColor(colors.textColorSecondary)
        status.visibility = if (status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        val loading = if (source == Source.GROUP) loadingMembers else loadingContacts
        val more = if (source == Source.GROUP) hasMore else !contactsLoaded
        loadMore.visibility = if (more) View.VISIBLE else View.GONE
        loadMore.setText(if (loading) R.string.demo_meeting_checking else R.string.demo_meeting_load_more)
        loadMore.setTextColor(colors.textColorLink)
        loadMore.isEnabled = !loading && !sending
        empty.setText(if (loading) R.string.demo_meeting_checking else R.string.demo_meeting_empty_participants)
        empty.setTextColor(colors.textColorSecondary)
        empty.visibility = if (visiblePeople.isEmpty()) View.VISIBLE else View.GONE
        closeButton.isEnabled = !sending
        searchButton.isEnabled = !sending
        setInteraction(search, !sending)
        search.editText.isFocusable = !sending
        search.editText.isFocusableInTouchMode = !sending
        selectAllRow.isEnabled = !sending && selectable.isNotEmpty()
        confirmButton.isEnabled = !sending && selected.isNotEmpty() && (message.hasGroupContext || contactsLoaded)
        confirmButton.text = if (sending) getString(R.string.demo_meeting_sending) + "(" + selected.size + ")"
            else getString(R.string.demo_meeting_confirm_selection_format, selected.size)
        confirmButton.setTextColor(colors.textColorButton)
        val confirmColor = if (confirmButton.isEnabled) themeStore.themeState.value.primaryColor else colors.buttonColorPrimaryDisabled
        confirmButton.background = GradientDrawable().apply {
            cornerRadius = ChatMetrics.pxF(ChatMetrics.SMALL_BUTTON_RADIUS)
            setColor(confirmColor)
        }
        bottom.setBackgroundColor(colors.bgColorDefault)
        rebuildSelectedAvatars()
    }

    private fun rebuildRows() {
        val query = search.editText.text.toString().trim()
        val collator = Collator.getInstance()
        visiblePeople = (if (source == Source.GROUP) members else contacts).values.filter {
            query.isEmpty() || it.displayName().contains(query, true) || it.id.contains(query, true)
        }.sortedWith { first, second -> collator.compare(first.displayName(), second.displayName()) }
        val byID = visiblePeople.associateBy { it.id }
        val recent = recentIDs.mapNotNull { byID[it] }.take(RECENT_LIMIT)
        val recentKeys = recent.map { it.id }.toSet()
        val grouped = visiblePeople.filter { it.id !in recentKeys }.groupBy { letter(it.displayName()) }
        fun pickerItem(person: ChatMeetingPerson): UserPickerData<Any?> =
            UserPickerData(person.id, person.displayName(), person.avatar, null)

        val sections = mutableListOf<UserPickerView.Section>()
        if (recent.isNotEmpty()) {
            sections.add(UserPickerView.Section("☆", recent.map(::pickerItem),
                "◷  " + getString(R.string.demo_meeting_recent_contacts)))
        }
        grouped.keys.sortedWith(compareBy<String> { it == "#" }.thenBy { it }).forEach { key ->
            sections.add(UserPickerView.Section(key, grouped.getValue(key).map(::pickerItem)))
        }
        val lockedKeys = visiblePeople.filter(::isLocked).map { it.id }.toSet()
        peoplePicker.displaySections(sections, checkedKeys = selected.keys + lockedKeys, lockedKeys = lockedKeys,
            showsIndex = query.isEmpty(), allowsItemInteraction = !sending)
    }

    private fun rebuildSelectedAvatars() {
        selectedAvatars.removeAllViews()
        selected.values.forEach { person ->
            selectedAvatars.addView(avatar(person).apply {
                isEnabled = !sending
                contentDescription = person.displayName()
                setOnClickListener { toggle(person) }
            }, LinearLayout.LayoutParams(dp(AVATAR_SIZE), dp(AVATAR_SIZE)).apply { marginEnd = dp(SMALL_GAP) })
        }
    }

    private fun letter(name: String): String {
        val normalized = Normalizer.normalize(name, Normalizer.Form.NFD)
        val first = normalized.firstOrNull() ?: return "#"
        if (Pinyin.isChinese(first)) return Pinyin.toPinyin(first).firstOrNull()?.uppercaseChar()?.toString() ?: "#"
        return first.uppercaseChar().takeIf { it in 'A'..'Z' }?.toString() ?: "#"
    }

    private fun horizontal(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    }

    private fun label(value: String, font: ChatFont): TextView = TextView(this).apply {
        text = value
        textDirection = View.TEXT_DIRECTION_LOCALE
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        applyChatFont(font)
        setTextColor(colors.textColorPrimary)
    }

    private fun iconButton(resource: Int, description: Int): ImageButton = ImageButton(this).apply {
        setImageResource(resource)
        background = null
        contentDescription = getString(description)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val iconInset = (dp(NAV_HEIGHT) - dp(ChatMetrics.LIST_ICON_SIZE)) / 2
        setPadding(iconInset, iconInset, iconInset, iconInset)
    }

    private fun tab(resource: Int, click: () -> Unit): Pair<TextView, View> {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val text = label(getString(resource), fonts.subBody).apply {
            gravity = Gravity.CENTER
            setOnClickListener { if (!sending) click() }
        }
        val indicator = View(this)
        container.addView(text, LinearLayout.LayoutParams(-1, 0, 1f))
        container.addView(indicator, LinearLayout.LayoutParams(-1, dp(INDICATOR_HEIGHT)))
        return text to indicator
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(colors.strokeColorPrimary)
        layoutParams = LinearLayout.LayoutParams(-1, 1)
    }

    private fun avatar(person: ChatMeetingPerson): Avatar = Avatar(this).apply {
        setSize(Avatar.AvatarSize.M)
        setShape(Avatar.AvatarShape.RoundRectangle)
        setContent(Avatar.AvatarContent.Image(person.avatar, person.displayName()))
    }

    private fun setInteraction(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) setInteraction(view.getChildAt(index), enabled)
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(), resources.displayMetrics).toInt()
}
