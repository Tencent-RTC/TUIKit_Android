package io.trtc.tuikit.chat.uikit.components.messageinput.ui
import android.content.Context
import android.content.res.ColorStateList
import android.util.Log
import android.util.TypedValue
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.onEvent
import io.trtc.tuikit.chat.uikit.components.chatbot.ChatbotConversationController
import io.trtc.tuikit.chat.uikit.components.chatbot.ChatbotMessageInputConfig
import io.trtc.tuikit.chat.uikit.components.emojipicker.EmojiManager
import io.trtc.tuikit.chat.uikit.components.emojipicker.EmojiSpanHelper
import io.trtc.tuikit.chat.uikit.components.messageinput.config.ChatMessageInputConfig
import io.trtc.tuikit.chat.uikit.components.messageinput.config.MessageInputAppearance
import io.trtc.tuikit.chat.uikit.components.messageinput.config.MessageInputButtonAppearance
import io.trtc.tuikit.chat.uikit.components.messageinput.config.MessageInputConfigProtocol
import io.trtc.tuikit.chat.uikit.components.messageinput.config.MessageInputFieldAppearance
import io.trtc.tuikit.chat.uikit.components.messageinput.config.MessageInputFill
import io.trtc.tuikit.chat.uikit.components.messageinput.keyboard.KeyboardBridge
import io.trtc.tuikit.chat.uikit.components.messageinput.keyboard.WindowSoftInputModeGuard
import io.trtc.tuikit.chat.uikit.components.messageinput.data.MessageInputMenuAction
import io.trtc.tuikit.chat.uikit.components.messageinput.state.InputCoordinator
import io.trtc.tuikit.chat.uikit.components.messageinput.state.InputMode
import io.trtc.tuikit.chat.uikit.components.messageinput.state.InputModeEvent
import io.trtc.tuikit.chat.uikit.components.messageinput.state.InputSurfaceState
import io.trtc.tuikit.chat.uikit.components.messageinput.state.InputUiState
import io.trtc.tuikit.chat.uikit.components.messageinput.state.OverlayEvent
import io.trtc.tuikit.chat.uikit.components.messageinput.state.PanelEffect
import io.trtc.tuikit.chat.uikit.components.messageinput.state.PanelEvent
import io.trtc.tuikit.chat.uikit.components.messageinput.state.PanelHeightProvider
import io.trtc.tuikit.chat.uikit.components.messageinput.state.PanelState
import io.trtc.tuikit.chat.uikit.components.messageinput.state.QuoteInfo
import io.trtc.tuikit.chat.uikit.components.common.findViewModelStoreOwner
import io.trtc.tuikit.chat.uikit.components.messageinput.viewmodel.AUDIO_MIN_RECORD_TIME
import io.trtc.tuikit.chat.uikit.components.messageinput.viewmodel.MessageInputViewModel
import io.trtc.tuikit.chat.uikit.components.messageinput.viewmodel.MessageInputViewModelFactory
import io.trtc.tuikit.atomicxcore.api.message.MessageInputStore
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.chat.uikit.components.widgets.ChatToast
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens

class MessageInputView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr), PanelHeightProvider {

    private var viewScope: CoroutineScope? = null
    private var onTextMessageSent: () -> Unit = {}
    private var viewModel: MessageInputViewModel? = null
    private var draftCollectorJob: kotlinx.coroutines.Job? = null
    private var chatbotStateJob: Job? = null
    private var typingStatusSender: ((Boolean) -> Unit)? = null
    private var chatbotController: ChatbotConversationController? = null

    private var keyboardBridge: KeyboardBridge? = null
    private val softInputModeGuard = WindowSoftInputModeGuard()
    private lateinit var coordinator: InputCoordinator

    private var lastRenderedState: InputUiState? = null
    private lateinit var panelAnimator: MessageInputPanelAnimator
    private lateinit var panelContentController: MessageInputPanelContentController
    private lateinit var textController: MessageInputTextController
    private lateinit var mentionController: MessageInputMentionController
    private val draftPolicy = MessageInputDraftPolicy()
    private var untouchedInitialInput: String? = null

    private var config: MessageInputConfigProtocol = ChatMessageInputConfig()
    private var isKeyboardBridgePausedForVoiceOverlay = false
    private var lastColors: ChatColorTokens? = null
    private var morePanelActions: List<MessageInputMenuAction> = emptyList()
    private val dismissedMorePanelRedDotIds = mutableSetOf<String>()

    private val hasBoundViews: Boolean
        get() = ::btnPressToTalk.isInitialized

    private lateinit var toolbarRow: LinearLayout
    private lateinit var topDivider: View
    private lateinit var quoteContainer: LinearLayout
    private lateinit var quoteSummaryView: TextView
    private lateinit var quoteCloseView: ImageView
    private lateinit var voiceTranscriptionContainer: LinearLayout
    private lateinit var voiceTranscriptionEditText: AtomicEditText
    private lateinit var voiceTranscriptionCancel: TextView
    private lateinit var voiceTranscriptionSendAudio: TextView
    private lateinit var voiceTranscriptionSendText: TextView
    private lateinit var editText: AtomicEditText
    private lateinit var btnMore: FrameLayout
    private lateinit var btnMoreIcon: ImageView
    private lateinit var btnMoreRedDot: View
    private lateinit var inputContainer: LinearLayout
    private lateinit var inputSwitchContainer: FrameLayout
    private lateinit var btnEmoji: FrameLayout
    private lateinit var btnEmojiIcon: ImageView
    private lateinit var btnAudioRecord: FrameLayout
    private lateinit var btnAudioRecordIcon: ImageView
    private lateinit var spaceAfterAudioRecord: Space
    private lateinit var spaceAfterEmoji: Space
    private lateinit var spaceAfterSend: Space
    private lateinit var btnSend: FrameLayout
    private lateinit var btnSendIcon: ImageView
    private lateinit var btnSendText: TextView
    private lateinit var btnSendRedDot: View
    private lateinit var btnChatbotStop: FrameLayout
    private lateinit var btnChatbotStopIcon: ImageView
    private lateinit var btnPressToTalk: AudioRecorderView
    private lateinit var panelContainer: FrameLayout
    private var voiceTranscriptionAudioPath: String? = null
    private var voiceTranscriptionAudioDurationSecond: Int = 0
    private var voiceTranscriptionOverlay: MessageInputVoiceTranscriptionOverlay? = null

    private val density: Float
        get() = resources.displayMetrics.density

    init {
        orientation = VERTICAL
        addView(createDefaultView(context))
        bindViews()
        setupListeners()
        setupTextWatcher()
    }

    private fun createDefaultView(context: Context): View {
        return LayoutInflater.from(context).inflate(R.layout.message_input_view, this, false)
    }

    fun setup(
        conversationID: String,
        config: MessageInputConfigProtocol = ChatMessageInputConfig(),
        typingStatusSender: ((Boolean) -> Unit)? = null
    ) {
        setupInternal(
            conversationID = conversationID,
            config = config,
            typingStatusSender = typingStatusSender,
            chatbotController = null
        )
    }

    fun setOnTextMessageSentListener(listener: (() -> Unit)?) {
        onTextMessageSent = listener ?: {}
    }

    internal fun setupWithChatbot(
        conversationID: String,
        config: MessageInputConfigProtocol,
        chatbotController: ChatbotConversationController,
        typingStatusSender: ((Boolean) -> Unit)? = null
    ) {
        setupInternal(
            conversationID = conversationID,
            config = ChatbotMessageInputConfig(config),
            typingStatusSender = typingStatusSender,
            chatbotController = chatbotController
        )
    }

    private fun setupInternal(
        conversationID: String,
        config: MessageInputConfigProtocol,
        typingStatusSender: ((Boolean) -> Unit)?,
        chatbotController: ChatbotConversationController?
    ) {
        this.config = config
        this.typingStatusSender = typingStatusSender
        this.chatbotController = chatbotController
        viewModel?.let { oldVm ->
            saveDraftIfNeeded(oldVm)
        }
        draftCollectorJob?.cancel()
        draftCollectorJob = null
        draftPolicy.reset()
        untouchedInitialInput = null
        textController.resetInputText()

        val newViewModel = createBusinessViewModel(conversationID)
        viewModel = newViewModel
        handleIncomingDraft(newViewModel.conversationInfo.value?.draft)

        val scope = viewScope
        if (scope != null) {
            draftCollectorJob = scope.launch {
                newViewModel.conversationInfo.collectLatest { info ->
                    handleIncomingDraft(info?.draft)
                }
            }
        }
        applyConfig()
        bindChatbotState()
    }

    private fun createBusinessViewModel(conversationID: String): MessageInputViewModel {
        val store = MessageInputStore.create(conversationID)
        val owner = context.findViewModelStoreOwner()
            ?: error("MessageInputView requires a ViewModelStoreOwner host context.")
        val viewModelKey = "${MessageInputViewModel::class.java.name}:${System.identityHashCode(this)}:$conversationID"
        return ViewModelProvider(
            owner,
            MessageInputViewModelFactory(
                messageInputStore = store,
                conversationID = conversationID,
                messageInputConfig = config
            ).setTextSendCallbacks(
                // 只有真有一条能打断的流式回复在跑时才拦发送。等待态不拦：那条路径上
                // 用户看到的是列表里的「正在输入」气泡，输入栏是好的，点了必须真能发出去。
                canSend = { chatbotController?.canInterrupt != true },
                onSent = {
                    chatbotController?.onTextMessageSent()
                    onTextMessageSent()
                }
            )
        ).get(viewModelKey, MessageInputViewModel::class.java)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        softInputModeGuard.apply(context)
        viewScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        startRuntime()
    }

    private fun startRuntime() {
        val bridge = KeyboardBridge.create(context)
        keyboardBridge = bridge

        coordinator = InputCoordinator(bridge, this).also { it.density = density }
        bridge.listener = coordinator

        bridge.attach(this)

        viewScope?.launch {
            coordinator.state.collectLatest { state ->
                renderState(state)
            }
        }

        viewScope?.launch {
            coordinator.effects.collect { effect ->
                handleEffect(effect)
            }
        }

        viewScope?.launch {
            ChatThemeStore.shared(context).themeState.collectLatest {
                updateColors(it.colors)
            }
        }

        val currentVm = viewModel
        val scope = viewScope
        if (currentVm != null && scope != null && draftCollectorJob == null) {
            draftCollectorJob = scope.launch {
                currentVm.conversationInfo.collectLatest { info ->
                    handleIncomingDraft(info?.draft)
                }
            }
        }

        viewScope?.onEvent<Map<*, *>> { event ->
            if (mentionController.handleMessageListEvent(event)) return@onEvent
            val source = event["source"] as? String
            val eventType = event["event"] as? String
            if (source == MESSAGE_LIST_SOURCE && eventType == BLANK_AREA_CLICK_EVENT) {
                coordinator.dispatch(PanelEvent.RequestCollapse)
            }
            if (source == MESSAGE_LIST_SOURCE && eventType == QUOTE_MESSAGE_EVENT) {
                handleQuoteMessageEvent(event)
            }
        }

        applyConfig()
        bindChatbotState()
    }

    private fun bindChatbotState() {
        chatbotStateJob?.cancel()
        chatbotStateJob = null
        val controller = chatbotController ?: run {
            if (::coordinator.isInitialized) {
                updateSendButtonVisibility(coordinator.state.value)
            }
            return
        }
        val scope = viewScope ?: return
        chatbotStateJob = scope.launch {
            controller.state.collectLatest {
                if (::coordinator.isInitialized) {
                    updateSendButtonVisibility(coordinator.state.value)
                }
            }
        }
    }

    private fun handleIncomingDraft(draft: String?) {
        if (draftPolicy.shouldApplyIncomingDraft(textController.inputText, draft)) {
            untouchedInitialInput = null
            textController.applyDraftIfEmpty(draft.orEmpty())
            return
        }
        if (viewModel?.conversationInfo?.value != null) {
            applyInitialInputIfNeeded()
        }
    }

    private fun applyInitialInputIfNeeded() {
        if (textController.hasUserEditedText || textController.inputText.isNotEmpty()) return
        if (config.shouldShowSendButtonRedDot?.invoke() == false) return
        val prompt = config.initialInputText?.takeIf { it.isNotEmpty() } ?: return
        textController.applyDraftIfEmpty(prompt)
        if (textController.inputText == prompt) {
            untouchedInitialInput = prompt
        }
    }

    private fun handleTextSubmitted() {
        draftPolicy.markDraftClearPending()
        viewModel?.setDraft(null)
    }

    private fun saveDraftIfNeeded(targetViewModel: MessageInputViewModel) {
        if (untouchedInitialInput != null &&
            textController.inputText == untouchedInitialInput &&
            !textController.hasUserEditedText
        ) {
            return
        }
        if (draftPolicy.shouldSaveDraft(textController.inputText, textController.hasUserEditedText)) {
            targetViewModel.setDraft(textController.inputText)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopRuntime(saveDraft = true)
        softInputModeGuard.restore()
    }

    private fun handleQuoteMessageEvent(event: Map<*, *>) {
        val quoteInfo = MessageInputQuoteEventPolicy.resolveQuoteInfo(
            event = event,
            currentConversationID = viewModel?.conversationID
        ) ?: return

        coordinator.dispatch(OverlayEvent.SetQuote(quoteInfo))
        coordinator.dispatch(InputModeEvent.SwitchToText)
        MessageInputListenerBinder.postInputInteractEvent()
    }

    private fun stopRuntime(saveDraft: Boolean) {
        if (hasBoundViews) {
            btnPressToTalk.cancelRecording()
        }
        voiceTranscriptionOverlay?.dismiss()
        clearVoiceTranscriptionOverlayState()
        if (saveDraft) {
            viewModel?.let { saveDraftIfNeeded(it) }
        }
        detachKeyboardBridge()
        if (::panelAnimator.isInitialized) {
            panelAnimator.cancel()
        }
        if (::panelContentController.isInitialized) {
            panelContentController.cancelAnimations()
        }
        draftCollectorJob?.cancel()
        draftCollectorJob = null
        chatbotStateJob?.cancel()
        chatbotStateJob = null
        viewScope?.cancel()
        viewScope = null
    }

    private fun detachKeyboardBridge() {
        keyboardBridge?.listener = null
        keyboardBridge?.detach(this)
        keyboardBridge = null
        isKeyboardBridgePausedForVoiceOverlay = false
    }


    override fun getPreferredHeight(panel: PanelState): Int {
        return 0
    }


    private fun renderState(state: InputUiState) {
        val prev = lastRenderedState
        lastRenderedState = state
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(
                TAG,
                "renderState: panel=${prev?.panel}→${state.panel} " +
                        "mode=${prev?.inputMode}→${state.inputMode} " +
                        "kbH=${prev?.keyboardHeight}→${state.keyboardHeight} " +
                        "panelTarget=${prev?.panelTargetHeight}→${state.panelTargetHeight} " +
                        "currentAnim=${panelAnimator.currentAnimatedPanelHeight}"
            )
        }

        if (prev?.inputMode != state.inputMode) {
            renderInputMode(state.inputMode)
        }

        panelAnimator.drivePanelHeightAnimation(
            target = state.panelTargetHeight,
            keyboardHeight = state.keyboardHeight,
            isKeyboardAnimationSupported = keyboardBridge?.isAnimationSupported() == true,
            keyboardTargetHeight = keyboardBridge?.getKeyboardHeight() ?: 0
        )
        panelAnimator.syncContainerHeight(state.keyboardHeight)

        updateButtonIcons(state)
        updateSendButtonVisibility(state)
        updateInputHintVisibility(state)
        if (prev?.overlay?.quoteMessage != state.overlay.quoteMessage) {
            renderQuotePreview(state.overlay.quoteMessage)
        }
    }

    private fun renderQuotePreview(quoteInfo: QuoteInfo?) {
        if (quoteInfo == null) {
            quoteContainer.visibility = View.GONE
            quoteSummaryView.setTag(R.id.emoji_span_bind_token_tag, null)
            quoteSummaryView.text = ""
            return
        }
        quoteContainer.visibility = View.VISIBLE
        syncQuoteContainerInsets()
        val rawText = buildQuoteSummaryText(quoteInfo)
        val bindToken = "quote|${quoteInfo.messageId}|${quoteSummaryView.textSize}"
        quoteSummaryView.setTag(R.id.emoji_span_bind_token_tag, bindToken)
        quoteSummaryView.text = EmojiSpanHelper.replaceEmojiKeysWithNames(rawText)
        EmojiSpanHelper.applyEmojiSpans(context, rawText, quoteSummaryView.textSize, quoteSummaryView) { spanned ->
            if (quoteSummaryView.getTag(R.id.emoji_span_bind_token_tag) == bindToken) {
                quoteSummaryView.text = spanned
            }
        }
    }

    private fun buildQuoteSummaryText(quoteInfo: QuoteInfo): String {
        val senderName = quoteInfo.senderName.takeIf { it.isNotBlank() }
        val summary = quoteInfo.summary.takeIf { it.isNotBlank() }.orEmpty()
        return when {
            senderName == null -> summary
            summary.isBlank() -> senderName
            else -> "$senderName：$summary"
        }
    }

    private fun handleEffect(effect: PanelEffect) {
        val current = coordinator.state.value
        val inPanel = current.surface == InputSurfaceState.PANEL
        Log.d(TAG, "handleEffect: $effect | currentSurface=${current.surface} currentPanel=${current.panel}")

        when (effect) {
            PanelEffect.ShowKeyboard -> {
                if (current.surface == InputSurfaceState.KEYBOARD) {
                    keyboardBridge?.showKeyboard(editText)
                } else {
                    Log.d(TAG, "  → skip ShowKeyboard: current=${current.surface}")
                }
            }

            PanelEffect.HideKeyboard -> {
                if (current.surface != InputSurfaceState.KEYBOARD) {
                    keyboardBridge?.hideKeyboard()
                } else {
                    Log.d(TAG, "  → skip HideKeyboard: current=KEYBOARD")
                }
            }

            PanelEffect.HideKeyboardKeepFocus -> {
                if (current.surface != InputSurfaceState.KEYBOARD) {
                    keyboardBridge?.hideKeyboardKeepFocus(editText)
                } else {
                    Log.d(TAG, "  → skip HideKeyboardKeepFocus: current=KEYBOARD")
                }
            }

            PanelEffect.RequestEditTextFocus -> {
                editText.requestFocus()
            }

            PanelEffect.ClearEditTextFocus -> {
                if (current.surface == InputSurfaceState.PANEL && current.panel == PanelState.MORE_PANEL) {
                    editText.clearFocus()
                } else {
                    Log.d(TAG, "  → skip ClearEditTextFocus: current=${current.surface}/${current.panel}")
                }
            }

            is PanelEffect.SetPanelContent -> {
                if (current.surface == InputSurfaceState.PANEL && current.panel == effect.panel) {
                    if (effect.panel == PanelState.MORE_PANEL) {
                        viewModel?.refreshGroupCallStatus()
                        refreshMorePanelActions()
                    }
                    showPanelContent(effect.panel, crossfade = effect.crossfade)
                } else {
                    Log.d(TAG, "  → skip SetPanelContent(${effect.panel}): current=${current.panel}")
                }
            }

            PanelEffect.HidePanelContent -> {
                if (!inPanel) {
                    hidePanelContent()
                } else {
                    Log.d(TAG, "  → skip HidePanelContent: current=${current.panel} is still a panel")
                }
            }
        }
    }

    private fun hidePanelContent() {
        panelContentController.hidePanelContent()
    }

    private fun renderInputMode(mode: InputMode) {
        when (mode) {
            InputMode.TEXT -> {
                inputContainer.visibility = View.VISIBLE
                btnPressToTalk.visibility = View.GONE
                btnPressToTalk.resetState()
            }

            InputMode.VOICE -> {
                inputContainer.visibility = View.GONE
                btnPressToTalk.visibility = View.VISIBLE
                btnPressToTalk.resetState()
            }

            else -> Unit
        }
    }

    private fun showPanelContent(panel: PanelState, crossfade: Boolean = false) {
        panelContentController.showPanelContent(panel, crossfade)
    }

    private fun updateButtonIcons(state: InputUiState) {
        val appearance = config.appearance

        val isEmojiPanelOpen = state.panel == PanelState.EMOJI_PANEL
        btnEmojiIcon.setImageResource(
            MessageInputAppearanceApplier.resolveIcon(
                appearance = appearance?.emojiButton,
                isActive = isEmojiPanelOpen,
                defaultIcon = if (isEmojiPanelOpen) {
                    R.drawable.message_input_keyboard_icon
                } else {
                    R.drawable.message_input_emoji_icon
                }
            )
        )

        val isVoiceMode = state.inputMode == InputMode.VOICE
        btnAudioRecordIcon.setImageResource(
            MessageInputAppearanceApplier.resolveIcon(
                appearance = appearance?.audioRecordButton,
                isActive = isVoiceMode,
                defaultIcon = if (isVoiceMode) {
                    R.drawable.message_input_keyboard_icon
                } else {
                    R.drawable.message_input_audio_icon
                }
            )
        )

        btnMoreIcon.setImageResource(
            MessageInputAppearanceApplier.resolveIcon(
                appearance = appearance?.moreButton,
                isActive = state.panel == PanelState.MORE_PANEL,
                defaultIcon = R.drawable.message_input_more_icon
            )
        )
    }

    private fun updateSendButtonVisibility(state: InputUiState) {
        val hasText = ::textController.isInitialized && textController.inputText.isNotEmpty()
        val isTextMode = state.inputMode == InputMode.TEXT
        val visibility = MessageInputActionVisibilityPolicy.resolve(
            hasText = hasText,
            isTextMode = isTextMode,
            isShowMore = config.isShowMore,
            isChatbotInterruptible = chatbotController?.canInterrupt == true,
            keepSendVisible = config.keepSendButtonVisible
        )
        btnMore.visibility = if (visibility.showMore) View.VISIBLE else View.GONE
        btnSend.visibility = if (visibility.showSend) View.VISIBLE else View.GONE
        btnChatbotStop.visibility = if (visibility.showStop) View.VISIBLE else View.GONE
        updateSendButtonRedDotVisibility()
        spaceAfterSend.visibility = if (visibility.showSend && visibility.showMore) {
            View.VISIBLE
        } else {
            View.GONE
        }
        updateMoreButtonRedDotVisibility()
    }

    private fun updateSendButtonRedDotVisibility() {
        if (!hasBoundViews) return
        val colors = lastColors
            ?: ChatThemeStore.shared(context).themeState.value.colors
        btnSendRedDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colors.textColorError)
        }
        val shouldShow = btnSend.visibility == View.VISIBLE &&
            config.shouldShowSendButtonRedDot?.invoke() == true
        btnSendRedDot.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun consumeSendButtonRedDot() {
        if (!hasBoundViews || config.shouldShowSendButtonRedDot?.invoke() != true) return
        btnSendRedDot.visibility = View.GONE
        config.onSendButtonRedDotClick?.invoke()
    }

    private fun updateMoreButtonRedDotVisibility() {
        if (!hasBoundViews) return
        val shouldShow = btnMore.visibility == View.VISIBLE &&
            morePanelActions.any { it.showRedDot && it.ID !in dismissedMorePanelRedDotIds }
        btnMoreRedDot.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun updateInputHintVisibility(state: InputUiState) {
        val shouldHideHint = state.surface != InputSurfaceState.NONE || state.keyboardHeight > 0
        val hintRes = if (config.enableLongPressToTalk) {
            R.string.message_input_edit_text_hint
        } else {
            R.string.message_input_edit_text_hint_text_only
        }
        val hint = config.appearance?.field?.hintText?.toString() ?: context.getString(hintRes)
        val nextHint = if (shouldHideHint) "" else hint
        if (editText.hint?.toString().orEmpty() != nextHint) {
            editText.hint = nextHint
            editText.requestLayout()
            editText.invalidate()
        }
    }


    private fun bindViews() {
        val previousAnimatedPanelHeight = if (::panelAnimator.isInitialized) {
            panelAnimator.currentAnimatedPanelHeight
        } else {
            0
        }
        val previousInputText = if (::textController.isInitialized) {
            textController.inputText
        } else {
            ""
        }
        toolbarRow = findViewById(R.id.message_input_toolbar_row)
        topDivider = findViewById(R.id.message_input_top_divider)
        quoteContainer = findViewById(R.id.message_input_quote_container)
        quoteSummaryView = findViewById(R.id.message_input_quote_summary)
        quoteCloseView = findViewById(R.id.message_input_quote_close)
        voiceTranscriptionContainer = findViewById(R.id.message_input_voice_transcription_container)
        voiceTranscriptionEditText = findViewById(R.id.message_input_voice_transcription_edit_text)
        voiceTranscriptionCancel = findViewById(R.id.message_input_voice_transcription_cancel)
        voiceTranscriptionSendAudio = findViewById(R.id.message_input_voice_transcription_send_audio)
        voiceTranscriptionSendText = findViewById(R.id.message_input_voice_transcription_send_text)
        editText = findViewById(R.id.message_input_edit_text)
        btnMore = findViewById(R.id.message_input_btn_more)
        btnMoreIcon = findViewById(R.id.message_input_btn_more_icon)
        btnMoreRedDot = findViewById(R.id.message_input_btn_more_red_dot)
        inputContainer = findViewById(R.id.message_input_container)
        inputSwitchContainer = findViewById(R.id.message_input_switch_container)
        btnEmoji = findViewById(R.id.message_input_btn_emoji)
        btnEmojiIcon = findViewById(R.id.message_input_btn_emoji_icon)
        btnAudioRecord = findViewById(R.id.message_input_btn_audio_record)
        btnAudioRecordIcon = findViewById(R.id.message_input_btn_audio_record_icon)
        spaceAfterAudioRecord = findViewById(R.id.message_input_space_after_audio_record)
        spaceAfterEmoji = findViewById(R.id.message_input_space_after_emoji)
        spaceAfterSend = findViewById(R.id.message_input_space_after_send)
        btnSend = findViewById(R.id.message_input_btn_send)
        btnSendIcon = findViewById(R.id.message_input_btn_send_icon)
        btnSendText = findViewById(R.id.message_input_btn_send_text)
        btnSendRedDot = findViewById(R.id.message_input_btn_send_red_dot)
        btnChatbotStop = findViewById(R.id.message_input_btn_chatbot_stop)
        btnChatbotStopIcon = findViewById(R.id.message_input_btn_chatbot_stop_icon)
        btnPressToTalk = findViewById<AudioRecorderView>(R.id.message_input_btn_press_to_talk).apply {
            config = AudioRecorderViewConfig(
                minDurationMs = AUDIO_MIN_RECORD_TIME,
                maxDurationMs = this@MessageInputView.config.audioMaxRecordDurationMs
                    .coerceAtLeast(AUDIO_MIN_RECORD_TIME),
                enableRealtimeVoiceToText = this@MessageInputView.config.enableRealtimeVoiceToText
            )
        }
        panelContainer = findViewById(R.id.message_input_panel_container)
        textController = MessageInputTextController(
            context = context,
            editText = editText,
            configProvider = { config },
            viewModelProvider = { viewModel },
            isCoordinatorInitialized = { ::coordinator.isInitialized },
            currentState = { coordinator.state.value },
            updateSendButtonVisibility = { state -> updateSendButtonVisibility(state) },
            clearQuote = { coordinator.dispatch(OverlayEvent.ClearQuote) },
            onMentionTrigger = { mentionController.showMentionMemberDialog() },
            onTypingContentChanged = { isTyping ->
                typingStatusSender?.invoke(isTyping)
            },
            onUserClearedText = { handleTextSubmitted() },
            initialInputText = previousInputText
        )
        mentionController = MessageInputMentionController(
            context = context,
            textController = textController,
            coordinatorProvider = { coordinator },
            viewModelProvider = { viewModel }
        )
        panelAnimator = MessageInputPanelAnimator(
            panelContainer = panelContainer,
            lastRenderedKeyboardHeight = { lastRenderedState?.keyboardHeight },
            initialAnimatedPanelHeight = previousAnimatedPanelHeight
        )
        panelContentController = MessageInputPanelContentController.attach(
            context = context,
            panelContainer = panelContainer,
            editText = editText,
            currentPanel = { lastRenderedState?.panel },
            onSendClick = { textController.sendCurrentText(onSubmitted = ::handleTextSubmitted) },
            onCustomEmojiClick = { group, emoji ->
                val faceIndex = EmojiManager.emojiGroupList.indexOfFirst { it.id == group.id }
                textController.sendFaceMessage(faceIndex.coerceAtLeast(0), emoji.key)
            },
            onMoreActionRedDotDismissed = { actionID ->
                dismissedMorePanelRedDotIds.add(actionID)
                updateMoreButtonRedDotVisibility()
            }
        )
    }

    private fun setupListeners() {
        MessageInputListenerBinder.bind(
            btnMore = btnMore,
            btnSend = btnSend,
            btnAudioRecord = btnAudioRecord,
            btnEmoji = btnEmoji,
            btnPressToTalk = btnPressToTalk,
            editText = editText,
            inputContainer = inputContainer,
            coordinatorProvider = { coordinator },
            viewModelProvider = { viewModel },
            isLongPressToTalkEnabled = { config.enableLongPressToTalk },
            sendCurrentText = {
                if (textController.inputText.isNotEmpty()) {
                    consumeSendButtonRedDot()
                }
                textController.sendCurrentText(onSubmitted = ::handleTextSubmitted)
            },
            openVoiceTranscriptionDraft = { audioPath, duration, initialText ->
                openVoiceTranscriptionDraft(audioPath, duration, initialText)
            },
            updateVoiceTranscriptionDraft = { audioPath, text ->
                updateVoiceTranscriptionDraft(audioPath, text)
            },
            logDebug = { message -> Log.d(TAG, message) }
        )
        btnChatbotStop.setOnClickListener {
            chatbotController?.sendInterrupt(
                object : CompletionHandler {
                    override fun onSuccess() = Unit

                    override fun onFailure(code: Int, desc: String) {
                        ChatToast.show(
                            context,
                            desc.takeIf { it.isNotBlank() }
                                ?: context.getString(R.string.message_input_send_failed),
                            style = ChatToast.Style.ERROR
                        )
                    }
                }
            )
        }
        setupVoiceTranscriptionDraftListeners()
        setupQuotePreviewListeners()
    }

    private fun setupQuotePreviewListeners() {
        // 引用条起止边与输入框对齐：语音按钮显示/隐藏、发送/更多按钮切换、RTL 都随输入框实际位置变化
        inputSwitchContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncQuoteContainerInsets()
        }
        quoteCloseView.isClickable = true
        quoteCloseView.isFocusable = true
        quoteCloseView.setOnClickListener {
            if (::coordinator.isInitialized) {
                coordinator.dispatch(OverlayEvent.ClearQuote)
            }
        }
    }

    /**
     * 让引用预览条的 start/end 边与输入框（message_input_switch_container）的 start/end 边对齐。
     * toolbarRow 与 quoteContainer 是同一父布局下的全宽兄弟节点，输入框在 toolbarRow 内的偏移即为所需外边距。
     */
    private fun syncQuoteContainerInsets() {
        val inputWidth = inputSwitchContainer.width
        val rowWidth = toolbarRow.width
        if (inputWidth <= 0 || rowWidth <= 0 || toolbarRow.visibility != View.VISIBLE) return
        val left = inputSwitchContainer.left
        val right = rowWidth - inputSwitchContainer.right
        val isRtl = quoteContainer.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val start = if (isRtl) right else left
        val end = if (isRtl) left else right
        val params = quoteContainer.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (params.marginStart == start && params.marginEnd == end) return
        quoteContainer.post {
            val lp = quoteContainer.layoutParams as? ViewGroup.MarginLayoutParams ?: return@post
            if (lp.marginStart == start && lp.marginEnd == end) return@post
            lp.marginStart = start
            lp.marginEnd = end
            quoteContainer.layoutParams = lp
        }
    }

    private fun setupVoiceTranscriptionDraftListeners() {
        voiceTranscriptionCancel.setOnClickListener {
            hideVoiceTranscriptionDraft()
        }
        voiceTranscriptionSendAudio.setOnClickListener {
            val audioPath = voiceTranscriptionAudioPath ?: return@setOnClickListener
            val duration = voiceTranscriptionAudioDurationSecond.coerceAtLeast(1)
            viewModel?.sendAudioMessage(audioPath, duration)
            hideVoiceTranscriptionDraft()
        }
        voiceTranscriptionSendText.setOnClickListener {
            val text = voiceTranscriptionEditText.text?.toString().orEmpty()
            if (text.isBlank()) {
                return@setOnClickListener
            }
            viewModel?.sendTextMessage(
                context = context,
                text = text,
                mentionList = emptyList(),
                onSuccess = { hideVoiceTranscriptionDraft() }
            )
        }
    }

    /**
     * 松手转文字：把草稿浮层铺出来。
     *
     * [initialText] 有值时浮层直接铺成可编辑的最终形态，省掉一轮「三个点 → 文本」切换，
     * 以及它带来的气泡高度、位置跳动。为空表示文本还没到（实时识别没跑起来、或回落到
     * 上传整段音频），这时才显示识别中，等 [updateVoiceTranscriptionDraft] 来填。
     */
    private fun openVoiceTranscriptionDraft(
        audioPath: String,
        audioDurationSecond: Int,
        initialText: String?,
    ) {
        if (voiceTranscriptionOverlay != null) {
            return
        }
        voiceTranscriptionAudioPath = audioPath
        voiceTranscriptionAudioDurationSecond = audioDurationSecond
        pauseKeyboardBridgeForVoiceTranscriptionOverlay()
        voiceTranscriptionOverlay = MessageInputVoiceTranscriptionOverlay(
            anchorView = this,
            audioPath = audioPath,
            audioDurationSecond = audioDurationSecond,
            text = initialText,
            onCancel = {
                clearVoiceTranscriptionOverlayState()
            },
            onSendAudio = { path, duration ->
                viewModel?.sendAudioMessage(path, duration)
                clearVoiceTranscriptionOverlayState()
            },
            onSendText = { currentText ->
                viewModel?.sendTextMessage(
                    context = context,
                    text = currentText,
                    mentionList = emptyList(),
                    onSuccess = { clearVoiceTranscriptionOverlayState() }
                )
            },
            onDismissed = {
                resumeKeyboardBridgeAfterVoiceTranscriptionOverlay()
                clearVoiceTranscriptionOverlayState()
            },
            onTranslate = { sourceText, targetLanguage, onSuccess, onFailure ->
                val vm = viewModel
                if (vm != null) {
                    vm.translateRecordText(sourceText, targetLanguage, onSuccess, onFailure)
                } else {
                    onFailure()
                }
            },
            onStartSpeak = { speakText, onStart, onComplete, onError ->
                val vm = viewModel
                if (vm != null) {
                    vm.startRecordTranslationSpeak(context, speakText, onStart, onComplete, onError)
                } else {
                    onError()
                }
            },
            onStopSpeak = {
                viewModel?.stopRecordTranslationSpeak()
            },
            allowSendOriginalVoice = config.enableSendRecordedVoice,
        ).also { it.show() }
    }

    /**
     * 识别结果到了，填进已经铺开的草稿浮层。
     *
     * 浮层已经关掉、或这期间又录了另一条语音时丢弃——迟到的结果不该盖到新的录音上。
     */
    private fun updateVoiceTranscriptionDraft(audioPath: String, text: String?) {
        if (voiceTranscriptionAudioPath != audioPath) {
            return
        }
        voiceTranscriptionOverlay?.updateResult(text)
    }

    private fun pauseKeyboardBridgeForVoiceTranscriptionOverlay() {
        if (isKeyboardBridgePausedForVoiceOverlay) {
            return
        }
        val bridge = keyboardBridge ?: return
        bridge.listener = null
        bridge.detach(this)
        isKeyboardBridgePausedForVoiceOverlay = true
    }

    private fun resumeKeyboardBridgeAfterVoiceTranscriptionOverlay() {
        if (!isKeyboardBridgePausedForVoiceOverlay) {
            return
        }
        val bridge = keyboardBridge
        if (bridge == null || !isAttachedToWindow || !::coordinator.isInitialized) {
            isKeyboardBridgePausedForVoiceOverlay = false
            return
        }
        bridge.listener = coordinator
        bridge.attach(this)
        isKeyboardBridgePausedForVoiceOverlay = false
    }

    private fun clearVoiceTranscriptionOverlayState() {
        voiceTranscriptionOverlay = null
        voiceTranscriptionAudioPath = null
        voiceTranscriptionAudioDurationSecond = 0
    }

    private fun hideVoiceTranscriptionDraft() {
        voiceTranscriptionOverlay?.dismiss()
        clearVoiceTranscriptionOverlayState()
        voiceTranscriptionEditText.setText("")
        voiceTranscriptionContainer.visibility = View.GONE
        toolbarRow.visibility = View.VISIBLE
        if (::coordinator.isInitialized) {
            coordinator.dispatch(PanelEvent.RequestCollapse)
        }
    }

    private fun refreshMorePanelActions() {
        val vm = viewModel ?: return
        if (!::panelContentController.isInitialized) return
        morePanelActions = vm.getActions(context, config)
        dismissedMorePanelRedDotIds.clear()
        panelContentController.refreshMorePanelActions(morePanelActions, dismissedMorePanelRedDotIds)
        updateMoreButtonRedDotVisibility()
    }

    private fun applyConfig() {
        if (!hasBoundViews) return
        btnMore.visibility = if (config.isShowMore) View.VISIBLE else View.GONE
        btnAudioRecord.visibility = if (config.isShowAudioRecorder) View.VISIBLE else View.GONE
        btnEmoji.visibility = if (config.isShowEmoji) View.VISIBLE else View.GONE
        spaceAfterAudioRecord.visibility = btnAudioRecord.visibility
        spaceAfterEmoji.visibility = btnEmoji.visibility
        btnPressToTalk.config = btnPressToTalk.config.copy(
            minDurationMs = AUDIO_MIN_RECORD_TIME,
            maxDurationMs = config.audioMaxRecordDurationMs.coerceAtLeast(AUDIO_MIN_RECORD_TIME),
            enableRealtimeVoiceToText = config.enableRealtimeVoiceToText,
            enableReleaseToSendVoice = config.enableSendRecordedVoice,
        )
        updateColors(
            lastColors ?: ChatThemeStore.shared(context).themeState.value.colors
        )
        lastRenderedState?.let {
            updateInputHintVisibility(it)
            updateButtonIcons(it)
        }
        if (::coordinator.isInitialized) {
            updateSendButtonVisibility(coordinator.state.value)
        } else if (chatbotController?.canInterrupt == true) {
            btnMore.visibility = View.GONE
            btnSend.visibility = View.GONE
            btnChatbotStop.visibility = View.VISIBLE
        } else {
            btnChatbotStop.visibility = View.GONE
        }
        refreshMorePanelActions()
    }

    private fun updateColors(colors: ChatColorTokens) {
        lastColors = colors
        val appearance = config.appearance

        background = MessageInputAppearanceApplier.fillDrawable(
            fill = appearance?.fill ?: MessageInputFill.Color(colors.bgColorBottomBar),
            cornerRadiusDp = null,
            density = density
        )
        topDivider.setBackgroundColor(colors.strokeColorPrimary)
        topDivider.visibility = if (appearance?.showTopDivider == false) {
            View.GONE
        } else {
            View.VISIBLE
        }
        // Ardot 02-03 #269:79：bgColorTagMask 圆角 4（浅色叠栏底 ≈ #EAEAEA），13 号 secondary；关闭 16 圆 tertiary 底 + 白叉
        quoteContainer.background = GradientDrawable().apply {
            setColor(colors.bgColorTagMask)
            cornerRadius = ChatMetrics.CHAT_BUBBLE_RADIUS * density
        }
        quoteSummaryView.setTextColor(colors.textColorSecondary)
        quoteSummaryView.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            ChatThemeStore.shared(context).themeState.value.fonts.tip.size
        )
        quoteCloseView.imageTintList = ColorStateList.valueOf(colors.textColorButton)
        quoteCloseView.background = InsetDrawable(
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colors.textColorTertiary)
            },
            quoteCloseView.paddingStart
        )
        btnMoreRedDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colors.textColorError)
        }
        updateSendButtonRedDotVisibility()

        applyInputFieldAppearance(appearance?.field, colors)
        applyToolbarButtonAppearance(appearance, colors)
        panelContentController.applyMorePanelAppearance(appearance?.morePanel)

        voiceTranscriptionEditText.setTextColor(colors.textColorButton)
        voiceTranscriptionEditText.setHintTextColor(colors.textColorButton)
        voiceTranscriptionContainer.setBackgroundColor(colors.bgColorOperate)
        voiceTranscriptionEditText.background = GradientDrawable().apply {
            setColor(colors.buttonColorPrimaryDefault)
            cornerRadius = 12f * density
        }
        val secondaryButtonBg = GradientDrawable().apply {
            setColor(colors.buttonColorSecondaryDefault)
            cornerRadius = 18f * density
        }
        voiceTranscriptionCancel.background = secondaryButtonBg.constantState?.newDrawable()?.mutate()
        voiceTranscriptionSendAudio.background = secondaryButtonBg.constantState?.newDrawable()?.mutate()
        voiceTranscriptionSendText.background = GradientDrawable().apply {
            setColor(colors.buttonColorPrimaryDefault)
            cornerRadius = 18f * density
        }
        voiceTranscriptionCancel.setTextColor(colors.textColorPrimary)
        voiceTranscriptionSendAudio.setTextColor(colors.textColorPrimary)
        voiceTranscriptionSendText.setTextColor(colors.textColorButton)
    }

    private fun applyInputFieldAppearance(
        field: MessageInputFieldAppearance?,
        colors: ChatColorTokens
    ) {
        inputSwitchContainer.background = MessageInputAppearanceApplier.fillDrawable(
            fill = field?.fill ?: MessageInputFill.Color(colors.bgColorInput),
            cornerRadiusDp = field?.cornerRadiusDp ?: DEFAULT_FIELD_CORNER_RADIUS_DP,
            density = density
        )
        field?.minHeightDp?.let { minHeightDp ->
            val minHeightPx = (minHeightDp * density).toInt()
            inputSwitchContainer.minimumHeight = minHeightPx
            inputContainer.minimumHeight = minHeightPx
            btnPressToTalk.layoutParams?.let { params ->
                params.height = minHeightPx
                btnPressToTalk.layoutParams = params
            }
        }
        field?.horizontalPaddingDp?.let { paddingDp ->
            val paddingPx = (paddingDp * density).toInt()
            inputContainer.setPaddingRelative(
                paddingPx,
                inputContainer.paddingTop,
                paddingPx,
                inputContainer.paddingBottom
            )
        }
        val textColor = field?.textColor ?: colors.textColorPrimary
        editText.setTextColor(textColor)
        editText.setHintTextColor(field?.hintColor ?: colors.textColorTertiary)
        btnPressToTalk.setTextColor(textColor)
    }

    private fun applyToolbarButtonAppearance(
        appearance: MessageInputAppearance?,
        colors: ChatColorTokens
    ) {
        val secondaryDefaults = MessageInputAppearanceApplier.ActionButtonDefaults(
            sizeDp = DEFAULT_TOOLBAR_BUTTON_SIZE_DP,
            iconTint = colors.textColorPrimary
        )
        MessageInputAppearanceApplier.applyActionButton(
            container = btnAudioRecord,
            iconView = btnAudioRecordIcon,
            labelView = null,
            appearance = appearance?.audioRecordButton,
            defaults = secondaryDefaults
        )
        MessageInputAppearanceApplier.applyActionButton(
            container = btnEmoji,
            iconView = btnEmojiIcon,
            labelView = null,
            appearance = appearance?.emojiButton,
            defaults = secondaryDefaults
        )
        MessageInputAppearanceApplier.applyActionButton(
            container = btnMore,
            iconView = btnMoreIcon,
            labelView = null,
            appearance = appearance?.moreButton,
            defaults = secondaryDefaults
        )

        val primaryDefaults = MessageInputAppearanceApplier.ActionButtonDefaults(
            sizeDp = DEFAULT_TOOLBAR_BUTTON_SIZE_DP,
            iconTint = colors.textColorButton,
            fill = MessageInputFill.Color(colors.buttonColorPrimaryDefault),
            cornerRadiusDp = MessageInputButtonAppearance.CORNER_RADIUS_PILL
        )
        btnSendIcon.setImageResource(
            MessageInputAppearanceApplier.resolveIcon(
                appearance = appearance?.sendButton,
                isActive = false,
                defaultIcon = R.drawable.message_input_send_arrow_icon
            )
        )
        // Ardot 02-03 #269:76：默认发送按钮为 32 高、圆角 4 的主色「发送」文字按钮
        val sendAppearance = appearance?.sendButton ?: MessageInputButtonAppearance(
            heightDp = DEFAULT_SEND_BUTTON_HEIGHT_DP,
            cornerRadiusDp = ChatMetrics.SMALL_BUTTON_RADIUS,
            title = context.getString(R.string.message_input_send),
            titleColor = colors.textColorButton,
            horizontalPaddingDp = DEFAULT_SEND_BUTTON_PADDING_DP
        )
        if (appearance?.sendButton == null) {
            btnSendText.applyChatFont(ChatThemeStore.shared(context).themeState.value.fonts.semibold15)
        }
        MessageInputAppearanceApplier.applyActionButton(
            container = btnSend,
            iconView = btnSendIcon,
            labelView = btnSendText,
            appearance = sendAppearance,
            defaults = primaryDefaults.copy(cornerRadiusDp = ChatMetrics.SMALL_BUTTON_RADIUS)
        )
        btnChatbotStopIcon.setImageResource(R.drawable.message_input_chatbot_stop_icon)
        MessageInputAppearanceApplier.applyActionButton(
            container = btnChatbotStop,
            iconView = btnChatbotStopIcon,
            labelView = null,
            appearance = null,
            defaults = primaryDefaults
        )
    }

    private fun setupTextWatcher() {
        textController.setupTextWatcher()
    }

    companion object {
        private const val TAG = "MsgInput.View"
        private const val MESSAGE_LIST_SOURCE = "MessageList"
        private const val BLANK_AREA_CLICK_EVENT = "onBlankAreaClick"
        private const val QUOTE_MESSAGE_EVENT = "onQuoteMessage"
        private const val DEFAULT_FIELD_CORNER_RADIUS_DP = 4
        private const val DEFAULT_TOOLBAR_BUTTON_SIZE_DP = 30
        private const val DEFAULT_SEND_BUTTON_HEIGHT_DP = 32
        private const val DEFAULT_SEND_BUTTON_PADDING_DP = 12
    }
}

internal fun shouldRefreshSendButtonOnTextChanged(isCoordinatorInitialized: Boolean): Boolean {
    return isCoordinatorInitialized
}