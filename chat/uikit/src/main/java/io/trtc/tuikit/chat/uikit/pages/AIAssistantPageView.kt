package io.trtc.tuikit.chat.uikit.pages
import io.trtc.tuikit.chat.uikit.components.widgets.ActionItem
import io.trtc.tuikit.chat.uikit.components.widgets.ActionSheet

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.trtc.tuikit.chat.uikit.components.common.AtomicCallEventPublisher
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.message.MessageInputStore
import io.trtc.tuikit.atomicxcore.api.message.SendMessagePayload
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIAssistantAgent
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIAssistantAgentLoader
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIAssistantControlMessages
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIAssistantHandoffStatusLoader
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIAssistantUsageReporter
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIConstants
import io.trtc.tuikit.chat.uikit.components.aiassistant.AgentWelcomeInserter
import io.trtc.tuikit.chat.uikit.components.aiassistant.audio.SystemOpusDecoder
import io.trtc.tuikit.chat.uikit.components.aiassistant.call.AICallActivity
import io.trtc.tuikit.chat.uikit.components.aiassistant.call.AICallUiOptions
import io.trtc.tuikit.chat.uikit.components.messageinput.asr.RealtimeAsrAudioCapture
import io.trtc.tuikit.chat.uikit.components.messageinput.config.ChatMessageInputConfig
import io.trtc.tuikit.chat.uikit.components.messagelist.config.CallMessageClickContext
import io.trtc.tuikit.chat.uikit.components.messagelist.config.ChatMessageListConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens

/**
 * 体验 Demo 用来引导第一次打开 AI 首页的可选配置。不传时页面保持原样。
 *
 * 红点是否还在由宿主自己记在本地。[initialInputText] 只在发送红点还在、
 * 输入框为空且没有会话草稿时填入。
 */
class AIAssistantTrialPrompt(
    val initialInputText: String? = null,
    val shouldShowSendRedDot: () -> Boolean = { false },
    val onSendRedDotClick: () -> Unit = {},
    val shouldShowCallRedDot: () -> Boolean = { false },
    val onCallRedDotClick: () -> Unit = {},
    /** 标题栏左侧的返回入口文案，和 [onBack] 同时传才显示。 */
    val backLabel: String? = null,
    val onBack: (() -> Unit)? = null,
    /** 输入框上方可点击的推荐问题，点一下直接发送。 */
    val quickQuestions: List<String> = emptyList(),
    /** 按当前助手提供推荐问题，切换助手时刷新；返回 null 时使用 [quickQuestions]。 */
    val quickQuestionsForAgent: ((AIAssistantAgent) -> List<String>?)? = null,
    /** 插在标题栏下方的横幅，可见性由宿主控制。 */
    val headerBanner: View? = null,
    /** 通话页的外观与引导选项，不传时通话页保持原样。 */
    val callUiOptions: AICallUiOptions? = null,
    /** 按当前助手提供通话页选项（如示例话术），返回 null 时使用 [callUiOptions]。 */
    val callUiOptionsForAgent: ((AIAssistantAgent) -> AICallUiOptions?)? = null,
    /** 是否显示标题栏右上角的语音通话入口。 */
    val showCallButton: Boolean = true,
    /** 宿主接管标题点击（如自带的助手下拉菜单），参数为标题区域；传入后标题始终带下拉箭头，不再使用内置的助手切换。 */
    val onTitleClick: ((anchor: View) -> Unit)? = null,
)

/**
 * 可复用的 AI 助手页面。助手账号由宿主通过 [AIAssistantAgentLoader] 异步提供。
 *
 * 消息列表 / 输入框走 UIKit 的 [ChatPageView]。右上角通话进入当前选中客服的会话。
 */
class AIAssistantPageView(context: Context) : FrameLayout(context) {

    private val themeStore = ChatThemeStore.shared(context)
    private val usageReporter = AIAssistantUsageReporter()
    /** 当前设备能否发起 AI 语音通话（实时识别 + Opus 解码都可用）。 */
    val isVoiceCallSupported =
        RealtimeAsrAudioCapture.isSupported() && SystemOpusDecoder.isSupported()
    private var scope: CoroutineScope? = null
    private var agentLoader: AIAssistantAgentLoader? = null
    private var handoffStatusLoader: AIAssistantHandoffStatusLoader? = null
    private var agents: List<AIAssistantAgent> = emptyList()
    private var selectedAgent: AIAssistantAgent? = null
    private var boundConversationID: String? = null
    private var fetchGeneration = 0
    private var callCheckGeneration = 0
    private var isCheckingHandoffStatus = false
    private var trialPrompt: AIAssistantTrialPrompt? = null
    /** 输入框上方固定的快捷回复，取当前助手的前 [MAX_QUICK_QUESTIONS] 条。 */
    private var currentQuestions: List<String> = emptyList()

    private val root: LinearLayout
    private val header: LinearLayout
    private val titleRow: LinearLayout
    private val title: TextView
    private val backButton: TextView
    private val titleDropdown: ImageView
    private val btnCall: ImageView
    private val btnCallButton: FrameLayout
    private val callRedDot: View
    private val divider: View
    private val emptyView: TextView
    private val chatPageView: ChatPageView
    private val questionStrip: LinearLayout
    private lateinit var questionStripScroller: HorizontalScrollView
    private val questionStripDivider: View
    private val questionStripRow: LinearLayout

    init {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        addView(root)

        header = LayoutInflater.from(context)
            .inflate(R.layout.uikit_ai_view_header, root, false) as LinearLayout
        titleRow = header.findViewById(R.id.uikit_ai_title_row)
        title = header.findViewById(R.id.uikit_ai_title)
        backButton = header.findViewById(R.id.uikit_ai_back)
        titleDropdown = header.findViewById(R.id.uikit_ai_title_dropdown)
        btnCall = header.findViewById(R.id.uikit_ai_call)
        btnCallButton = header.findViewById(R.id.uikit_ai_call_button)
        callRedDot = header.findViewById(R.id.uikit_ai_call_red_dot)
        divider = header.findViewById(R.id.uikit_ai_header_divider)
        title.text = context.getString(R.string.uikit_ai_page_title)
        titleRow.isClickable = false
        btnCallButton.visibility = View.GONE
        root.addView(header)

        emptyView = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(32), dp(48), dp(32), dp(48))
            text = context.getString(R.string.uikit_ai_agents_empty)
            visibility = View.GONE
        }
        root.addView(
            emptyView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        chatPageView = ChatPageView(context)
        chatPageView.visibility = View.GONE
        root.addView(
            chatPageView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        )

        // 快捷回复固定在输入框上方：占位参与布局（消息列表在它上方），一行纯文字、· 分隔、可横向滚动。
        // 每条单独成 TextView，行宽才能超过屏幕；整段塞进一个 TextView 时宽度会被压成父布局宽度，滑不动。
        questionStripDivider = View(context)
        questionStripRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        questionStripScroller = QuickQuestionScroller(context).apply {
            addView(
                questionStripRow,
                FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            )
        }
        questionStrip = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                questionStripDivider,
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(0.5f).coerceAtLeast(1))
            )
            addView(questionStripScroller, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            visibility = View.GONE
        }
        chatPageView.setInputTopAccessory(questionStrip)
        chatPageView.setOnTextMessageSentListener(usageReporter::onMessageSent)
    }

    @JvmOverloads
    fun setup(
        agentLoader: AIAssistantAgentLoader,
        handoffStatusLoader: AIAssistantHandoffStatusLoader? = null,
        trialPrompt: AIAssistantTrialPrompt? = null,
    ) {
        this.agentLoader = agentLoader
        this.handoffStatusLoader = handoffStatusLoader
        this.trialPrompt = trialPrompt
        applyTrialPromptDecorations(trialPrompt)
        btnCallButton.setOnClickListener { onCallClicked() }
        titleRow.setOnClickListener {
            val onTitleClick = this.trialPrompt?.onTitleClick
            if (onTitleClick != null) onTitleClick(titleRow) else showAgentPicker()
        }
        applyColors(themeStore.themeState.value.colors)
        if (isAttachedToWindow) {
            reloadAgents()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scope = CoroutineScope(Dispatchers.Main + SupervisorJob()).also { s ->
            s.launch {
                themeStore.themeState.collectLatest { state ->
                    applyColors(state.colors)
                }
            }
        }
        if (agentLoader != null) {
            reloadAgents()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        fetchGeneration++
        callCheckGeneration++
        isCheckingHandoffStatus = false
        scope?.cancel()
        scope = null
    }

    /** Call when a persistent tab becomes visible again so its host-provided directory is refreshed. */
    fun onPageVisible() {
        if (isAttachedToWindow && agentLoader != null) {
            reloadAgents()
        }
    }

    /** 有可用的 AI 助手、并且设备支持时，返回 true。 */
    fun canStartVoiceCall(): Boolean = selectedAgent != null && isVoiceCallSupported

    /** 和点右上角通话按钮效果一致：会先查人工转接状态。 */
    fun startVoiceCall() {
        onCallClicked()
    }

    private fun applyTrialPromptDecorations(prompt: AIAssistantTrialPrompt?) {
        val back = prompt?.onBack
        val backLabel = prompt?.backLabel
        if (back != null && !backLabel.isNullOrEmpty()) {
            backButton.text = backLabel
            backButton.visibility = View.VISIBLE
            backButton.setOnClickListener { back() }
        } else {
            backButton.visibility = View.GONE
        }
        prompt?.headerBanner?.let { banner ->
            if (banner.parent == null) {
                root.addView(banner, root.indexOfChild(header) + 1)
            }
        }
        if (prompt?.quickQuestions.isNullOrEmpty() && prompt?.quickQuestionsForAgent == null) {
            return
        }
        setQuickQuestions(prompt?.quickQuestions.orEmpty())
    }

    /** 换成当前助手的快捷回复。 */
    private fun setQuickQuestions(questions: List<String>) {
        currentQuestions = questions
        rebuildQuestionStrip()
    }

    /**
     * 输入框上方固定的一行快捷回复：纯文字、`·` 分隔、最多 [MAX_QUICK_QUESTIONS] 条。
     * 不随输入隐藏，一直占位；助手没有配置问题时整行收起。
     */
    private fun rebuildQuestionStrip() {
        val visible = if (selectedAgent != null) {
            currentQuestions.take(MAX_QUICK_QUESTIONS)
        } else {
            emptyList()
        }
        questionStripRow.removeAllViews()
        if (visible.isEmpty()) {
            questionStrip.visibility = View.GONE
            return
        }
        val colors = themeStore.themeState.value.colors
        visible.forEachIndexed { index, question ->
            if (index > 0) {
                questionStripRow.addView(questionLabel(" $QUESTION_SEPARATOR ", colors.textColorTertiary))
            }
            questionStripRow.addView(questionLabel(question, colors.textColorSecondary).apply {
                setOnClickListener { sendQuickQuestion(question) }
            })
        }
        questionStrip.visibility = View.VISIBLE
        questionStripScroller.scrollTo(0, 0)
    }

    private fun questionLabel(text: String, color: Int): TextView {
        return TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(color)
            setLines(1)
            includeFontPadding = false
        }
    }

    private fun sendQuickQuestion(text: String) {
        val conversationID = boundConversationID ?: return
        MessageInputStore.create(conversationID).sendMessage(
            SendMessagePayload.TextSendMessagePayload(text),
            null,
            object : CompletionHandler {
                override fun onSuccess() {
                    usageReporter.onMessageSent()
                }

                override fun onFailure(code: Int, desc: String) {
                    Toast.makeText(context, R.string.uikit_ai_call_send_failed, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    private fun reloadAgents() {
        val loader = agentLoader ?: return
        val generation = ++fetchGeneration
        loader.load { loadedAgents ->
            post {
                if (generation != fetchGeneration) {
                    return@post
                }
                onAgentsLoaded(loadedAgents)
            }
        }
    }

    private fun onAgentsLoaded(agents: List<AIAssistantAgent>) {
        this.agents = agents
        if (agents.isEmpty()) {
            selectedAgent = null
            boundConversationID = null
            title.text = context.getString(R.string.uikit_ai_page_title)
            val hostPicker = trialPrompt?.onTitleClick != null
            titleDropdown.visibility = if (hostPicker) View.VISIBLE else View.GONE
            titleRow.isClickable = hostPicker
            btnCallButton.visibility = View.GONE
            updateCallRedDot()
            chatPageView.visibility = View.GONE
            emptyView.visibility = View.VISIBLE
            rebuildQuestionStrip()
            return
        }
        emptyView.visibility = View.GONE
        btnCallButton.visibility =
            if (isVoiceCallSupported && trialPrompt?.showCallButton != false) View.VISIBLE else View.GONE
        updateCallRedDot()
        val currentId = selectedAgent?.id
        val next = agents.firstOrNull { it.id == currentId } ?: agents.first()
        bindAgent(next, agents)
    }

    private fun bindAgent(agent: AIAssistantAgent, agents: List<AIAssistantAgent>) {
        if (selectedAgent?.id != agent.id) {
            callCheckGeneration++
            isCheckingHandoffStatus = false
        }
        selectedAgent = agent
        title.text = agent.displayName
        trialPrompt?.let { prompt ->
            prompt.quickQuestionsForAgent?.let { setQuickQuestions(it(agent) ?: prompt.quickQuestions) }
        }
        val canSwitch = agents.size > 1 || trialPrompt?.onTitleClick != null
        titleDropdown.visibility = if (canSwitch) View.VISIBLE else View.GONE
        titleRow.isClickable = canSwitch
        if (boundConversationID == agent.conversationID && chatPageView.visibility == View.VISIBLE) {
            AgentWelcomeInserter.insertIfConversationEmpty(agent) {}
            return
        }
        AgentWelcomeInserter.insertIfConversationEmpty(agent) {
            if (selectedAgent?.id != agent.id ||
                selectedAgent?.conversationID != agent.conversationID
            ) {
                return@insertIfConversationEmpty
            }
            chatPageView.setup(
                conversationID = agent.conversationID,
                messageListConfig = ChatMessageListConfig(
                    isShowLeftAvatar = false,
                    isShowRightAvatar = false,
                ).addMessageExclusion { AIAssistantControlMessages.isControlMessage(it) }
                    // 回复可能来自人工客服，客户端分不清，等服务端下发「正在输入」再展示
                    .setEnableChatbotReplyPlaceholder(false)
                    .setCallMessageClickListener { clickContext ->
                        onCallMessageClicked(clickContext)
                        true
                    },
                messageInputConfig = ChatMessageInputConfig(
                    isShowAudioCall = false,
                    isShowVideoCall = false,
                    isShowMore = false,
                    isShowEmoji = false,
                    enableSendRecordedVoice = false,
                ).apply {
                    val prompt = trialPrompt
                    initialInputText = prompt?.initialInputText
                    shouldShowSendButtonRedDot = prompt?.shouldShowSendRedDot
                    onSendButtonRedDotClick = prompt?.onSendRedDotClick
                },
                onMultiSelectStateChanged = { isMultiSelect ->
                    chatPageView.setMessageListFooterOverlayVisible(!isMultiSelect)
                },
            )
            chatPageView.setMessageListFooterOverlayVisible(true)
            boundConversationID = agent.conversationID
            chatPageView.visibility = View.VISIBLE
        }
    }

    private fun onCallClicked() {
        if (callRedDot.visibility == View.VISIBLE) {
            callRedDot.visibility = View.GONE
            trialPrompt?.onCallRedDotClick?.invoke()
        }
        val agent = selectedAgent ?: return
        val statusLoader = handoffStatusLoader
        if (statusLoader == null) {
            startAiVoiceCall(agent)
            return
        }
        if (isCheckingHandoffStatus) {
            return
        }
        isCheckingHandoffStatus = true
        val generation = ++callCheckGeneration
        statusLoader.load { status ->
            post {
                if (generation != callCheckGeneration) {
                    return@post
                }
                isCheckingHandoffStatus = false
                if (!isAttachedToWindow || selectedAgent?.id != agent.id) {
                    return@post
                }
                when {
                    status.isSeatCallable -> {
                        AtomicCallEventPublisher.publishStartCall(
                            participantIds = listOf(status.seatImUserId.trim()),
                            mediaType = AtomicCallEventPublisher.MEDIA_TYPE_AUDIO,
                            chatGroupId = null,
                        )
                    }
                    status.isWaitingForSeat -> {
                        Toast.makeText(
                            context,
                            R.string.uikit_ai_call_handoff_waiting,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    else -> startAiVoiceCall(agent)
                }
            }
        }
    }

    private fun onCallMessageClicked(clickContext: CallMessageClickContext) {
        val agent = selectedAgent ?: return
        val statusLoader = handoffStatusLoader
        if (statusLoader == null) {
            Toast.makeText(
                context,
                R.string.uikit_ai_call_handoff_required,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        if (isCheckingHandoffStatus) {
            return
        }
        isCheckingHandoffStatus = true
        val generation = ++callCheckGeneration
        statusLoader.load { status ->
            post {
                if (generation != callCheckGeneration) {
                    return@post
                }
                isCheckingHandoffStatus = false
                if (!isAttachedToWindow || selectedAgent?.id != agent.id) {
                    return@post
                }
                when {
                    status.isSeatCallable -> {
                        clickContext.startCall(status.seatImUserId)
                    }
                    status.isWaitingForSeat -> {
                        Toast.makeText(
                            context,
                            R.string.uikit_ai_call_handoff_waiting,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    else -> {
                        Toast.makeText(
                            context,
                            R.string.uikit_ai_call_handoff_required,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    private fun startAiVoiceCall(agent: AIAssistantAgent) {
        if (!isVoiceCallSupported) {
            return
        }
        usageReporter.onVoiceEntered()
        val options = trialPrompt?.let { it.callUiOptionsForAgent?.invoke(agent) ?: it.callUiOptions }
        AICallActivity.start(context, agent.imUserId, options)
    }

    private fun showAgentPicker() {
        if (agents.size <= 1) {
            return
        }
        // Ardot 07-02：选择助手为底部面板（标题「选择助手」）
        ActionSheet.show(
            context = context,
            options = agents.map { agent -> ActionItem(text = agent.displayName, value = agent) },
            title = context.getString(R.string.uikit_ai_select_agent),
        ) { item ->
            (item.value as? AIAssistantAgent)?.let { bindAgent(it, agents) }
        }
    }

    private fun applyColors(colors: ChatColorTokens) {
        root.setBackgroundColor(colors.bgColorDefault)
        header.setBackgroundColor(colors.bgColorDefault)
        title.setTextColor(colors.textColorPrimary)
        titleDropdown.setColorFilter(colors.textColorPrimary)
        btnCall.setColorFilter(colors.textColorPrimary)
        callRedDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colors.textColorError)
        }
        updateCallRedDot()
        divider.setBackgroundColor(colors.strokeColorPrimary)
        emptyView.setTextColor(colors.textColorSecondary)
        questionStrip.setBackgroundColor(colors.bgColorBottomBar)
        questionStripDivider.setBackgroundColor(colors.strokeColorPrimary)
        backButton.setTextColor(colors.textColorPrimary)
        rebuildQuestionStrip()
    }

    private fun updateCallRedDot() {
        val show = btnCallButton.visibility == View.VISIBLE &&
            trialPrompt?.shouldShowCallRedDot?.invoke() == true
        callRedDot.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun dp(value: Int): Int = dp(value.toFloat())

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    /**
     * 快捷回复超出屏幕时自己横向滚。AI 页经常嵌在 ViewPager 里，按下时先拦住父级，
     * 否则左右滑会被当成切 tab。
     */
    private class QuickQuestionScroller(context: Context) : HorizontalScrollView(context) {
        init {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (canScrollHorizontally(-1) || canScrollHorizontally(1)) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            return super.dispatchTouchEvent(ev)
        }
    }

    private companion object {
        /** 推荐问题一行最多显示几条，多了就不再堆叠。 */
        const val MAX_QUICK_QUESTIONS = 3
        const val QUESTION_SEPARATOR = "·"
    }
}