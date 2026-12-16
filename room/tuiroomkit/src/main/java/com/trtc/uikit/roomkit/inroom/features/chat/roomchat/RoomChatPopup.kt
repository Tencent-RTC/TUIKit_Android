package com.trtc.uikit.roomkit.inroom.features.chat.roomchat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.dialog.RoomDialog
import com.trtc.uikit.roomkit.base.error.ErrorLocalized
import com.trtc.uikit.roomkit.base.popup.RoomPopup
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.toast.RoomToast
import com.trtc.uikit.roomkit.base.util.dp
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.message.ImageMessagePayload
import io.trtc.tuikit.atomicxcore.api.message.MessageActionStore
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageListStore
import io.trtc.tuikit.atomicxcore.api.message.MessageStatus
import io.trtc.tuikit.atomicxcore.api.message.TextMessagePayload
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class RoomChatPopup @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var onPickImage: (() -> Unit)? = null
    var onDismiss: (() -> Unit)? = null

    private var popup: RoomPopup? = null
    private val chatContent: View
    private val titleText: TextView
    private val recyclerView: RecyclerView
    private val emptyView: View
    private val emptyIcon: ImageView
    private val emptyText: TextView
    private val divider: View
    private val jumpLatestButton: ImageButton
    private val chatInputView: RoomChatInputView
    private val layoutManager: LinearLayoutManager
    private val adapter = RoomChatAdapter(
        onRetry = { message -> confirmResend(message) },
        onLongPress = { message, anchor -> showMessageActions(message, anchor) },
        onImageClick = { payload -> presentImagePreview(payload) },
        onReedit = { text -> handleReedit(text) },
    )

    private var roomID = ""
    private var messageListStore: MessageListStore? = null
    private var participantStore: RoomParticipantStore? = null
    private var subscribeJob: Job? = null
    private var messages: List<MessageInfo> = emptyList()
    private var participants: Map<String, RoomParticipant> = emptyMap()
    private var hasRequestedInitial = false
    private var isInitialLoading = true
    private var isLoadingOlder = false
    private var isPinnedToBottom = true
    private var olderAnchorMessageID: String? = null
    private var olderAnchorPreviousIndex = -1
    private var olderAnchorOffset = 0
    private var actionPopup: RoomChatActionPopoverView? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_chat_view, this, true)
        chatContent = getChildAt(0)
        titleText = findViewById(R.id.chat_title)
        recyclerView = findViewById(R.id.message_recycler)
        emptyView = findViewById(R.id.empty_view)
        emptyIcon = (emptyView as ViewGroup).getChildAt(0) as ImageView
        emptyText = (emptyView as ViewGroup).getChildAt(1) as TextView
        divider = (chatContent as ViewGroup).getChildAt(2)
        jumpLatestButton = findViewById(R.id.jump_latest_button)
        chatInputView = findViewById(R.id.chat_input)
        layoutManager = LinearLayoutManager(context)
        recyclerView.layoutManager = layoutManager
        recyclerView.adapter = adapter
        setupBindings()
        RoomTheme.bind(this, ::applyTheme)
    }

    fun bind(roomID: String) {
        chatInputView.bind(roomID)
        if (this.roomID != roomID) {
            this.roomID = roomID
            hasRequestedInitial = false
            isInitialLoading = true
            messages = emptyList()
            participants = emptyMap()
            val conversationID = "group_$roomID"
            messageListStore = MessageListStore.create(conversationID)
            participantStore = RoomParticipantStore.create(roomID)
        }
        if (isAttachedToWindow) {
            observeStores()
            loadInitialMessages()
            ensureHistoryFillsViewport()
        }
    }

    fun show(roomID: String) {
        if (popup != null) return
        (parent as? ViewGroup)?.removeView(this)
        bind(roomID)
        val popup = RoomPopup(context)
        popup.setContentView(this)
        popup.onDismiss = {
            if (this.popup === popup) this.popup = null
            actionPopup?.close(false)
            actionPopup = null
            onDismiss?.invoke()
        }
        this.popup = popup
        popup.show()
    }

    fun dismiss() {
        popup?.dismiss()
    }

    fun sendImage(path: String, width: Int, height: Int) {
        chatInputView.sendImage(path, width, height)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyTheme()
        if (roomID.isNotBlank()) {
            observeStores()
            loadInitialMessages()
            ensureHistoryFillsViewport()
        }
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        actionPopup?.close(false)
        actionPopup = null
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        chatContent.setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_bg_surface))
        titleText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        emptyIcon.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_image_chat_empty))
        emptyText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        divider.setBackgroundColor(ContextCompat.getColor(context, R.color.roomkit_border))
        jumpLatestButton.background = AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_chat_jump)
        jumpLatestButton.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_collapse))
        adapter.applyTheme(recyclerView)
    }

    private fun setupBindings() {
        jumpLatestButton.setOnClickListener { scrollToBottom(true) }
        chatInputView.onSendStateChange = { sending ->
            isPinnedToBottom = true
            if (!sending) recyclerView.post { scrollToBottom(false) }
        }
        chatInputView.onPickImage = {
            if (!chatInputView.isSending && !chatInputView.isChatMuted) onPickImage?.invoke()
        }
        chatInputView.onLayoutChange = {
            if (isPinnedToBottom) recyclerView.post { scrollToBottom(false) }
        }
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                actionPopup?.close(false)
                if (isInitialLoading) return
                updatePinnedState()
                if (!recyclerView.canScrollVertically(-1)) loadOlderMessages()
            }
        })
    }

    private fun handleReedit(text: String) {
        chatInputView.setDraft(text)
    }

    private fun observeStores() {
        subscribeJob?.cancel()
        val messageStore = messageListStore ?: return
        val participants = participantStore ?: return
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            launch { messageStore.state.messageList.collect { updateMessages(it) } }
            launch {
                participants.state.participantList.collect { list ->
                    this@RoomChatPopup.participants = list.associateBy { it.userID }
                    refreshMessages()
                }
            }
        }
    }

    private fun loadInitialMessages() {
        if (hasRequestedInitial) return
        val store = messageListStore ?: return
        hasRequestedInitial = true
        isInitialLoading = true
        store.loadMessages(null, completion { code, desc ->
            isInitialLoading = false
            if (code != null) {
                hasRequestedInitial = false
                ErrorLocalized.showError(context, code, desc.orEmpty())
            }
            updateEmptyState()
            scrollToBottom(false)
            ensureHistoryFillsViewport()
        })
    }

    private fun refreshMessages() {
        actionPopup?.close(false)
        adapter.updateData(messages, participants)
    }

    private fun updateMessages(source: List<MessageInfo>) {
        val filtered = source.filter { message ->
            if (message.status == MessageStatus.DELETED) return@filter false
            if (message.status == MessageStatus.REVOKED) return@filter true
            message.messagePayload is TextMessagePayload || message.messagePayload is ImageMessagePayload
        }
        val wasPinned = isPinnedToBottom
        val appendedBySelf = filtered.size > messages.size && filtered.lastOrNull()?.isSentBySelf == true
        messages = filtered
        refreshMessages()
        updateEmptyState()
        recyclerView.post {
            if (!restoreOlderAnchor()) {
                if (wasPinned || appendedBySelf) {
                    if (appendedBySelf) isPinnedToBottom = true
                    scrollToBottom(false)
                }
            }
            updateJumpButton()
        }
    }

    private fun loadOlderMessages() {
        val store = messageListStore ?: return
        if (isInitialLoading || isLoadingOlder || !store.state.hasOlderMessages.value) return
        captureOlderAnchor()
        isLoadingOlder = true
        store.loadOlderMessages(completion { code, desc ->
            isLoadingOlder = false
            if (code != null) {
                olderAnchorMessageID = null
                ErrorLocalized.showError(context, code, desc.orEmpty())
            } else {
                recyclerView.post { ensureHistoryFillsViewport() }
            }
        })
    }

    private fun captureOlderAnchor() {
        val position = layoutManager.findFirstVisibleItemPosition()
        val view = layoutManager.findViewByPosition(position)
        olderAnchorMessageID = messages.getOrNull(position)?.msgID
        olderAnchorPreviousIndex = position
        olderAnchorOffset = view?.top?.minus(recyclerView.paddingTop) ?: 0
    }

    private fun restoreOlderAnchor(): Boolean {
        val anchorID = olderAnchorMessageID ?: return false
        val position = messages.indexOfFirst { it.msgID == anchorID }
        if (position < 0 || position <= olderAnchorPreviousIndex) return false
        layoutManager.scrollToPositionWithOffset(position, olderAnchorOffset)
        olderAnchorMessageID = null
        olderAnchorPreviousIndex = -1
        return true
    }

    private fun ensureHistoryFillsViewport() {
        val store = messageListStore ?: return
        if (isInitialLoading || isLoadingOlder || messages.isEmpty() || !store.state.hasOlderMessages.value) return
        recyclerView.post {
            val allVisible = layoutManager.findFirstVisibleItemPosition() == 0 &&
                layoutManager.findLastVisibleItemPosition() == messages.lastIndex
            if (allVisible) loadOlderMessages()
        }
    }

    private fun presentImagePreview(payload: ImageMessagePayload) {
        val preview = LayoutInflater.from(context)
            .inflate(R.layout.roomkit_chat_image_preview, this, false) as RoomChatImagePreviewView
        preview.setImage(payload)
        RoomDialog.Builder(context)
            .title(context.getString(R.string.roomkit_room_chat_image_preview))
            .contentView(preview)
            .closable(true)
            .show()
    }

    private fun resend(message: MessageInfo) {
        chatInputView.resend(message)
    }

    private fun confirmResend(message: MessageInfo) {
        RoomDialog.Builder(context)
            .message(context.getString(R.string.roomkit_room_chat_resend_confirm_message))
            .primaryAction(context.getString(R.string.roomkit_room_chat_retry)) { resend(message) }
            .secondaryAction(context.getString(R.string.roomkit_room_common_cancel))
            .show()
    }

    private fun showMessageActions(message: MessageInfo, anchor: View) {
        if (message.status == MessageStatus.REVOKED || message.status == MessageStatus.SENDING) return
        actionPopup?.close(false)
        val actions = mutableListOf<RoomChatPopoverAction>()
        if (message.messagePayload is TextMessagePayload) {
            actions.add(chatAction(RoomChatMessageAction.COPY, message, R.drawable.roomkit_icon_copy))
        }
        if (message.isSentBySelf &&
            (message.status == MessageStatus.SEND_FAIL || message.status == MessageStatus.VIOLATION)
        ) {
            actions.add(chatAction(RoomChatMessageAction.RETRY, message, R.drawable.roomkit_icon_retry))
        }
        if (message.isSentBySelf && message.status == MessageStatus.SEND_SUCCESS) {
            actions.add(chatAction(RoomChatMessageAction.REVOKE, message, R.drawable.roomkit_icon_recall))
        }
        actions.add(
            chatAction(RoomChatMessageAction.DELETE, message, R.drawable.roomkit_icon_delete, isDestructive = true),
        )
        val popover = RoomChatActionPopoverView(anchor, actions)
        popover.onDismiss = { actionPopup = null }
        actionPopup = popover
        popover.show(this)
    }

    private fun chatAction(
        action: RoomChatMessageAction,
        message: MessageInfo,
        iconRes: Int,
        isDestructive: Boolean = false,
    ): RoomChatPopoverAction {
        val titleRes = when (action) {
            RoomChatMessageAction.COPY -> R.string.roomkit_room_common_copy
            RoomChatMessageAction.RETRY -> R.string.roomkit_room_chat_retry
            RoomChatMessageAction.REVOKE -> R.string.roomkit_room_chat_recall
            RoomChatMessageAction.DELETE -> R.string.roomkit_room_chat_delete
        }
        return RoomChatPopoverAction(context.getString(titleRes), iconRes, isDestructive) {
            performAction(action, message)
        }
    }

    private fun performAction(action: RoomChatMessageAction, message: MessageInfo) {
        actionPopup?.close(false)
        actionPopup = null
        when (action) {
            RoomChatMessageAction.COPY -> copyMessage(message)
            RoomChatMessageAction.RETRY -> confirmResend(message)
            RoomChatMessageAction.REVOKE -> MessageActionStore.create(message).revoke(actionCompletion())
            RoomChatMessageAction.DELETE -> MessageActionStore.create(message).delete(actionCompletion())
        }
    }

    private fun copyMessage(message: MessageInfo) {
        val text = (message.messagePayload as? TextMessagePayload)?.text ?: return
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.roomkit_room_chat_title), text))
        RoomToast.show(context, context.getString(R.string.roomkit_room_common_copied))
    }

    private fun actionCompletion(): CompletionHandler = completion { code, desc ->
        if (code != null) ErrorLocalized.showError(context, code, desc.orEmpty())
    }

    private fun updatePinnedState() {
        val lastPosition = layoutManager.findLastVisibleItemPosition()
        val lastView = layoutManager.findViewByPosition(lastPosition)
        isPinnedToBottom = messages.isNotEmpty() && lastPosition >= messages.lastIndex &&
            lastView != null && lastView.bottom <= recyclerView.height + context.dp(32)
        updateJumpButton()
    }

    private fun scrollToBottom(animated: Boolean) {
        if (messages.isEmpty()) return
        if (animated) recyclerView.smoothScrollToPosition(messages.lastIndex)
        else recyclerView.scrollToPosition(messages.lastIndex)
        isPinnedToBottom = true
        updateJumpButton()
    }

    private fun updateJumpButton() {
        jumpLatestButton.visibility = if (isPinnedToBottom || messages.isEmpty()) GONE else VISIBLE
    }

    private fun updateEmptyState() {
        emptyView.visibility = if (messages.isEmpty() && !isInitialLoading) VISIBLE else GONE
    }

    private fun completion(callback: (Int?, String?) -> Unit): CompletionHandler {
        return object : CompletionHandler {
            override fun onSuccess() {
                post { callback(null, null) }
            }

            override fun onFailure(code: Int, desc: String) {
                post { callback(code, desc) }
            }
        }
    }
}

private enum class RoomChatMessageAction { COPY, RETRY, REVOKE, DELETE }
