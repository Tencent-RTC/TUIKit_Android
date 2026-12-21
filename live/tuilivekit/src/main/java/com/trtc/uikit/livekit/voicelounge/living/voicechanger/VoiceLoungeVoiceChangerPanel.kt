package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.BidirectionalProgressOutline
import com.trtc.uikit.livekit.common.theme.BottomSheetView
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.blackAlpha
import com.trtc.uikit.livekit.voicelounge.clipRounded
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.gradientDrawable
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.loadUrl
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.roundedDrawable
import com.trtc.uikit.livekit.voicelounge.setPressAlpha
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import com.trtc.uikit.livekit.voicelounge.whiteAlpha
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceChangerData.Voice
import com.trtc.uikit.livekit.voicelounge.settings.audioeffect.VoiceLoungeVoiceTuner
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeSkin
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 语聊房基础变声、AI 变声和本地试听面板。 */
internal class VoiceLoungeVoiceChangerPanel(
    context: Context,
    private val hidesUnsupportedVoiceNotice: () -> Boolean,
    private val onHideUnsupportedVoiceNotice: () -> Unit,
) : BottomSheetView(context) {
    /** 应用某声音（含原声）→ 宿主刷新底栏按钮头像、公屏系统消息等。 */
    var onApplyVoice: ((Voice) -> Unit)? = null
    var onRestoreVoice: (() -> Unit)? = null
    private var unsupportedNoticeGeneration = 0
    private var unsupportedNotice: android.app.Dialog? = null

    private fun invalidateVoiceActions() {
        unsupportedNoticeGeneration++
        unsupportedNotice?.dismiss()
        unsupportedNotice = null
    }

    private fun showUnsupportedVoiceNotice(generation: Int = unsupportedNoticeGeneration) {
        if (!isShowing || tab != TAB_AI || generation != unsupportedNoticeGeneration || unsupportedNotice != null) return
        if (hidesUnsupportedVoiceNotice()) {
            LiveToast.showScoped(context, context.getString(R.string.livekit_voicelounge_voice_unsupported))
            return
        }
        val notice = android.app.Dialog(context)
        val alert = com.trtc.uikit.livekit.voicelounge.living.confirm.VoiceLoungeAlertView(context)
        notice.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        notice.setContentView(alert)
        notice.window?.setBackgroundDrawableResource(android.R.color.transparent)
        notice.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        notice.setOnDismissListener { if (unsupportedNotice === notice) unsupportedNotice = null }
        alert.showVoiceUnsupported(onDismiss = notice::dismiss, onHide = onHideUnsupportedVoiceNotice)
        unsupportedNotice = notice
        notice.show()
        notice.window?.setLayout(MATCH, MATCH)
    }

    /** 房间变声名牌；只有魔音卡使用剩余秒数。 */
    var onVoiceStateChange: ((voice: Voice?, secondsLeft: Int) -> Unit)? = null
    private var bottomInset = 0
    private lateinit var paneBody: FrameLayout

    private val paneBottomPadding: Int get() = maxOf(bottomInset, ScreenUtil.dip2px(PANE_BOTTOM_GAP))
    override val sheetHeight: Int get() = ScreenUtil.dip2px(CONTENT_HEIGHT.toFloat()) + paneBottomPadding

    // 状态
    private var tab = TAB_AI
    private val voiceOwner = Any()
    private var aiPageJob: Job? = null
    private var aiPageActive = false
    private val aiModelReady: Boolean
        get() = !VoiceChangerAIEngine.unsupported && VoiceChangerAIEngine.modelState.value == VoiceChangerAIEngine.ModelState.Ready
    private var pos = 0f              // 轮播中的连续位置。
    private var cur = -1              // 居中声音的 ROLES 下标。
    private var voicePreviewPlaying = false
    private var applied: Voice? = null
    private val recent = ArrayList<Voice>()
    private val saved = ArrayList<Voice>()
    private var managing = false
    private var bp = 0f
    private var bf = 0f
    private var bSel = "custom"

    /// 魔音卡剩余秒数：由宿主写入，只用于名牌倒计时。
    private var cardLeft = 0

    /// 当前声音由魔音卡驱动：机型不支持 AI 时也保留卡面头像与倒计时，不自动回退原声。
    private var cardDriving = false

    private val presetCards = ArrayList<PresetCard>()

    // 视图
    private lateinit var tabBasic: TabButton
    private lateinit var tabAi: TabButton
    private lateinit var aiPane: FrameLayout
    private lateinit var basicPane: FrameLayout
    private lateinit var paneBg: View

    private lateinit var stage: CoverFlowStage
    private lateinit var aiCta: VoiceActionButton
    private lateinit var aiMicBtn: View
    private lateinit var modelBanner: View
    private lateinit var modelLabel: TextView
    private var skin = VoiceLoungeSkin.defaultSkin
    private lateinit var modelProgress: BidirectionalProgressOutline

    fun applySkin(skin: VoiceLoungeSkin) {
        this.skin = skin
        if (::modelProgress.isInitialized) modelProgress.setColors(skin.light, skin.mid)
    }

    private lateinit var presetsRow: LinearLayout
    private lateinit var xyPad: XyPad
    private lateinit var basicCta: VoiceActionButton
    private lateinit var basicMicBtn: View
    private var renderedBasicAction: BasicAction? = null
    private val talkArch = TalkHintArch()

    private val talkRecorder = VoiceLoungeTalkRecorder(context).apply {
        onReachLimit = { stopTalkRecording() }
        onLevel = { level -> if (talkState == TalkState.RECORDING) talkWave.pushLevel(level) }
    }
    private val talkHandler = Handler(Looper.getMainLooper())
    private var talkState = TalkState.IDLE
    private var talkHoldGeneration = 0
    private var talkBasic = false
    private var talkVoiceChanged = false
    private var talkAiRequestPending = false
    private var talkRecordingStartedMs = 0L
    private val talkWaitTimeout = Runnable { if (talkState == TalkState.WAITING) stopTalkPreview() }
    private val talkRecordTick = Runnable { updateTalkRecordingCountdown() }
    private var nextTalkBasic: Boolean? = null
    private val talkReleaseProtection = Runnable {
        talkRecorder.release()
        if (talkState == TalkState.RESTORING) {
            talkState = TalkState.IDLE
            val basic = nextTalkBasic
            nextTalkBasic = null
            if (basic != null) startTalkPreview(basic)
        }
    }
    private lateinit var talkLayer: FrameLayout
    private lateinit var talkWave: VoiceLoungeTalkWaveView
    private lateinit var talkHint: TextView
    private lateinit var talkCountdown: TextView

    init {
        sheetTitle = null
        // 隐藏默认底部面板顶部的小横杠（按产品要求）。
        contentView.handleVisible = false
        buildHeader()
        buildPanes()
        buildTalkOverlay()
        showTab(TAB_AI, initial = true)
        focusVoice(VoiceChangerData.roleIdx(VoiceChangerData.DEFAULT_ID), animate = false, force = true)
    }

    fun onDeviceUnsupported() {
        if (!talkBasic) stopTalkPreview()
        if (applied?.source == VoiceChangerData.Source.AI && !cardDriving) restore(silent = true)
        renderModelState(VoiceChangerAIEngine.modelState.value)
    }

    override fun show() {
        if (cardDriving) {
            LiveToast.showScoped(context, context.getString(R.string.livekit_voicelounge_voice_card_active))
            return
        }
        bottomInset = navigationBarHeight()
        // 两个 tab 共用底部留白，已包含系统导航栏。
        paneBody.setPadding(0, 0, 0, paneBottomPadding)
        paneBody.layoutParams = (paneBody.layoutParams as FrameLayout.LayoutParams).apply {
            height = context.dp(CONTENT_HEIGHT - PANE_TOP) + paneBottomPadding
        }
        // 调音盘拖动点 = 自己的头像。
        xyPad.setKnobAvatar(LoginStore.shared.loginState.loginUserInfo.value?.avatarURL.orEmpty())
        refreshAll()
        super.show()
        // 与抽屉容器同层，覆盖整窗但不抢当前长按手势。
        val overlayHost = contentView.parent?.parent as? FrameLayout
        if (talkLayer.parent == null) overlayHost?.addView(talkLayer, frameParams(MATCH, MATCH))
        talkHint.setPadding(0, ScreenUtil.dip2px(20f), 0, bottomInset)
    }

    override fun sheetWillPresent() {
        if (tab == TAB_AI) enterAiPage()
    }

    override fun sheetWillDismiss() {
        leaveAiPage()
        stopTalkPreview()
    }

    fun resetAll() {
        stopTalkPreview()
        applied = null
        recent.clear()
        saved.clear()
        managing = false
        bp = 0f; bf = 0f; bSel = "custom"
        xyPad.setValue(bp, bf, "custom")
        refreshAll()
        notifyVoiceState()
        showTab(TAB_AI)
        cur = -1
        focusVoice(VoiceChangerData.roleIdx(VoiceChangerData.DEFAULT_ID), animate = false, force = true)
    }

    // ───────────────── 顶部 tab ─────────────────
    private fun buildHeader() {
        // 整张面板（含 tab 栏）共用一层随角色主色变化的氛围底，避免 tab 栏与内容区割裂。
        paneBg = View(context)
        contentView.addView(paneBg, 0, frameParams(MATCH, MATCH))
        // 按产品要求去掉面板顶部的横杠。
        val header = FrameLayout(context)
        // 缩小字体到顶边的距离（没有横杠占位了）。保留 dp(10) 顶部空间给 New 徽章。
        contentView.addView(header, frameParams(MATCH, context.dp(52), Gravity.TOP, top = context.dp(10)))

        val tabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren =
            false; clipToPadding = false
        }
        header.addView(tabs, frameParams(WRAP, MATCH, Gravity.START, start = context.dp(20)))
        tabBasic = TabButton(context, "基础变声", newBadge = false)
        tabAi = TabButton(context, "AI 变声", newBadge = true)
        tabs.addView(tabBasic, linearParams(WRAP, MATCH))
        tabs.addView(tabAi, linearParams(WRAP, MATCH, start = context.dp(18)))
        tabBasic.setOnClickListener { showTab(TAB_BASIC) }
        tabAi.setOnClickListener { showTab(TAB_AI) }

        val close = ImageView(context).apply {
            setImageDrawable(crossDrawable())
            background = ovalDrawable(whiteAlpha(0.12f))
            setPadding(context.dp(9), context.dp(9), context.dp(9), context.dp(9))
            setPressAlpha()
        }
        header.addView(
            close,
            frameParams(context.dp(32), context.dp(32), Gravity.END or Gravity.CENTER_VERTICAL, end = context.dp(16))
        )
        close.setOnClickListener { dismiss() }
    }

    private fun buildPanes() {
        val body = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
        paneBody = body
        contentView.addView(body, frameParams(MATCH, MATCH, Gravity.TOP, top = context.dp(PANE_TOP)))

        aiPane = FrameLayout(context)
        basicPane = FrameLayout(context)
        body.addView(aiPane, frameParams(MATCH, MATCH))
        body.addView(basicPane, frameParams(MATCH, MATCH))

        buildAiPane()
        buildBasicPane()
    }

    private fun buildModelBanner(parent: LinearLayout) {
        modelBanner = android.view.LayoutInflater.from(context)
            .inflate(R.layout.livekit_voicelounge_voice_model_banner, parent, false)
        val radius = ScreenUtil.dip2px(14f).toFloat()
        modelBanner.background = roundedDrawable(
            whiteAlpha(0.14f), radius, ScreenUtil.dip2px(1f), whiteAlpha(0.14f),
        )
        modelLabel = modelBanner.findViewById(R.id.livekit_voice_model_label)
        modelProgress = BidirectionalProgressOutline(radius, ScreenUtil.dip2px(2f).toFloat()).apply {
            setColors(skin.light, skin.mid)
        }
        modelBanner.findViewById<View>(R.id.livekit_voice_model_progress).background = modelProgress
        parent.addView(modelBanner)
    }

    private fun enterAiPage() {
        if (aiPageActive) return
        aiPageActive = true
        VoiceChangerAIEngine.ensureModel(context)
        aiPageJob = CoroutineScope(Dispatchers.Main.immediate).launch {
            VoiceChangerAIEngine.modelState.collect(::renderModelState)
        }
    }

    private fun leaveAiPage() {
        aiPageActive = false
        stopVoicePreview()
        invalidateVoiceActions()
        aiPageJob?.cancel()
        aiPageJob = null
    }

    private fun renderModelState(state: VoiceChangerAIEngine.ModelState) {
        val needsBanner =
            state is VoiceChangerAIEngine.ModelState.Downloading || state == VoiceChangerAIEngine.ModelState.Failed
        val showBanner = needsBanner && !VoiceChangerAIEngine.unsupported
        modelBanner.visibility = if (showBanner) View.VISIBLE else View.GONE
        when (state) {
            is VoiceChangerAIEngine.ModelState.Downloading -> {
                modelLabel.text =
                    context.getString(R.string.livekit_voicelounge_voice_download_progress, state.progress)
                modelProgress.level = state.progress.coerceIn(0, 100) * 100
            }

            VoiceChangerAIEngine.ModelState.Failed -> {
                modelLabel.setText(R.string.livekit_voicelounge_voice_download_failed)
                modelProgress.level = 0
            }

            else -> Unit
        }
        renderAiCta()
    }

    // ───────────────── AI 变声 ─────────────────
    private fun buildAiPane() {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // 让中心卡的弥散底能溢出各层边界，否则会在 tab 栏下方留出硬分界。
            clipChildren = false
            clipToPadding = false
        }
        aiPane.clipChildren = false
        aiPane.clipToPadding = false
        aiPane.addView(col, frameParams(MATCH, MATCH))
        buildModelBanner(col)

        // 卡片居中于顶栏下方的剩余空间。
        stage = CoverFlowStage(context)
        col.addView(stage, linearParams(MATCH, 0, 1f))

        val buttonHeight = ScreenUtil.dip2px(ACTION_HEIGHT_DP)
        val inset = ScreenUtil.dip2px(16f)
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(actions, linearParams(MATCH, buttonHeight, start = inset, end = inset, top = inset / 2))
        aiMicBtn = buildMicButton(basic = false)
        actions.addView(aiMicBtn, linearParams(0, MATCH, MIC_WIDTH_RATIO, end = ScreenUtil.dip2px(10f)))
        aiCta = ctaView()
        actions.addView(aiCta, linearParams(0, MATCH, 1f))
        aiCta.setOnClickListener {
            when {
                cur == appliedAiIndex() -> restore()
                VoiceChangerAIEngine.unsupported -> showUnsupportedVoiceNotice()
                aiModelReady && cur >= 0 -> apply(VoiceChangerData.aiVoice(cur))
            }
        }
    }

    // ───────────────── 基础变声 ─────────────────
    private fun buildBasicPane() {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        basicPane.addView(
            col,
            frameParams(MATCH, MATCH, Gravity.TOP, start = context.dp(16), end = context.dp(16), top = context.dp(4))
        )

        val hintRow =
            LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        col.addView(hintRow, linearParams(MATCH, WRAP))
        val hint = voiceLoungeText(
            context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY, text = "选一个预设，或拖动圆点捏出你的声音"
        )
        hintRow.addView(hint, linearParams(0, WRAP, 1f))
        val reset = voiceLoungeText(
            context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.SECONDARY, Gravity.CENTER, text = "重置"
        )
        reset.setActionIcon(restoreIcon())
        reset.setTextColor(whiteAlpha(0.85f))
        reset.background = roundedDrawable(whiteAlpha(0.12f), context.dp(12).toFloat())
        reset.setPadding(context.dp(10), context.dp(5), context.dp(10), context.dp(5))
        reset.setPressAlpha()
        hintRow.addView(reset, linearParams(WRAP, WRAP))
        reset.setOnClickListener { resetBasicSelection() }

        // 预设条
        val presetsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
        }
        presetsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        presetsScroll.addView(presetsRow, FrameLayout.LayoutParams(WRAP, WRAP))
        col.addView(
            presetsScroll, linearParams(MATCH, ScreenUtil.dip2px(PRESET_HEIGHT_DP), top = ScreenUtil.dip2px(8f))
        )
        buildPresets()

        // XY 盘：弹性填满剩余高度，保证两个 tab 的操作行落在同一位置、面板高度一致。
        xyPad = XyPad(context)
        col.addView(xyPad, linearParams(MATCH, 0, 1f, top = context.dp(10)))
        xyPad.onChange = { p, f, sel ->
            bp = p; bf = f; bSel = sel
            renderBasic()
        }
        xyPad.onSettle = { renderBasic() }

        // 操作行
        val actions =
            LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val actionHeight = ScreenUtil.dip2px(ACTION_HEIGHT_DP)
        col.addView(actions, linearParams(MATCH, actionHeight, top = ScreenUtil.dip2px(14f)))
        basicMicBtn = buildMicButton(basic = true)
        actions.addView(basicMicBtn, linearParams(0, MATCH, MIC_WIDTH_RATIO, end = ScreenUtil.dip2px(10f)))
        basicCta = ctaView()
        actions.addView(basicCta, linearParams(0, MATCH, 1f))
        basicCta.setOnClickListener {
            when (basicAction()) {
                BasicAction.ORIGINAL -> Unit
                BasicAction.USE_VOICE -> apply(currentBasicVoice())
                BasicAction.RESTORE_ORIGINAL -> {
                    restore()
                    resetBasicSelection()
                }
            }
        }

    }

    private fun buildPresets() {
        addPresetCard(CUSTOM_PRESET_ID, null, context.getString(R.string.livekit_voicelounge_audio_voice_custom))
        VoiceChangerData.BASIC_PRESETS.forEach { addPresetCard(it.id, it.image, it.name) }
    }

    private fun addPresetCard(id: String, image: Int?, title: String) {
        val card = presetCard(id, image, title)
        presetsRow.addView(
            card.root, linearParams(
                ScreenUtil.dip2px(68f), ScreenUtil.dip2px(PRESET_HEIGHT_DP), end = ScreenUtil.dip2px(10f),
            )
        )
        card.root.setOnClickListener { selectPreset(id) }
        presetCards.add(card)
    }

    private fun presetCard(id: String, image: Int?, title: String): PresetCard {
        val root = FrameLayout(context).apply { clipRounded(context.dp(14).toFloat()) }
        val cover = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        if (image != null) cover.setImageResource(image)
        root.addView(cover, frameParams(MATCH, MATCH))
        // 底部暗角 + 名牌
        val scrim = View(context).apply {
            background = gradientDrawable(
                intArrayOf(Color.TRANSPARENT, blackAlpha(0.72f)), 0f,
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
            )
        }
        root.addView(scrim, frameParams(MATCH, context.dp(64), Gravity.BOTTOM))
        val titleView = voiceLoungeText(
            context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.PRIMARY, Gravity.START, emphasized = true,
            text = title
        ).apply { setTextColor(Color.WHITE) }
        root.addView(
            titleView,
            frameParams(
                WRAP, WRAP, Gravity.BOTTOM or Gravity.START, start = ScreenUtil.dip2px(8f),
                bottom = ScreenUtil.dip2px(8f),
            ),
        )
        val using = voiceLoungeText(
            context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.PRIMARY, Gravity.CENTER,
            text = context.getString(R.string.livekit_voicelounge_voice_in_use)
        ).apply { setTextColor(Color.WHITE) }
        using.background = roundedDrawable(Color.parseColor("#3ddc84"), context.dp(8).toFloat())
        using.setPadding(context.dp(6), context.dp(1), context.dp(6), context.dp(1))
        using.visibility = View.GONE
        root.addView(
            using, frameParams(WRAP, WRAP, Gravity.TOP or Gravity.END, end = context.dp(5), top = context.dp(5))
        )
        root.setPressAlpha()
        val card = PresetCard(id, root, cover, using)
        card.setSelected(false)
        return card
    }

    private fun selectPreset(id: String) {
        VoiceChangerData.BASIC_PRESETS.firstOrNull { it.id == id }?.let {
            bp = it.p
            bf = it.f
        }
        bSel = id
        xyPad.setValue(bp, bf, bSel, animate = true)
        renderBasic()
    }

    // ───────────────── 我的（已移除 tab，保留空方法） ─────────────────
    private fun renderMine() { /* tab removed */
    }

    // ───────────────── 应用 / 恢复 ─────────────────
    private fun apply(v: Voice, silent: Boolean = false, card: Boolean = false) {
        if (cardDriving && !card) return
        val appliedTip = if (silent) null else "已变声为「${v.name}」"
        if (v.source == VoiceChangerData.Source.AI) {
            val roleId = VoiceChangerData.ROLES.getOrNull(v.aiIndex)?.id ?: return
            if (!card) {
                if (!aiModelReady) return
                val generation = unsupportedNoticeGeneration
                VoiceChangerAIEngine.apply(
                    context, voiceOwner, roleId, successTip = appliedTip,
                    canApply = { isShowing && generation == unsupportedNoticeGeneration },
                    onUnsupported = { showUnsupportedVoiceNotice(generation) },
                    onApplied = {
                        VoiceLoungeVoiceTuner.clearCustom()
                        commitVoice(v, card = false)
                    },
                )
                return
            }
            // 魔音卡展示和倒计时不等待模型，也不弹性能提示。
            VoiceLoungeVoiceTuner.clearCustom()
            VoiceChangerAIEngine.apply(context, voiceOwner, roleId, card = true)
        } else {
            VoiceChangerAIEngine.reset(context, voiceOwner)
            VoiceLoungeVoiceTuner.applyCustom(v.p, -v.f)
        }
        commitVoice(v, card)
        if (appliedTip != null) LiveToast.showScoped(context, appliedTip)
    }

    private fun commitVoice(v: Voice, card: Boolean) {
        if (!card) cardLeft = 0
        cardDriving = card
        applied = v
        recent.removeAll { it.key == v.key }
        recent.add(0, v)
        while (recent.size > VoiceChangerData.RECENT_MAX) recent.removeAt(recent.size - 1)
        refreshAll()
        onApplyVoice?.invoke(v)
        notifyVoiceState()
    }

    /**
     * 魔音卡生效：直接切到该角色，不弹「已变声为」提示。
     * 卡的时长、倒计时与结束都由宿主统一驱动，面板只负责把声音落到引擎并同步头像。
     */
    fun applyCardVoice(roleIdx: Int) {
        if (VoiceChangerData.ROLES.getOrNull(roleIdx) == null) return
        if (isShowing) dismiss()
        apply(VoiceChangerData.aiVoice(roleIdx), silent = true, card = true)
    }

    /** 魔音卡结束：静默恢复原声。 */
    fun restoreCardVoice() {
        if (applied != null) restore(silent = true)
    }

    /** 外部强制恢复原声（如观众下麦）：静默、无 toast。 */
    fun restoreOriginal() {
        invalidateVoiceActions()
        stopTalkPreview(restoreVoice = false)
        if (applied != null) {
            restore(silent = true)
        } else {
            VoiceLoungeVoiceTuner.clearCustom()
            VoiceChangerAIEngine.reset(context, voiceOwner)
        }
    }

    private fun restore(silent: Boolean = false) {
        if (cardDriving && !silent) return
        cardLeft = 0
        cardDriving = false
        applied = null
        VoiceLoungeVoiceTuner.clearCustom()
        VoiceChangerAIEngine.reset(context, voiceOwner)
        refreshAll()
        onRestoreVoice?.invoke()
        notifyVoiceState()
        if (!silent) LiveToast.showScoped(context, "已恢复原声")
    }

    /** 魔音卡倒计时：宿主每秒写入剩余秒数，0 表示卡已结束。 */
    fun setCardCountdown(secondsLeft: Int) {
        val next = secondsLeft.coerceAtLeast(0)
        if (cardLeft == next) return
        cardLeft = next
        notifyVoiceState()
    }

    private fun notifyVoiceState() {
        onVoiceStateChange?.invoke(applied, cardLeft)
    }

    /** 房间销毁时停掉正在进行的本地试听。 */
    fun release() {
        restoreOriginal()
        dismiss()
        leaveAiPage()
    }

    override fun dismiss() {
        stopVoicePreview()
        super.dismiss()
    }

    private fun refreshAll() {
        stage.setAppliedIndex(appliedAiIndex())
        renderAiCta()
        renderBasic()
    }

    // ───────────────── tab 切换 ─────────────────
    private fun showTab(next: Int, initial: Boolean = false) {
        if (!initial && next == tab) return
        if (!initial) stopTalkPreview()
        tab = next
        if (next != TAB_AI) {
            leaveAiPage()
        } else if (isShowing) {
            enterAiPage()
        }
        tabBasic.setActive(next == TAB_BASIC)
        tabAi.setActive(next == TAB_AI)
        aiPane.visibility = if (next == TAB_AI) View.VISIBLE else View.GONE
        basicPane.visibility = if (next == TAB_BASIC) View.VISIBLE else View.GONE
        when (next) {
            TAB_AI -> if (cur >= 0) setAccent(VoiceChangerData.ROLES[cur].c1, VoiceChangerData.ROLES[cur].c2)
            TAB_BASIC -> renderBasic()
        }
    }

    private fun focusVoice(i: Int, animate: Boolean = true, force: Boolean = false) {
        val slot = VoiceChangerData.CAROUSEL_INDICES.indexOf(i)
        if (slot >= 0) stage.goTo(slot, animate, force)
    }

    private fun select(i: Int) {
        if (cur != i) stopTalkPreview()
        cur = i
        stopVoicePreview()
        val r = VoiceChangerData.ROLES[i]
        if (tab == TAB_AI) setAccent(r.c1, r.c2)
        renderAiCta()
    }

    /** 切换角色时复位样音播放态。 */
    private fun stopVoicePreview() {
        if (!voicePreviewPlaying) return
        voicePreviewPlaying = false
        VoiceLoungePreviewClip.stop()
        stage.setPreviewing(-1)
    }

    private fun renderAiCta() {
        val role = VoiceChangerData.ROLES.getOrNull(cur) ?: return
        val using = cur == appliedAiIndex()
        val usable = aiModelReady
        aiMicBtn.isEnabled = usable || VoiceChangerAIEngine.unsupported
        aiMicBtn.alpha = if (usable) 1f else 0.55f
        val active = using || usable
        aiCta.isEnabled = active || VoiceChangerAIEngine.unsupported
        aiCta.alpha = if (active) 1f else 0.55f
        aiCta.setText(
            if (using) R.string.livekit_voicelounge_voice_restore_original
            else R.string.livekit_voicelounge_voice_use_selected,
        )
        val radius = ScreenUtil.dip2px(26f).toFloat()
        setRestoreIcon(aiCta, using)
        aiCta.background = when {
            using -> restoreActionBackground()
            usable -> gradientDrawable(intArrayOf(role.c1, role.c2), radius)
            else -> roundedDrawable(whiteAlpha(0.16f), radius)
        }
    }

    private fun roleBadge(context: Context, title: String, color: Int, badgeBackground: (Float) -> Drawable) =
        voiceLoungeText(
            context, LiveTheme.TextRole.METADATA, LiveTheme.TextTone.PRIMARY, Gravity.CENTER,
            emphasized = true, text = title,
        ).apply {
            setTextColor(color)
            maxLines = 1
            includeFontPadding = false
            minWidth = ScreenUtil.dip2px(42f)
            minHeight = ScreenUtil.dip2px(ROLE_BADGE_HEIGHT_DP)
            val padding = ScreenUtil.dip2px(5f)
            setPadding(padding, 0, padding, 0)
            background = badgeBackground(maxOf(minHeight, lineHeight) / 2f)
        }

    private fun addTierBadges(card: FrameLayout, tier: VoiceChangerData.Tier) {
        if (tier == VoiceChangerData.Tier.BASIC) return
        val inset = ScreenUtil.dip2px(12f)
        val label = roleBadge(card.context, tier.title, tier.color) { radius ->
            roundedDrawable(blackAlpha(0.62f), radius, ScreenUtil.dip2px(1f), withAlpha(tier.color, tier.strokeAlpha))
        }
        card.addView(
            label,
            frameParams(
                WRAP, WRAP, Gravity.TOP or Gravity.START, start = inset, top = inset
            ),
        )
        if (tier.isPremium) {
            val diamond = ImageView(card.context).apply {
                setImageDrawable(GlyphDrawable(GlyphDrawable.Kind.DIAMOND, DIAMOND_C))
            }
            card.addView(
                diamond,
                frameParams(
                    ScreenUtil.dip2px(15f), ScreenUtil.dip2px(16f),
                    Gravity.TOP or Gravity.END, end = inset, top = inset,
                ),
            )
        }
    }

    private fun renderBasic() {
        presetCards.forEach { card ->
            val selected = card.id == bSel
            card.setSelected(selected)
            if (card.id == CUSTOM_PRESET_ID) {
                if (selected) card.cover.setImageBitmap(VoiceChangerData.fingerprint(bp, bf))
                card.setUsing(selected && isCurrentBasicApplied())
            } else {
                card.setUsing(isApplied("basic:${card.id}"))
            }
        }
        if (tab == TAB_BASIC) {
            val c = VoiceChangerData.colorsOf(bp, bf)
            xyPad.setTint(c[0], c[1])
            // 面板背景用更深的同色（比盘内深一点）。
            setAccent(darken(c[0], 0.55f), darken(c[1], 0.55f))
        }
        val action = basicAction()
        if (renderedBasicAction == action) return
        renderedBasicAction = action
        val original = action == BasicAction.ORIGINAL
        basicMicBtn.visibility = if (original) View.GONE else View.VISIBLE
        basicCta.isEnabled = !original
        setRestoreIcon(basicCta, action == BasicAction.RESTORE_ORIGINAL)
        val radius = ScreenUtil.dip2px(ACTION_HEIGHT_DP / 2f).toFloat()
        when (action) {
            BasicAction.ORIGINAL -> {
                basicCta.setText(R.string.livekit_voicelounge_voice_current_original)
                basicCta.background = roundedDrawable(whiteAlpha(0.14f), radius)
            }

            BasicAction.USE_VOICE -> {
                basicCta.setText(R.string.livekit_voicelounge_voice_use_selected)
                basicCta.background = gradientDrawable(intArrayOf(0xFF2343E7.toInt(), 0xFF4121A7.toInt()), radius)
            }

            BasicAction.RESTORE_ORIGINAL -> {
                basicCta.setText(R.string.livekit_voicelounge_voice_restore_original)
                basicCta.background = restoreActionBackground()
            }
        }
    }

    private enum class BasicAction { ORIGINAL, USE_VOICE, RESTORE_ORIGINAL }

    private fun basicAction(): BasicAction = when {
        VoiceChangerData.isOrigin(bp, bf) -> if (applied == null) BasicAction.ORIGINAL else BasicAction.RESTORE_ORIGINAL
        isCurrentBasicApplied() -> BasicAction.RESTORE_ORIGINAL
        else -> BasicAction.USE_VOICE
    }

    private fun isCurrentBasicApplied(): Boolean {
        val voice = applied ?: return false
        return if (bSel == "custom") {
            voice.source == VoiceChangerData.Source.CUSTOM && voice.key == VoiceChangerData.customVoiceKey(bp, bf)
        } else {
            voice.key == "basic:$bSel"
        }
    }

    private fun resetBasicSelection() {
        bp = 0f
        bf = 0f
        bSel = "custom"
        xyPad.setValue(bp, bf, bSel, animate = true)
        renderBasic()
    }

    // ───────────────── 小工具 ─────────────────
    private fun isApplied(key: String): Boolean = applied?.key == key
    private fun appliedAiIndex(): Int = applied?.takeIf { it.source == VoiceChangerData.Source.AI }?.aiIndex ?: -1
    private fun currentBasicVoice(): Voice = if (bSel == "custom") VoiceChangerData.customVoice(bp, bf)
    else VoiceChangerData.presetVoice(VoiceChangerData.BASIC_PRESETS.first { it.id == bSel })

    private fun setAccent(c1: Int, c2: Int) {
        val r = context.resources.getDimension(com.trtc.uikit.livekit.R.dimen.livekit_bottom_sheet_radius)
        val radii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        // 深色底盖住通用面板的蓝色光斑，再叠角色主色自上而下的整体渐变。
        val base = android.graphics.drawable.GradientDrawable().apply {
            cornerRadii = radii
            setColor(Color.parseColor("#F2141019"))
        }
        val tint = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(withA(c1, 0.42f), withA(c2, 0.22f), withA(c2, 0.08f)),
        ).apply { cornerRadii = radii }
        paneBg.background = android.graphics.drawable.LayerDrawable(arrayOf(base, tint))
    }

    private fun withA(c: Int, a: Float): Int =
        Color.argb((a * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))

    private fun darken(c: Int, factor: Float): Int =
        Color.rgb((Color.red(c) * factor).toInt(), (Color.green(c) * factor).toInt(), (Color.blue(c) * factor).toInt())

    private fun renderMineBadge() {
        // 「我的」tab 已移除，保留空方法避免其余调用处编译报错。
    }

    private fun toggleVoicePreview() {
        if (!isShowing || !aiPageActive || cur < 0) return
        if (voicePreviewPlaying) {
            stopVoicePreview()
            return
        }
        val role = VoiceChangerData.ROLES[cur]
        stopTalkPreview()
        voicePreviewPlaying = true
        stage.setPreviewing(cur)
        val played = VoiceLoungePreviewClip.play(context, role.id, ::stopVoicePreview)
        if (!played) stopVoicePreview()
    }

    private fun navigationBarHeight(): Int {
        val insets = (context as? android.app.Activity)?.window?.decorView?.rootWindowInsets ?: return 0
        return androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets)
            .getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
    }

    // ── 构建小部件 ──
    private fun ctaView() = VoiceActionButton(context)

    private inner class VoiceActionButton(context: Context) : FrameLayout(context) {
        private val label = voiceLoungeText(
            context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.PRIMARY, Gravity.CENTER,
        ).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            maxLines = 2
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        init {
            val inset = ScreenUtil.dip2px(6f)
            addView(label, frameParams(WRAP, WRAP, Gravity.CENTER, start = inset, end = inset))
            setPressAlpha()
        }

        fun setText(id: Int) {
            label.setText(id)
            contentDescription = label.text
        }

        fun setIcon(icon: Drawable?, sizeDp: Float = 16f) = label.setActionIcon(icon, sizeDp)

        override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
    }

    private fun buildMicButton(basic: Boolean): View = ctaView().apply {
        val mic = androidx.appcompat.content.res.AppCompatResources.getDrawable(
            context, R.drawable.livekit_voicelounge_bar_mic,
        )?.mutate()?.apply { setTint(Color.WHITE) }
        setText(R.string.livekit_voicelounge_voice_hold_to_preview)
        setIcon(mic, sizeDp = 20f)
        background = roundedDrawable(0xFF383440.toInt(), ScreenUtil.dip2px(ACTION_HEIGHT_DP / 2f).toFloat())
        bindHoldToTalk(this, basic)
    }

    private fun TextView.setActionIcon(icon: Drawable?, sizeDp: Float = 16f) {
        val size = ScreenUtil.dip2px(sizeDp)
        icon?.setBounds(0, 0, size, size)
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = ScreenUtil.dip2px(6f)
    }

    private fun restoreIcon(): Drawable? = androidx.appcompat.content.res.AppCompatResources.getDrawable(
        context, R.drawable.livekit_voicelounge_voice_restore,
    )

    private fun setRestoreIcon(button: VoiceActionButton, restoring: Boolean) {
        button.setIcon(if (restoring) restoreIcon() else null)
    }

    private fun restoreActionBackground(): Drawable = roundedDrawable(
        whiteAlpha(0.10f), ScreenUtil.dip2px(ACTION_HEIGHT_DP / 2f).toFloat(), ScreenUtil.dip2px(1.5f),
        whiteAlpha(0.58f),
    )

    @Suppress("ClickableViewAccessibility")
    private fun bindHoldToTalk(view: View, basic: Boolean) {
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> startTalkPreview(basic)
                MotionEvent.ACTION_UP -> stopTalkRecording()
                MotionEvent.ACTION_CANCEL -> stopTalkPreview()
            }
            true
        }
    }

    private enum class TalkState { IDLE, WAITING, RECORDING, FINISHING, PLAYING, RESTORING }

    private fun buildTalkOverlay() {
        talkLayer = FrameLayout(context).apply {
            visibility = View.GONE
            setBackgroundColor(blackAlpha(0.78f))
            setOnClickListener { stopTalkPreview() }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = Unit
                override fun onViewDetachedFromWindow(view: View) = stopTalkPreview()
            })
        }
        talkWave = VoiceLoungeTalkWaveView(context).apply {
            activeColor = Color.WHITE
            inactiveColor = whiteAlpha(0.45f)
        }
        talkCountdown = voiceLoungeText(
            context, LiveTheme.TextRole.ITEM_TITLE, LiveTheme.TextTone.PRIMARY, Gravity.CENTER,
        ).apply { includeFontPadding = false }
        val waveCard = FrameLayout(context).apply {
            background = roundedDrawable(
                0xFF191622.toInt(), ScreenUtil.dip2px(18f).toFloat(), ScreenUtil.dip2px(1f), whiteAlpha(0.1f),
            )
            val horizontalInset = ScreenUtil.dip2px(20f)
            setPadding(horizontalInset, 0, horizontalInset, 0)
            addView(talkWave, frameParams(MATCH, ScreenUtil.dip2px(32f), Gravity.TOP, top = ScreenUtil.dip2px(10f)))
            addView(talkCountdown, frameParams(MATCH, WRAP, Gravity.TOP, top = ScreenUtil.dip2px(44f)))
        }
        talkLayer.addView(
            waveCard,
            frameParams(ScreenUtil.dip2px(216f), ScreenUtil.dip2px(68f), Gravity.CENTER),
        )
        talkHint = voiceLoungeText(
            context, LiveTheme.TextRole.SHEET_TITLE, LiveTheme.TextTone.PRIMARY, Gravity.CENTER, emphasized = true,
        ).apply { background = talkArch }
        talkLayer.addView(talkHint, frameParams(MATCH, ScreenUtil.dip2px(138f), Gravity.BOTTOM))
    }

    private fun renderTalk() {
        val hidden = talkState == TalkState.IDLE || talkState == TalkState.RESTORING
        talkLayer.visibility = if (hidden) View.GONE else View.VISIBLE
        val recording = talkState == TalkState.WAITING || talkState == TalkState.RECORDING
        if (hidden) return
        talkArch.setRecording(recording)
        talkHint.setText(
            if (recording) R.string.livekit_voicelounge_voice_release_to_preview
            else R.string.livekit_voicelounge_voice_previewing,
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            stopVoicePreview()
            stopTalkPreview()
        }
    }

    override fun onStop() {
        stopVoicePreview()
        stopTalkPreview()
        super.onStop()
    }

    private fun startTalkPreview(basic: Boolean) {
        if (!isShowing || !talkLayer.isAttachedToWindow || cardDriving) return
        if (talkState == TalkState.RESTORING) {
            nextTalkBasic = basic
            return
        }
        if (talkState != TalkState.IDLE) return
        if (!basic) {
            if (cur < 0) return
            if (VoiceChangerAIEngine.unsupported) {
                showUnsupportedVoiceNotice()
                return
            }
            if (!aiModelReady) return
        }
        stopVoicePreview()
        if (!talkRecorder.startUplinkProtection()) return
        VoiceLoungePreviewClip.finishCaptureProtection()
        val hold = ++talkHoldGeneration
        val actionGeneration = unsupportedNoticeGeneration
        talkBasic = basic
        talkState = TalkState.WAITING
        talkWave.startLive()
        renderTalk()
        talkHandler.postDelayed(talkWaitTimeout, TALK_WAIT_TIMEOUT_MS)
        if (basic) {
            talkVoiceChanged = true
            VoiceChangerAIEngine.reset(context, voiceOwner)
            VoiceLoungeVoiceTuner.applyCustom(bp, -bf)
            startTalkRecording()
        } else {
            talkAiRequestPending = true
            VoiceChangerAIEngine.apply(
                context, voiceOwner, VoiceChangerData.ROLES[cur].id,
                canApply = { isWaitingForTalk(hold) && actionGeneration == unsupportedNoticeGeneration },
                onUnsupported = { showUnsupportedVoiceNotice(actionGeneration) },
                onApplied = {
                    if (!isWaitingForTalk(hold)) return@apply
                    talkAiRequestPending = false
                    talkVoiceChanged = true
                    VoiceLoungeVoiceTuner.clearCustom()
                    startTalkRecording()
                },
                onFailed = { if (isWaitingForTalk(hold)) stopTalkPreview() },
            )
        }
    }

    private fun isWaitingForTalk(hold: Int): Boolean =
        isShowing && talkState == TalkState.WAITING && hold == talkHoldGeneration

    private fun startTalkRecording() {
        talkHandler.removeCallbacks(talkWaitTimeout)
        talkRecorder.startRecording()
        talkState = TalkState.RECORDING
        talkRecordingStartedMs = SystemClock.uptimeMillis()
        updateTalkRecordingCountdown()
    }

    private fun updateTalkRecordingCountdown() {
        if (talkState != TalkState.RECORDING) return
        val duration = VoiceLoungeTalkRecorder.MAX_DURATION_MS
        val elapsed = SystemClock.uptimeMillis() - talkRecordingStartedMs
        showTalkCountdown(voiceTalkRemainingSeconds(duration, elapsed))
        if (elapsed >= duration) stopTalkRecording()
        else talkHandler.postDelayed(talkRecordTick, 1000 - elapsed % 1000)
    }

    private fun showTalkCountdown(seconds: Int) {
        talkCountdown.text = "00:${seconds.toString().padStart(2, '0')}"
    }

    private fun stopTalkRecording() {
        if (talkState == TalkState.RESTORING) nextTalkBasic = null
        if (talkState == TalkState.WAITING) {
            stopTalkPreview()
            return
        }
        if (talkState != TalkState.RECORDING) return
        talkHandler.removeCallbacks(talkRecordTick)
        talkCountdown.text = null
        talkState = TalkState.FINISHING
        renderTalk()
        val hold = talkHoldGeneration
        val heldDuration = talkRecorder.durationMs()
        val tail = if (heldDuration >= VoiceLoungeTalkRecorder.MAX_DURATION_MS) 0L else TALK_TAIL_MS
        talkRecorder.finishRecording(tail) { durationMs ->
            if (hold != talkHoldGeneration || talkState != TalkState.FINISHING) return@finishRecording
            if (heldDuration < TALK_MIN_DURATION_MS) {
                LiveToast.showScoped(context, "说话时间太短")
                stopTalkPreview()
                return@finishRecording
            }
            talkWave.showStatic(talkRecorder.levels())
            talkState = TalkState.PLAYING
            showTalkCountdown(voiceTalkRemainingSeconds(durationMs, 0L))
            val started = talkRecorder.play(durationMs, onProgress = { progress, elapsed ->
                if (hold == talkHoldGeneration && talkState == TalkState.PLAYING) {
                    talkWave.progress = progress
                    showTalkCountdown(voiceTalkRemainingSeconds(durationMs, elapsed))
                }
            }) { if (hold == talkHoldGeneration) stopTalkPreview() }
            if (!started) stopTalkPreview()
        }
    }

    private fun stopTalkPreview(restoreVoice: Boolean = true) {
        nextTalkBasic = null
        if (talkState == TalkState.IDLE || talkState == TalkState.RESTORING) return
        talkHoldGeneration++
        talkHandler.removeCallbacks(talkWaitTimeout)
        talkHandler.removeCallbacks(talkRecordTick)
        talkCountdown.text = null
        if (talkAiRequestPending) VoiceChangerAIEngine.cancelPendingApplication(voiceOwner)
        talkAiRequestPending = false
        talkRecorder.cancelRecording()
        talkRecorder.stopPlayback()
        val needsTailProtection = talkVoiceChanged
        talkVoiceChanged = false
        talkState = if (needsTailProtection) TalkState.RESTORING else TalkState.IDLE
        renderTalk()
        if (needsTailProtection && restoreVoice) restoreAppliedVoice()
        // 播放停止和真实音色恢复后留出处理链路尾音，期间仍清零上行。
        if (needsTailProtection) talkHandler.postDelayed(talkReleaseProtection, TALK_RESTORE_TAIL_MS)
        else talkRecorder.release()
    }

    private fun restoreAppliedVoice() {
        val voice = applied
        if (voice != null && voice.source != VoiceChangerData.Source.AI) {
            VoiceLoungeVoiceTuner.applyCustom(voice.p, -voice.f)
        } else {
            VoiceLoungeVoiceTuner.clearCustom()
        }
        val roleId = voice?.takeIf { it.source == VoiceChangerData.Source.AI }
            ?.let { VoiceChangerData.ROLES.getOrNull(it.aiIndex)?.id }
        if (roleId != null && !VoiceChangerAIEngine.unsupported) {
            VoiceChangerAIEngine.apply(
                context, voiceOwner, roleId,
                onFailed = { restore(silent = true) },
            )
        } else {
            VoiceChangerAIEngine.reset(context, voiceOwner)
        }
    }

    private class TalkHintArch : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private var recording = true

        fun setRecording(value: Boolean) {
            if (recording == value) return
            recording = value
            updateGradient(bounds)
            invalidateSelf()
        }

        override fun onBoundsChange(bounds: Rect) {
            val left = bounds.left.toFloat()
            val top = bounds.top.toFloat()
            val right = bounds.right.toFloat()
            val bottom = bounds.bottom.toFloat()
            val width = bounds.width()
            val shoulder = bounds.height() * 0.27f
            path.reset()
            path.moveTo(left, top + shoulder)
            path.cubicTo(
                left + width * 0.03f, top + shoulder * 0.42f, left + width * 0.24f, top, bounds.exactCenterX(), top
            )
            path.cubicTo(left + width * 0.76f, top, left + width * 0.97f, top + shoulder * 0.42f, right, top + shoulder)
            path.lineTo(right, bottom)
            path.lineTo(left, bottom)
            path.close()
            updateGradient(bounds)
        }

        private fun updateGradient(bounds: Rect) {
            if (bounds.isEmpty) return
            val colors = if (recording) intArrayOf(0xFF635F78.toInt(), 0xFF332F48.toInt(), 0xFF2A273E.toInt())
            else intArrayOf(0xFF2B263B.toInt(), 0xFF1D1A29.toInt(), 0xFF191724.toInt())
            paint.shader = android.graphics.LinearGradient(
                0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(), colors,
                floatArrayOf(0f, 0.49f, 0.75f), android.graphics.Shader.TileMode.CLAMP,
            )
        }

        override fun draw(canvas: Canvas) {
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    // ── 我的：子视图 ──
    private fun currentVoiceCard(): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(whiteAlpha(0.06f), context.dp(14).toFloat())
            setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
        }
        val a = applied
        val cover = ImageView(context).apply { clipRounded(context.dp(10).toFloat()) }
        card.addView(cover, linearParams(context.dp(44), context.dp(44), end = context.dp(12)))
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(col, linearParams(0, WRAP, 1f))
        if (a == null) {
            cover.setImageDrawable(roundedDrawable(whiteAlpha(0.12f), context.dp(10).toFloat()))
            col.addView(
                voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY, text = "当前声音"),
                linearParams(WRAP, WRAP)
            )
            col.addView(
                voiceLoungeText(
                    context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.PRIMARY, emphasized = true, text = "原声"
                ), linearParams(WRAP, WRAP)
            )
        } else {
            setCover(cover, a)
            col.addView(
                voiceLoungeText(
                    context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.SECONDARY, text = "● 正在使用"
                ).apply { setTextColor(Color.parseColor("#3ddc84")) }, linearParams(WRAP, WRAP)
            )
            col.addView(
                voiceLoungeText(
                    context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.PRIMARY, emphasized = true, text = a.name
                ), linearParams(WRAP, WRAP)
            )
            col.addView(
                voiceLoungeText(
                    context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY,
                    text = VoiceChangerData.sourceName(a.source)
                ), linearParams(WRAP, WRAP)
            )
            val restore = voiceLoungeText(
                context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.SECONDARY, Gravity.CENTER, text = "恢复原声"
            )
            restore.background = roundedDrawable(whiteAlpha(0.12f), context.dp(16).toFloat())
            restore.setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
            restore.setPressAlpha()
            card.addView(restore, linearParams(WRAP, WRAP))
            restore.setOnClickListener { restore() }
        }
        return card
    }

    private fun emptyState(): View {
        val col =
            LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(
            voiceLoungeText(
                context, LiveTheme.TextRole.SHEET_TITLE, LiveTheme.TextTone.PRIMARY, Gravity.CENTER, emphasized = true,
                text = "还没有你的专属声音"
            ), linearParams(MATCH, WRAP, top = context.dp(8))
        )
        col.addView(
            voiceLoungeText(
                context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY, Gravity.CENTER,
                text = "在基础变声里拖动圆点捏一个，保存后会出现在这里\n用过的声音也会自动记录，下次一键复用"
            ), linearParams(MATCH, WRAP, top = context.dp(6))
        )
        val btns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(btns, linearParams(MATCH, context.dp(48), top = context.dp(16)))
        val b1 = voiceLoungeText(
            context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.PRIMARY, Gravity.CENTER, text = "捏一个声音"
        )
        b1.background = roundedDrawable(whiteAlpha(0.1f), context.dp(24).toFloat())
        b1.setTextColor(Color.WHITE); b1.setPressAlpha()
        btns.addView(b1, linearParams(0, MATCH, 1f, end = context.dp(10)))
        b1.setOnClickListener { showTab(TAB_BASIC) }
        val b2 = voiceLoungeText(
            context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.PRIMARY, Gravity.CENTER, text = "试试 AI 变声"
        )
        b2.background = gradientDrawable(
            intArrayOf(VoiceChangerData.DEFAULT_C1, VoiceChangerData.DEFAULT_C2), context.dp(24).toFloat()
        )
        b2.setTextColor(Color.WHITE); b2.setPressAlpha()
        btns.addView(b2, linearParams(0, MATCH, 1f))
        b2.setOnClickListener { showTab(TAB_AI) }
        // 大家都在用
        col.addView(sectionHeader("大家都在用", -1, manage = false), linearParams(MATCH, WRAP, top = context.dp(18)))
        val hot = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(hot, linearParams(MATCH, WRAP, top = context.dp(10)))
        VoiceChangerData.HOT_ROLE_IDX.forEachIndexed { k, i ->
            val r = VoiceChangerData.ROLES[i]
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedDrawable(whiteAlpha(0.06f), context.dp(12).toFloat())
            }
            val img = ImageView(context).apply {
                setImageResource(r.image); scaleType = ImageView.ScaleType.CENTER_CROP; clipRounded(
                context.dp(12).toFloat()
            )
            }
            cell.addView(img, linearParams(MATCH, context.dp(96)))
            cell.addView(
                voiceLoungeText(
                    context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.PRIMARY, emphasized = true, text = r.name
                ).apply { setPadding(context.dp(8), context.dp(6), 0, 0) }, linearParams(MATCH, WRAP)
            )
            cell.addView(
                voiceLoungeText(
                    context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY, text = r.per
                ).apply { setPadding(context.dp(8), 0, 0, context.dp(6)) }, linearParams(MATCH, WRAP)
            )
            cell.setPressAlpha()
            hot.addView(cell, linearParams(0, WRAP, 1f, start = if (k == 0) 0 else context.dp(8)))
            cell.setOnClickListener { showTab(TAB_AI); focusVoice(i) }
        }
        return col
    }

    private fun sectionHeader(title: String, count: Int, manage: Boolean): View {
        val row =
            LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = voiceLoungeText(
            context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.PRIMARY, emphasized = true, text = title
        )
        row.addView(t, linearParams(WRAP, WRAP))
        if (count >= 0) {
            val c = voiceLoungeText(
                context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY, text = count.toString()
            )
            row.addView(c, linearParams(WRAP, WRAP, start = context.dp(6)))
        }
        row.addView(View(context), linearParams(0, 0, 1f))
        if (manage) {
            val m = voiceLoungeText(
                context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.SECONDARY,
                text = if (managing) "完成" else "管理"
            )
            m.setPressAlpha()
            row.addView(m, linearParams(WRAP, WRAP))
            m.setOnClickListener { managing = !managing; renderMine() }
        }
        return row
    }

    private fun savedGrid(): View {
        val grid = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val items = ArrayList<View>()
        saved.forEachIndexed { k, s -> items.add(savedCell(k, s)) }
        items.add(newCell())
        // 三列换行
        var row: LinearLayout? = null
        val wrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        items.forEachIndexed { i, v ->
            if (i % 3 == 0) {
                row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                wrap.addView(row, linearParams(MATCH, WRAP, top = if (i == 0) 0 else context.dp(10)))
            }
            row!!.addView(v, linearParams(0, WRAP, 1f, start = if (i % 3 == 0) 0 else context.dp(10)))
        }
        // 补齐末行空位
        val rem = items.size % 3
        if (rem != 0) repeat(3 - rem) {
            row!!.addView(
                View(context), linearParams(0, WRAP, 1f, start = context.dp(10))
            )
        }
        return wrap
    }

    private fun savedCell(k: Int, s: Voice): View {
        val cell = FrameLayout(context)
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        cell.addView(col, frameParams(MATCH, WRAP))
        val cover = ImageView(context).apply {
            clipRounded(context.dp(12).toFloat()); scaleType = ImageView.ScaleType.CENTER_CROP
        }
        setCover(cover, s)
        if (isApplied(s.key)) cover.background =
            roundedDrawable(Color.TRANSPARENT, context.dp(12).toFloat(), context.dp(2), Color.parseColor("#3ddc84"))
        col.addView(cover, linearParams(MATCH, context.dp(96)))
        col.addView(
            voiceLoungeText(
                context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.PRIMARY, emphasized = true, text = s.name
            ), linearParams(MATCH, WRAP, top = context.dp(4))
        )
        col.addView(
            voiceLoungeText(
                context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY,
                text = VoiceChangerData.describe(s.p, s.f)
            ), linearParams(MATCH, WRAP)
        )
        // 小喇叭
        val spk = ImageView(context).apply {
            setImageDrawable(micDrawable())
            background = ovalDrawable(blackAlpha(0.4f))
            setPadding(context.dp(5), context.dp(5), context.dp(5), context.dp(5))
        }
        cell.addView(
            spk, frameParams(context.dp(24), context.dp(24), Gravity.END, top = context.dp(72), end = context.dp(6))
        )
        // 删除角标
        val del = TextView(context).apply {
            text = "×"; setTextColor(Color.WHITE); gravity = Gravity.CENTER; textSize = 16f
            background = ovalDrawable(Color.parseColor("#ff4d4f"))
            visibility = if (managing) View.VISIBLE else View.GONE
        }
        cell.addView(
            del, frameParams(
                context.dp(22), context.dp(22), Gravity.END or Gravity.TOP, end = context.dp(-4), top = context.dp(-4)
            )
        )
        del.setOnClickListener {
            saved.removeAt(k)
            if (saved.isEmpty()) managing = false
            renderMine()
            LiveToast.showScoped(context, "已删除「${s.name}」")
        }
        if (managing) {
            // 轻微左右摇摆
            cell.animate().rotation(2f).setDuration(120).withEndAction {
                cell.animate().rotation(-2f).setDuration(240).withEndAction {
                    cell.animate().rotation(0f).setDuration(120).start()
                }.start()
            }.start()
        }
        col.setOnClickListener {
            if (managing || isApplied(s.key)) return@setOnClickListener
            apply(s)
        }
        return cell
    }

    private fun newCell(): View {
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = dashedRounded()
            setPressAlpha()
        }
        cell.addView(
            voiceLoungeText(
                context, LiveTheme.TextRole.SHEET_TITLE, LiveTheme.TextTone.SECONDARY, Gravity.CENTER, text = "+"
            ), linearParams(WRAP, WRAP)
        )
        cell.addView(
            voiceLoungeText(
                context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.SECONDARY, Gravity.CENTER, text = "捏一个"
            ), linearParams(WRAP, WRAP)
        )
        cell.addView(
            voiceLoungeText(
                context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY, Gravity.CENTER, text = "去基础变声"
            ), linearParams(WRAP, WRAP)
        )
        cell.minimumHeight = context.dp(120)
        cell.setOnClickListener { showTab(TAB_BASIC) }
        return cell
    }

    private fun recentRow(): View {
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        scroll.addView(row, FrameLayout.LayoutParams(WRAP, WRAP))
        recent.forEachIndexed { k, r ->
            val cell =
                LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val cover = ImageView(context).apply {
                clipRounded(context.dp(28).toFloat()); scaleType = ImageView.ScaleType.CENTER_CROP
            }
            setCover(cover, r)
            if (isApplied(r.key)) cover.background =
                ovalDrawable(Color.TRANSPARENT, context.dp(2), Color.parseColor("#3ddc84"))
            cell.addView(cover, linearParams(context.dp(56), context.dp(56)))
            cell.addView(
                voiceLoungeText(
                    context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.SECONDARY, Gravity.CENTER, text = r.name
                ), linearParams(WRAP, WRAP, top = context.dp(3))
            )
            cell.addView(
                voiceLoungeText(
                    context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY, Gravity.CENTER,
                    text = VoiceChangerData.sourceName(r.source)
                ), linearParams(WRAP, WRAP)
            )
            cell.setPressAlpha()
            row.addView(cell, linearParams(WRAP, WRAP, end = context.dp(14)))
            cell.setOnClickListener { if (!isApplied(r.key)) apply(r) }
        }
        return scroll
    }

    private fun setCover(iv: ImageView, v: Voice) {
        if (v.bitmap != null) iv.setImageBitmap(v.bitmap) else if (v.image != 0) iv.setImageResource(v.image)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
    }

    private fun dashedRounded(): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = context.dp(12).toFloat()
            setStroke(context.dp(1), whiteAlpha(0.2f), context.dp(4).toFloat(), context.dp(3).toFloat())
        }

    // ── drawables ──
    private fun crossDrawable(): android.graphics.drawable.Drawable = GlyphDrawable(GlyphDrawable.Kind.CROSS)
    private fun playDrawable(): android.graphics.drawable.Drawable = GlyphDrawable(GlyphDrawable.Kind.PLAY)
    private fun pauseDrawable(): android.graphics.drawable.Drawable = GlyphDrawable(GlyphDrawable.Kind.PAUSE)
    private fun micDrawable(): android.graphics.drawable.Drawable = GlyphDrawable(GlyphDrawable.Kind.MIC)

    // ───────────────── 内部视图 ─────────────────

    /** tab 按钮：选中态白字加粗，AI 带 New 小标。 */
    private inner class TabButton(context: Context, title: String, newBadge: Boolean) : LinearLayout(context) {
        private val label = voiceLoungeText(
            context, LiveTheme.TextRole.SHEET_TITLE, LiveTheme.TextTone.SECONDARY, Gravity.CENTER, text = title
        )
        private var badge: TextView? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPressAlpha()
            addView(label, linearParams(WRAP, MATCH))
            if (newBadge) {
                // 对齐原型：完整胶囊、粗斜体 New，贴在「AI 变声」右上角（底边略压字顶）。
                val b = TextView(context).apply {
                    text = "New"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.ITALIC)
                    paint.isFakeBoldText = true
                    includeFontPadding = false
                    gravity = Gravity.CENTER
                    setPadding(context.dp(8), context.dp(3), context.dp(9), context.dp(3))
                    background = gradientDrawable(
                        intArrayOf(Color.parseColor("#ff6ad5"), Color.parseColor("#8a4bff")), context.dp(11).toFloat(),
                    )
                }
                addView(b, linearParams(WRAP, WRAP, start = context.dp(2), top = context.dp(2), gravity = Gravity.TOP))
            } else {
                val b = TextView(context).apply {
                    setTextColor(Color.WHITE); gravity = Gravity.CENTER; textSize = 9f
                    background = ovalDrawable(Color.parseColor("#ff4d4f"))
                    visibility = View.GONE
                }
                badge = b
                addView(b, linearParams(context.dp(14), context.dp(14), start = context.dp(2), gravity = Gravity.TOP))
            }
        }

        fun badgeHolder(): TextView? = badge

        fun setActive(active: Boolean) {
            label.tone = if (active) LiveTheme.TextTone.PRIMARY else LiveTheme.TextTone.SECONDARY
            label.setTextColor(if (active) Color.WHITE else whiteAlpha(0.6f))
            label.isEmphasized = active
        }
    }

    /** 七个 AI 音色的轮播舞台，支持拖动吸附。 */
    private inner class CoverFlowStage(context: Context) : FrameLayout(context) {
        private val slots = VoiceChangerData.CAROUSEL_INDICES
        private val cards = slots.map { RoleCardView(context, VoiceChangerData.ROLES[it]) }
        private val glow = CardGlowView(context)
        private val step = dp(140).toFloat()
        private val step2 = dp(58).toFloat()
        private val dragPx = step
        private val depth = ScreenUtil.dip2px(4f).toFloat()
        private var curSlot = -1
        private var downX = 0f
        private var dragStartX = 0f
        private var startPos = 0f
        private var moved = false
        private var velocityTracker: android.view.VelocityTracker? = null
        private var anim: ValueAnimator? = null

        init {
            clipChildren = false
            // 可见卡片最远到 2.6 个步距；底光必须低于所有可见卡片。
            glow.translationZ = -3f * depth
            addView(glow, frameParams(dp(CARD_WIDTH_DP * 2), dp((CARD_HEIGHT_DP * 1.5f).toInt()), Gravity.CENTER))
            val cardWidth = ScreenUtil.dip2px(CARD_WIDTH_DP.toFloat())
            val cardHeight = ScreenUtil.dip2px(CARD_HEIGHT_DP.toFloat())
            cards.forEachIndexed { slot, card ->
                card.cameraDistance = 8000f
                addView(card, frameParams(cardWidth, cardHeight, Gravity.CENTER))
                card.setOnClickListener { stepToward(slot) }
                card.setOnPreviewClickListener {
                    val settled = anim == null && !moved && pos == curSlot.toFloat()
                    if (settled && curSlot == slot && cur == slots[slot]) toggleVoicePreview()
                }
            }
        }

        private fun stepToward(slot: Int) {
            if (anim != null || slot < 0 || slot == curSlot) return
            val step = if (slot > curSlot) 1 else -1
            goTo(curSlot + step, animate = true)
        }

        private fun cancelSnap() {
            val previous = anim
            anim = null
            previous?.cancel()
        }

        fun goTo(slot: Int, animate: Boolean, force: Boolean = false) {
            val clamped = slot.coerceIn(cards.indices)
            val target = clamped.toFloat()
            cancelSnap()
            if (!animate) {
                pos = target
                layoutCards(pos)
                settle(clamped, force)
                return
            }
            val animator = ValueAnimator.ofFloat(pos, target).apply {
                duration = 280
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { pos = it.animatedValue as Float; layoutCards(pos) }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) {
                        // Android 的 cancel 也会回调 onAnimationEnd；只有当前动画可以提交选中槽位。
                        if (anim !== a) return
                        anim = null
                        if (pos != target) {
                            pos = target
                            layoutCards(pos)
                        }
                        settle(clamped, force)
                    }
                })
            }
            hideCurrentPreviewButton()
            anim = animator
            animator.start()
        }

        private fun hideCurrentPreviewButton() {
            cards.getOrNull(curSlot)?.setPreviewButtonVisible(false)
        }

        fun setAppliedIndex(ai: Int) {
            cards.forEachIndexed { slot, card -> card.setUsing(slots[slot] == ai) }
        }

        /** 同步试听按钮与音浪；传 -1 复位所有角色卡。 */
        fun setPreviewing(roleIdx: Int) {
            cards.forEachIndexed { slot, card -> card.setPreviewing(slots[slot] == roleIdx) }
        }

        private fun settle(slot: Int, force: Boolean) {
            val roleIdx = slots[slot]
            glow.setRole(VoiceChangerData.ROLES[roleIdx].image)
            val changed = slot != curSlot
            curSlot = slot
            cards.forEachIndexed { index, card -> card.setActive(index == slot) }
            if (changed || force) select(roleIdx)
        }

        private fun layoutCards(p: Float) {
            cards.forEachIndexed { i, el ->
                val d = i - p
                val a = abs(d)
                val s = if (d < 0) -1f else if (d > 0) 1f else 0f
                val x = s * (minOf(a, 1f) * step + maxOf(a - 1f, 0f) * step2)
                // 两侧卡明显缩小、斜度加大（设计稿：中间卡大、两侧小且斜），远处的卡再略缩。
                val rot = -s * minOf(a, 1f) * 40f
                val sc = 1f - minOf(a, 1f) * 0.25f - (minOf(a, 2f) - 1f).coerceAtLeast(0f) * 0.07f
                el.translationX = x
                el.rotationY = rot
                el.scaleX = sc; el.scaleY = sc
                el.alpha = if (a > 2.6f) 0f else if (a > 2f) (2.6f - a) / 0.6f else 1f
                el.translationZ = -a * depth
                el.isClickable = a <= 2.2f
            }
        }

        private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                velocityTracker?.recycle()
                velocityTracker = android.view.VelocityTracker.obtain()
                downX = event.x
                moved = false
            }
            velocityTracker?.addMovement(event)
            val handled = super.dispatchTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                velocityTracker?.recycle()
                velocityTracker = null
            }
            return handled
        }

        private fun beginDrag(x: Float) {
            cancelSnap()
            dragStartX = x
            startPos = pos
            moved = true
            hideCurrentPreviewButton()
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> anim != null
            MotionEvent.ACTION_MOVE -> (abs(event.x - downX) > touchSlop).also { if (it) beginDrag(event.x) }
            else -> false
        }

        @Suppress("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (!moved) {
                        if (abs(event.x - downX) <= touchSlop) return true
                        beginDrag(event.x)
                    }
                    val next = (startPos - (event.x - dragStartX) / dragPx).coerceIn(curSlot - 1f, curSlot + 1f)
                    val edge = next.coerceIn(0f, cards.lastIndex.toFloat())
                    pos = edge + (next - edge) * 0.35f
                    layoutCards(pos)
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (moved) {
                    val target = if (event.actionMasked == MotionEvent.ACTION_CANCEL) curSlot else {
                        val tracker = velocityTracker
                        tracker?.computeCurrentVelocity(1000)
                        val projected = pos - (tracker?.xVelocity ?: 0f) / dragPx * 0.12f
                        projected.roundToInt().coerceIn(maxOf(0, curSlot - 1), minOf(cards.lastIndex, curSlot + 1))
                    }
                    moved = false
                    goTo(target, animate = true)
                }
            }
            return true
        }

        override fun onDetachedFromWindow() {
            velocityTracker?.recycle()
            velocityTracker = null
            moved = false
            if (curSlot >= 0) goTo(curSlot, animate = false)
            super.onDetachedFromWindow()
        }
    }

    /** 单张角色卡。 */
    private inner class RoleCardView(context: Context, role: VoiceChangerData.Role) : FrameLayout(context) {
        private val using = roleBadge(
            context, context.getString(R.string.livekit_voicelounge_voice_in_use),
            0xFF102B1D.toInt(),
        ) { radius ->
            gradientDrawable(intArrayOf(0xFF60DEA0.toInt(), 0xFF3DDC84.toInt()), radius)
        }
        private val wave = PreviewWaveView(context)
        private val canPreview = VoiceLoungePreviewClip.hasClip(context, role.id)
        private val previewButton = ImageButton(context).apply {
            background = null
            setImageDrawable(playDrawable())
            contentDescription = context.getString(R.string.livekit_voicelounge_card_trial)
            val padding = ScreenUtil.dip2px(13f)
            setPadding(padding, padding, padding, padding)
            visibility = View.GONE
            setPressAlpha()
        }
        private var previewing = false

        init {
            clipRounded(dp(20).toFloat())
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                val bmp = VoicePortrait.cover(context, role.image, CARD_ASPECT)
                if (bmp != null) setImageBitmap(bmp) else setImageResource(role.image)
            }
            addView(img, frameParams(MATCH, MATCH))
            // 底部渐变 + 名牌
            val scrim = View(context).apply {
                background = gradientDrawable(
                    intArrayOf(Color.TRANSPARENT, blackAlpha(0.7f)), 0f,
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
                )
            }
            addView(scrim, frameParams(MATCH, dp(120), Gravity.BOTTOM))
            val name = voiceLoungeText(
                context, LiveTheme.TextRole.SHEET_TITLE, LiveTheme.TextTone.PRIMARY, emphasized = true,
                text = role.name,
            ).apply {
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val nameRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            nameRow.addView(name, linearParams(WRAP, WRAP, 1f))
            nameRow.addView(
                wave,
                linearParams(
                    ScreenUtil.dip2px(PreviewWaveView.WIDTH_DP), ScreenUtil.dip2px(PreviewWaveView.HEIGHT_DP),
                    start = ScreenUtil.dip2px(8f)
                ),
            )
            addView(
                nameRow,
                frameParams(
                    WRAP, WRAP, Gravity.BOTTOM or Gravity.START,
                    start = ScreenUtil.dip2px(16f), end = ScreenUtil.dip2px(52f), bottom = ScreenUtil.dip2px(14f),
                ),
            )
            val previewSize = ScreenUtil.dip2px(44f)
            addView(
                previewButton,
                frameParams(
                    previewSize, previewSize, Gravity.BOTTOM or Gravity.END,
                    end = ScreenUtil.dip2px(4f), bottom = ScreenUtil.dip2px(4f),
                ),
            )
            addTierBadges(this, role.tier)
            using.visibility = View.GONE
            addView(
                using,
                frameParams(
                    WRAP, WRAP, Gravity.TOP or Gravity.END,
                    end = ScreenUtil.dip2px(if (role.tier.isPremium) 38f else 12f), top = ScreenUtil.dip2px(12f),
                ),
            )
        }

        fun setActive(active: Boolean) {
            // 用 foreground 画白描边，否则会被铺满的立绘盖住。
            foreground = if (active) roundedDrawable(Color.TRANSPARENT, dp(20).toFloat(), dp(2), Color.WHITE) else null
            setPreviewButtonVisible(active)
        }

        fun setPreviewButtonVisible(show: Boolean) {
            previewButton.visibility = if (show && canPreview) View.VISIBLE else View.GONE
        }

        fun setOnPreviewClickListener(onClick: () -> Unit) {
            previewButton.setOnClickListener { onClick() }
        }

        fun setUsing(on: Boolean) {
            using.visibility = if (on) View.VISIBLE else View.GONE
        }

        fun setPreviewing(on: Boolean) {
            if (previewing == on) return
            previewing = on
            wave.setPlaying(on)
            previewButton.setImageDrawable(if (on) pauseDrawable() else playDrawable())
            previewButton.contentDescription = context.getString(
                if (on) R.string.livekit_voicelounge_card_trial_stop else R.string.livekit_voicelounge_card_trial,
            )
        }
    }

    /** 试听中显示在角色名右侧的音浪：四根白条由低到高，播放时依次起伏。 */
    private class PreviewWaveView(context: Context) : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val rect = android.graphics.RectF()
        private val levels = REST.copyOf()
        private val animators = Array(REST.size) { index ->
            ValueAnimator.ofFloat(0.3f, 1f).apply {
                duration = 380L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                startDelay = 120L * index
                addUpdateListener {
                    levels[index] = it.animatedValue as Float
                    invalidate()
                }
            }
        }
        private var playing = false

        init {
            visibility = View.GONE
        }

        fun setPlaying(on: Boolean) {
            if (playing == on) return
            playing = on
            visibility = if (on) View.VISIBLE else View.GONE
            animators.forEach { it.cancel() }
            REST.copyInto(levels)
            if (on && isAttachedToWindow) animators.forEach { it.start() }
            invalidate()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (playing) animators.forEach { if (!it.isStarted) it.start() }
        }

        override fun onDetachedFromWindow() {
            animators.forEach { it.cancel() }
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val barWidth = ScreenUtil.dip2px(BAR_WIDTH_DP).toFloat()
            val gap = ScreenUtil.dip2px(BAR_GAP_DP).toFloat()
            val radius = barWidth / 2f
            var x = 0f
            levels.forEach { level ->
                val h = maxOf(barWidth, height * level)
                rect.set(x, height - h, x + barWidth, height.toFloat())
                canvas.drawRoundRect(rect, radius, radius, paint)
                x += barWidth + gap
            }
        }

        companion object {
            const val BAR_WIDTH_DP = 3f
            const val BAR_GAP_DP = 2.5f
            const val HEIGHT_DP = 14f
            const val WIDTH_DP = BAR_WIDTH_DP * 4 + BAR_GAP_DP * 3

            /** 静止时的高度比例，对应设计稿「..ıl」由低到高。 */
            private val REST = floatArrayOf(0.3f, 0.45f, 0.7f, 1f)
        }
    }

    /**
     * 中心卡背后的虚化弥散底：把同一张立绘强下采样后放大（天然虚化），
     * 再用径向遮罩羽化边缘，让卡片底色化开、与面板背景之间不出现硬边。
     */
    private inner class CardGlowView(context: Context) : View(context) {
        private val bmpPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            // 提亮 + 提饱和，让弥散底更明显。
            colorFilter = android.graphics.ColorMatrixColorFilter(
                android.graphics.ColorMatrix().apply {
                    setSaturation(1.35f)
                    postConcat(
                        android.graphics.ColorMatrix(
                            floatArrayOf(
                                1.18f, 0f, 0f, 0f, 24f,
                                0f, 1.18f, 0f, 0f, 24f,
                                0f, 0f, 1.18f, 0f, 24f,
                                0f, 0f, 0f, 1f, 0f,
                            )
                        )
                    )
                })
        }
        private val maskPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        }
        private val rect = android.graphics.RectF()
        private var blurred: android.graphics.Bitmap? = null
        private var curRes = 0

        init {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }

        /** 切换到指定角色立绘的虚化版本。 */
        fun setRole(resId: Int) {
            if (resId == curRes && blurred != null) return
            val src = android.graphics.BitmapFactory.decodeResource(resources, resId) ?: return
            // 下采样越小越模糊。
            blurred = android.graphics.Bitmap.createScaledBitmap(src, 8, 11, true)
            curRes = resId
            invalidate()
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val bmp = blurred ?: return
            val w = width.toFloat()
            val h = height.toFloat()
            rect.set(0f, 0f, w, h)
            canvas.drawBitmap(bmp, null, rect, bmpPaint)
            // 径向羽化：中心保留、边缘渐隐（多段过渡，避免出现分界）。
            maskPaint.shader = android.graphics.RadialGradient(
                w / 2f, h / 2f, maxOf(w, h) / 2f,
                intArrayOf(Color.WHITE, withA(Color.WHITE, 0.72f), withA(Color.WHITE, 0.3f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.32f, 0.62f, 1f), android.graphics.Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, maskPaint)
        }
    }

    /**
     * 基础变声 XY 调音盘（与 iOS `FormantPadView.useVoiceChangerStyle` 一致）：
     * 斜向高亮渐变底 + 点阵 / 十字线 + 头像拖动点 + 带白环的预设图钉，无模糊光斑。
     */
    private inner class XyPad(context: Context) : FrameLayout(context) {
        var onChange: ((Float, Float, String) -> Unit)? = null
        var onSettle: (() -> Unit)? = null

        private val view = PadSurface(context)

        /** 拖动点中心头像 = 当前登录用户自己的头像。 */
        private val knobAvatar = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(com.trtc.uikit.livekit.R.drawable.livekit_livelist_default_avatar)
            clipRounded(dp(KNOB_AVATAR_DP / 2 - 2).toFloat())
        }

        // 手柄：外圈半透明白色光圈 + 白色描边 + 自己的头像（设计稿 .vc2-knob.has-av）。
        private val knob = FrameLayout(context).apply {
            background = ovalDrawable(whiteAlpha(0.2f))
            elevation = dp(4).toFloat()
            val ring = FrameLayout(context).apply { background = ovalDrawable(Color.WHITE) }
            addView(ring, frameParams(dp(KNOB_AVATAR_DP), dp(KNOB_AVATAR_DP), Gravity.CENTER))
            ring.addView(knobAvatar, frameParams(dp(KNOB_AVATAR_DP - 4), dp(KNOB_AVATAR_DP - 4), Gravity.CENTER))
        }
        private val bubble =
            voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.PRIMARY, Gravity.CENTER).apply {
                setTextColor(Color.WHITE); background = roundedDrawable(blackAlpha(0.6f), dp(10).toFloat()); setPadding(
                dp(8), dp(3), dp(8), dp(3)
            ); visibility = View.GONE
            }
        private val readout = voiceLoungeText(context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.SECONDARY).apply {
            setTextColor(whiteAlpha(0.9f))
            background = roundedDrawable(blackAlpha(0.42f), dp(8).toFloat()); setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        private val margin = dp(30).toFloat()
        private var dragging = false

        /** 本次按下命中了图钉：直接选中预设，不进入拖动。 */
        private var pinPressed = false
        private val pins = ArrayList<View>()

        init {
            clipChildren = false
            background = padBackground(DEF_C1)
            addView(view, frameParams(MATCH, MATCH))
            addView(readout, frameParams(WRAP, WRAP, Gravity.TOP or Gravity.START, start = dp(10), top = dp(10)))
            // 轴标签
            addLabel("明亮", Gravity.TOP or Gravity.CENTER_HORIZONTAL, top = dp(6))
            addLabel("厚重", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bottom = dp(6))
            addLabel("低沉", Gravity.CENTER_VERTICAL or Gravity.START, start = dp(8))
            addLabel("尖细", Gravity.CENTER_VERTICAL or Gravity.END, end = dp(8))
            // 预设图钉：40dp 头像 + 2dp 白环。
            VoiceChangerData.BASIC_PRESETS.forEach { b ->
                val pin = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                }
                val ring = FrameLayout(context).apply { background = ovalDrawable(Color.WHITE) }
                val img = ImageView(context).apply {
                    setImageResource(b.image); clipRounded(dp(18).toFloat()); scaleType =
                    ImageView.ScaleType.CENTER_CROP
                }
                ring.addView(img, frameParams(dp(36), dp(36), Gravity.CENTER))
                pin.addView(ring, linearParams(dp(PIN_SIZE_DP), dp(PIN_SIZE_DP)))
                val label = voiceLoungeText(
                    context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.PRIMARY, Gravity.CENTER, text = b.name
                )
                label.setTextColor(whiteAlpha(0.9f))
                pin.addView(label, linearParams(WRAP, WRAP, top = dp(1)))
                pin.tag = b.id
                addView(pin, frameParams(WRAP, WRAP))
                pins.add(pin)
            }
            addView(bubble, frameParams(WRAP, WRAP))
            addView(knob, frameParams(dp(KNOB_SIZE_DP), dp(KNOB_SIZE_DP)))
        }

        private fun addLabel(text: String, gravity: Int, start: Int = 0, top: Int = 0, end: Int = 0, bottom: Int = 0) {
            val l = voiceLoungeText(
                context, LiveTheme.TextRole.CAPTION, LiveTheme.TextTone.TERTIARY, Gravity.CENTER, text = text
            )
            addView(l, frameParams(WRAP, WRAP, gravity, start, top, end, bottom))
        }

        fun setValue(p: Float, f: Float, sel: String, animate: Boolean = false) {
            curP = p; curF = f; curSel = sel
            place()
        }

        private var knobAvatarUrl: String? = null

        /** 拖动点显示自己的头像；空 URL / 加载失败用默认头像。 */
        fun setKnobAvatar(url: String) {
            if (knobAvatarUrl == url) return
            knobAvatarUrl = url
            val placeholder = com.trtc.uikit.livekit.R.drawable.livekit_livelist_default_avatar
            if (url.isBlank()) knobAvatar.setImageResource(placeholder) else knobAvatar.loadUrl(url, placeholder)
        }

        private var lastTint = 0

        /** 盘内底色随共振峰坐标变化：明显的斜向三色渐变（坐标色 → 紫 → 粉）。 */
        fun setTint(c1: Int, @Suppress("UNUSED_PARAMETER") c2: Int) {
            if (c1 == lastTint) return
            lastTint = c1
            background = padBackground(c1)
        }

        private fun padBackground(c1: Int) = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(withA(c1, 0.95f), PAD_MID, PAD_END),
        ).apply { cornerRadius = dp(16).toFloat() }

        private var curP = 0f
        private var curF = 0f
        private var curSel = "custom"

        private fun nx(p: Float) = (p + VoiceChangerData.PITCH_MAX) / (2 * VoiceChangerData.PITCH_MAX)
        private fun ny(f: Float) = 1 - (f + VoiceChangerData.FORMANT_MAX) / (2 * VoiceChangerData.FORMANT_MAX)
        private fun toX(p: Float) = margin + nx(p) * (width - 2 * margin)
        private fun toY(f: Float) = margin + ny(f) * (height - 2 * margin)
        private fun fromX(x: Float): Float {
            val n = ((x - margin) / (width - 2 * margin)).coerceIn(0f, 1f)
            return Math.round((n * 2 - 1) * VoiceChangerData.PITCH_MAX * 2) / 2f
        }

        private fun fromY(y: Float): Float {
            val n = ((y - margin) / (height - 2 * margin)).coerceIn(0f, 1f)
            return Math.round((1 - n * 2) * VoiceChangerData.FORMANT_MAX * 20) / 20f
        }

        private fun place() {
            if (width == 0) {
                post { place() }; return
            }
            val x = toX(curP);
            val y = toY(curF)
            val knobHalf = dp(KNOB_SIZE_DP) / 2f
            knob.translationX = x - knobHalf
            knob.translationY = y - knobHalf
            bubble.text = VoiceChangerData.describe(curP, curF)
            bubble.translationX = x - bubble.width / 2f
            bubble.translationY = y - knobHalf * 2 - bubble.height
            readout.text = "音调 ${VoiceChangerData.fmtPitch(curP)} 半音\n厚薄 ${VoiceChangerData.fmtFormant(curF)}"
            var pinsMeasured = true
            pins.forEach { pin ->
                if (pin.width == 0) pinsMeasured = false
                val b = VoiceChangerData.BASIC_PRESETS.first { it.id == pin.tag }
                pin.translationX = toX(b.p) - pin.width / 2f
                pin.translationY = toY(b.f) - dp(PIN_SIZE_DP) / 2f
            }
            if (!pinsMeasured) post { place() }
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            super.onSizeChanged(w, h, ow, oh); place()
        }

        /** 按下点是否落在某个图钉（头像 + 名字）范围内。 */
        private fun pinAt(x: Float, y: Float): VoiceChangerData.Preset? {
            val hit = pins.lastOrNull { pin ->
                x >= pin.translationX && x <= pin.translationX + pin.width && y >= pin.translationY && y <= pin.translationY + pin.height
            } ?: return null
            return VoiceChangerData.BASIC_PRESETS.first { it.id == hit.tag }
        }

        @Suppress("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    // 点图钉 = 直接选中该预设。
                    val hit = pinAt(e.x, e.y)
                    if (hit != null) {
                        pinPressed = true
                        curP = hit.p; curF = hit.f; curSel = hit.id
                        place()
                        onChange?.invoke(curP, curF, curSel)
                        return true
                    }
                    dragging = true
                    bubble.visibility = View.VISIBLE
                    move(e.x, e.y)
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (dragging) move(e.x, e.y); return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (pinPressed) {
                        pinPressed = false
                        onSettle?.invoke()
                        return true
                    }
                    dragging = false
                    bubble.visibility = View.GONE
                    // 松手靠近图钉 24dp 内自动吸附。
                    val near = VoiceChangerData.nearestPreset(curP, curF, dp(SNAP_DP).toFloat(), ::toX, ::toY)
                    if (near != null) {
                        curP = near.p; curF = near.f; curSel = near.id; place(); onChange?.invoke(curP, curF, curSel)
                    }
                    place()
                    onSettle?.invoke()
                    return true
                }
            }
            return super.onTouchEvent(e)
        }

        private fun move(x: Float, y: Float) {
            curP = fromX(x); curF = fromY(y); curSel = "custom"
            place()
            onChange?.invoke(curP, curF, curSel)
        }
    }

    /** XY 盘底图：固定居中的十字线 + 密集点阵（与 iOS 一致）。 */
    private inner class PadSurface(context: Context) : View(context) {
        private val dotPaint =
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = whiteAlpha(0.28f) }
        private val axisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = whiteAlpha(0.24f)
            strokeWidth = dp(1).toFloat()
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val inset = dp(18).toFloat()
            val rw = w - inset * 2
            val rh = h - inset * 2
            if (rw > 0f && rh > 0f) {
                val spacing = dp(22).toFloat()
                val cols = maxOf(1, (rw / spacing).roundToInt())
                val rows = maxOf(1, (rh / spacing).roundToInt())
                val r = dp(1).toFloat()
                for (c in 0..cols) {
                    for (row in 0..rows) {
                        canvas.drawCircle(inset + rw * c / cols, inset + rh * row / rows, r, dotPaint)
                    }
                }
            }
            canvas.drawLine(dp(20).toFloat(), h / 2f, w - dp(20), h / 2f, axisPaint)
            canvas.drawLine(w / 2f, dp(16).toFloat(), w / 2f, h - dp(16), axisPaint)
        }
    }

    companion object {
        private const val TALK_WAIT_TIMEOUT_MS = 4_000L
        private const val TALK_MIN_DURATION_MS = 500
        private const val TALK_TAIL_MS = 600L
        private const val TALK_RESTORE_TAIL_MS = 300L
        private const val TAB_BASIC = 0
        private const val TAB_AI = 1
        private const val ROLE_BADGE_HEIGHT_DP = 16f
        private const val CARD_WIDTH_DP = 196
        private const val CARD_HEIGHT_DP = 266
        private const val CARD_ASPECT = 196f / 266f

        // 两个 tab 共用内容高度，不含底部留白。
        private const val CONTENT_HEIGHT = 438
        private const val ACTION_HEIGHT_DP = 52f
        private const val MIC_WIDTH_RATIO = 0.66f
        private const val PRESET_HEIGHT_DP = 86f
        private const val CUSTOM_PRESET_ID = "custom"

        /** tab 栏占用的顶部高度，内容区从这里开始。 */
        private const val PANE_TOP = 54

        /** 两个 tab 底部提示行到面板底的目标间距，包含导航栏。 */
        private const val PANE_BOTTOM_GAP = 47f

        private val DEF_C1 = Color.parseColor("#7b5cff")

        // 基础变声调音盘：头像拖动点 / 预设图钉尺寸、吸附距离，与 iOS 一致。
        private const val KNOB_SIZE_DP = 60
        private const val KNOB_AVATAR_DP = 44
        private const val PIN_SIZE_DP = 40
        private const val SNAP_DP = 24

        // 调音盘斜向渐变的中段紫、尾段粉（与 iOS FormantPadView.setTint 一致）。
        private val PAD_MID = Color.argb(242, 107, 77, 199)
        private val PAD_END = Color.argb(242, 199, 66, 133)

        private val DIAMOND_C = Color.parseColor("#ff4d6a")

        private fun withAlpha(color: Int, alpha: Float): Int =
            Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    }
}

private fun voiceTalkRemainingSeconds(durationMs: Int, elapsedMs: Long): Int {
    return ((maxOf(0L, durationMs - maxOf(0L, elapsedMs)) + 999) / 1000).toInt()
}

private class GlyphDrawable(private val kind: Kind, tint: Int = Color.WHITE) : android.graphics.drawable.Drawable() {
    enum class Kind { CROSS, PLUS, PLAY, PAUSE, MIC, DIAMOND }

    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = tint; style = android.graphics.Paint.Style.STROKE
        strokeWidth = 4f; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
    }
    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = tint }

    override fun draw(canvas: android.graphics.Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()).toFloat()
        val cx = b.exactCenterX();
        val cy = b.exactCenterY()
        when (kind) {
            Kind.CROSS -> {
                val r = s * 0.3f
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, paint)
                canvas.drawLine(cx + r, cy - r, cx - r, cy + r, paint)
            }

            Kind.PLUS -> {
                val r = s * 0.36f
                paint.strokeWidth = s * 0.14f
                canvas.drawLine(cx - r, cy, cx + r, cy, paint)
                canvas.drawLine(cx, cy - r, cx, cy + r, paint)
            }

            Kind.PLAY -> {
                val r = s * 0.3f
                val path = android.graphics.Path()
                path.moveTo(cx - r * 0.6f, cy - r); path.lineTo(cx + r, cy); path.lineTo(
                    cx - r * 0.6f, cy + r
                ); path.close()
                canvas.drawPath(path, fill)
            }

            Kind.PAUSE -> {
                val r = s * 0.28f
                val bw = s * 0.12f
                canvas.drawRoundRect(android.graphics.RectF(cx - r, cy - r, cx - r + bw, cy + r), bw / 2, bw / 2, fill)
                canvas.drawRoundRect(android.graphics.RectF(cx + r - bw, cy - r, cx + r, cy + r), bw / 2, bw / 2, fill)
            }

            Kind.MIC -> {
                val rw = s * 0.16f
                val rect = android.graphics.RectF(cx - rw, cy - s * 0.32f, cx + rw, cy + s * 0.05f)
                canvas.drawRoundRect(rect, rw, rw, fill)
                paint.strokeWidth = 3f
                canvas.drawArc(
                    android.graphics.RectF(cx - s * 0.24f, cy - s * 0.18f, cx + s * 0.24f, cy + s * 0.22f), 0f, 180f,
                    false, paint
                )
                canvas.drawLine(cx, cy + s * 0.22f, cx, cy + s * 0.36f, paint)
            }

            Kind.DIAMOND -> drawGem(canvas, b, s, cx, cy)
        }
    }

    /** 宝石：平顶冠部 + 腰线 + 尖底亭部，粉红渐变填充、浅色刻面线，右上角白色四角星闪光。 */
    private fun drawGem(canvas: android.graphics.Canvas, b: android.graphics.Rect, s: Float, cx: Float, cy: Float) {
        val gw = b.width() * 0.86f
        val gh = b.height() * 0.8f
        val left = cx - gw / 2f
        val right = cx + gw / 2f
        val top = cy - gh / 2f + b.height() * 0.04f
        val bottom = top + gh
        val girdle = top + gh * 0.34f
        val crownHalf = gw * 0.27f
        val gem = android.graphics.Path().apply {
            moveTo(cx - crownHalf, top)
            lineTo(cx + crownHalf, top)
            lineTo(right, girdle)
            lineTo(cx, bottom)
            lineTo(left, girdle)
            close()
        }
        val gemPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(Color.parseColor("#ffa3b1"), fill.color, Color.parseColor("#e0244a")),
                floatArrayOf(0f, 0.45f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(gem, gemPaint)
        val facet = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 255, 255, 255)
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = maxOf(1f, s * 0.045f)
            strokeJoin = android.graphics.Paint.Join.ROUND
        }
        canvas.drawLine(left + gw * 0.04f, girdle, right - gw * 0.04f, girdle, facet)
        canvas.drawLine(cx - crownHalf, top, cx - gw * 0.14f, girdle, facet)
        canvas.drawLine(cx + crownHalf, top, cx + gw * 0.14f, girdle, facet)
        canvas.drawLine(cx - gw * 0.14f, girdle, cx, bottom, facet)
        canvas.drawLine(cx + gw * 0.14f, girdle, cx, bottom, facet)
        // 右上角闪光
        val sx = cx + gw * 0.2f
        val sy = top + gh * 0.24f
        val r = s * 0.17f
        val k = r * 0.28f
        val spark = android.graphics.Path().apply {
            moveTo(sx, sy - r)
            quadTo(sx + k * 0.3f, sy - k * 0.3f, sx + r, sy)
            quadTo(sx + k * 0.3f, sy + k * 0.3f, sx, sy + r)
            quadTo(sx - k * 0.3f, sy + k * 0.3f, sx - r, sy)
            quadTo(sx - k * 0.3f, sy - k * 0.3f, sx, sy - r)
            close()
        }
        canvas.drawPath(
            spark, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

/** 预设卡（基础变声横滑条）。 */
private class PresetCard(val id: String, val root: FrameLayout, val cover: ImageView, private val usingTag: TextView) {
    fun setSelected(on: Boolean) {
        // 满铺立绘，白描边画在 foreground 上，否则会被图片盖住。
        root.foreground = if (on) roundedDrawable(
            Color.TRANSPARENT, root.context.dp(14).toFloat(), root.context.dp(2), Color.WHITE
        ) else null
    }

    fun setUsing(on: Boolean) {
        usingTag.visibility = if (on) View.VISIBLE else View.GONE
    }
}
