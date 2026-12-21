package com.trtc.uikit.livekit.voicelounge.living

import android.content.Context
import android.graphics.PointF
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.trtc.uikit.livekit.common.audience.AudienceWelcome
import com.trtc.uikit.livekit.common.audience.AudienceWelcomeView
import com.trtc.uikit.livekit.common.barrage.BarrageInputView
import com.trtc.uikit.livekit.common.barrage.BarrageStreamView
import com.trtc.uikit.livekit.common.barrage.BarrageUIStore
import com.trtc.uikit.livekit.common.gift.GiftBarrageStore
import com.trtc.uikit.livekit.common.gift.display.GiftDisplayView
import com.trtc.uikit.livekit.common.gift.send.GiftSendPanelView
import com.trtc.uikit.livekit.common.like.LikeAnimationView
import com.trtc.uikit.livekit.common.like.LikeUIStore
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeBag
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.addTo
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.living.bottombar.VoiceLoungeBottomBar
import com.trtc.uikit.livekit.voicelounge.living.bottombar.VoiceLoungeGiftSettingsPanel
import com.trtc.uikit.livekit.voicelounge.living.barrage.VoiceLoungeBarrage
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeApplicationPanel
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeCoGuestBannerView
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeCoGuestStore
import com.trtc.uikit.livekit.voicelounge.living.giftrank.VoiceLoungeGiftRankStore
import com.trtc.uikit.livekit.voicelounge.living.like.VoiceLoungeLikeButton
import com.trtc.uikit.livekit.voicelounge.living.seat.VoiceLoungeSeatAreaView
import com.trtc.uikit.livekit.voicelounge.living.seat.VoiceLoungeSeatStore
import com.trtc.uikit.livekit.voicelounge.living.seat.VoiceLoungeSelfSeatPanel
import com.trtc.uikit.livekit.voicelounge.living.topbar.VoiceLoungeTopBar
import com.trtc.uikit.livekit.voicelounge.rgb
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSeatLayout
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSettings
import com.trtc.uikit.livekit.voicelounge.settings.audioeffect.VoiceLoungeAudioEffectPanel
import com.trtc.uikit.livekit.voicelounge.settings.audioeffect.VoiceLoungeVoiceTuner
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeBackgroundView
import com.trtc.uikit.livekit.voicelounge.vlString
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceChangerCardQueue
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceChangerData
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceLoungeCardEffectView
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceLoungeCardOverlay
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceLoungeCardStore
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceLoungeGiftCardPage
import com.trtc.uikit.livekit.voicelounge.living.voicechanger.VoiceLoungePreviewClip
import io.trtc.tuikit.atomicxcore.api.device.AudioEffectStore
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.live.LiveAudienceListener
import io.trtc.tuikit.atomicxcore.api.live.LiveAudienceStore
import io.trtc.tuikit.atomicxcore.api.live.LiveUserInfo
import io.trtc.tuikit.atomicxcore.api.live.Role
import io.trtc.tuikit.atomicxcore.api.live.VoiceLounge
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private class VoiceLoungeGiftNoticeLayout(
    barrageViewportHeight: Int,
    barrageBottom: Int,
    barrageContentHeight: Int,
    minimumNoticeBottom: Int,
    welcomeSpace: Int,
    spacing: Int,
) {
    val barrageHeightLimit = minOf(
        barrageViewportHeight / 2,
        (barrageBottom - minimumNoticeBottom - welcomeSpace - spacing).coerceAtLeast(0),
    )
    private val visibleHeight = minOf(barrageContentHeight, barrageHeightLimit)
    val noticeBottom = maxOf(minimumNoticeBottom, barrageBottom - visibleHeight - welcomeSpace - spacing)
}

internal class VoiceLoungeLivingView(
    context: Context,
    private val liveID: String,
    private val seatStore: VoiceLoungeSeatStore,
    giftRankStore: VoiceLoungeGiftRankStore,
    clock: VoiceLoungeLiveClock,
    private val livingActions: VoiceLoungeLivingActions,
) : FrameLayout(context) {
    var onClose: (() -> Unit)? = null

    val role: VoiceLoungeRole = seatStore.role

    private val backgroundView = VoiceLoungeBackgroundView(context)
    private val backgroundDimView = View(context)
    private val headerView = VoiceLoungeTopBar(context, role, liveID, seatStore.settings, giftRankStore, clock)
    private val seatStage = VoiceLoungeSeatAreaView(context, seatStore, livingActions)
    private val messageListView = BarrageStreamView(context)
    private val audienceWelcomeView = AudienceWelcomeView(context)
    private val bottomBar = VoiceLoungeBottomBar(context, liveID, seatStore, livingActions)
    private val cardOverlay = VoiceLoungeCardOverlay(context)
    private val cardEffectView = VoiceLoungeCardEffectView(context)
    private val invitationView = VoiceLoungeCoGuestBannerView(context, seatStore)
    private var applicationPanel: VoiceLoungeApplicationPanel? = null
    private var selfSeatPanel: VoiceLoungeSelfSeatPanel? = null
    private val likeAnimationView = LikeAnimationView(context)
    private val likeButton = VoiceLoungeLikeButton(context, interactive = role == VoiceLoungeRole.AUDIENCE)
    private var likeOffsetX = 0f
    private var likeOffsetY = 0f
    private var likePanStartX = 0f
    private var likePanStartY = 0f
    private var likePanStartOffsetX = 0f
    private var likePanStartOffsetY = 0f
    private var likePanActive = false
    private val giftDisplayView = GiftDisplayView(context)
    private val commentComposer = BarrageInputView(context)

    private val voiceLoungeBarrage = VoiceLoungeBarrage()
    private val commentStore = BarrageUIStore(context)
    private val likeStore = LikeUIStore { count -> showReceivedLikes(count) }
    private val giftBarrageStore = GiftBarrageStore()
    private val cardStore = VoiceLoungeCardStore()
    private var cardSubscription: java.io.Closeable? = null

    /** 主播端当前已应用的卡角色，避免同角色累加时重复切换变声。 */
    private var cardRoleIdx = -1
    private var interactionGeneration = 0L
    private var giftCardPage: VoiceLoungeGiftCardPage? = null
    private var giftPresentationGeneration = 0L
    private var isFullscreenGiftAnimationEnabled = true
    private val giftSettingsPanelDelegate = lazy {
        VoiceLoungeGiftSettingsPanel(context, role).apply {
            if (role == VoiceLoungeRole.HOST) onToggleCardEffects = ::toggleCardEffects
            onToggleFullscreenEffects = { enabled ->
                if (activatedLiveID.isNotEmpty() && isAttachedToWindow && isShown) {
                    setFullscreenGiftAnimationEnabled(enabled)
                }
            }
        }
    }
    private val giftSettingsPanel by giftSettingsPanelDelegate

    private val audioEffectPanel = VoiceLoungeAudioEffectPanel(context, showsVoiceChanger = false)
    private var captureVolume = 100
    private val musicView = com.trtc.uikit.livekit.voicelounge.living.music.VoiceLoungeMusicView(context)
    private var isMusicActive = false
    private var isInBackground = false

    private var activatedLiveID = ""
    private var hostUserID = ""
    private var interactionScope: CoroutineScope? = null
    private val audienceSeatPanelSubscriptions = VoiceLoungeBag()
    private var audienceStore: LiveAudienceStore? = null
    private var commentToast: android.widget.Toast? = null
    private val bag = VoiceLoungeBag()

    private var statusTop = 0
    private var navigationBottom = 0
    private var barrageVisibleHeight = 0

    private var lifecycleOwner: LifecycleOwner? = null
    private val lifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> {
                giftBarrageStore.setApplicationActive(true)
                isInBackground = false
                updateMusicSuspension()
            }

            Lifecycle.Event.ON_STOP -> {
                giftBarrageStore.setApplicationActive(false)
                GiftSendPanelView.stopCombo()
                isInBackground = true
                dismissSeatPanels()
                updateMusicSuspension()
            }

            Lifecycle.Event.ON_DESTROY -> {
                giftBarrageStore.setApplicationActive(false)
                dismissGiftPanel()
                dismissGiftSettings()
            }

            else -> Unit
        }
    }

    private val audienceListener = object : LiveAudienceListener() {
        override fun onAudienceJoined(audience: LiveUserInfo) {
            post { showAudienceWelcome(audience) }
        }
    }

    private val settings: VoiceLoungeSettings get() = seatStore.settings

    init {
        setBackgroundColor(rgb(0.06f, 0.07f, 0.10f))
        clipChildren = false
        backgroundView.clipChildren = true
        backgroundDimView.setBackgroundColor(rgb(0.051f, 0.055f, 0.078f, 0.45f))

        addView(backgroundView, frameParams(MATCH, MATCH))
        addView(backgroundDimView, frameParams(MATCH, MATCH))
        addView(headerView, frameParams(MATCH, dp(82), Gravity.TOP))
        addView(seatStage, frameParams(MATCH, WRAP, Gravity.TOP, start = dp(16), end = dp(16)))
        addView(messageListView, frameParams(0, 0, Gravity.BOTTOM or Gravity.START, start = dp(14)))
        addView(audienceWelcomeView, frameParams(MATCH, dp(28), Gravity.BOTTOM))
        addView(bottomBar, frameParams(MATCH, dp(62), Gravity.BOTTOM))
        val likeSizePx = dp(VoiceLoungeLikeButton.SIZE_DP)
        addView(
            likeButton,
            frameParams(likeSizePx, likeSizePx, Gravity.BOTTOM or Gravity.END, end = dp(14), bottom = dp(14)),
        )
        if (role == VoiceLoungeRole.HOST) likeButton.visibility = View.INVISIBLE
        bindLikeDrag()
        cardOverlay.dragRange = ::cardOverlayDragRange
        addView(likeAnimationView, frameParams(MATCH, MATCH))
        addView(giftDisplayView, frameParams(MATCH, MATCH))
        addView(commentComposer, frameParams(MATCH, MATCH))
        val bannerHeight = dp(VoiceLoungeCoGuestBannerView.HEIGHT)
        addView(invitationView, frameParams(MATCH, bannerHeight, Gravity.BOTTOM, start = dp(14), end = dp(14)))
        // 魔音卡浮窗：卡生效期间显示倒计时环与「下一位」。
        addView(cardOverlay, frameParams(MATCH, WRAP, Gravity.BOTTOM, start = dp(12), end = dp(12)))
        // 魔音卡送出 / 排队特效：全屏、不拦截触摸，主播与观众都能看到。
        addView(cardEffectView, frameParams(MATCH, MATCH))

        giftDisplayView.setActive(false)
        likeAnimationView.setLikeStore(likeStore)
        setupBindings()
        applyInsetLayout()
        applySettings()

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
            statusTop = bars.top
            navigationBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            applyInsetLayout()
            insets
        }
    }

    fun activateInteractions(hostUserID: String, lounge: VoiceLounge) {
        if (liveID.isEmpty()) return
        clearInteractions()
        activatedLiveID = liveID
        this.hostUserID = hostUserID
        // 礼物弹幕按首次收到排序，避免 2 秒连击合并后排到随后送出的魔音卡提示之后。
        commentStore.ordersByArrival = true
        commentStore.activate(liveID, hostUserID)
        likeStore.setLiveID(liveID)
        headerView.activate()
        commentComposer.bind(liveID)
        giftDisplayView.updateHostUserID(hostUserID)
        // 魔音卡特效由房间单独展示，不进入普通礼物飘条和全屏动画。
        giftDisplayView.giftNameFilter = { !VoiceChangerData.isCardGift(it) }
        giftDisplayView.bind(liveID)
        giftDisplayView.setActive(true)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        interactionScope = scope
        scope.launch {
            commentStore.state.collectLatest { state ->
                if (state.liveID == activatedLiveID) renderBarrage(state.comments)
            }
        }
        scope.launch { commentStore.sendErrors.collectLatest(::showCommentError) }
        scope.launch {
            giftBarrageStore.giftBarrages.collectLatest { gift ->
                if (activatedLiveID.isNotEmpty()) commentStore.appendGiftComment(gift)
            }
        }
        giftBarrageStore.hostUserID = hostUserID
        // 魔音卡有自己的送出特效、通知弹幕和主播浮窗，不再进普通礼物弹幕。
        giftBarrageStore.giftNameFilter = { !VoiceChangerData.isCardGift(it) }
        giftBarrageStore.activate(liveID)
        giftBarrageStore.setApplicationActive(isHostStarted())
        voiceLoungeBarrage.activate(lounge, settings.topic, scope)
        activateCards(lounge)
        activateAudienceWelcome()
        activateAudioEffects(scope)
        activateMessageBan(scope)
        if (role == VoiceLoungeRole.AUDIENCE) {
            seatStore.coGuest.changes.subscribe {
                val coGuest = seatStore.coGuest
                if (coGuest.isOnSeat || (applicationPanel?.isShowingCancellation == true && coGuest.audienceSentApplicationSeatIndex == null)) {
                    applicationPanel?.dismiss()
                }
                if (!coGuest.isOnSeat && audioEffectPanel.isShowing) audioEffectPanel.dismiss()
            }.addTo(audienceSeatPanelSubscriptions)
            seatStore.coGuest.invitationEvents.subscribe { event ->
                if (event == VoiceLoungeCoGuestStore.InvitationEvent.Received) applicationPanel?.dismiss()
            }.addTo(audienceSeatPanelSubscriptions)
        }
        if (role == VoiceLoungeRole.HOST) activateMusic()
    }

    /**
     * 魔音卡：主播与观众各自按收礼回声排队，送出特效与弹幕在各端本地呈现；
     * 只有主播端真正切换 AI 变声（头像随之同步给全房间），卡全部结束时静默还原原声。
     * 秒数、排队与浮窗都由 [cardStore] 这一份状态驱动，避免按钮外圈、浮窗各自计时。
     */
    private fun activateCards(lounge: VoiceLounge) {
        cardStore.activate(liveID, hostUserID, lounge, role == VoiceLoungeRole.HOST)
        cardStore.onCardEvent = ::handleCardEvent
        cardStore.onAllCardsEnded = { last ->
            if (role == VoiceLoungeRole.HOST) bottomBar.restoreCardVoice()
            cardRoleIdx = -1
            cardOverlay.reset()
            VoiceChangerData.ROLES.getOrNull(last.roleIdx)?.let { ended ->
                voiceLoungeBarrage.showLocalBarrageTip(
                    cardSenderOf(last), vlString(R.string.livekit_voicelounge_card_end, ended.name)
                )
            }
        }
        cardSubscription = cardStore.changes.subscribe {
            renderCardState()
            renderCards()
        }
        renderCardState()
    }

    private fun toggleCardEffects() {
        val roomID = activatedLiveID
        val generation = interactionGeneration
        if (role != VoiceLoungeRole.HOST || roomID.isEmpty() || !isAttachedToWindow) return
        if (cardStore.isUpdatingCardEffects) return
        fun isCurrentRoom() = activatedLiveID == roomID && interactionGeneration == generation && isAttachedToWindow
        val wasDisabled = cardStore.areCardEffectsDisabled
        val targetDisabled = !wasDisabled
        val titleRes = if (wasDisabled) {
            R.string.livekit_voicelounge_card_enable_confirm_title
        } else {
            R.string.livekit_voicelounge_card_disable_confirm_title
        }
        val messageRes = if (wasDisabled) {
            R.string.livekit_voicelounge_card_enable_confirm_message
        } else {
            R.string.livekit_voicelounge_card_disable_confirm_message
        }
        val confirmRes = if (wasDisabled) {
            R.string.livekit_voicelounge_card_enable_confirm_ok
        } else {
            R.string.livekit_voicelounge_card_disable_confirm_ok
        }
        val action: () -> Unit = action@{
            if (cardStore.isUpdatingCardEffects) return@action
            if (role != VoiceLoungeRole.HOST || !isShown || !isAttachedToWindow) return@action
            if (activatedLiveID != roomID || interactionGeneration != generation) return@action
            if (cardStore.areCardEffectsDisabled != wasDisabled) return@action
            dismissGiftSettings()
            cardStore.setCardEffectsDisabled(
                disabled = targetDisabled,
                onPaused = {
                    if (isCurrentRoom()) commentStore.sendComment(vlString(R.string.livekit_voicelounge_card_stopped))
                },
                onTimeout = {
                    if (isCurrentRoom()) showCommentError(R.string.livekit_voicelounge_error_operation_failed)
                },
            )
        }
        giftSettingsPanel.showCardEffectsConfirmation(
            context.getString(titleRes),
            context.getString(messageRes),
            context.getString(confirmRes),
            settings.skin,
            destructive = targetDisabled,
            onConfirm = action,
        )
    }

    private fun renderCardState() {
        val disabled = cardStore.areCardEffectsDisabled
        if (disabled && cardEffectView.visibility == View.VISIBLE) cardEffectView.hide()
        if (role == VoiceLoungeRole.HOST) {
            if (giftSettingsPanelDelegate.isInitialized()) {
                giftSettingsPanel.setCardEffects(disabled, cardStore.isUpdatingCardEffects)
            }
        } else {
            giftCardPage?.setCardSendState(paused = disabled, hasActiveCard = cardStore.snapshot.card != null)
        }
    }

    private fun showGiftSettings() {
        if (activatedLiveID.isEmpty() || !isAttachedToWindow || !isShown || isInBackground) return
        val panel = giftSettingsPanel
        if (panel.isShowing) return
        if (role == VoiceLoungeRole.HOST) renderCardState()
        panel.setFullscreenEffectsState(isFullscreenGiftAnimationEnabled)
        panel.show(settings.skin)
    }

    private fun dismissGiftSettings() {
        bottomBar.cancelGiftSettingsLaunch()
        if (giftSettingsPanelDelegate.isInitialized()) giftSettingsPanel.dismiss()
    }

    private fun setFullscreenGiftAnimationEnabled(enabled: Boolean) {
        if (isFullscreenGiftAnimationEnabled == enabled) return
        isFullscreenGiftAnimationEnabled = enabled
        if (!enabled) cardEffectView.hide()
        giftDisplayView.setFullscreenGiftAnimationEnabled(enabled)
    }

    private fun handleCardEvent(event: VoiceLoungeCardStore.Event) {
        val isHost = role == VoiceLoungeRole.HOST
        val current = cardStore.snapshot.card
        if (isHost && current != null && current.roleIdx != cardRoleIdx) {
            cardRoleIdx = current.roleIdx
            bottomBar.applyCardVoice(current.roleIdx)
        }
        val sender = event.sender ?: return renderCards()
        val cardRole = VoiceChangerData.ROLES.getOrNull(event.card.roleIdx) ?: return renderCards()
        val text = if (event.queued) {
            vlString(R.string.livekit_voicelounge_card_notice_queue, cardRole.name, event.position)
        } else {
            vlString(R.string.livekit_voicelounge_card_notice_start, cardRole.name, VoiceChangerData.CARD_SECONDS)
        }
        voiceLoungeBarrage.showLocalBarrageTip(sender, text)
        if (cardStore.canPlayCardEffect(isFullscreenGiftAnimationEnabled)) {
            val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
            cardEffectView.show(event, isHost, selfID.isNotEmpty() && selfID == sender.userID)
        }
        renderCards()
    }

    private fun cardSenderOf(card: VoiceChangerCardQueue.Card): LiveUserInfo = LiveUserInfo().apply {
        userID = card.senderID
        userName = card.senderName
        avatarURL = card.senderAvatar
    }

    /** 浮窗与按钮外圈只在主播端出现。 */
    private fun renderCards() {
        if (role != VoiceLoungeRole.HOST) return
        val snapshot = cardStore.snapshot
        if (snapshot.card == null) {
            cardOverlay.hide()
            bottomBar.setCardCountdown(0)
            return
        }
        cardOverlay.update(snapshot, "")
        bottomBar.setCardCountdown(snapshot.left, snapshot.total)
    }

    private fun activateMessageBan(scope: CoroutineScope) {
        if (role != VoiceLoungeRole.AUDIENCE) return
        scope.launch {
            LiveAudienceStore.create(liveID).liveAudienceState.messageBannedUserList.map { users ->
                val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
                selfID.isNotEmpty() && users.any { it.userID == selfID }
            }.distinctUntilChanged().collectLatest { banned ->
                bottomBar.setCommentBanned(banned)
                if (banned) commentComposer.dismiss()
            }
        }
    }

    private fun activateAudioEffects(scope: CoroutineScope) {
        if (role != VoiceLoungeRole.AUDIENCE) return
        scope.launch {
            DeviceStore.shared().deviceState.microphoneStatus.map { it == DeviceStatus.ON }.distinctUntilChanged()
                .collectLatest { isOn ->
                    if (!isOn) return@collectLatest
                    if (!seatStore.coGuest.isOnSeat) return@collectLatest
                    reapplySavedAudioEffects()
                }
        }
    }

    fun reapplySavedAudioEffects() {
        val effects = AudioEffectStore.shared().audioEffectState
        AudioEffectStore.shared().setAudioChangerType(effects.audioChangerType.value)
        AudioEffectStore.shared().setAudioReverbType(effects.audioReverbType.value)
        AudioEffectStore.shared().setVoiceEarMonitorVolume(effects.earMonitorVolume.value)
        VoiceLoungeVoiceTuner.setVoiceEarMonitorEnable(context, effects.isEarMonitorOpened.value)
        VoiceLoungeVoiceTuner.reapply()
        VoiceLoungePreviewClip.setRoomCaptureVolume(captureVolume)
    }

    fun setHifiEnabled(enabled: Boolean) = headerView.setHifiEnabled(enabled)

    fun setCaptureVolume(volume: Int) {
        captureVolume = volume
        VoiceLoungePreviewClip.setRoomCaptureVolume(volume)
    }

    fun updateHostUserID(hostUserID: String) {
        if (activatedLiveID.isEmpty() || this.hostUserID == hostUserID) return
        this.hostUserID = hostUserID
        commentStore.activate(liveID, hostUserID)
        giftBarrageStore.hostUserID = hostUserID
        giftDisplayView.updateHostUserID(hostUserID)
        cardStore.updateHostUserID(hostUserID)
    }

    fun releaseVoiceChanger() = bottomBar.releaseVoiceChanger()

    fun deactivateInteractions() {
        clearInteractions()
        releaseVoiceChanger()
        VoiceLoungePreviewClip.stop()
        VoiceLoungePreviewClip.finishCaptureProtection()
        bottomBar.resetUnsupportedVoiceNotice()
        VoiceLoungeVoiceTuner.reset()
    }

    private fun clearInteractions() {
        dismissSeatPanels()
        audienceSeatPanelSubscriptions.clear()
        interactionGeneration++
        interactionScope?.cancel()
        interactionScope = null
        giftBarrageStore.deactivate()
        cardSubscription?.close()
        cardSubscription = null
        cardStore.onCardEvent = null
        cardStore.onAllCardsEnded = null
        cardStore.deactivate()
        if (cardRoleIdx >= 0 && role == VoiceLoungeRole.HOST) bottomBar.restoreCardVoice()
        cardRoleIdx = -1
        cardOverlay.reset()
        cardEffectView.hide()
        bottomBar.setCardCountdown(0)
        voiceLoungeBarrage.deactivate()
        audienceStore?.removeLiveAudienceListener(audienceListener)
        audienceStore = null
        audienceWelcomeView.reset()
        commentStore.deactivate()
        commentToast?.cancel()
        commentToast = null
        likeStore.release()
        headerView.deactivate()
        likeAnimationView.removeAllAnimations()
        giftDisplayView.setActive(false)
        giftDisplayView.bind("")
        giftDisplayView.reset()
        setFullscreenGiftAnimationEnabled(true)
        dismissGiftSettings()
        commentComposer.reset()
        commentComposer.bind("")
        bottomBar.setCommentBanned(false)
        messageListView.prepareForReuse()
        dismissGiftPanel()
        audioEffectPanel.dismiss()
        deactivateMusic()
        activatedLiveID = ""
    }

    fun dismissOverlays() {
        dismissSeatPanels()
        commentComposer.dismiss()
        dismissGiftPanel()
        dismissGiftSettings()
        audioEffectPanel.takeIf { it.isShowing }?.dismiss()
        musicView.dismissIfShowing()
        bottomBar.dismissPanels()
        headerView.dismissPanels()
        seatStage.dismissPanels()
    }

    fun handleBackPressed(): Boolean {
        if (applicationPanel?.isShowing == true || selfSeatPanel?.isShowing == true) {
            dismissSeatPanels()
            return true
        }
        return commentComposer.dismiss()
    }

    fun release() {
        deactivateInteractions()
        headerView.release()
        bag.clear()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
        if (bag.isEmpty) settings.changes.subscribe { applySettings() }.addTo(bag)
        applySettings()
        val owner = findViewTreeLifecycleOwner()
        lifecycleOwner = owner
        owner?.lifecycle?.addObserver(lifecycleObserver)
        isInBackground = !isHostStarted()
        giftBarrageStore.setApplicationActive(isHostStarted())
        updateMusicSuspension()
    }

    override fun onDetachedFromWindow() {
        lifecycleOwner?.lifecycle?.removeObserver(lifecycleObserver)
        lifecycleOwner = null
        giftBarrageStore.setApplicationActive(false)
        dismissGiftPanel()
        dismissGiftSettings()
        dismissSeatPanels()
        bag.clear()
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateSeatColumnLimit()
        updateFlexibleLayout()
        updateCardOverlayLayout()
    }

    /** 魔音卡浮窗停在第一排麦位下方、「邀请」行之上；单列布局没有横向第二排，保持贴底栏。 */
    private fun updateCardOverlayLayout() {
        if (height <= 0) return
        val floor = bottomBarHeight() + dp(10)
        val rowBottom = seatStage.firstSeatRowBottom
        val margin = if (rowBottom < 0 || cardOverlay.height <= 0) floor
        else (height - (seatStage.top + rowBottom + dp(12) + cardOverlay.height)).coerceAtLeast(floor)
        val params = cardOverlay.layoutParams as LayoutParams
        if (params.bottomMargin == margin) {
            cardOverlay.clampDrag()
            return
        }
        params.bottomMargin = margin
        cardOverlay.layoutParams = params
    }

    /** 魔音卡浮窗可上下拖动：上至头部下方，下至底栏上方 10dp。 */
    private fun cardOverlayDragRange(): ClosedFloatingPointRange<Float> {
        val minY = (headerView.bottom + dp(8) - cardOverlay.top).toFloat()
        val maxY = (height - bottomBarHeight() - dp(10) - cardOverlay.bottom).toFloat()
        return if (maxY < minY) minY..minY else minY..maxY
    }

    private fun isHostStarted(): Boolean =
        lifecycleOwner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true

    private fun canEditAudioEffects(): Boolean {
        return role == VoiceLoungeRole.HOST || seatStore.coGuest.isOnSeat
    }

    private fun setupBindings() {
        commentComposer.onSend = { text -> commentStore.sendComment(text) }
        audioEffectPanel.canEditAudioEffects = ::canEditAudioEffects
        audioEffectPanel.onSetCaptureVolume = { volume ->
            if (canEditAudioEffects()) {
                captureVolume = volume
                VoiceLoungePreviewClip.setRoomCaptureVolume(volume)
            }
        }

        headerView.onClose = { onClose?.invoke() }
        bottomBar.onComment = { presentCommentComposer() }
        likeButton.onLike = { sendLike() }
        bottomBar.onGift = { presentGiftPanel(null) }
        bottomBar.onAudienceCoMic = { showApplicationPanel(-1) }
        seatStage.onApplicationSeatTap = ::showApplicationPanel
        seatStage.onSelfSeatTap = ::showSelfSeatPanel
        seatStage.onSendGift = { userID, name -> presentGiftPanel(userID, name) }
        bottomBar.onGiftSettings = ::showGiftSettings
        bottomBar.onAudioEffects = {
            if (canEditAudioEffects()) {
                audioEffectPanel.show(captureVolume, settings.skin)
            } else {
                LiveToast.show(context, context.getString(R.string.livekit_voicelounge_audio_join_seat_first))
            }
        }
        bottomBar.onBackgroundMusic = { if (isMusicActive) musicView.show() }
        bottomBar.onVoiceAvatar = { image ->
            if (role == VoiceLoungeRole.HOST) seatStage.setHostAvatarOverride(
                image
            ) else seatStage.setSelfAvatarOverride(image)
        }
        bottomBar.onVoiceName = { name ->
            // 变声名 / 试用倒计时胶囊只属于主播麦位；观众变声只覆盖头像。
            if (role == VoiceLoungeRole.HOST) seatStage.setHostVoiceName(name)
        }
        messageListView.onVisibleContentHeightChanged = { height ->
            if (barrageVisibleHeight != height) {
                barrageVisibleHeight = height
                updateWelcomeLayout()
            }
        }
        audienceWelcomeView.onOccupancyChanged = { updateGiftNoticeLayout() }
        musicView.bind(liveID)
    }

    private fun showApplicationPanel(seatIndex: Int) {
        if (!canPresentAudienceSeatPanel()) return
        val coGuest = seatStore.coGuest
        if (coGuest.isOnSeat) {
            if (seatIndex == -1) {
                showSelfSeatPanel()
            } else {
                LiveToast.show(context, vlString(R.string.livekit_player_coguest_error_already_on_seat))
            }
            return
        }
        if (coGuest.isAcceptingHostInvitation || coGuest.showHostInvitationIfPending()) return
        val isCancellation = coGuest.audienceSentApplicationSeatIndex != null
        if (!isCancellation && seatIndex == -1 && seatStore.hasNoFreeGuestSeat) {
            LiveToast.showScoped(context, context.getString(R.string.livekit_player_coguest_error_seat_full))
            return
        }
        val panel = applicationPanel ?: VoiceLoungeApplicationPanel(context).also { applicationPanel = it }
        val ownAvatar = LoginStore.shared.loginState.loginUserInfo.value?.avatarURL.orEmpty()
        panel.show(settings.hostAvatarURL, ownAvatar, navigationBottom, isCancellation, settings.skin) {
            if (isCancellation) {
                if (canPresentAudienceSeatPanel()) coGuest.cancelApplication()
            } else {
                confirmApplicationPanel(seatIndex)
            }
        }
    }

    private fun confirmApplicationPanel(seatIndex: Int) {
        if (canPresentAudienceSeatPanel()) seatStore.coGuest.applyForSeat(seatIndex)
    }

    private fun showSelfSeatPanel() {
        if (!canPresentAudienceSeatPanel() || !seatStore.coGuest.isOnSeat || seatStore.selfSeat == null) return
        val panel = selfSeatPanel ?: VoiceLoungeSelfSeatPanel(context, seatStore).also { selfSeatPanel = it }
        panel.show(navigationBottom)
    }

    private fun canPresentAudienceSeatPanel(): Boolean =
        role == VoiceLoungeRole.AUDIENCE && activatedLiveID.isNotEmpty() && isAttachedToWindow && isShown && !isInBackground

    private fun dismissSeatPanels() {
        applicationPanel?.dismiss()
        selfSeatPanel?.dismiss()
    }

    private fun applySettings() {
        backgroundView.show(settings.background)
        musicView.applySkin(settings.skin)
        bottomBar.applySkin(settings.skin)
        val comments = commentStore.state.value
        if (activatedLiveID.isNotEmpty() && comments.liveID == activatedLiveID) renderBarrage(comments.comments)
    }

    private fun bottomBarHeight(): Int = dp(62) + navigationBottom

    private fun applyInsetLayout() {
        (headerView.layoutParams as LayoutParams).topMargin = statusTop + dp(10)
        (seatStage.layoutParams as LayoutParams).topMargin = statusTop + dp(10) + dp(82) + dp(14)
        val barHeight = bottomBarHeight()
        (bottomBar.layoutParams as LayoutParams).height = barHeight
        bottomBar.setPadding(0, 0, 0, navigationBottom)
        (invitationView.layoutParams as LayoutParams).bottomMargin = barHeight + dp(10)
        (messageListView.layoutParams as LayoutParams).bottomMargin = barHeight + dp(8)
        (likeButton.layoutParams as LayoutParams).bottomMargin = barHeight + dp(14)
        (cardOverlay.layoutParams as LayoutParams).bottomMargin = barHeight + dp(10)
        updateWelcomeLayout()
        requestLayout()
    }

    private fun updateWelcomeLayout() {
        val params = audienceWelcomeView.layoutParams as LayoutParams
        val margin = bottomBarHeight() + dp(18) + barrageVisibleHeight
        if (params.bottomMargin != margin) {
            params.bottomMargin = margin
            audienceWelcomeView.layoutParams = params
        }
        updateGiftNoticeLayout()
    }

    private fun updateFlexibleLayout() {
        if (width <= 0 || height <= 0) return
        val params = messageListView.layoutParams as LayoutParams
        val targetWidth = (width * 0.78f).toInt()
        val listBottom = height - bottomBarHeight() - dp(8)
        val targetHeight = (listBottom - (seatContentBottom() + dp(12))).coerceAtLeast(0)
        if (params.width != targetWidth || params.height != targetHeight) {
            params.width = targetWidth
            params.height = targetHeight
            messageListView.layoutParams = params
        }
        updateGiftNoticeLayout()
    }

    private fun seatContentBottom(): Int = seatStage.top + seatStage.contentBottom

    private fun updateSeatColumnLimit() {
        if (height <= 0 || seatStage.top <= 0) return
        val likeHomeTop = height - bottomBarHeight() - dp(14) - dp(VoiceLoungeLikeButton.SIZE_DP)
        seatStage.updateColumnLimit(likeHomeTop - dp(12) - seatStage.top)
    }

    private fun updateGiftNoticeLayout() {
        if (height <= 0) return
        val spacing = ScreenUtil.dip2px(4f)
        val welcomeSpace = if (audienceWelcomeView.isOccupied) {
            (audienceWelcomeView.layoutParams as LayoutParams).height + dp(18) - dp(8)
        } else 0
        val visibleContent = if (messageListView.visibility == View.VISIBLE) {
            minOf(messageListView.contentHeight, messageListView.height)
        } else 0
        val barrageParams = messageListView.layoutParams as LayoutParams
        val reservedNoticeHeight = ScreenUtil.dip2px(44f * 2 + 4f)
        val layout = VoiceLoungeGiftNoticeLayout(
            barrageViewportHeight = barrageParams.height,
            barrageBottom = height - barrageParams.bottomMargin,
            barrageContentHeight = visibleContent,
            minimumNoticeBottom = minOf(height, headerView.bottom + spacing + reservedNoticeHeight),
            welcomeSpace = welcomeSpace,
            spacing = spacing,
        )
        messageListView.setVisibleHeight(layout.barrageHeightLimit)
        giftDisplayView.updateNoticeLayout(layout.noticeBottom, topBoundary = null)
    }

    private fun renderBarrage(comments: List<BarrageUIStore.Comment>) {
        val hostName = settings.hostName
        messageListView.bind(comments.filter { it.gift != null || it.text.isNotEmpty() }.map {
            BarrageStreamView.Message(
                id = it.id,
                userName = if (it.gift == null && it.role == Role.OWNER && hostName.isNotEmpty()) {
                    hostName
                } else {
                    it.senderName
                },
                content = it.text,
                level = it.level,
                role = it.role,
                gift = it.gift,
            )
        })
    }

    private fun showCommentError(messageRes: Int) {
        if (activatedLiveID.isEmpty() || !isAttachedToWindow || !isShown) return
        commentToast?.cancel()
        commentToast = LiveToast.showScoped(context, context.getString(messageRes))
    }

    private fun presentCommentComposer() {
        if (commentStore.isSelfMessageBanned()) {
            showCommentError(BarrageUIStore.sendErrorResource(10017))
            return
        }
        dismissGiftPanel()
        commentComposer.show()
    }

    private fun presentGiftPanel(receiverID: String?, receiverName: String? = null) {
        val roomID = activatedLiveID
        if (roomID.isEmpty() || !isAttachedToWindow) return
        commentComposer.dismiss()
        dismissGiftPanel()
        val generation = giftPresentationGeneration
        val cardPage = VoiceLoungeGiftCardPage(context, settings.skin) { actualReceiverID ->
            canSendVoiceCard(roomID, generation, actualReceiverID)
        }
        giftCardPage = cardPage
        if (role == VoiceLoungeRole.AUDIENCE) renderCardState()
        GiftSendPanelView.show(
            context, liveID, receiverID.orEmpty(), receiverName = receiverName, hostUserID = hostUserID,
            extraPage = cardPage,
            selectedTabColor = settings.skin.textStrong,
            onDismiss = {
                if (giftPresentationGeneration == generation) {
                    giftPresentationGeneration++
                    giftCardPage = null
                }
            },
        )
    }

    private fun canSendVoiceCard(roomID: String, generation: Long, receiverID: String): Boolean {
        if (activatedLiveID != roomID || giftPresentationGeneration != generation || !isAttachedToWindow) return false
        if (receiverID.isNotEmpty() && receiverID != hostUserID) {
            val message = if (hostUserID.isEmpty()) {
                R.string.livekit_voicelounge_card_room_syncing
            } else {
                R.string.livekit_voicelounge_card_host_only
            }
            LiveToast.showScoped(context, vlString(message))
            return false
        }
        val message = when (val block = cardStore.sendBlock()) {
            null -> return true
            VoiceLoungeCardStore.SendBlock.Paused -> vlString(R.string.livekit_voicelounge_card_reception_paused)
            VoiceLoungeCardStore.SendBlock.Syncing -> vlString(R.string.livekit_voicelounge_card_room_syncing)
            is VoiceLoungeCardStore.SendBlock.Waiting -> vlString(
                R.string.livekit_voicelounge_card_send_wait, block.seconds
            )
        }
        LiveToast.showScoped(context, message)
        return false
    }

    private fun dismissGiftPanel() {
        giftPresentationGeneration++
        giftCardPage = null
        GiftSendPanelView.dismiss()
    }

    private fun bindLikeDrag() {
        if (role != VoiceLoungeRole.AUDIENCE) return
        val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        likeButton.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    likePanStartX = event.rawX
                    likePanStartY = event.rawY
                    likePanStartOffsetX = likeOffsetX
                    likePanStartOffsetY = likeOffsetY
                    likePanActive = false
                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - likePanStartX
                    val dy = event.rawY - likePanStartY
                    if (!likePanActive && kotlin.math.hypot(dx, dy) < touchSlop) {
                        false
                    } else {
                        likePanActive = true
                        likeButton.parent?.requestDisallowInterceptTouchEvent(true)
                        val target = clampLikeOffset(likePanStartOffsetX + dx, likePanStartOffsetY + dy)
                        likeOffsetX = target[0]
                        likeOffsetY = target[1]
                        likeButton.translationX = likeOffsetX
                        likeButton.translationY = likeOffsetY
                        true
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val consumed = likePanActive
                    likePanActive = false
                    consumed
                }

                else -> false
            }
        }
    }

    private fun clampLikeOffset(rawX: Float, rawY: Float): FloatArray {
        val leftMarginPx = dp(14).toFloat()
        val topMarginPx = (statusTop + dp(10) + dp(82) + dp(14)).toFloat()
        val homeLeft = (width - leftMarginPx - likeButton.width).toFloat()
        val homeTop = (height - bottomBarHeight() - dp(14) - likeButton.height).toFloat()
        val minX = leftMarginPx - homeLeft
        val minY = topMarginPx - homeTop
        return floatArrayOf(rawX.coerceIn(minX, 0f), rawY.coerceIn(minY, 0f))
    }

    private fun sendLike() {
        val center = likeButton.heartCenter(likeAnimationView)
        likeAnimationView.showButtonLike(PointF(center[0], center[1]))
        likeStore.sendLike()
    }

    private fun showReceivedLikes(count: Int) {
        if (activatedLiveID.isEmpty()) return
        likeButton.pulse()
        val center = likeButton.heartCenter(likeAnimationView)
        val origin = PointF(center[0], center[1])
        likeAnimationView.showReceivedLikes(count, origin)
    }

    private fun activateAudienceWelcome() {
        audienceStore?.removeLiveAudienceListener(audienceListener)
        val store = LiveAudienceStore.create(liveID)
        store.addLiveAudienceListener(audienceListener)
        audienceStore = store
    }

    private fun showAudienceWelcome(user: LiveUserInfo) {
        if (activatedLiveID.isEmpty() || user.userID.isEmpty()) return
        audienceWelcomeView.enqueue(
            AudienceWelcome(
                userID = user.userID,
                userName = user.userName.ifEmpty { user.userID },
                level = maxOf(0, user.level),
            )
        )
    }

    private fun activateMusic() {
        isMusicActive = true
        isInBackground = !isHostStarted()
        musicView.activate()
        updateMusicSuspension()
    }

    private fun deactivateMusic() {
        if (!isMusicActive) return
        isMusicActive = false
        musicView.deactivate()
        musicView.dismissIfShowing()
    }

    private fun updateMusicSuspension() {
        if (isMusicActive) musicView.setSuspended(isInBackground)
    }

}

internal class VoiceLoungeLiveClock {
    var startTimeMillis: Long? = null
        private set

    private var startUptime: Long? = null

    val elapsedSeconds: Int
        get() {
            val start = startUptime ?: return 0
            return maxOf(0L, (SystemClock.elapsedRealtime() - start) / 1000).toInt()
        }

    fun start() {
        startTimeMillis = System.currentTimeMillis()
        startUptime = SystemClock.elapsedRealtime()
    }

    fun stop() {
        startTimeMillis = null
        startUptime = null
    }
}

internal class VoiceLoungeLivingActions {
    var isMuted: () -> Boolean = { false }
    var toggleMute: () -> Unit = {}
    var changeLayout: (VoiceLoungeSeatLayout) -> Unit = {}
    var changeTopic: (String) -> Unit = {}
    var updateTranscriber: (com.trtc.uikit.livekit.voicelounge.settings.aitranscriber.VoiceLoungeAITranscriberPanel.State) -> Unit =
        {}
    var showTranscriberPanel: () -> Unit = {}
    var confirm: (title: String, message: String, confirmTitle: String, action: () -> Unit) -> () -> Unit =
        { _, _, _, _ -> {} }
}

internal enum class VoiceLoungeRole {
    HOST, AUDIENCE,
}
