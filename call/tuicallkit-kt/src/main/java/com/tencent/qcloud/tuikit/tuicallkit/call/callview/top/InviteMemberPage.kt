package com.tencent.qcloud.tuikit.tuicallkit.call.callview.top

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.tencent.imsdk.v2.V2TIMManager
import com.tencent.imsdk.v2.V2TIMUserFullInfo
import com.tencent.imsdk.v2.V2TIMValueCallback
import com.tencent.qcloud.tuikit.tuicallkit.R
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitContactLoader
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitLogger
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitToast
import com.tencent.qcloud.tuikit.tuicallkit.common.dp
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.call.CallParticipantStatus
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import io.trtc.tuikit.atomicxcore.api.contact.ContactStore
import io.trtc.tuikit.atomicxcore.api.group.GroupMemberStore
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal class InviteMemberPage @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    var onClose: (() -> Unit)? = null

    private enum class Source { Friends, GroupMembers }

    private data class Row(
        val userID: String,
        val displayName: String,
        val avatarURL: String?,
        val showsFriendTag: Boolean,
    ) {
        val key: String get() = userID.lowercase(Locale.ROOT)
    }

    private data class Section(val title: String, val countText: String, val rows: List<Row>)

    private sealed class Item {
        data class Header(val title: String, val countText: String) : Item()
        data class ContactRow(val row: Row, val isFirst: Boolean, val isLast: Boolean) : Item()
    }

    private val source: Source
    private val listView = RecyclerView(context)
    private val searchField = EditText(context)
    private val searchBox = LinearLayout(context)
    private val clearButton = TextView(context)
    private val stateLabel = TextView(context)
    private val retryButton = TextView(context)
    private val progressBar = ProgressBar(context)
    private val submitButton = TextView(context)
    private val footerView = LinearLayout(context)
    private val adapter = InviteAdapter()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val logger = CallKitLogger.getLogger("InviteMemberPage")
    private var sections: List<Section> = emptyList()
    private var contactRows: List<Row> = emptyList()
    private val pickedRows = mutableMapOf<String, Row>()
    private val pickedOrder = mutableListOf<String>()
    private var submittedQuery = ""
    private var searchedRow: Row? = null
    private var isLoading = false
    private var isSearching = false
    private var loadFailed = false
    private var isClosed = false
    private var loadToken = 0
    private var searchToken = 0
    private var memberStore: GroupMemberStore? = null
    private var subscribeJob: Job? = null

    init {
        val call = CallStore.shared.observerState.activeCall.value
        source = if (call.chatGroupId.isEmpty()) Source.Friends else Source.GroupMembers
        orientation = VERTICAL
        setBackgroundColor(ContextCompat.getColor(context, R.color.tuicallkit_sheet_grey))
        setupViews()
        reloadContacts()
        loadRows()
        rebuild()
    }

    private fun setupViews() {
        val navigation = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dp(context), 0, 12.dp(context), 0)
        }
        val backButton = ImageView(context).apply {
            setImageResource(R.drawable.tuicallkit_icon_back)
            setColorFilter(ContextCompat.getColor(context, R.color.tuicallkit_brand))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.tuicallkit_invite_back)
            val padding = 12.dp(context)
            setPadding(padding, padding, padding, padding)
            setOnClickListener { close() }
        }
        val title = TextView(context).apply {
            setText(R.string.tuicallkit_invite_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_sheet_text))
            gravity = Gravity.CENTER
        }
        val spacer = View(context)
        navigation.addView(backButton, LayoutParams(44.dp(context), 44.dp(context)))
        navigation.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        navigation.addView(spacer, LayoutParams(44.dp(context), 1))
        addView(navigation, LayoutParams(LayoutParams.MATCH_PARENT, 48.dp(context)))

        val searchBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16.dp(context), 2.dp(context), 16.dp(context), 12.dp(context))
        }
        searchBox.orientation = HORIZONTAL
        searchBox.gravity = Gravity.CENTER_VERTICAL
        searchBox.setPadding(10.dp(context), 0, 7.dp(context), 0)
        syncSearchAppearance(false)
        val searchIcon = ImageView(context).apply {
            setImageResource(R.drawable.tuicallkit_icon_search)
            setColorFilter(ContextCompat.getColor(context, R.color.tuicallkit_sheet_text2))
        }
        searchBox.addView(searchIcon, LayoutParams(18.dp(context), 18.dp(context)))
        searchField.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_sheet_text))
            setHintTextColor(ContextCompat.getColor(context, R.color.tuicallkit_sheet_text3))
            hint = context.getString(R.string.tuicallkit_invite_search_placeholder)
            setBackgroundColor(Color.TRANSPARENT)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(8.dp(context), 0, 4.dp(context), 0)
            doAfterTextChanged {
                clearButton.isVisible = !it.isNullOrEmpty()
                syncSearchAppearance(isFocused || !it.isNullOrEmpty())
            }
            setOnFocusChangeListener { _, hasFocus -> syncSearchAppearance(hasFocus || !text.isNullOrEmpty()) }
            setOnEditorActionListener { _, actionId, _ ->
                val isSearch = actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE
                if (isSearch && BaseInputConnection.getComposingSpanStart(text) < 0) {
                    submitSearch()
                    true
                } else {
                    false
                }
            }
        }
        searchBox.addView(searchField, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        clearButton.apply {
            text = "×"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = roundDrawable(ContextCompat.getColor(context, R.color.tuicallkit_sheet_text2), 14f)
            contentDescription = context.getString(R.string.tuicallkit_invite_clear_search)
            isVisible = false
            setOnClickListener { clearSearch() }
        }
        searchBox.addView(clearButton, LayoutParams(28.dp(context), 28.dp(context)))
        val searchButton = TextView(context).apply {
            setText(R.string.tuicallkit_invite_search)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(16.dp(context), 0, 16.dp(context), 0)
            background = roundDrawable(ContextCompat.getColor(context, R.color.tuicallkit_brand), 10f)
            setOnClickListener { submitSearch() }
        }
        searchBar.addView(searchBox, LayoutParams(0, 40.dp(context), 1f))
        searchBar.addView(searchButton, LayoutParams(LayoutParams.WRAP_CONTENT, 40.dp(context)).apply {
            marginStart = 10.dp(context)
        })
        addView(searchBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val body = FrameLayout(context)
        listView.layoutManager = LinearLayoutManager(context)
        listView.adapter = adapter
        listView.itemAnimator = null
        listView.clipToPadding = false
        listView.setPadding(0, 0, 0, 12.dp(context))
        listView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })
        body.addView(listView, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val stateContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(28.dp(context), 0, 28.dp(context), 0)
        }
        stateLabel.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_sheet_text3))
            gravity = Gravity.CENTER
        }
        retryButton.apply {
            setText(R.string.tuicallkit_invite_retry)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ContextCompat.getColor(context, R.color.tuicallkit_brand))
            gravity = Gravity.CENTER
            setOnClickListener { loadRows() }
        }
        stateContainer.addView(progressBar, LayoutParams(28.dp(context), 28.dp(context)))
        stateContainer.addView(stateLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = 12.dp(context)
        })
        stateContainer.addView(retryButton, LayoutParams(LayoutParams.MATCH_PARENT, 44.dp(context)).apply {
            topMargin = 8.dp(context)
        })
        body.addView(stateContainer, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        footerView.orientation = VERTICAL
        footerView.setBackgroundColor(Color.WHITE)
        val line = View(context).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.tuicallkit_sheet_line)) }
        footerView.addView(line, LayoutParams(LayoutParams.MATCH_PARENT, 1.dp(context)))
        submitButton.apply {
            setText(R.string.tuicallkit_invite_confirm)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = Gravity.CENTER
            setOnClickListener { submitInvitation() }
        }
        footerView.addView(submitButton, LayoutParams(LayoutParams.MATCH_PARENT, 48.dp(context)).apply {
            marginStart = 16.dp(context)
            marginEnd = 16.dp(context)
            topMargin = 10.dp(context)
            bottomMargin = 25.dp(context)
        })
        addView(footerView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val keyboardOffset = if (keyboardVisible) {
                (insets.getInsets(WindowInsetsCompat.Type.ime()).bottom - systemBars.bottom).coerceAtLeast(0)
            } else {
                0
            }
            if (paddingBottom != keyboardOffset) setPadding(0, 0, 0, keyboardOffset)
            navigation.setPadding(12.dp(context) + systemBars.left, systemBars.top, 12.dp(context) + systemBars.right, 0)
            navigation.layoutParams = navigation.layoutParams.apply { height = 48.dp(context) + systemBars.top }
            searchBar.setPadding(16.dp(context) + systemBars.left, 2.dp(context), 16.dp(context) + systemBars.right, 12.dp(context))
            listView.setPadding(systemBars.left, 0, systemBars.right, 12.dp(context))
            stateContainer.setPadding(28.dp(context) + systemBars.left, 0, 28.dp(context) + systemBars.right, 0)
            (submitButton.layoutParams as? LayoutParams)?.let {
                it.marginStart = 16.dp(context) + systemBars.left
                it.marginEnd = 16.dp(context) + systemBars.right
                it.bottomMargin = (if (keyboardVisible) 0 else systemBars.bottom) + 25.dp(context)
                submitButton.layoutParams = it
            }
            insets
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
            launch { CallStore.shared.observerState.allParticipants.collect { rebuild() } }
            when (source) {
                Source.Friends -> launch {
                    ContactStore.shared.state.friendList.collect {
                        reloadContacts()
                        rebuild()
                    }
                }
                Source.GroupMembers -> memberStore?.let { store ->
                    launch {
                        store.state.memberList.collect {
                            reloadContacts()
                            rebuild()
                        }
                    }
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        isClosed = true
        loadToken += 1
        searchToken += 1
        subscribeJob?.cancel()
        subscribeJob = null
        hideKeyboard()
        super.onDetachedFromWindow()
    }

    private fun loadRows() {
        loadToken += 1
        val token = loadToken
        isLoading = contactRows.isEmpty()
        loadFailed = false
        rebuild()
        val completion = object : CompletionHandler {
            override fun onSuccess() {
                mainHandler.post { finishLoad(token, null) }
            }

            override fun onFailure(code: Int, desc: String) {
                mainHandler.post { finishLoad(token, code to desc) }
            }
        }
        when (source) {
            Source.Friends -> ContactStore.shared.loadFriends(completion)
            Source.GroupMembers -> {
                val groupID = CallStore.shared.observerState.activeCall.value.chatGroupId
                val store = memberStore ?: GroupMemberStore.create(groupID).also { memberStore = it }
                store.loadMembers(completion = completion)
            }
        }
    }

    private fun finishLoad(token: Int, error: Pair<Int, String>?) {
        if (isClosed || token != loadToken) return
        isLoading = false
        reloadContacts()
        if (error != null) {
            logger.warn("invite contacts load failed: code=${error.first} desc=${error.second}")
            loadFailed = contactRows.isEmpty()
        }
        rebuild()
    }

    private fun reloadContacts() {
        val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty().lowercase(Locale.ROOT)
        contactRows = when (source) {
            Source.Friends -> ContactStore.shared.state.friendList.value.filter { it.userID.lowercase(Locale.ROOT) != selfID }.map { info ->
                Row(info.userID, info.nickname?.takeIf { it.isNotEmpty() } ?: info.userID, info.avatarURL, true)
            }
            Source.GroupMembers -> {
                val store = memberStore ?: return
                store.state.memberList.value.filter { it.userID.lowercase(Locale.ROOT) != selfID }.map { member ->
                    val name = listOfNotNull(member.nameCard, member.nickname).firstOrNull { it.isNotEmpty() } ?: member.userID
                    Row(member.userID, name, member.avatarURL, false)
                }
            }
        }
        if (contactRows.isNotEmpty()) {
            isLoading = false
            loadFailed = false
        }
    }

    private fun busyMap(): Map<String, CallParticipantStatus> {
        return CallStore.shared.observerState.allParticipants.value.associate { it.id.lowercase(Locale.ROOT) to it.status }
    }

    private fun isSelf(text: String): Boolean {
        val info = LoginStore.shared.loginState.loginUserInfo.value ?: return false
        val key = text.lowercase(Locale.ROOT)
        if (key == info.userID.lowercase(Locale.ROOT)) return true
        val nickname = info.nickname.orEmpty().lowercase(Locale.ROOT)
        return nickname.isNotEmpty() && key == nickname
    }

    private fun dismissSearchResult() {
        searchToken += 1
        submittedQuery = ""
        searchedRow = null
        isSearching = false
        rebuild()
    }

    private fun isRegistered(profile: V2TIMUserFullInfo): Boolean = !profile.userID.isNullOrEmpty()

    private fun occupiedCount(): Int = CallStore.shared.observerState.allParticipants.value.size + pickedOrder.size

    private fun extraRows(): List<Row> {
        val contactIDs = contactRows.mapTo(mutableSetOf()) { it.key }
        return pickedOrder.mapNotNull { key ->
            if (contactIDs.contains(key)) null else pickedRows[key]?.copy(showsFriendTag = false)
        }
    }

    private fun sortedContacts(): List<Row> {
        val busy = busyMap()
        val pickedIndex = pickedOrder.withIndex().associate { it.value to it.index }
        return contactRows.withIndex().sortedWith { left, right ->
            val leftBusy = busy.containsKey(left.value.key)
            val rightBusy = busy.containsKey(right.value.key)
            if (leftBusy != rightBusy) return@sortedWith if (leftBusy) -1 else 1
            val leftPick = pickedIndex[left.value.key]
            val rightPick = pickedIndex[right.value.key]
            if ((leftPick == null) != (rightPick == null)) return@sortedWith if (leftPick != null) -1 else 1
            if (leftPick != null && rightPick != null && leftPick != rightPick) return@sortedWith leftPick.compareTo(rightPick)
            left.index.compareTo(right.index)
        }.map { it.value }
    }

    private fun matches(query: String): List<Row> {
        val key = query.lowercase(Locale.ROOT)
        val localRows = contactRows.filter { it.displayName.lowercase(Locale.ROOT).contains(key) || it.key.contains(key) } +
            extraRows().filter { it.displayName.lowercase(Locale.ROOT).contains(key) || it.key.contains(key) }
        val remoteRow = searchedRow?.takeIf { it.key == key && localRows.none { row -> row.key == key } }
        return localRows + listOfNotNull(remoteRow)
    }

    private fun rebuild() {
        if (isClosed) return
        val query = submittedQuery.trim()
        if (query.isEmpty()) {
            val extras = extraRows()
            val contacts = sortedContacts()
            val count = context.getString(R.string.tuicallkit_invite_selected_count, occupiedCount())
            val countText = if (occupiedCount() >= 9) count + context.getString(R.string.tuicallkit_invite_limit_suffix) else count
            val next = mutableListOf<Section>()
            if (extras.isNotEmpty()) {
                next += Section(context.getString(R.string.tuicallkit_invite_other_ids), countText, extras)
            }
            if (contacts.isNotEmpty()) {
                val title = context.getString(if (source == Source.Friends) R.string.tuicallkit_invite_friend_list else R.string.tuicallkit_invite_member_list)
                next += Section(title, if (next.isEmpty()) countText else "", contacts)
            }
            sections = next
        } else {
            val rows = matches(query)
            sections = if (rows.isEmpty()) emptyList() else listOf(
                Section(context.getString(R.string.tuicallkit_invite_search_results), context.getString(R.string.tuicallkit_invite_match_count, rows.size), rows)
            )
        }
        adapter.submit(sections.flatMap { section ->
            listOf(Item.Header(section.title, section.countText)) + section.rows.mapIndexed { index, row ->
                Item.ContactRow(row, index == 0, index == section.rows.lastIndex)
            }
        }, pickedRows.keys, busyMap().keys)
        syncStateView()
        submitButton.isEnabled = pickedOrder.isNotEmpty()
        submitButton.setTextColor(ContextCompat.getColor(context, if (pickedOrder.isEmpty()) R.color.tuicallkit_sheet_text3 else android.R.color.white))
        submitButton.background = roundDrawable(
            ContextCompat.getColor(context, if (pickedOrder.isEmpty()) R.color.tuicallkit_sheet_grey else R.color.tuicallkit_brand), 12f
        )
    }

    private fun syncStateView() {
        val hasRows = sections.any { it.rows.isNotEmpty() }
        listView.isVisible = hasRows
        progressBar.isVisible = isLoading || isSearching
        retryButton.isVisible = loadFailed
        stateLabel.isVisible = !hasRows
        stateLabel.text = when {
            loadFailed -> context.getString(R.string.tuicallkit_invite_load_failed)
            isLoading || isSearching -> context.getString(R.string.tuicallkit_invite_loading)
            submittedQuery.isNotEmpty() -> context.getString(R.string.tuicallkit_invite_no_results)
            else -> context.getString(if (source == Source.Friends) R.string.tuicallkit_invite_empty_friends else R.string.tuicallkit_invite_empty_members)
        }
    }

    private fun syncSearchAppearance(active: Boolean) {
        searchBox.background = GradientDrawable().apply {
            cornerRadius = 10f.dp(context).toFloat()
            setColor(if (active) Color.WHITE else Color.rgb(238, 240, 244))
            if (active) setStroke(1.5f.dp(context), ContextCompat.getColor(context, R.color.tuicallkit_brand))
        }
    }

    private fun clearSearch() {
        searchToken += 1
        searchField.setText("")
        submittedQuery = ""
        searchedRow = null
        isSearching = false
        clearButton.isVisible = false
        syncSearchAppearance(searchField.isFocused)
        rebuild()
    }

    private fun submitSearch() {
        val query = searchField.text.toString().trim()
        if (query.isEmpty()) {
            clearSearch()
            CallKitToast.show(context.getString(R.string.tuicallkit_invite_need_query))
            return
        }
        if (containsIDSeparator(query)) {
            addManualIDs(query)
            return
        }
        if (isSelf(query)) {
            dismissSearchResult()
            CallKitToast.show(context.getString(R.string.tuicallkit_invite_cannot_call_self))
            return
        }
        if (busyMap().containsKey(query.lowercase(Locale.ROOT)) && matches(query).isEmpty()) {
            showBusyToast(query)
            return
        }
        searchToken += 1
        submittedQuery = query
        searchedRow = null
        isSearching = false
        rebuild()
        if (matches(query).isEmpty()) {
            searchRegisteredUser(query, searchToken)
        }
    }

    private fun searchRegisteredUser(query: String, token: Int) {
        isSearching = true
        rebuild()
        V2TIMManager.getInstance().getUsersInfo(listOf(query), object : V2TIMValueCallback<List<V2TIMUserFullInfo>> {
            override fun onSuccess(users: List<V2TIMUserFullInfo>) {
                val profile = users.firstOrNull {
                    it.userID.orEmpty().lowercase(Locale.ROOT) == query.lowercase(Locale.ROOT) && isRegistered(it)
                }
                mainHandler.post { finishUserSearch(token, profile, true) }
            }

            override fun onError(code: Int, desc: String) {
                logger.error("search user failed: code=$code desc=$desc")
                mainHandler.post { finishUserSearch(token, null, code == ERR_USER_NOT_FOUND) }
            }
        })
    }

    private fun finishUserSearch(token: Int, profile: V2TIMUserFullInfo?, lookupSucceeded: Boolean) {
        if (isClosed || token != searchToken) return
        isSearching = false
        searchedRow = profile?.let {
            Row(it.userID, it.nickName.takeIf { name -> !name.isNullOrEmpty() } ?: it.userID, it.faceUrl, false)
        }
        rebuild()
        if (profile == null) {
            if (lookupSucceeded) {
                dismissSearchResult()
                CallKitToast.show(context.getString(R.string.tuicallkit_invite_user_unregistered))
            } else {
                CallKitToast.show(context.getString(R.string.tuicallkit_invite_network_failed))
            }
        }
    }

    private fun containsIDSeparator(text: String): Boolean = text.contains(Regex("[\\s,，;；、]"))

    private fun parseIDs(raw: String): List<String> {
        val seen = mutableSetOf<String>()
        return raw.split(Regex("[\\s,，;；、]+")).map { it.trim() }.filter { it.isNotEmpty() && seen.add(it.lowercase(Locale.ROOT)) }
    }

    private fun addManualIDs(raw: String) {
        val ids = parseIDs(raw)
        if (ids.isEmpty()) return
        if (ids.any { isSelf(it) }) {
            dismissSearchResult()
            CallKitToast.show(context.getString(R.string.tuicallkit_invite_cannot_call_self))
            return
        }
        val busy = busyMap()
        val unknownIDs = ids.filter { id ->
            val key = id.lowercase(Locale.ROOT)
            contactRows.none { it.key == key } && !busy.containsKey(key) && !pickedRows.containsKey(key)
        }
        if (unknownIDs.isEmpty()) {
            applyManualIDs(ids, emptyList())
            return
        }
        searchToken += 1
        val token = searchToken
        V2TIMManager.getInstance().getUsersInfo(unknownIDs, object : V2TIMValueCallback<List<V2TIMUserFullInfo>> {
            override fun onSuccess(users: List<V2TIMUserFullInfo>) {
                val registered = users.filter { isRegistered(it) }.map { it.userID.lowercase(Locale.ROOT) }.toSet()
                val unregistered = unknownIDs.filter { !registered.contains(it.lowercase(Locale.ROOT)) }
                mainHandler.post {
                    if (isClosed || token != searchToken) return@post
                    applyManualIDs(ids, unregistered)
                }
            }

            override fun onError(code: Int, desc: String) {
                logger.error("invite ids lookup failed: code=$code desc=$desc")
                mainHandler.post {
                    if (isClosed || token != searchToken) return@post
                    if (code == ERR_USER_NOT_FOUND) {
                        applyManualIDs(ids, unknownIDs)
                    } else {
                        CallKitToast.show(context.getString(R.string.tuicallkit_invite_network_failed))
                    }
                }
            }
        })
    }

    private fun applyManualIDs(ids: List<String>, unregistered: List<String>) {
        val unregisteredKeys = unregistered.mapTo(mutableSetOf()) { it.lowercase(Locale.ROOT) }
        val busy = busyMap()
        var limitHit = false
        var skipped: Row? = null
        for (userID in ids) {
            val key = userID.lowercase(Locale.ROOT)
            if (unregisteredKeys.contains(key)) continue
            val row = contactRows.firstOrNull { it.key == key } ?: Row(userID, userID, null, false)
            if (busy.containsKey(key) || pickedRows.containsKey(key)) {
                skipped = skipped ?: row
                continue
            }
            if (occupiedCount() >= 9) {
                limitHit = true
                continue
            }
            pickedRows[key] = row
            pickedOrder += key
        }
        clearSearch()
        if (limitHit) {
            CallKitToast.show(context.getString(R.string.tuicallkit_invite_limit))
        } else if (unregistered.isNotEmpty()) {
            CallKitToast.show(context.getString(R.string.tuicallkit_invite_ids_unregistered, unregistered.joinToString("、")))
        } else if (skipped != null) {
            CallKitToast.show(context.getString(R.string.tuicallkit_invite_skipped, skipped.displayName))
        }
    }

    private fun togglePick(row: Row) {
        if (busyMap().containsKey(row.key)) {
            showBusyToast(row.displayName)
            return
        }
        val index = pickedOrder.indexOf(row.key)
        if (index >= 0) {
            pickedOrder.removeAt(index)
            pickedRows.remove(row.key)
            rebuild()
            return
        }
        if (occupiedCount() >= 9) {
            CallKitToast.show(context.getString(R.string.tuicallkit_invite_limit))
            return
        }
        pickedRows[row.key] = row
        pickedOrder += row.key
        if (submittedQuery.isNotEmpty()) clearSearch() else rebuild()
    }

    private fun showBusyToast(name: String) {
        CallKitToast.show(context.getString(R.string.tuicallkit_invite_in_call, name))
    }

    private fun submitInvitation() {
        val picked = pickedOrder.mapNotNull { pickedRows[it] }
        if (picked.isEmpty()) return
        val busy = busyMap()
        val invitees = picked.filter { !busy.containsKey(it.key) }
        if (invitees.isEmpty()) {
            CallKitToast.show(
                context.getString(R.string.tuicallkit_invite_skipped_all, picked.joinToString("、") { it.displayName })
            )
            return
        }
        close()
        val appContext = context.applicationContext
        CallStore.shared.invite(invitees.map { it.userID }, null, object : CompletionHandler {
            override fun onSuccess() {}

            override fun onFailure(code: Int, desc: String) {
                mainHandler.post { CallKitToast.show(appContext.getString(R.string.tuicallkit_invite_failed)) }
            }
        })
    }

    private fun close() {
        if (isClosed) return
        isClosed = true
        loadToken += 1
        searchToken += 1
        subscribeJob?.cancel()
        subscribeJob = null
        hideKeyboard()
        onClose?.invoke()
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
        searchField.clearFocus()
    }

    private fun roundDrawable(color: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp.dp(context).toFloat()
        }
    }

    private inner class InviteAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<Item> = emptyList()
        private var picked: Set<String> = emptySet()
        private var busy: Set<String> = emptySet()

        fun submit(items: List<Item>, picked: Set<String>, busy: Set<String>) {
            this.items = items
            this.picked = picked
            this.busy = busy
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int = if (items[position] is Item.Header) 0 else 1

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == 0) HeaderHolder(parent) else RowHolder(parent)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is Item.Header -> (holder as HeaderHolder).bind(item)
                is Item.ContactRow -> {
                    val row = item.row
                    (holder as RowHolder).bind(item, picked.contains(row.key), busy.contains(row.key))
                    holder.itemView.setOnClickListener { togglePick(row) }
                }
            }
        }
    }

    private inner class HeaderHolder(parent: ViewGroup) : RecyclerView.ViewHolder(LinearLayout(parent.context)) {
        private val title = TextView(parent.context)
        private val count = TextView(parent.context)

        init {
            val view = itemView as LinearLayout
            view.orientation = HORIZONTAL
            view.gravity = Gravity.CENTER_VERTICAL
            view.setPadding(18.dp(parent.context), 0, 18.dp(parent.context), 0)
            view.layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, 28.dp(parent.context))
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            title.setTextColor(ContextCompat.getColor(parent.context, R.color.tuicallkit_sheet_text2))
            count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            count.setTextColor(ContextCompat.getColor(parent.context, R.color.tuicallkit_sheet_text3))
            view.addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            view.addView(count)
        }

        fun bind(item: Item.Header) {
            title.text = item.title
            count.text = item.countText
        }
    }

    private inner class RowHolder(parent: ViewGroup) : RecyclerView.ViewHolder(FrameLayout(parent.context)) {
        private val card = itemView as FrameLayout
        private val avatar = ImageView(parent.context)
        private val nameLabel = TextView(parent.context)
        private val idLabel = TextView(parent.context)
        private val tagContainer = FrameLayout(parent.context)
        private val tagLabel = TextView(parent.context)
        private val tick = TextView(parent.context)
        private val separator = View(parent.context)

        init {
            card.layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, 62.dp(parent.context))
            val row = LinearLayout(parent.context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(12.dp(parent.context), 8.dp(parent.context), 12.dp(parent.context), 8.dp(parent.context))
            }
            avatar.scaleType = ImageView.ScaleType.CENTER_CROP
            avatar.clipToOutline = true
            avatar.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 19f.dp(parent.context).toFloat())
                }
            }
            row.addView(avatar, LinearLayout.LayoutParams(38.dp(parent.context), 38.dp(parent.context)))
            val info = LinearLayout(parent.context).apply { orientation = VERTICAL }
            val nameRow = LinearLayout(parent.context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            nameLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            nameLabel.maxLines = 1
            nameLabel.ellipsize = TextUtils.TruncateAt.END
            tagLabel.setText(R.string.tuicallkit_invite_friend_tag)
            tagLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            tagLabel.gravity = Gravity.CENTER
            tagLabel.setPadding(7.dp(parent.context), 0, 7.dp(parent.context), 0)
            tagContainer.addView(tagLabel, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 18.dp(parent.context)))
            nameRow.addView(nameLabel, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            idLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            idLabel.setTextColor(ContextCompat.getColor(parent.context, R.color.tuicallkit_sheet_text3))
            idLabel.maxLines = 1
            idLabel.ellipsize = TextUtils.TruncateAt.END
            info.addView(nameRow)
            info.addView(idLabel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = 2.dp(parent.context)
            })
            row.addView(info, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 10.dp(parent.context)
            })
            row.addView(tagContainer, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 18.dp(parent.context)).apply {
                marginStart = 8.dp(parent.context)
            })
            tick.text = "✓"
            tick.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            tick.typeface = android.graphics.Typeface.DEFAULT_BOLD
            tick.gravity = Gravity.CENTER
            row.addView(tick, LinearLayout.LayoutParams(20.dp(parent.context), 20.dp(parent.context)).apply {
                marginStart = 10.dp(parent.context)
            })
            card.addView(row, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            separator.setBackgroundColor(ContextCompat.getColor(parent.context, R.color.tuicallkit_sheet_line))
            card.addView(separator, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1.dp(parent.context), Gravity.BOTTOM).apply {
                marginStart = 60.dp(parent.context)
            })
        }

        fun bind(item: Item.ContactRow, isPicked: Boolean, isBusy: Boolean) {
            val row = item.row
            nameLabel.text = row.displayName
            idLabel.text = "User ID: ${row.userID}"
            tagContainer.isVisible = row.showsFriendTag
            nameLabel.setTextColor(ContextCompat.getColor(card.context, if (isBusy) R.color.tuicallkit_sheet_text3 else R.color.tuicallkit_sheet_text))
            tagLabel.setTextColor(ContextCompat.getColor(card.context, if (isBusy) R.color.tuicallkit_sheet_text3 else R.color.tuicallkit_brand))
            tagContainer.background = roundDrawable(ContextCompat.getColor(card.context, if (isBusy) R.color.tuicallkit_sheet_tag_background else R.color.tuicallkit_brand_light), 9f)
            avatar.alpha = if (isBusy) 0.5f else 1f
            val selected = isPicked || isBusy
            val fill = ContextCompat.getColor(card.context, if (isBusy) R.color.tuicallkit_sheet_text3 else R.color.tuicallkit_brand)
            tick.setTextColor(if (selected) Color.WHITE else Color.TRANSPARENT)
            tick.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (selected) setColor(fill) else setColor(Color.TRANSPARENT)
                setStroke(1.5f.dp(card.context), if (selected) fill else Color.rgb(220, 223, 227))
            }
            card.background = GradientDrawable().apply {
                setColor(Color.WHITE)
                val radius = 12f.dp(card.context).toFloat()
                cornerRadii = floatArrayOf(
                    if (item.isFirst) radius else 0f, if (item.isFirst) radius else 0f,
                    if (item.isFirst) radius else 0f, if (item.isFirst) radius else 0f,
                    if (item.isLast) radius else 0f, if (item.isLast) radius else 0f,
                    if (item.isLast) radius else 0f, if (item.isLast) radius else 0f
                )
            }
            (card.layoutParams as? RecyclerView.LayoutParams)?.let {
                it.marginStart = 16.dp(card.context)
                it.marginEnd = 16.dp(card.context)
                card.layoutParams = it
            }
            separator.isVisible = !item.isLast
            avatar.tag = row.userID
            Glide.with(avatar).clear(avatar)
            avatar.setImageResource(R.drawable.tuicallkit_default_avatar)
            if (!row.avatarURL.isNullOrEmpty()) {
                Glide.with(avatar).load(row.avatarURL).into(avatar)
            } else {
                CallKitContactLoader.load(listOf(row.userID)) { _, _, _, bitmap ->
                    if (bitmap != null && avatar.tag == row.userID) avatar.setImageBitmap(bitmap)
                }
            }
        }
    }
}

private const val ERR_USER_NOT_FOUND = 70107
