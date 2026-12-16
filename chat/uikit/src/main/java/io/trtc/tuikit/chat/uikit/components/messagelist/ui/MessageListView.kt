package io.trtc.tuikit.chat.uikit.components.messagelist.ui
import android.content.res.ColorStateList
import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.cardview.widget.CardView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.ConversationIDUtil
import io.trtc.tuikit.chat.uikit.components.common.EventBus
import io.trtc.tuikit.chat.uikit.components.common.findLifecycleOwner
import io.trtc.tuikit.chat.uikit.components.common.onEvent
import io.trtc.tuikit.chat.uikit.components.chatbot.ChatbotConversationController
import io.trtc.tuikit.chat.uikit.components.chatbot.ChatbotConversationPolicy
import io.trtc.tuikit.chat.uikit.components.chatbot.ChatbotPlaceholderMessageFactory
import io.trtc.tuikit.chat.uikit.components.messagelist.background.MessageListBackgroundView
import io.trtc.tuikit.chat.uikit.components.messagelist.background.MmkvChatBackgroundStore
import io.trtc.tuikit.chat.uikit.components.messagelist.adapter.MessageListAdapter
import io.trtc.tuikit.chat.uikit.components.messagelist.config.ChatMessageListConfig
import io.trtc.tuikit.chat.uikit.components.messagelist.config.MessageListBackground
import io.trtc.tuikit.chat.uikit.components.messagelist.config.MessageListConfigProtocol
import io.trtc.tuikit.chat.uikit.components.messagelist.config.messageRenderRules
import io.trtc.tuikit.chat.uikit.components.messagelist.listen.ListenPlaybackBar
import io.trtc.tuikit.chat.uikit.components.messagelist.model.MessageCustomAction
import io.trtc.tuikit.chat.uikit.components.messagelist.model.MessageCustomActionContext
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.forward.ForwardTargetSelectorDialog
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.layout.MessageListBoundaryPagingPolicy
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.layout.MessageListLocateCoordinator
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.layout.MessageListLayoutManager
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.popups.AuxiliaryTextLongPressPopup
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.popups.MessageLongPressPopup
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.reactions.ReactionEmojiPickerDialog
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.readreceipts.MessageListReadReceiptController
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.readreceipts.MessageReadReceiptDialog
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.selection.MessageListSelectionController
import io.trtc.tuikit.chat.uikit.components.common.findViewModelStoreOwner
import io.trtc.tuikit.chat.uikit.components.messagelist.viewmodel.MessageListViewModel
import io.trtc.tuikit.chat.uikit.components.messagelist.viewmodel.MessageListViewModelFactory
import io.trtc.tuikit.chat.uikit.components.messagelist.viewmodel.composeMessageLongPressActions
import io.trtc.tuikit.chat.uikit.components.widgets.ChatAlertDialog
import io.trtc.tuikit.chat.uikit.components.widgets.cancelButton
import io.trtc.tuikit.chat.uikit.components.widgets.confirmButton
import io.trtc.tuikit.chat.uikit.components.widgets.ChatToast
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.message.MessageEvent
import io.trtc.tuikit.atomicxcore.api.message.MessageForwardType
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageListStore
import io.trtc.tuikit.atomicxcore.api.message.MessageQuoteInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore

class MessageListView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ConstraintLayout(context, attrs, defStyleAttr) {

    private companion object {
        const val MENTION_LOCATE_MAX_LOAD_COUNT = 20
        const val UNREAD_CLEAR_DEBOUNCE_MS = 300L
        const val LATEST_RELOAD_TIMEOUT_MS = 15_000L
    }

    private val backgroundView: MessageListBackgroundView
    private val recyclerView: RecyclerView
    private val loadingOlderView: ProgressBar
    private val loadingNewerView: ProgressBar
    private val floatingEntryCard: CardView
    private val floatingEntryIconView: ImageView
    private val floatingEntryTextView: TextView
    private val joinCallBannerContainer: FrameLayout
    private val multiSelectBarContainer: FrameLayout
    private val listenPlaybackBar: ListenPlaybackBar
    private lateinit var adapter: MessageListAdapter
    private lateinit var viewModel: MessageListViewModel
    private var viewScope: CoroutineScope? = null
    private var isAdapterDataObserverRegistered = false
    private val requestAlignmentRunnable: Runnable
    private val adapterDataObserver: RecyclerView.AdapterDataObserver

    private var onMultiSelectStateChanged: (Boolean) -> Unit = {}
    private var onUserClick: (String) -> Unit = {}

    fun exitMultiSelectMode() {
        if (::viewModel.isInitialized) {
            viewModel.exitMultiSelectMode()
        }
    }

    private var joinCallBannerTopInset: Int = 0

    private fun applyJoinCallBannerTopInset() {
        val targetTopPadding = if (loadingOlderView.visibility == View.VISIBLE) 0 else joinCallBannerTopInset
        if (recyclerView.paddingTop != targetTopPadding) {
            recyclerView.setPadding(
                recyclerView.paddingLeft,
                targetTopPadding,
                recyclerView.paddingRight,
                recyclerView.paddingBottom
            )
            requestAlignment()
        }
        val lp = loadingOlderView.layoutParams as? ViewGroup.MarginLayoutParams
        val targetTopMargin = dpToPx(8f) + joinCallBannerTopInset
        if (lp != null && lp.topMargin != targetTopMargin) {
            lp.topMargin = targetTopMargin
            loadingOlderView.layoutParams = lp
        }
    }

    /** Space kept below the newest message so views floating over the list bottom don't cover it. */
    fun setContentBottomInset(inset: Int) {
        if (recyclerView.paddingBottom == inset) return
        recyclerView.setPadding(recyclerView.paddingLeft, recyclerView.paddingTop, recyclerView.paddingRight, inset)
        applyFloatingEntryLayout()
    }

    private fun floatingEntryBottomMargin(): Int {
        val base = dpToPx(MessageListFloatingEntryStyle.MARGIN_BOTTOM_DP.toFloat())
        val inset = recyclerView.paddingBottom
        return if (inset > 0) {
            inset + dpToPx(MessageListFloatingEntryStyle.OVERLAY_CLEARANCE_DP.toFloat())
        } else {
            base
        }
    }

    fun isInMultiSelectMode(): Boolean {
        return ::viewModel.isInitialized && viewModel.isMultiSelectMode.value
    }

    private var config: MessageListConfigProtocol = ChatMessageListConfig()
    private val themeStore = ChatThemeStore.shared(context)
    private val chatBackgroundStore by lazy { MmkvChatBackgroundStore(context) }
    private val joinCallBannerController: MessageListJoinCallBannerController
    private val locateCoordinator: MessageListLocateCoordinator
    private val readReceiptController: MessageListReadReceiptController
    private val selectionController: MessageListSelectionController
    private val floatingEntryStateController = MessageListFloatingEntryStateController()
    private val boundaryPagingPolicy = MessageListBoundaryPagingPolicy()
    private var isUserScrollSession = false
    private var suppressLatestAutoScrollFromMessageId: String? = null
    private val clearSuppressedLatestAutoScrollRunnable = Runnable {
        suppressLatestAutoScrollFromMessageId = null
    }
    private var scrollToLatestAfterReload = false
    private var isReloadingLatest = false
    private var latestReloadSucceeded = false
    private var retainHasMoreNewerUntilLatestReload = false
    private var latestReloadRequestId = 0L
    private val latestReloadTimeoutRunnable = Runnable {
        if (isReloadingLatest) {
            isReloadingLatest = false
            latestReloadSucceeded = false
            scrollToLatestAfterReload = false
            updateFloatingEntryForScroll()
        }
    }
    private var currentConversationID: String? = null
    private var chatbotController: ChatbotConversationController? = null
    private var hostLifecycleOwner: LifecycleOwner? = null
    private var hostLifecycleObserver: DefaultLifecycleObserver? = null
    private var isHostResumed = false
    private var isResumedAndShown = false
    private var hasPendingDebouncedUnreadClear = false
    private val debounceClearUnreadRunnable = Runnable {
        hasPendingDebouncedUnreadClear = false
        if (isResumedAndShown && ::viewModel.isInitialized) {
            viewModel.clearConversationUnreadCount()
        }
    }

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        LayoutInflater.from(context).inflate(R.layout.message_list_view, this, true)
        backgroundView = findViewById(R.id.message_list_background_view)
        recyclerView = findViewById(R.id.message_list_recycler_view)
        recyclerView.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        loadingOlderView = findViewById(R.id.message_list_loading_older)
        loadingNewerView = findViewById(R.id.message_list_loading_newer)
        applyLoadingIndicatorTint(themeStore.themeState.value.colors)
        floatingEntryCard = findViewById(R.id.message_list_floating_entry_card)
        floatingEntryIconView = findViewById(R.id.message_list_floating_entry_icon)
        floatingEntryTextView = findViewById(R.id.message_list_floating_entry_text)
        joinCallBannerContainer = findViewById(R.id.message_list_join_call_banner)
        multiSelectBarContainer = findViewById(R.id.message_list_multi_select_bar)
        listenPlaybackBar = findViewById(R.id.message_list_listen_playback_bar)
        listenPlaybackBar.setOnCloseClickListener {
            if (::viewModel.isInitialized) {
                viewModel.stopListenFromHere()
            }
        }
        backgroundView.setDefaultBackgroundColor(
            themeStore.themeState.value.colors.bgColorDefault
        )
        requestAlignmentRunnable = Runnable { recyclerView.requestLayout() }
        adapterDataObserver = object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() {
                requestAlignment()
            }

            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                requestAlignment()
            }

            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
                requestAlignment()
            }

            override fun onItemRangeChanged(positionStart: Int, itemCount: Int) {
                requestAlignment()
            }

            override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) {
                requestAlignment()
            }
        }
        joinCallBannerController = MessageListJoinCallBannerController(
            context = context,
            container = joinCallBannerContainer,
            onCollapsedHeightChanged = { height ->
                joinCallBannerTopInset = height
                applyJoinCallBannerTopInset()
            }
        )
        locateCoordinator = MessageListLocateCoordinator(
            recyclerView = recyclerView,
            adapterProvider = { if (::adapter.isInitialized) adapter else null }
        )
        readReceiptController = MessageListReadReceiptController(recyclerView)
        selectionController = MessageListSelectionController(
            context = context,
            container = multiSelectBarContainer,
            selectedMessagesProvider = {
                if (::viewModel.isInitialized) viewModel.selectedMessages.value else emptySet()
            },
            onDeleteSelectedMessages = {
                if (::viewModel.isInitialized) {
                    viewModel.deleteSelectedMessages()
                }
            },
            onExitMultiSelectMode = {
                if (::viewModel.isInitialized) {
                    viewModel.exitMultiSelectMode()
                }
            },
            onForwardSelectedMessages = { selectedMessages, forwardType ->
                viewModel.forwardType = forwardType
                showForwardTargetSelector(
                    onConfirm = { conversationIDs ->
                        performMessageForward(
                            messages = selectedMessages,
                            conversationIDs = conversationIDs,
                            exitMultiSelect = true
                        )
                    },
                    onDismiss = {}
                )
            }
        )
        applyFloatingEntryLayout()
        applyFloatingEntryTheme()
        floatingEntryCard.setOnClickListener {
            handleFloatingEntryClick(floatingEntryStateController.currentEntry() ?: return@setOnClickListener)
        }

        val layoutManager = MessageListLayoutManager(context)
        recyclerView.layoutManager = layoutManager
        recyclerView.itemAnimator = DefaultItemAnimator().apply {
            supportsChangeAnimations = false
        }
        recyclerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applyAlignmentImmediately()
            locateCoordinator.schedulePendingLocateHighlight()
        }

        val gestureDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    val isMessageTouchTargetHit =
                        MessageListTouchTargetHitTester.isMessageTouchTargetHit(recyclerView, e)
                    if (!isMessageTouchTargetHit) {
                        postBlankAreaClickEvent()
                        collapseListenPlaybackBar()
                    }
                    return false
                }
            }
        )
        recyclerView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                gestureDetector.onTouchEvent(e)
                return false
            }
        })
    }

    fun setup(
        conversationID: String,
        config: MessageListConfigProtocol = ChatMessageListConfig(),
        locateMessage: MessageInfo? = null,
        onMultiSelectStateChanged: (Boolean) -> Unit = {},
        onUserClick: (String) -> Unit = {}
    ) {
        setupInternal(
            conversationID = conversationID,
            config = config,
            locateMessage = locateMessage,
            chatbotController = null,
            onMultiSelectStateChanged = onMultiSelectStateChanged,
            onUserClick = onUserClick
        )
    }

    internal fun setupWithChatbot(
        conversationID: String,
        config: MessageListConfigProtocol,
        locateMessage: MessageInfo?,
        chatbotController: ChatbotConversationController,
        onMultiSelectStateChanged: (Boolean) -> Unit = {},
        onUserClick: (String) -> Unit = {}
    ) {
        setupInternal(
            conversationID = conversationID,
            config = config,
            locateMessage = locateMessage,
            chatbotController = chatbotController,
            onMultiSelectStateChanged = onMultiSelectStateChanged,
            onUserClick = onUserClick
        )
    }

    private fun setupInternal(
        conversationID: String,
        config: MessageListConfigProtocol,
        locateMessage: MessageInfo?,
        chatbotController: ChatbotConversationController?,
        onMultiSelectStateChanged: (Boolean) -> Unit,
        onUserClick: (String) -> Unit
    ) {
        this.config = config
        currentConversationID = conversationID
        this.chatbotController = chatbotController
        this.onMultiSelectStateChanged = onMultiSelectStateChanged
        this.onUserClick = onUserClick
        locateCoordinator.reset(locateMessage?.msgID)
        recyclerView.removeCallbacks(requestAlignmentRunnable)
        boundaryPagingPolicy.reset()
        isUserScrollSession = false
        clearSuppressedLatestAutoScroll()
        resetLatestReloadState()
        floatingEntryStateController.reset()
        refreshFloatingEntry()

        cleanupBinding()

        val messageListStore = MessageListStore.create(conversationID)
        val owner = context.findViewModelStoreOwner()
            ?: error("MessageListView requires a ViewModelStoreOwner host context.")
        val viewModelKey = buildViewModelKey(conversationID, locateMessage)
        viewModel = ViewModelProvider(
            owner,
            MessageListViewModelFactory(
                messageListStore = messageListStore,
                conversationID = conversationID,
                locateMessage = locateMessage,
                messageListConfig = config
            )
        ).get(viewModelKey, MessageListViewModel::class.java)

        val resolver = MessageRendererResolver(
            customRules = config.messageRenderRules()
        )
        val renderActions = createMessageRenderActions()

        adapter = MessageListAdapter(
            context = context,
            viewModel = viewModel,
            config = config,
            onItemLongClick = { message, anchorView ->
                showLongPressMenu(message, anchorView)
            },
            onAuxiliaryTextLongClick = { message, anchorView, actions ->
                showAuxiliaryTextLongPressMenu(message, anchorView, actions)
            },
            onUserClick = { userID ->
                onUserClick(userID)
            },
            onUserLongClick = { message, userID ->
                postUserLongPressEvent(message, userID)
            },
            onQuoteClick = { sourceMessage, quoteInfo ->
                locateQuotedMessage(sourceMessage, quoteInfo)
            },
            showMessageReadReceipt = config.isShowReadReceipt,
            resolver = resolver,
            renderActions = renderActions
        )
        recyclerView.adapter = adapter
        adapter.registerAdapterDataObserver(adapterDataObserver)
        isAdapterDataObserverRegistered = true
        recyclerView.addOnScrollListener(scrollListener)
        requestAlignment()
        recyclerView.addOnChildAttachStateChangeListener(locateCoordinator.childAttachStateChangeListener)
        applyMessageListBackground()
        joinCallBannerController.bind(conversationID)
        requestInitialMentionEntry(conversationID)

        if (isAttachedToWindow) {
            bindHostLifecycle()
            bindViewModel()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!::viewModel.isInitialized) {
            return
        }
        currentConversationID?.let { joinCallBannerController.bind(it) }
        bindHostLifecycle()
        bindViewModel()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        refreshResumedAndShown()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        refreshResumedAndShown()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        refreshResumedAndShown()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        unbindHostLifecycle()
        recyclerView.removeCallbacks(requestAlignmentRunnable)
        locateCoordinator.cancel()
        readReceiptController.unbind()
        viewScope?.cancel()
        viewScope = null
        joinCallBannerController.release()
        if (::viewModel.isInitialized) {
            viewModel.stopListenFromHere()
            viewModel.stopAudioPlayback()
        }
    }

    fun release() {
        cleanupBinding()
        recyclerView.removeCallbacks(requestAlignmentRunnable)
        recyclerView.adapter = null
    }

    private fun bindViewModel() {
        if (viewScope != null || !::viewModel.isInitialized || !::adapter.isInitialized) {
            return
        }

        viewModel.initializeAudioPlayer()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        viewScope = scope
        readReceiptController.bind(
            viewModel = viewModel,
            isHostActive = isResumedAndShown
        )
        var previousProcessingAuxiliaryTextMessageIds = viewModel.processingAuxiliaryTextMessageIds.value
        var previousHiddenAuxiliaryTextMessageIds = viewModel.hiddenAuxiliaryTextMessageIds.value
        val activeChatbotController = chatbotController

        if (activeChatbotController != null) {
            scope.launch {
                viewModel.messageListState.messageList.collectLatest { messages ->
                    activeChatbotController.onMessagesChanged(messages)
                }
            }
        }

        val displayedMessages = if (activeChatbotController != null && config.enableChatbotReplyPlaceholder) {
            combine(viewModel.messageList, activeChatbotController.state) { messages, _ ->
                withChatbotPlaceholder(messages, activeChatbotController)
            }
        } else {
            viewModel.messageList
        }

        scope.launch {
            displayedMessages.collectLatest { list ->
                removeRecalledNewMessagesFromFloatingEntry(list)
                val currentLatestMessageId = adapter.currentList.firstOrNull()?.msgID
                val newLatestMessageId = list.firstOrNull()?.msgID
                val shouldSuppressLatestAutoScroll =
                    !currentLatestMessageId.isNullOrBlank() &&
                        currentLatestMessageId == suppressLatestAutoScrollFromMessageId &&
                        currentLatestMessageId != newLatestMessageId
                if (shouldSuppressLatestAutoScroll) {
                    clearSuppressedLatestAutoScroll()
                }
                if (!currentLatestMessageId.isNullOrBlank() &&
                    !newLatestMessageId.isNullOrBlank() &&
                    currentLatestMessageId != newLatestMessageId &&
                    !shouldSuppressLatestAutoScroll &&
                    isAtLatestPosition()
                ) {
                    locateCoordinator.requestScrollToLatestMessage(newLatestMessageId)
                }
                val reloadRequestIdForSubmission = latestReloadRequestId
                val submittedSourceList = viewModel.messageList.value
                adapter.submitList(list) {
                    requestAlignment()
                    locateCoordinator.handlePendingLocateMessage(list)
                    locateCoordinator.scrollToPendingMessageIfReady()
                    locateCoordinator.scrollToLatestMessageIfReady()
                    val didCompleteLatestReload =
                        scrollToLatestAfterReload &&
                            latestReloadSucceeded &&
                            reloadRequestIdForSubmission == latestReloadRequestId &&
                            submittedSourceList === viewModel.messageList.value
                    if (didCompleteLatestReload) {
                        removeCallbacks(latestReloadTimeoutRunnable)
                        scrollToLatestAfterReload = false
                        isReloadingLatest = false
                        latestReloadSucceeded = false
                        retainHasMoreNewerUntilLatestReload = false
                        recyclerView.scrollToPosition(0)
                        recyclerView.post { updateFloatingEntryForScroll() }
                    }
                    readReceiptController.postSyncVisibleMessages()
                    if (!didCompleteLatestReload) {
                        updateFloatingEntryForScroll()
                    }
                }
            }
        }

        scope.launch {
            viewModel.loadingState.collectLatest { state ->
                loadingOlderView.visibility = if (state.isLoadingOlder) View.VISIBLE else View.GONE
                loadingNewerView.visibility = if (state.isLoadingNewer) View.VISIBLE else View.GONE
                applyJoinCallBannerTopInset()
            }
        }

        scope.launch {
            viewModel.isMultiSelectMode.collectLatest { isMultiSelect ->
                onMultiSelectStateChanged(isMultiSelect)
                if (isMultiSelect) {
                    selectionController.show()
                } else {
                    selectionController.hide()
                }
                adapter.notifyDataSetChanged()
                requestAlignment()
            }
        }

        scope.launch {
            viewModel.selectedMessages.collectLatest { selected ->
                selectionController.updateSelectedCount(selected.size)
                adapter.notifyDataSetChanged()
            }
        }

        scope.launch {
            viewModel.processingAuxiliaryTextMessageIds.collectLatest { current ->
                val changedIds = changedMessageIds(
                    previous = previousProcessingAuxiliaryTextMessageIds,
                    current = current
                )
                previousProcessingAuxiliaryTextMessageIds = current
                postRefreshMessages(changedIds)
            }
        }

        scope.launch {
            viewModel.hiddenAuxiliaryTextMessageIds.collectLatest { current ->
                val changedIds = changedMessageIds(
                    previous = previousHiddenAuxiliaryTextMessageIds,
                    current = current
                )
                previousHiddenAuxiliaryTextMessageIds = current
                postRefreshMessages(changedIds)
            }
        }

        scope.launch {
            viewModel.translationAtUserNameMessageIds.collectLatest { messageId ->
                postRefreshMessages(listOf(messageId))
            }
        }

        scope.launch {
            viewModel.reactionUsersUpdatedMessageIds.collect { messageId ->
                postRefreshMessages(listOf(messageId))
            }
        }

        scope.launch {
            viewModel.callReadUpdatedMessageIds.collect { messageIds ->
                postRefreshMessages(messageIds)
            }
        }

        scope.launch {
            viewModel.messageEvent.collect { event ->
                when (event) {
                    is MessageEvent.OnReceiveNewMessage -> {
                        scheduleDebouncedUnreadClear()
                        joinCallBannerController.onReceiveNewMessage(event.message)
                        // 最新那条是超长 AI 回复时，「整条完全可见」不成立；
                        // isAtLatestPosition 内部改看是否滚到列表底部。
                        if (isAtLatestPosition()) {
                            locateCoordinator.requestScrollToLatestMessage(event.message.msgID)
                        } else {
                            floatingEntryStateController.onNewMessage(
                                message = event.message,
                                isAtLatest = false
                            )
                            refreshFloatingEntry()
                        }
                    }
                }
            }
        }

        scope.launch {
            viewModel.audioPlayingState.collectLatest {
                adapter.notifyDataSetChanged()
            }
        }

        scope.launch {
            viewModel.listenPlaybackState.collectLatest { state ->
                if (state.isActive) {
                    listenPlaybackBar.render(state.isLoading, state.currentText)
                    listenPlaybackBar.visibility = View.VISIBLE
                } else {
                    listenPlaybackBar.collapse()
                    listenPlaybackBar.visibility = View.GONE
                }
            }
        }

        scope.launch {
            viewModel.onSingleMessageForward.collectLatest { message ->
                if (message != null) {
                    viewModel.forwardType = MessageForwardType.SEPARATE
                    showForwardTargetSelector(
                        onConfirm = { conversationIDs ->
                            performMessageForward(
                                messages = listOf(message),
                                conversationIDs = conversationIDs,
                                exitMultiSelect = false
                            )
                        },
                        onDismiss = {
                            viewModel.clearSingleMessageForward()
                        }
                    )
                }
            }
        }

        scope.launch {
            viewModel.auxiliaryTextForwardContent.collectLatest { text ->
                if (!text.isNullOrBlank()) {
                    showForwardTargetSelector(
                        onConfirm = { conversationIDs ->
                            performAuxiliaryTextForward(text, conversationIDs)
                        },
                        onDismiss = {
                            viewModel.clearAuxiliaryTextForward()
                        }
                    )
                }
            }
        }

        scope.launch {
            viewModel.readReceiptMessage.collectLatest { message ->
                if (message != null) {
                    MessageReadReceiptDialog(
                        context = context,
                        message = message,
                        onUserClick = onUserClick
                    ).apply {
                        setOnDismissListener {
                            viewModel.clearReadReceiptDialog()
                        }
                    }.show()
                }
            }
        }

        scope.launch {
            viewModel.showEmojiPickerForMessage.collectLatest { message ->
                if (message != null) {
                    ReactionEmojiPickerDialog(
                        context = context,
                        message = message,
                        viewModel = viewModel
                    ).apply {
                        setOnDismissListener {
                            viewModel.clearEmojiPicker()
                        }
                    }.show()
                }
            }
        }

        scope.launch {
            themeStore.themeState.collectLatest {
                val colors = it.colors
                backgroundView.setDefaultBackgroundColor(colors.bgColorDefault)
                applyLoadingIndicatorTint(colors)
                applyFloatingEntryTheme()
                listenPlaybackBar.applyColors(colors)
                adapter.notifyDataSetChanged()
                requestAlignment()
            }
        }

        scope.onEvent<Map<*, *>> { event ->
            val source = event["source"] as? String
            val eventType = event["event"] as? String
            if (source == "MessageInput" && eventType == "onInputInteract") {
                if (::adapter.isInitialized && ::viewModel.isInitialized) {
                    handleBackToLatestClick()
                }
            }
            if (source == "ChatSetting" && eventType == "onChatBackgroundChanged") {
                val conversationID = event["conversationID"] as? String
                if (conversationID == currentConversationID && config.background == null) {
                    applyMessageListBackground()
                }
            }
        }
    }

    private fun cleanupBinding() {
        unbindHostLifecycle()
        readReceiptController.unbind()
        locateCoordinator.cancel()
        clearSuppressedLatestAutoScroll()
        isUserScrollSession = false
        resetLatestReloadState()
        viewScope?.cancel()
        viewScope = null
        if (::adapter.isInitialized && isAdapterDataObserverRegistered) {
            adapter.unregisterAdapterDataObserver(adapterDataObserver)
            isAdapterDataObserverRegistered = false
        }
        if (::adapter.isInitialized) {
            recyclerView.removeOnScrollListener(scrollListener)
        }
        recyclerView.removeOnChildAttachStateChangeListener(locateCoordinator.childAttachStateChangeListener)
        joinCallBannerController.release()
    }

    private fun bindHostLifecycle() {
        if (hostLifecycleObserver != null) {
            return
        }
        val owner = findViewTreeLifecycleOwner() ?: context.findLifecycleOwner() ?: return
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                isHostResumed = true
                refreshResumedAndShown()
            }

            override fun onPause(owner: LifecycleOwner) {
                isHostResumed = false
                refreshResumedAndShown()
            }
        }
        hostLifecycleOwner = owner
        hostLifecycleObserver = observer
        owner.lifecycle.addObserver(observer)
        refreshResumedAndShown()
    }

    private fun unbindHostLifecycle() {
        isHostResumed = false
        refreshResumedAndShown()
        val owner = hostLifecycleOwner
        val observer = hostLifecycleObserver
        hostLifecycleOwner = null
        hostLifecycleObserver = null
        if (owner != null && observer != null) {
            owner.lifecycle.removeObserver(observer)
        }
        flushDebouncedUnreadClear()
    }

    private fun refreshResumedAndShown() {
        val active = isHostResumed && isShown
        if (active == isResumedAndShown) {
            return
        }
        isResumedAndShown = active
        readReceiptController.setHostActive(active)
        if (active) {
            cancelDebouncedUnreadClear()
            if (::viewModel.isInitialized) {
                viewModel.syncConversationAsRead()
            }
        } else {
            flushDebouncedUnreadClear()
        }
    }

    private fun scheduleDebouncedUnreadClear() {
        if (!isResumedAndShown || !::viewModel.isInitialized) {
            return
        }
        hasPendingDebouncedUnreadClear = true
        removeCallbacks(debounceClearUnreadRunnable)
        postDelayed(debounceClearUnreadRunnable, UNREAD_CLEAR_DEBOUNCE_MS)
    }

    private fun flushDebouncedUnreadClear() {
        removeCallbacks(debounceClearUnreadRunnable)
        if (!hasPendingDebouncedUnreadClear || !::viewModel.isInitialized) {
            hasPendingDebouncedUnreadClear = false
            return
        }
        hasPendingDebouncedUnreadClear = false
        viewModel.clearConversationUnreadCount()
    }

    private fun cancelDebouncedUnreadClear() {
        removeCallbacks(debounceClearUnreadRunnable)
        hasPendingDebouncedUnreadClear = false
    }

    private fun clearSuppressedLatestAutoScroll() {
        recyclerView.removeCallbacks(clearSuppressedLatestAutoScrollRunnable)
        suppressLatestAutoScrollFromMessageId = null
    }

    private fun resetLatestReloadState() {
        removeCallbacks(latestReloadTimeoutRunnable)
        latestReloadRequestId += 1
        isReloadingLatest = false
        latestReloadSucceeded = false
        retainHasMoreNewerUntilLatestReload = false
        scrollToLatestAfterReload = false
    }

    private fun buildViewModelKey(conversationID: String, locateMessage: MessageInfo?): String {
        return "${MessageListViewModel::class.java.name}:${System.identityHashCode(this)}:" +
            "$conversationID:${locateMessage?.msgID.orEmpty()}"
    }

    private fun postRefreshMessages(messageIds: List<String>) {
        recyclerView.post {
            if (!::adapter.isInitialized || !::viewModel.isInitialized) {
                return@post
            }
            val messages = viewModel.messageList.value
            messageIds.forEach { messageId ->
                val index = messages.indexOfFirst { it.msgID == messageId }
                if (index >= 0) {
                    adapter.notifyItemChanged(index)
                }
            }
        }
    }

    private fun applyMessageListBackground() {
        val persistedBackground = currentConversationID
            ?.let { chatBackgroundStore.getImageUri(it) }
            ?.let { MessageListBackground.Image(it) }
        backgroundView.setMessageListBackground(config.background ?: persistedBackground)
    }

    private fun requestInitialMentionEntry(conversationID: String) {
        if (!ConversationIDUtil.isGroup(conversationID)) {
            return
        }
        viewModel.fetchConversationInfo { conversationInfo ->
            if (currentConversationID != conversationID) {
                return@fetchConversationInfo
            }
            val mentionTarget = MessageListFloatingEntryPolicy.findOldestMentionTarget(
                conversationInfo?.groupAtInfoList.orEmpty()
            )
            floatingEntryStateController.onInitialMentionTarget(
                target = mentionTarget,
                visibility = mentionTarget?.let { mentionTargetVisibility(it) }
                    ?: MessageListMentionTargetVisibility.UNKNOWN
            )
            refreshFloatingEntry()
            if (mentionTarget != null) {
                recyclerView.post {
                    if (currentConversationID == conversationID) {
                        updateFloatingEntryForScroll()
                    }
                }
            }
        }
    }

    private fun hasMoreNewerForNavigation(): Boolean {
        return (::viewModel.isInitialized && viewModel.hasMoreNewerMessage.value) ||
            retainHasMoreNewerUntilLatestReload
    }

    /**
     * 等待机器人回复期间，在列表最新端补一条「AI 正在输入」气泡。
     *
     * 这条消息只存在于提交给 adapter 的这份列表里：不经过 MessageListStore、不写本地库、
     * 不参与登录同步，所以不会像真正插入的本地消息那样在卸载重装后被同步通道重放成
     * 永远转圈的残骸。撤走的条件由 [ChatbotConversationController.placeholderTimestampSeconds]
     * 统一判定——正文到达，或者等待超时。
     */
    private fun withChatbotPlaceholder(
        messages: List<MessageInfo>,
        controller: ChatbotConversationController
    ): List<MessageInfo> {
        val timestampSeconds = controller.placeholderTimestampSeconds(messages) ?: return messages
        val placeholder = ChatbotPlaceholderMessageFactory.create(
            conversationID = controller.conversationID,
            timestampSeconds = timestampSeconds,
            sender = ChatbotPlaceholderMessageFactory.resolveSender(messages)
        )
        return listOf(placeholder) + messages
    }

    private fun requestAlignment() {
        recyclerView.removeCallbacks(requestAlignmentRunnable)
        recyclerView.post(requestAlignmentRunnable)
    }

    private fun applyAlignmentImmediately() {
        recyclerView.removeCallbacks(requestAlignmentRunnable)
        recyclerView.requestLayout()
    }

    private fun isAtLatestPosition(): Boolean {
        if (!::adapter.isInitialized || !::viewModel.isInitialized) {
            return false
        }
        if (hasMoreNewerForNavigation()) {
            return false
        }
        return adapter.itemCount == 0 || locateCoordinator.isScrolledToBottom()
    }

    private fun updateFloatingEntryForScroll() {
        if (!::viewModel.isInitialized) {
            return
        }
        floatingEntryStateController.onMentionTargetVisibilityChanged(
            visibility = currentMentionTargetVisibility()
        )
        floatingEntryStateController.onScroll(
            distanceFromLatestPx = distanceFromLatestMessagePx(),
            viewportHeightPx = recyclerView.height,
            isAtLatest = isAtLatestPosition(),
            hasMoreNewerMessages = hasMoreNewerForNavigation(),
            isReturnMessageCompletelyVisible = isBackToQuoteReturnMessageCompletelyVisible()
        )
        refreshFloatingEntry()
    }

    private fun isBackToQuoteReturnMessageCompletelyVisible(): Boolean {
        val returnMessageId = floatingEntryStateController.currentBackToQuoteReturnMessage()
            ?.msgID
            ?.takeIf { it.isNotBlank() }
            ?: return false
        return isMessageCompletelyVisible(returnMessageId)
    }

    private fun distanceFromLatestMessagePx(): Int {
        if (isAtLatestPosition()) {
            return 0
        }
        return MessageListFloatingEntryPolicy.distanceFromBottomPx(
            scrollRangePx = recyclerView.computeVerticalScrollRange(),
            scrollExtentPx = recyclerView.computeVerticalScrollExtent(),
            scrollOffsetPx = recyclerView.computeVerticalScrollOffset()
        )
    }

    private fun currentMentionTargetVisibility(): MessageListMentionTargetVisibility {
        val target = floatingEntryStateController.currentMentionTarget()
            ?: return MessageListMentionTargetVisibility.UNKNOWN
        return mentionTargetVisibility(target)
    }

    private fun mentionTargetVisibility(target: MessageListMentionTarget): MessageListMentionTargetVisibility {
        if (!::viewModel.isInitialized) {
            return MessageListMentionTargetVisibility.UNKNOWN
        }
        val messages = viewModel.messageList.value
        val targetIndex = messages.indexOfFirst { it.sequence == target.sequence }
        if (targetIndex < 0) {
            return if (messages.isEmpty()) {
                MessageListMentionTargetVisibility.UNKNOWN
            } else {
                MessageListMentionTargetVisibility.HIDDEN
            }
        }
        val layoutManager = recyclerView.layoutManager as? MessageListLayoutManager
            ?: return MessageListMentionTargetVisibility.UNKNOWN
        val firstVisibleItem = layoutManager.findFirstVisibleItemPosition()
        val lastVisibleItem = layoutManager.findLastVisibleItemPosition()
        if (firstVisibleItem == RecyclerView.NO_POSITION || lastVisibleItem == RecyclerView.NO_POSITION) {
            return MessageListMentionTargetVisibility.UNKNOWN
        }
        return if (targetIndex in firstVisibleItem..lastVisibleItem) {
            MessageListMentionTargetVisibility.VISIBLE
        } else {
            MessageListMentionTargetVisibility.HIDDEN
        }
    }

    private fun removeRecalledNewMessagesFromFloatingEntry(messages: List<MessageInfo>) {
        if (!floatingEntryStateController.hasNewMessages()) {
            return
        }
        var removed = false
        messages.forEach { message ->
            if (message.status == MessageStatus.REVOKED &&
                floatingEntryStateController.onMessageRecalled(message.msgID)
            ) {
                removed = true
            }
        }
        if (removed) {
            refreshFloatingEntry()
        }
    }

    private fun refreshFloatingEntry() {
        val entry = floatingEntryStateController.currentEntry()
        if (entry == null) {
            floatingEntryCard.visibility = View.GONE
            return
        }

        floatingEntryTextView.text = floatingEntryText(entry)
        floatingEntryIconView.rotation = MessageListFloatingEntryPolicy.iconRotationDegrees(entry)
        floatingEntryCard.visibility = View.VISIBLE
    }

    private fun floatingEntryText(entry: MessageListFloatingEntry): String {
        return when (entry) {
            MessageListFloatingEntry.BackToLatest -> {
                context.getString(R.string.message_list_floating_back_to_latest)
            }
            is MessageListFloatingEntry.NewMessages -> {
                resources.getQuantityString(
                    R.plurals.message_list_floating_new_messages,
                    entry.count,
                    entry.count
                )
            }
            is MessageListFloatingEntry.Mention -> {
                when (entry.target.kind) {
                    MessageListMentionKind.AT_ALL -> context.getString(R.string.message_list_floating_at_all)
                    MessageListMentionKind.AT_ME -> context.getString(
                        R.string.message_list_floating_someone_mentioned_me
                    )
                    else -> context.getString(R.string.message_list_floating_someone_mentioned_me)
                }
            }
            is MessageListFloatingEntry.BackToQuote -> {
                context.getString(R.string.message_list_floating_back_to_quote)
            }
        }
    }

    private fun handleFloatingEntryClick(entry: MessageListFloatingEntry) {
        floatingEntryStateController.consume(entry)
        refreshFloatingEntry()
        when (entry) {
            MessageListFloatingEntry.BackToLatest -> {
                handleBackToLatestClick()
            }
            is MessageListFloatingEntry.NewMessages -> {
                handleNewMessagesClick(entry)
            }
            is MessageListFloatingEntry.Mention -> {
                locateMentionTarget(entry.target)
            }
            is MessageListFloatingEntry.BackToQuote -> {
                returnToQuoteSource(entry.returnMessage)
            }
        }
    }

    private fun handleNewMessagesClick(entry: MessageListFloatingEntry.NewMessages) {
        val firstMessageId = entry.firstMessage.msgID.takeIf { it.isNotBlank() } ?: return
        if (viewModel.messageList.value.any { it.msgID == firstMessageId }) {
            locateCoordinator.requestLocateMessage(firstMessageId)
        } else {
            boundaryPagingPolicy.reset()
            viewModel.loadMessagesAroundMessage(
                message = entry.firstMessage,
                completion = object : CompletionHandler {
                    override fun onSuccess() {
                        locateCoordinator.requestLocateMessage(firstMessageId)
                        recyclerView.post { updateFloatingEntryForScroll() }
                    }

                    override fun onFailure(code: Int, desc: String) = Unit
                }
            )
        }
    }

    private fun handleBackToLatestClick() {
        if (isReloadingLatest) {
            return
        }
        if (hasMoreNewerForNavigation()) {
            isReloadingLatest = true
            latestReloadSucceeded = false
            retainHasMoreNewerUntilLatestReload = true
            scrollToLatestAfterReload = true
            latestReloadRequestId += 1
            val requestId = latestReloadRequestId
            removeCallbacks(latestReloadTimeoutRunnable)
            postDelayed(latestReloadTimeoutRunnable, LATEST_RELOAD_TIMEOUT_MS)
            boundaryPagingPolicy.reset()
            viewModel.reloadLatestMessages(
                object : CompletionHandler {
                    override fun onSuccess() {
                        if (requestId == latestReloadRequestId && isReloadingLatest) {
                            latestReloadSucceeded = true
                        }
                    }

                    override fun onFailure(code: Int, desc: String) {
                        post {
                            if (requestId != latestReloadRequestId) {
                                return@post
                            }
                            removeCallbacks(latestReloadTimeoutRunnable)
                            isReloadingLatest = false
                            latestReloadSucceeded = false
                            scrollToLatestAfterReload = false
                            updateFloatingEntryForScroll()
                        }
                    }
                }
            )
        } else {
            recyclerView.scrollToPosition(0)
            recyclerView.post { updateFloatingEntryForScroll() }
        }
    }

    private fun returnToQuoteSource(returnMessage: MessageInfo) {
        val returnMessageId = returnMessage.msgID.takeIf { it.isNotBlank() } ?: return
        if (viewModel.messageList.value.any { it.msgID == returnMessageId }) {
            locateCoordinator.requestScrollToMessage(returnMessageId)
            recyclerView.post { updateFloatingEntryForScroll() }
            return
        }
        viewModel.loadMessagesAroundMessage(
            message = returnMessage,
            completion = object : CompletionHandler {
                override fun onSuccess() {
                    locateCoordinator.requestScrollToMessage(returnMessageId)
                    recyclerView.post { updateFloatingEntryForScroll() }
                }

                override fun onFailure(code: Int, desc: String) = Unit
            }
        )
    }

    private fun locateMentionTarget(target: MessageListMentionTarget) {
        findMessageIdBySequence(target.sequence)?.let { messageId ->
            locateCoordinator.requestLocateMessage(messageId)
            return
        }

        viewModel.loadOlderMessagesUntilSequence(
            sequence = target.sequence,
            maxLoadCount = MENTION_LOCATE_MAX_LOAD_COUNT,
            completion = object : CompletionHandler {
                override fun onSuccess() {
                    findMessageIdBySequence(target.sequence)?.let { messageId ->
                        locateCoordinator.requestLocateMessage(messageId)
                    }
                }

                override fun onFailure(code: Int, desc: String) = Unit
            }
        )
    }

    private fun findMessageIdBySequence(sequence: Long): String? {
        return viewModel.messageList.value
            .firstOrNull { it.sequence == sequence }
            ?.msgID
            ?.takeIf { it.isNotBlank() }
    }

    private fun locateQuotedMessage(sourceMessage: MessageInfo, quoteInfo: MessageQuoteInfo) {
        if (MessageQuoteLocatePolicy.isOriginalMessageUnreachable(quoteInfo)) {
            showQuotedOriginalUnreachableToast()
            return
        }
        val messages = viewModel.messageList.value
        MessageQuoteLocatePolicy.findLoadedTargetMessageId(quoteInfo, messages)?.let { messageId ->
            navigateToQuotedMessage(messageId, sourceMessage)
            return
        }
        if (viewModel.findFilteredQuoteTargetId(quoteInfo) != null) {
            showQuotedOriginalFilteredToast()
            return
        }
        if (!MessageQuoteLocatePolicy.shouldLoadAround(quoteInfo, messages)) {
            return
        }
        viewModel.loadMessagesAroundQuote(
            quoteInfo = quoteInfo,
            completion = object : CompletionHandler {
                override fun onSuccess() {
                    if (viewModel.findFilteredQuoteTargetId(quoteInfo) != null) {
                        showQuotedOriginalFilteredToast()
                        return
                    }
                    val targetMessageId = MessageQuoteLocatePolicy.findLoadedTargetMessageId(
                        quoteInfo = quoteInfo,
                        messages = viewModel.messageList.value
                    ) ?: quoteInfo.msgID.takeIf { it.isNotBlank() }
                    targetMessageId?.let { messageId ->
                        navigateToQuotedMessage(messageId, sourceMessage)
                    }
                }

                override fun onFailure(code: Int, desc: String) = Unit
            }
        )
    }

    private fun showQuotedOriginalUnreachableToast() {
        ChatToast.show(
            context,
            context.getString(R.string.message_list_quote_original_unreachable),
            style = ChatToast.Style.INFO
        )
    }

    private fun showQuotedOriginalFilteredToast() {
        ChatToast.show(
            context,
            context.getString(R.string.message_list_quote_original_filtered),
            style = ChatToast.Style.INFO
        )
    }

    private fun navigateToQuotedMessage(targetMessageId: String, returnMessage: MessageInfo) {
        locateCoordinator.requestLocateMessage(targetMessageId)
        floatingEntryStateController.onQuoteNavigated(returnMessage)
        refreshFloatingEntry()
    }

    private fun isMessageCompletelyVisible(messageId: String): Boolean {
        if (!::viewModel.isInitialized) {
            return false
        }
        val index = viewModel.messageList.value.indexOfFirst { it.msgID == messageId }
        if (index < 0) {
            return false
        }
        val layoutManager = recyclerView.layoutManager as? MessageListLayoutManager ?: return false
        val firstVisibleItem = layoutManager.findFirstCompletelyVisibleItemPosition()
        val lastVisibleItem = layoutManager.findLastCompletelyVisibleItemPosition()
        if (firstVisibleItem == RecyclerView.NO_POSITION || lastVisibleItem == RecyclerView.NO_POSITION) {
            return false
        }
        return index in firstVisibleItem..lastVisibleItem
    }

    // 历史/更新消息的加载指示器（列表顶部、底部转圈）：ProgressBar 默认取主题的 colorAccent，
    // 是 XML 里的静态品牌色，不会跟随切换后的主题，这里用语义色显式染色。
    private fun applyLoadingIndicatorTint(colors: ChatColorTokens) {
        val tint = ColorStateList.valueOf(colors.buttonColorPrimaryDefault)
        loadingOlderView.indeterminateTintList = tint
        loadingNewerView.indeterminateTintList = tint
    }

    private fun applyFloatingEntryTheme() {
        val colors = themeStore.themeState.value.colors
        // Ardot 02-04 #270:114：白底浮动入口 + 主色文字/箭头
        val contentColor = colors.buttonColorPrimaryDefault
        floatingEntryCard.radius = dpToPx(MessageListFloatingEntryStyle.CORNER_RADIUS_DP.toFloat()).toFloat()
        floatingEntryCard.cardElevation = dpToPx(MessageListFloatingEntryStyle.ELEVATION_DP.toFloat()).toFloat()
        floatingEntryCard.setCardBackgroundColor(colors.bgColorBubbleReciprocal)
        floatingEntryTextView.setTextColor(contentColor)
        floatingEntryIconView.imageTintList = ColorStateList.valueOf(contentColor)
    }

    private fun applyFloatingEntryLayout() {
        floatingEntryCard.minimumWidth = dpToPx(MessageListFloatingEntryStyle.WIDTH_DP.toFloat())
        floatingEntryCard.minimumHeight = dpToPx(MessageListFloatingEntryStyle.HEIGHT_DP.toFloat())
        floatingEntryTextView.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            MessageListFloatingEntryStyle.TEXT_SIZE_SP.toFloat()
        )
        val layoutParams = floatingEntryCard.layoutParams as? ConstraintLayout.LayoutParams ?: return
        layoutParams.height = dpToPx(MessageListFloatingEntryStyle.HEIGHT_DP.toFloat())
        layoutParams.marginEnd = dpToPx(MessageListFloatingEntryStyle.MARGIN_END_DP.toFloat())
        layoutParams.bottomMargin = floatingEntryBottomMargin()
        floatingEntryCard.layoutParams = layoutParams
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            resources.displayMetrics
        ).toInt()
    }

    private fun performMessageForward(
        messages: List<MessageInfo>,
        conversationIDs: List<String>,
        exitMultiSelect: Boolean
    ) {
        val allowedConversationIDs = filterForwardTargets(conversationIDs)
        if (allowedConversationIDs.isEmpty()) {
            return
        }
        viewModel.forwardMessages(
            messageList = messages,
            conversationIDList = allowedConversationIDs,
            completion = object : CompletionHandler {
                override fun onSuccess() {
                    if (exitMultiSelect) {
                        viewModel.exitMultiSelectMode()
                    }
                }

                override fun onFailure(code: Int, desc: String) {
                    ChatToast.show(
                        context,
                        desc.ifBlank { context.getString(R.string.message_list_forward_failed_tip) },
                        style = ChatToast.Style.WARNING
                    )
                }
            }
        )
    }

    private fun performAuxiliaryTextForward(
        text: String,
        conversationIDs: List<String>
    ) {
        val allowedConversationIDs = filterForwardTargets(conversationIDs)
        if (allowedConversationIDs.isEmpty()) {
            return
        }
        viewModel.sendAuxiliaryTextToConversations(
            text = text,
            conversationIDList = allowedConversationIDs,
            completion = object : CompletionHandler {
                override fun onSuccess() {
                    viewModel.clearAuxiliaryTextForward()
                }

                override fun onFailure(code: Int, desc: String) {
                    ChatToast.show(
                        context,
                        desc.ifBlank { context.getString(R.string.message_list_forward_failed_tip) },
                        style = ChatToast.Style.WARNING
                    )
                }
            }
        )
    }

    private fun changedMessageIds(previous: Set<String>, current: Set<String>): List<String> {
        return ((previous - current) + (current - previous)).toList()
    }

    private fun filterForwardTargets(conversationIDs: List<String>): List<String> {
        val (rejectedChatbotTargets, allowedTargets) =
            conversationIDs.partition(ChatbotConversationPolicy::isChatbotConversation)
        if (rejectedChatbotTargets.isNotEmpty()) {
            ChatToast.show(
                context,
                context.getString(R.string.message_list_chatbot_forward_not_supported),
                style = ChatToast.Style.WARNING
            )
        }
        return allowedTargets
    }

    private fun showForwardTargetSelector(
        onConfirm: (List<String>) -> Unit,
        onDismiss: () -> Unit
    ) {
        ForwardTargetSelectorDialog(
            context = context,
            onConfirm = onConfirm
        ).apply {
            setOnDismissListener {
                onDismiss()
            }
        }.show()
    }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            when (newState) {
                RecyclerView.SCROLL_STATE_DRAGGING -> isUserScrollSession = true
                RecyclerView.SCROLL_STATE_IDLE -> isUserScrollSession = false
            }
            if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                postBlankAreaClickEvent()
            }
            if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                locateCoordinator.schedulePendingLocateHighlight()
                updateFloatingEntryForScroll()
            }
        }

        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            applyAlignmentImmediately()

            val layoutManager = recyclerView.layoutManager as? MessageListLayoutManager ?: return
            val totalItemCount = layoutManager.itemCount
            val firstVisibleItem = layoutManager.findFirstVisibleItemPosition()
            val lastVisibleItem = layoutManager.findLastVisibleItemPosition()

            if (isUserScrollSession) {
                if (boundaryPagingPolicy.shouldLoadNewer(firstVisibleItem)) {
                    loadMoreNewerMessageFromScroll()
                }

                if (boundaryPagingPolicy.shouldLoadOlder(lastVisibleItem, totalItemCount)) {
                    viewModel.loadMoreOlderMessage()
                }
            }

            updateFloatingEntryForScroll()
        }
    }

    private fun collapseListenPlaybackBar() {
        if (listenPlaybackBar.visibility == View.VISIBLE) {
            listenPlaybackBar.collapse()
        }
    }

    private fun loadMoreNewerMessageFromScroll() {
        val currentLatestMessageId = adapter.currentList.firstOrNull()?.msgID
        if (!currentLatestMessageId.isNullOrBlank()) {
            recyclerView.removeCallbacks(clearSuppressedLatestAutoScrollRunnable)
            suppressLatestAutoScrollFromMessageId = currentLatestMessageId
        }
        viewModel.loadMoreNewerMessage(
            object : CompletionHandler {
                override fun onSuccess() {
                    recyclerView.post(clearSuppressedLatestAutoScrollRunnable)
                }

                override fun onFailure(code: Int, desc: String) {
                    clearSuppressedLatestAutoScroll()
                }
            }
        )
    }

    private fun postBlankAreaClickEvent() {
        EventBus.post(
            mapOf(
                "source" to "MessageList",
                "event" to "onBlankAreaClick"
            )
        )
    }

    private fun postUserLongPressEvent(message: MessageInfo, userID: String) {
        EventBus.post(
            mapOf(
                "source" to "MessageList",
                "event" to "onUserLongPress",
                "userID" to userID,
                "message" to message
            )
        )
    }

    private fun createMessageRenderActions(): MessageRenderActions {
        return object : MessageRenderActions {
            override fun openImageViewer(message: MessageInfo) {
                viewModel.showImage(context, message)
            }

            override fun openVideoPlayer(message: MessageInfo) {
                viewModel.downloadOrShowVideo(context, message)
            }

            override fun playSound(message: MessageInfo) {
                viewModel.playAudioMessage(message)
            }

            override fun toggleSelection(message: MessageInfo) {
                viewModel.toggleMessageSelection(message)
            }

            override fun showLongPressMenu(message: MessageInfo, anchorView: View) {
                this@MessageListView.showLongPressMenu(message, anchorView)
            }
        }
    }

    private fun showLongPressMenu(
        message: MessageInfo,
        anchorView: View
    ) {
        val actions = composeMessageLongPressActions(
            actionContext = MessageCustomActionContext(
                androidContext = context,
                conversationID = viewModel.conversationID,
                message = message,
            ),
            defaults = viewModel.getActions(context, message, config),
            customizer = config.actionCustomizer,
            onDeleteRequested = { _, onConfirm ->
                showDeleteMessagesConfirmDialog(onConfirm)
            },
        )
        if (actions.isEmpty()) {
            return
        }

        MessageLongPressPopup(
            context = context,
            anchorView = anchorView,
            messageListView = this,
            message = message,
            viewModel = viewModel,
            config = config,
            actions = actions
        ).show()
    }

    private fun showAuxiliaryTextLongPressMenu(
        message: MessageInfo,
        anchorView: View,
        actions: List<MessageCustomAction>
    ) {
        if (actions.isEmpty()) {
            return
        }

        AuxiliaryTextLongPressPopup(
            context = context,
            anchorView = anchorView,
            messageListView = this,
            message = message,
            actions = actions
        ).show()
    }

    private fun showDeleteMessagesConfirmDialog(onConfirm: () -> Unit) {
        ChatAlertDialog(context).apply {
            init {
                content = context.getString(R.string.message_list_delete_messages_tips)
                confirmButton(
                    context.getString(R.string.uikit_confirm),
                    type = ChatAlertDialog.TextColorPreset.RED
                ) { _ ->
                    onConfirm()
                }
                cancelButton(context.getString(R.string.uikit_cancel))
            }
            show()
        }
    }
}