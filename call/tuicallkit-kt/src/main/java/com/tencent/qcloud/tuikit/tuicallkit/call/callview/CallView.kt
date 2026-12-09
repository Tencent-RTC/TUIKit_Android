package com.tencent.qcloud.tuikit.tuicallkit.call.callview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.tencent.qcloud.tuikit.tuicallkit.R
import com.tencent.qcloud.tuikit.tuicallkit.call.CallKitAssets
import com.tencent.qcloud.tuikit.tuicallkit.call.CallKitConfig
import com.tencent.qcloud.tuikit.tuicallkit.call.CallLauncher
import com.tencent.qcloud.tuikit.tuicallkit.call.aitranscriber.LanguagePickerSheet
import com.tencent.qcloud.tuikit.tuicallkit.call.aitranscriber.TapHintPill
import com.tencent.qcloud.tuikit.tuicallkit.call.aitranscriber.TranscriptView
import com.tencent.qcloud.tuikit.tuicallkit.call.aitranscriber.TranscriptionSettingsSheet
import com.tencent.qcloud.tuikit.tuicallkit.call.callview.bottom.AudioRouteBubble
import com.tencent.qcloud.tuikit.tuicallkit.call.callview.bottom.CallControlPanel
import com.tencent.qcloud.tuikit.tuicallkit.call.callview.overlays.CallIdentityOverlay
import com.tencent.qcloud.tuikit.tuicallkit.call.callview.overlays.VideoCallingOverlay
import com.tencent.qcloud.tuikit.tuicallkit.call.callview.top.InviteMemberPage
import com.tencent.qcloud.tuikit.tuicallkit.call.callview.top.TopBarView
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitBottomSheet
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitContactLoader
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitImageBlur
import com.tencent.qcloud.tuikit.tuicallkit.common.CallKitToast
import com.tencent.qcloud.tuikit.tuicallkit.common.IOS_BOTTOM_SAFE_AREA_DP
import com.tencent.qcloud.tuikit.tuicallkit.common.dp
import io.trtc.tuikit.atomicxcore.api.call.CallMediaType
import io.trtc.tuikit.atomicxcore.api.call.CallParticipantStatus
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.device.NetworkQuality
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.view.CallCoreView
import io.trtc.tuikit.atomicxcore.api.view.CallLayoutTemplate
import io.trtc.tuikit.atomicxcore.impl.view.call.grid.CallGridLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal class CallView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val backdropImage: ImageView
    private val callCoreView: CallCoreView
    private val topBar: TopBarView
    private val controlPanel: CallControlPanel

    private val routeBubble = AudioRouteBubble(context)
    private val bubbleDismissOverlay: View
    private val transcriptView = TranscriptView(context)
    private val tapHintPill = TapHintPill(context)
    private var inviteMemberPage: InviteMemberPage? = null

    private val overlayContainer: FrameLayout
    private var identityOverlay: CallIdentityOverlay? = null
    private var videoCallingOverlay: VideoCallingOverlay? = null

    private var subscribeJob: Job? = null
    private var blurJob: Job? = null
    private var hintJob: Job? = null
    private var hasConnected = false
    private var wasIncomingRinging = false
    private var didEnterMultiMode = false
    private var backdropToken = 0
    private var lastParticipantStatuses: Map<String, CallParticipantStatus> = emptyMap()
    private var isNetworkWeak = false
    private var lastSignalWeakToastAt = 0L
    private var isImmersive = false
    private var openSheetCount = 0
    private var lastTranscriptionEnabled = false
    private var statusBarInset = 0
    private var navBarInset = IOS_BOTTOM_SAFE_AREA_DP.dp(context)
    private val avatarPaths = mutableMapOf<String, String>()
    var isRestoredFromFloat = false

    private var tapDownX = 0f
    private var tapDownY = 0f
    private var tapMoved = false
    private var routeTouchToGrid = false
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    private val isVideo: Boolean
        get() = CallStore.shared.observerState.activeCall.value.mediaType == CallMediaType.Video

    private val isIncomingRinging: Boolean
        get() {
            val state = CallStore.shared.observerState
            val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
            return state.selfInfo.value.status == CallParticipantStatus.Waiting
                && state.activeCall.value.inviterId.isNotEmpty()
                && state.activeCall.value.inviterId != selfID
        }

    private val isOutgoingCall: Boolean
        get() {
            val inviterID = CallStore.shared.observerState.activeCall.value.inviterId
            val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
            return inviterID.isNotEmpty() && inviterID == selfID
        }

    private val isMulti: Boolean
        get() {
            val state = CallStore.shared.observerState
            val call = state.activeCall.value
            return call.chatGroupId.isNotEmpty()
                || call.inviteeIds.size > 1
                || state.allParticipants.value.size > 2
        }

    init {
        clipChildren = false
        clipToPadding = false
        CallCoreView.defaultAvatarImage = defaultAvatarDrawable()
        LayoutInflater.from(context).inflate(R.layout.tuicallkit_call_view, this, true)
        backdropImage = findViewById(R.id.backdrop_image)
        callCoreView = findViewById(R.id.call_core)
        overlayContainer = findViewById(R.id.overlay_container)
        topBar = findViewById(R.id.top_bar)
        controlPanel = findViewById(R.id.control_panel)
        installInsetsDispatch()
        injectEngineAssets()

        transcriptView.isVisible = false
        addView(transcriptView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM
            marginStart = 24.dp(context)
            marginEnd = 24.dp(context)
        })
        addView(tapHintPill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        bubbleDismissOverlay = View(context).apply {
            isVisible = false
            setOnClickListener { dismissBubbles() }
        }
        addView(bubbleDismissOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        routeBubble.isVisible = false
        addView(routeBubble, LayoutParams(264.dp(context), LayoutParams.WRAP_CONTENT))

        controlPanel.onSpeakerBubbleToggle = { toggleRouteBubble() }
        controlPanel.onExpand = { setImmersive(false) }
        controlPanel.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (top != oldTop || bottom != oldBottom) {
                post { applyTranscriptConstraints() }
            }
        }
        transcriptView.onTap = { handleTranscriptTap() }
        topBar.onInviteTap = { presentInvitePage() }
        topBar.onMinimizeTap = { requestMinimize() }
        routeBubble.onSelect = { device ->
            DeviceStore.shared().setCurrentSpeaker(device)
            dismissBubbles()
        }

        lastTranscriptionEnabled = CallKitConfig.shared.enableAITranscriber
        blurBackdrop(defaultAvatarBitmap())
        if (isIncomingRinging) {
            enterRingingMode()
        } else if (isMulti) {
            enterMultiMode()
        } else if (isVideo) {
            enterVideoCallingMode()
        } else {
            enterAudioCallingMode()
        }
        loadPeerProfile()
    }

    private fun applyAvatars(avatars: Map<String, String>) {
        avatarPaths.putAll(avatars)
        callCoreView.setParticipantAvatars(avatars)
    }

    fun requestMinimize() {
        if (CallStore.shared.observerState.activeCall.value.callId.isEmpty()) {
            return
        }
        dismissBubbles()
        dismissInvitePageIfPresent()
        (context as? CallActivity)?.minimize(HashMap(avatarPaths))
    }

    fun setPermissionHandlers(onMicrophone: ((() -> Unit) -> Unit)?, onCamera: ((() -> Unit) -> Unit)?) {
        controlPanel.onMicPermissionRequest = onMicrophone
        controlPanel.onCameraPermissionRequest = onCamera
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
        subscribeCallState()
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        blurJob?.cancel()
        blurJob = null
        hintJob?.cancel()
        hintJob = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyTranscriptConstraints()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (inviteMemberPage != null) return super.dispatchTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapDownX = ev.rawX
                tapDownY = ev.rawY
                tapMoved = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tapMoved && (kotlin.math.abs(ev.rawX - tapDownX) > touchSlop
                        || kotlin.math.abs(ev.rawY - tapDownY) > touchSlop)
                ) {
                    tapMoved = true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!tapMoved) {
                    handleImmersiveTap(ev)
                }
            }
            MotionEvent.ACTION_CANCEL -> tapMoved = true
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            routeTouchToGrid = shouldRouteTouchToGrid(ev)
        }
        if (routeTouchToGrid) {
            val handled = dispatchToGrid(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                routeTouchToGrid = false
            }
            return handled
        }
        return super.dispatchTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        return true
    }

    private fun shouldRouteTouchToGrid(ev: MotionEvent): Boolean {
        if (!didEnterMultiMode || openSheetCount > 0) {
            return false
        }
        if (routeBubble.isVisible || bubbleDismissOverlay.isVisible) {
            return false
        }
        if (isTouchOnCaptionCard(ev)) return false
        val coveredByCaption = isTouchOn(transcriptView, ev) || isTouchOn(tapHintPill, ev)
        return coveredByCaption && hitsParticipantView(ev)
    }

    private fun isTouchOnCaptionCard(ev: MotionEvent): Boolean {
        if (!transcriptView.isVisible || !transcriptView.hasContent) {
            return false
        }
        val rect = Rect()
        return transcriptView.getGlobalVisibleRect(rect) && rect.contains(ev.rawX.toInt(), ev.rawY.toInt())
    }

    private fun isTouchOn(view: View, ev: MotionEvent): Boolean {
        if (!view.isVisible || view.alpha == 0f) {
            return false
        }
        val rect = Rect()
        return view.getGlobalVisibleRect(rect) && rect.contains(ev.rawX.toInt(), ev.rawY.toInt())
    }

    private fun dispatchToGrid(ev: MotionEvent): Boolean {
        val target = findGridLayout(callCoreView) ?: return super.dispatchTouchEvent(ev)
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        val copy = MotionEvent.obtain(ev)
        copy.setLocation(ev.rawX - location[0], ev.rawY - location[1])
        val handled = target.dispatchTouchEvent(copy)
        copy.recycle()
        return handled
    }

    private fun handleImmersiveTap(e: MotionEvent) {
        if (!hasConnected) {
            return
        }
        if (openSheetCount > 0) {
            return
        }
        if (routeBubble.isVisible) {
            return
        }
        if (isTouchOnCaptionCard(e)) {
            return
        }
        val x = e.rawX.toInt()
        val y = e.rawY.toInt()
        if (topBar.isVisible && !topBar.isConcealed && hitsInteractiveChild(topBar, x, y)) {
            return
        }
        if (didEnterMultiMode && isTouchOn(controlPanel, e)) {
            return
        }
        if (controlPanel.isVisible && hitsInteractiveChild(controlPanel, x, y)) {
            return
        }
        if (hitsParticipantView(e)) {
            return
        }
        setImmersive(!isImmersive)
    }

    private fun hitsInteractiveChild(view: View, x: Int, y: Int): Boolean {
        if (!view.isVisible) {
            return false
        }
        val rect = Rect()
        if (!view.getGlobalVisibleRect(rect) || !rect.contains(x, y)) {
            return false
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hitsInteractiveChild(view.getChildAt(i), x, y)) {
                    return true
                }
            }
            return view.hasOnClickListeners() || view.isClickable
        }
        return view.isClickable || view.hasOnClickListeners()
    }

    private fun hitsParticipantView(e: MotionEvent): Boolean {
        if (!callCoreView.isVisible) {
            return false
        }
        val coreRect = Rect()
        if (!callCoreView.getGlobalVisibleRect(coreRect) || !coreRect.contains(e.rawX.toInt(), e.rawY.toInt())) {
            return false
        }
        val grid = findGridLayout(callCoreView)
        if (grid != null) {
            val location = IntArray(2)
            grid.getLocationOnScreen(location)
            return grid.containsParticipantAt(e.rawX - location[0], e.rawY - location[1])
        }
        val limit = 200.dp(context)
        return findParticipantHit(callCoreView, e.rawX.toInt(), e.rawY.toInt(), limit)
    }

    private fun findParticipantHit(view: View, x: Int, y: Int, smallLimit: Int): Boolean {
        if (view !is android.view.ViewGroup) {
            return false
        }
        val rect = Rect()
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            if (!child.isVisible || !child.getGlobalVisibleRect(rect) || !rect.contains(x, y)) {
                continue
            }
            if (child.javaClass.simpleName == "CallParticipantView" && (didEnterMultiMode || child.width < smallLimit)) {
                return true
            }
            if (findParticipantHit(child, x, y, smallLimit)) {
                return true
            }
        }
        return false
    }

    private fun installInsetsDispatch() {
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            statusBarInset = bars.top
            navBarInset = maxOf(bars.bottom, IOS_BOTTOM_SAFE_AREA_DP.dp(context))
            (topBar.layoutParams as? androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)?.let {
                it.topMargin = bars.top + 8.dp(context)
                topBar.layoutParams = it
            }
            applyControlPanelBarMode(didEnterMultiMode)
            post { applyTranscriptConstraints() }
            insets
        }
    }

    private fun injectEngineAssets() {
        val waitingPath = CallKitAssets.waitingAnimationPath()
        if (waitingPath.isNotEmpty()) {
            callCoreView.setWaitingAnimation(waitingPath)
        }
        val volumeIcons = CallKitAssets.volumeIconPaths()
        if (volumeIcons.isNotEmpty()) {
            callCoreView.setVolumeLevelIcons(volumeIcons)
        }
    }

    private fun setImmersive(immersive: Boolean) {
        isImmersive = immersive
        dismissBubbles()
        topBar.setConcealed(immersive && !didEnterMultiMode)
        if (immersive) {
            hintJob?.cancel()
            hintJob = null
            tapHintPill.hide()
        }
        refreshTranscriptVisibility()
        if (didEnterMultiMode) {
            applyMultiControlPanel(immersive)
        } else {
            controlPanel.isVisible = !immersive
        }
    }

    private fun applyMultiControlPanel(collapsed: Boolean) {
        controlPanel.isVisible = true
        controlPanel.setCollapsed(collapsed)
        controlPanel.setBarBackground(true)
        applyControlPanelBarMode(true)
    }

    private fun applyControlPanelBarMode(barMode: Boolean) {
        val layout = findViewById<View>(R.id.control_panel)
        val params = layout.layoutParams as? androidx.constraintlayout.widget.ConstraintLayout.LayoutParams ?: return
        if (barMode) {
            params.marginStart = 0
            params.marginEnd = 0
            params.bottomMargin = 0
            controlPanel.setBarContentBottomInset(navBarInset)
        } else {
            params.marginStart = 16.dp(context)
            params.marginEnd = 16.dp(context)
            params.bottomMargin = navBarInset
        }
        layout.layoutParams = params
    }

    private fun subscribeCallState() {
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
            launch {
                CallStore.shared.observerState.selfInfo.collect { self ->
                    if (self.status == CallParticipantStatus.Accept && !hasConnected) {
                        handleConnected()
                    }
                }
            }
            launch {
                CallStore.shared.observerState.allParticipants.collect { participants ->
                    enterMultiModeIfNeeded()
                    diffParticipantChanges(participants.map { it.id to it.status })
                }
            }
            launch {
                CallStore.shared.observerState.activeCall
                    .map { it.chatGroupId.isNotEmpty() || it.inviteeIds.size > 1 }
                    .distinctUntilChanged()
                    .collect { enterMultiModeIfNeeded() }
            }
            launch {
                CallStore.shared.observerState.networkQualities.collect { qualities ->
                    handleSelfNetworkQuality(qualities[CallStore.shared.observerState.selfInfo.value.id])
                }
            }
            launch {
                DeviceStore.shared().deviceState.cameraStatus.collect { status ->
                    if (isVideo) {
                        videoCallingOverlay?.setCameraOff(status != DeviceStatus.ON)
                    }
                }
            }
            launch {
                DeviceStore.shared().deviceState.currentSpeaker.collect {
                    refreshRouteBubbleIfVisible()
                }
            }
            launch {
                CallKitConfig.shared.transcriptionChanged.collect {
                    refreshTranscriptVisibility()
                    val enabled = CallKitConfig.shared.enableAITranscriber
                    if (enabled && !lastTranscriptionEnabled && hasConnected) {
                        transcriptView.showEnabledHint()
                    }
                    lastTranscriptionEnabled = enabled
                }
            }
        }
    }

    private fun handleConnected() {
        hasConnected = true
        refreshTranscriptVisibility()
        topBar.isVisible = true
        controlPanel.isVisible = true
        if (isMulti) {
            enterMultiMode()
        } else if (!didEnterMultiMode && isOutgoingCall && !isRestoredFromFloat) {
            CallKitToast.show(context.getString(R.string.tuicallkit_call_connected))
        }
        topBar.handleConnected()
        transitionToConnected()
        if (CallKitConfig.shared.enableAITranscriber && !isRestoredFromFloat) {
            post { transcriptView.showEnabledHint() }
        }
        scheduleSimpleHint()
    }

    private fun scheduleSimpleHint() {
        hintJob?.cancel()
        if (CallKitConfig.shared.simpleViewHintShown) return
        hintJob = CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
            delay(2000)
            hintJob = null
            showSimpleHintIfReady()
        }
    }

    private fun showSimpleHintIfReady() {
        val config = CallKitConfig.shared
        if (config.simpleViewHintShown || !hasConnected || didEnterMultiMode || isMulti
            || isImmersive || !isAttachedToWindow || !isShown || !hasWindowFocus()
        ) {
            return
        }
        config.markSimpleViewHintShown()
        tapHintPill.showTemporarily()
    }

    private fun transitionToConnected() {
        val isAudioOneToOne = !isVideo && !isMulti
        callCoreView.isVisible = !isAudioOneToOne
        identityOverlay?.transitionToConnected(isAudioOneToOne)
        videoCallingOverlay?.takeIf { it.isVisible }?.let { overlay ->
            overlay.animate().alpha(0f).setDuration(250).withEndAction {
                overlay.isVisible = false
                overlay.alpha = 1f
            }.start()
        }
        if (wasIncomingRinging) {
            controlPanel.alpha = 0f
        }
        topBar.animate().alpha(1f).setDuration(250).start()
        controlPanel.animate().alpha(1f).setDuration(250).start()
    }

    private fun refreshTranscriptVisibility() {
        val enabled = CallKitConfig.shared.enableAITranscriber
        transcriptView.isVisible = enabled && hasConnected && !(isImmersive && !didEnterMultiMode)
        post { applyTranscriptConstraints() }
    }

    private fun handleTranscriptTap() {
        if (!hasConnected || openSheetCount > 0 || routeBubble.isVisible) {
            return
        }
        presentTranscriptionSettings()
    }

    private fun findGridLayout(view: View): CallGridLayout? {
        if (view is CallGridLayout) {
            return view
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findGridLayout(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun applyTranscriptConstraints() {
        val params = transcriptView.layoutParams as? LayoutParams ?: return
        if (height == 0 || !controlPanel.isVisible || controlPanel.height == 0) return

        val captionTop: Int = if (didEnterMultiMode) {
            if (topBar.height > 0) topBar.bottom + CAPTION_GAP_DP.dp(context) else statusBarInset
        } else {
            (height * 469f / 852f).toInt()
        }

        val panelRect = Rect()
        controlPanel.getDrawingRect(panelRect)
        offsetDescendantRectToMyCoords(controlPanel, panelRect)
        val captionBottom = panelRect.top - CAPTION_GAP_DP.dp(context)
        val bottomMargin = (height - captionBottom).coerceAtLeast(0)
        transcriptView.availableMaxHeight = (captionBottom - captionTop).coerceAtLeast(0)
        if (params.gravity != Gravity.BOTTOM || params.bottomMargin != bottomMargin || params.topMargin != 0) {
            params.gravity = Gravity.BOTTOM
            params.topMargin = 0
            params.bottomMargin = bottomMargin
            transcriptView.layoutParams = params
        }
    }

    private fun toggleRouteBubble() {
        if (routeBubble.isVisible) {
            dismissBubbles()
        } else {
            dismissBubbles()
            showRouteBubble()
        }
    }

    private fun showRouteBubble() {
        val anchor = controlPanel.speakerAnchor ?: return
        val state = DeviceStore.shared().deviceState
        routeBubble.reload(state.speakerList.value, state.currentSpeaker.value)
        bubbleDismissOverlay.isVisible = routeBubble.show(anchor)
    }

    private fun refreshRouteBubbleIfVisible() {
        if (!routeBubble.isVisible) {
            return
        }
        val state = DeviceStore.shared().deviceState
        routeBubble.reload(state.speakerList.value, state.currentSpeaker.value)
    }

    private fun dismissBubbles() {
        routeBubble.isVisible = false
        bubbleDismissOverlay.isVisible = false
    }

    private fun presentTranscriptionSettings() {
        val content = TranscriptionSettingsSheet(context)
        content.onPickLanguage = { presentLanguagePicker() }
        val sheet = presentSheet(content)
        content.onClose = { sheet.dismiss() }
    }

    private fun presentLanguagePicker() {
        val picker = LanguagePickerSheet(context)
        val sheet = presentSheet(picker)
        picker.onFinish = { sheet.dismiss() }
    }

    private fun presentSheet(content: View): CallKitBottomSheet {
        val sheet = CallKitBottomSheet(context)
        sheet.onDismiss = { openSheetCount -= 1 }
        openSheetCount += 1
        sheet.show(this, content)
        return sheet
    }

    private fun presentInvitePage() {
        dismissBubbles()
        inviteMemberPage?.let { removeView(it) }
        val page = InviteMemberPage(context)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        inviteMemberPage = page
        (context as? CallActivity)?.setInvitePagePresented(true)
        page.onClose = { dismissInvitePage(page) }
    }

    fun dismissInvitePageIfPresent(): Boolean {
        val page = inviteMemberPage ?: return false
        dismissInvitePage(page)
        return true
    }

    private fun dismissInvitePage(page: InviteMemberPage) {
        if (inviteMemberPage === page) inviteMemberPage = null
        removeView(page)
        (context as? CallActivity)?.setInvitePagePresented(false)
    }

    private fun enterRingingMode() {
        wasIncomingRinging = true
        controlPanel.isVisible = false
        if (isVideo) {
            callCoreView.setLayoutTemplate(CallLayoutTemplate.Float)
            callCoreView.isVisible = true
        }
        val overlay = CallIdentityOverlay(context, CallIdentityOverlay.Mode.Ringing)
        overlay.onAccept = { CallLauncher.acceptIncoming() }
        overlay.onReject = { CallLauncher.rejectIncoming() }
        installOverlay(overlay)
        overlay.reload()
        identityOverlay = overlay
    }

    private fun enterAudioCallingMode() {
        val overlay = CallIdentityOverlay(context, CallIdentityOverlay.Mode.Calling)
        installOverlay(overlay)
        identityOverlay = overlay
    }

    private fun enterVideoCallingMode() {
        backdropImage.isVisible = false
        callCoreView.isVisible = true
        val overlay = VideoCallingOverlay(context)
        installOverlay(overlay)
        overlay.reload()
        overlay.setCameraOff(DeviceStore.shared().deviceState.cameraStatus.value != DeviceStatus.ON)
        videoCallingOverlay = overlay
    }

    private fun installOverlay(overlay: View) {
        overlayContainer.addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun enterMultiModeIfNeeded() {
        if (!didEnterMultiMode && !isIncomingRinging && isMulti) {
            enterMultiMode()
        }
    }

    private fun enterMultiMode() {
        if (didEnterMultiMode) {
            return
        }
        didEnterMultiMode = true
        blurBackdrop(defaultAvatarBitmap(), MULTI_BACKDROP_BLUR_RADIUS, MULTI_BACKDROP_BRIGHTNESS)
        backdropImage.isVisible = true
        callCoreView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        identityOverlay?.enterMultiMode()
        videoCallingOverlay?.isVisible = false
        callCoreView.isVisible = true
        callCoreView.setLayoutTemplate(CallLayoutTemplate.Grid)
        if (isImmersive) {
            setImmersive(false)
        } else {
            applyMultiControlPanel(false)
        }
        applyTranscriptConstraints()
        loadAllParticipantAvatars()
    }

    private fun handleSelfNetworkQuality(quality: NetworkQuality?) {
        val weak = quality == NetworkQuality.POOR || quality == NetworkQuality.BAD ||
            quality == NetworkQuality.VERY_BAD || quality == NetworkQuality.DOWN
        val wasWeak = isNetworkWeak
        isNetworkWeak = weak
        if (!weak || wasWeak || !hasConnected) {
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (lastSignalWeakToastAt != 0L && now - lastSignalWeakToastAt < SIGNAL_WEAK_MIN_INTERVAL_MS) {
            return
        }
        lastSignalWeakToastAt = now
        CallKitToast.show(context.getString(R.string.tuicallkit_call_signal_weak))
    }

    private fun diffParticipantChanges(currentPairs: List<Pair<String, CallParticipantStatus>>) {
        val selfID = CallStore.shared.observerState.selfInfo.value.id
        val current = currentPairs.filter { it.first != selfID }.toMap()
        val previous = lastParticipantStatuses
        lastParticipantStatuses = current

        if (previous.isEmpty() || CallStore.shared.observerState.activeCall.value.callId.isEmpty()) {
            return
        }
        if (!isMulti && !didEnterMultiMode) {
            return
        }
        for ((id, status) in current) {
            if (status == CallParticipantStatus.Accept && previous[id] != CallParticipantStatus.Accept) {
                showMemberToast(R.string.tuicallkit_call_member_joined, id)
            }
        }
    }

    private fun showMemberToast(stringRes: Int, userID: String) {
        CallKitContactLoader.load(listOf(userID)) { _, nickname, _, _ ->
            val name = if (nickname.isNullOrEmpty()) userID else nickname
            CallKitToast.show(context.getString(stringRes, name))
        }
    }

    private fun loadAllParticipantAvatars() {
        val state = CallStore.shared.observerState
        val loginInfo = LoginStore.shared.loginState.loginUserInfo.value
        val selfId = loginInfo?.userID.orEmpty().ifEmpty { state.selfInfo.value.id }
        val ids = state.allParticipants.value.map { it.id }.toMutableList()
        for (id in state.activeCall.value.inviteeIds + listOf(state.activeCall.value.inviterId, selfId)) {
            if (id.isNotEmpty() && !ids.contains(id)) {
                ids.add(id)
            }
        }
        if (ids.isEmpty()) {
            return
        }
        CallKitContactLoader.loadAvatarPaths(ids) { avatars ->
            applyAvatars(avatars)
            val loginAvatarURL = LoginStore.shared.loginState.loginUserInfo.value?.avatarURL
            if (!loginAvatarURL.isNullOrEmpty()) {
                CallKitContactLoader.loadAvatarBitmap(loginAvatarURL) { bitmap ->
                    if (bitmap != null) {
                        applyMultiBackdrop(bitmap)
                    }
                }
                return@loadAvatarPaths
            }
            val selfPath = avatars[selfId]
            if (!selfPath.isNullOrEmpty()) {
                val bitmap = android.graphics.BitmapFactory.decodeFile(selfPath)
                if (bitmap != null) {
                    applyMultiBackdrop(bitmap)
                }
            }
        }
    }

    private fun applyMultiBackdrop(bitmap: android.graphics.Bitmap) {
        if (!didEnterMultiMode) {
            return
        }
        blurBackdrop(bitmap, MULTI_BACKDROP_BLUR_RADIUS, MULTI_BACKDROP_BRIGHTNESS)
    }

    private fun loadPeerProfile() {
        val state = CallStore.shared.observerState
        val peerID = if (isIncomingRinging) {
            state.activeCall.value.inviterId
        } else {
            state.allParticipants.value.firstOrNull { it.id != state.selfInfo.value.id }?.id
                ?: state.activeCall.value.inviteeIds.firstOrNull()
                ?: return
        }
        if (peerID.isEmpty()) return
        identityOverlay?.setName(peerID)
        CallKitContactLoader.load(listOf(peerID)) { _, nickname, avatarURL, bitmap ->
            if (!nickname.isNullOrEmpty()) {
                identityOverlay?.setName(nickname)
            }
            if (!avatarURL.isNullOrEmpty()) {
                CallKitContactLoader.loadAvatarPaths(listOf(peerID)) { paths ->
                    paths[peerID]?.let { applyAvatars(mapOf(peerID to it)) }
                }
            }
            if (bitmap != null && !didEnterMultiMode) {
                identityOverlay?.setAvatar(bitmap)
                if (!isVideo) {
                    blurBackdrop(bitmap)
                }
            }
        }
    }

    private fun blurBackdrop(
        source: Bitmap?,
        radius: Int = DEFAULT_BACKDROP_BLUR_RADIUS,
        brightness: Float = 1f,
    ) {
        val base = source ?: return
        blurJob?.cancel()
        backdropToken += 1
        val token = backdropToken
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            blurJob = null
            backdropImage.post {
                if (backdropToken == token) {
                    backdropImage.setImageBitmap(base)
                    val blurEffect = android.graphics.RenderEffect.createBlurEffect(
                        radius.dp(context).toFloat(),
                        radius.dp(context).toFloat(),
                        android.graphics.Shader.TileMode.CLAMP
                    )
                    backdropImage.setRenderEffect(
                        if (brightness < 1f) {
                            android.graphics.RenderEffect.createColorFilterEffect(
                                android.graphics.ColorMatrixColorFilter(CallKitImageBlur.brightnessMatrix(brightness)),
                                blurEffect
                            )
                        } else {
                            blurEffect
                        }
                    )
                }
            }
            return
        }
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val width = (resources.displayMetrics.widthPixels / density).toInt().coerceAtLeast(1)
        val height = (resources.displayMetrics.heightPixels / density).toInt().coerceAtLeast(1)
        blurJob = CoroutineScope(Dispatchers.Default).launch {
            val blurred = CallKitImageBlur.blurred(base, width, height, radius, brightness)
            launch(Dispatchers.Main) {
                if (backdropToken == token) {
                    backdropImage.setImageBitmap(blurred)
                }
            }
        }
    }

    private fun defaultAvatarBitmap(): Bitmap? {
        val drawable = defaultAvatarDrawable() ?: return null
        val bitmap = Bitmap.createBitmap(
            drawable.intrinsicWidth.coerceAtLeast(1),
            drawable.intrinsicHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, bitmap.width, bitmap.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun defaultAvatarDrawable(): Drawable? {
        return ContextCompat.getDrawable(context, R.drawable.tuicallkit_default_avatar)
    }

    private companion object {
        const val DEFAULT_BACKDROP_BLUR_RADIUS = 26
        const val MULTI_BACKDROP_BLUR_RADIUS = 30
        const val MULTI_BACKDROP_BRIGHTNESS = 0.8f
        const val CAPTION_GAP_DP = 8
        const val SIGNAL_WEAK_MIN_INTERVAL_MS = 10_000L
    }
}
