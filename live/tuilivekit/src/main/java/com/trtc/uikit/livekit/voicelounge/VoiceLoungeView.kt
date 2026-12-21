package com.trtc.uikit.livekit.voicelounge

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.ViewCompat
import com.tencent.trtc.TRTCCloud
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.ErrorLocalized
import com.trtc.uikit.livekit.common.LiveScreenAwake
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.common.theme.BottomSheetGlowPalette
import com.trtc.uikit.livekit.common.theme.BottomSheetThemeContext
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.common.theme.LiveForegroundService
import com.trtc.uikit.livekit.common.theme.LiveDevicePermission
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeLiveClock
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeLivingActions
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeLivingView
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeRole
import com.trtc.uikit.livekit.voicelounge.living.coguest.VoiceLoungeCoGuestStore
import com.trtc.uikit.livekit.voicelounge.living.confirm.VoiceLoungeAlertView
import com.trtc.uikit.livekit.voicelounge.living.confirm.VoiceLoungeEndPanel
import com.trtc.uikit.livekit.voicelounge.living.giftrank.VoiceLoungeGiftRankStore
import com.trtc.uikit.livekit.voicelounge.living.seat.VoiceLoungeSeatStore
import com.trtc.uikit.livekit.voicelounge.living.seat.VoiceLoungeSeatTemplate
import com.trtc.uikit.livekit.voicelounge.prepare.VoiceLoungePrepareView
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeConfig
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSeatLayout
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSettings
import com.trtc.uikit.livekit.voicelounge.summary.VoiceLoungeSummaryData
import com.trtc.uikit.livekit.voicelounge.summary.VoiceLoungeSummaryView
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.barrage.BarrageStore
import io.trtc.tuikit.atomicxcore.api.device.AudioEffectStore
import io.trtc.tuikit.atomicxcore.api.device.DeviceError
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.live.ConnectState
import io.trtc.tuikit.atomicxcore.api.live.DeviceControlPolicy
import io.trtc.tuikit.atomicxcore.api.live.LiveAudienceStore
import io.trtc.tuikit.atomicxcore.api.live.LiveInfo
import io.trtc.tuikit.atomicxcore.api.live.LiveListStore
import io.trtc.tuikit.atomicxcore.api.live.LiveSeatListener
import io.trtc.tuikit.atomicxcore.api.live.LiveSeatStore
import io.trtc.tuikit.atomicxcore.api.live.LoungeCode
import io.trtc.tuikit.atomicxcore.api.live.SeatMode
import io.trtc.tuikit.atomicxcore.api.live.VoiceLounge
import io.trtc.tuikit.atomicxcore.api.live.LoungeInfo
import io.trtc.tuikit.atomicxcore.api.live.LoungeListener
import io.trtc.tuikit.atomicxcore.api.live.LoungeListener.LoungeSummary
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class VoiceLoungeView(context: Context, mode: Mode) : FrameLayout(context) {
    sealed class Mode {
        abstract val liveID: String

        data class Create(override val liveID: String) : Mode()
        data class Join(override val liveID: String) : Mode()
    }

    var onClose: (() -> Unit)? = null

    var onSwitchLive: ((LiveInfo) -> Unit)? = null
        set(value) {
            field = value
            if (!isCreating) audienceEndView.onSwipeUp = value?.let { { switchToNextLive() } }
        }

    var prepareAccessoryView: View?
        get() = if (isCreating) prepareView.accessoryView else null
        set(value) {
            if (isCreating && stage == Stage.PREPARE && !isReleased) prepareView.accessoryView = value
        }

    var prepareTitle: String
        get() = if (isCreating) prepareView.title else ""
        set(value) {
            if (isCreating && stage == Stage.PREPARE && !isReleased) prepareView.title = value
        }


    private val liveID = mode.liveID
    private val role = if (mode is Mode.Create) VoiceLoungeRole.HOST else VoiceLoungeRole.AUDIENCE
    private val isCreating get() = role == VoiceLoungeRole.HOST

    private val roomSettings = VoiceLoungeSettings(role)
    private val sheetContext = BottomSheetThemeContext(context).apply {
        val skin = roomSettings.skin
        glowPalette = BottomSheetGlowPalette(skin.deep, skin.mid, skin.light)
    }
    private val sheetThemeBinding = roomSettings.changes.subscribe {
        val skin = roomSettings.skin
        sheetContext.glowPalette = BottomSheetGlowPalette(skin.deep, skin.mid, skin.light)
    }
    private val livingActions = VoiceLoungeLivingActions()
    private val giftRankStore = VoiceLoungeGiftRankStore()
    private val coGuest = VoiceLoungeCoGuestStore(liveID, role)
    private val seatUIStore = VoiceLoungeSeatStore(liveID, role, coGuest, roomSettings)
    private var seatStore: LiveSeatStore? = null
    private val liveClock = VoiceLoungeLiveClock()
    private val livingView = VoiceLoungeLivingView(
        sheetContext, liveID, seatUIStore, giftRankStore, liveClock, livingActions,
    )
    private var sessionScope: CoroutineScope? = null
    private var profileScope: CoroutineScope? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private enum class Stage { PREPARE, LIVING, SUMMARY }

    private var stage = Stage.PREPARE
    private val prepareView by lazy { VoiceLoungePrepareView(sheetContext) }
    private val endPanel by lazy { VoiceLoungeEndPanel(sheetContext) }
    private val summaryView by lazy { VoiceLoungeSummaryView(sheetContext) }
    private val audienceEndView by lazy {
        com.trtc.uikit.livekit.voicelounge.living.end.VoiceLoungeAudienceEndView(sheetContext).apply {
            onBack = { handleBackPressed() }
        }
    }
    private var isFetchingNextLive = false
    private val alertView by lazy { VoiceLoungeAlertView(sheetContext) }

    private var loungeConfig: LoungeInfo? = null
    private var latestLoungeInfo = LoungeInfo()
    private var loungeListener: LoungeListener? = null
    private var hasConnected = false
    private var hasConfiguredSeatMode = false
    private var isEndingLive = false
    private var isMuted = false
    private var ownsAudioService = false
    private var hasRequestedPreviewMicrophone = false
    private var didCloseOccupiedMicrophone = false
    private var isReopeningMicrophone = false

    private val lounge = VoiceLounge()
    private var isLiving = false
    private var hasJoinedLive = false
    private var isPlaying = false
    private var sessionToken = 0
    private var seatListener: LiveSeatListener? = null

    private var isReleased = false
    private val screenAwake = LiveScreenAwake(this)

    init {
        setBackgroundColor(Color.BLACK)
        stackedViews().forEach { addView(it, frameParams(MATCH, MATCH)) }
        applyStageVisibility()
        if (isCreating) bindCreateSession() else bindJoinSession()
        configureMode()
    }

    fun handleBackPressed(): Boolean {
        if (alertView.visibility == View.VISIBLE) {
            alertView.dismiss()
            return true
        }
        if (!isCreating && audienceEndView.visibility == View.VISIBLE) {
            onClose?.invoke()
            return true
        }
        if (livingView.handleBackPressed()) return true
        if (!isCreating) {
            leaveRoom()
            return true
        }
        when (stage) {
            Stage.PREPARE -> onClose?.invoke()
            Stage.LIVING -> livingView.onClose?.invoke()
            Stage.SUMMARY -> closeSummary()
        }
        return true
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        profileScope?.cancel()
        profileScope = null
        sheetThemeBinding.close()
        if (isCreating) {
            if (stage == Stage.LIVING && !isEndingLive) {
                coGuest.deactivate()
                lounge.end(liveID)
            }
            releasePushSession()
        } else {
            isLiving = false
            releasePlaySession()
        }
        liveClock.stop()
        alertView.dismiss()
        livingView.release()
        seatUIStore.release()
        mainHandler.removeCallbacksAndMessages(null)
        updateScreenAwake()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
        updateScreenAwake()
        if (isCreating && !isReleased) {
            profileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope ->
                scope.launch {
                    LoginStore.shared.loginState.loginUserInfo.collect {
                        if (!isReleased && stage != Stage.SUMMARY) loadHostUserInfo()
                    }
                }
            }
        }
        openPreviewMicrophone()
    }

    override fun onDetachedFromWindow() {
        profileScope?.cancel()
        profileScope = null
        screenAwake.setEnabled(false)
        super.onDetachedFromWindow()
    }

    private fun updateScreenAwake() {
        val inRoom = if (isCreating) stage == Stage.LIVING else isLiving
        screenAwake.setEnabled(isAttachedToWindow && !isReleased && inRoom)
    }

    private fun stackedViews(): List<View> = if (isCreating) {
        listOf(prepareView, livingView, summaryView, alertView)
    } else {
        listOf(livingView, audienceEndView, alertView)
    }

    private fun applyStageVisibility() {
        if (isCreating) {
            prepareView.visibility = if (stage == Stage.PREPARE) View.VISIBLE else View.GONE
            livingView.visibility = if (stage == Stage.LIVING) View.VISIBLE else View.GONE
            summaryView.visibility = if (stage == Stage.SUMMARY) View.VISIBLE else View.GONE
            return
        }
        livingView.visibility = if (isLiving && hasJoinedLive) View.VISIBLE else View.GONE
    }

    private fun configureMode() {
        if (liveID.isEmpty()) {
            exitForEmptyLiveID()
            return
        }
        if (isCreating) {
            loadHostUserInfo()
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                LiveDevicePermission.requestMicrophonePermission(context, showSettingTips = true)
            }
        } else {
            joinLiving()
        }
    }

    private val selfUserID: String get() = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()

    private fun exitForEmptyLiveID() {
        LOGGER.error("liveID is empty, role=${if (isCreating) "host" else "audience"}")
        mainHandler.post {
            LiveToast.show(context, context.getString(R.string.livekit_voicelounge_error_empty_live_id))
            onClose?.invoke()
        }
    }

    private fun syncHostInfo() {
        if (!isCreating) roomSettings.updateHost(latestLoungeInfo.ownerInfo)
        giftRankStore.updateHostUserID(roomSettings.hostUserID)
    }

    private fun activateInteractions(hostUserID: String) {
        giftRankStore.activate(liveID, role, hostUserID, lounge)
        livingView.activateInteractions(hostUserID, lounge)
    }

    private fun deactivateInteractions() {
        giftRankStore.deactivate()
        livingView.deactivateInteractions()
    }

    private fun newSessionScope(): CoroutineScope {
        sessionScope?.cancel()
        return CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { sessionScope = it }
    }

    private fun cancelSessionScope() {
        sessionScope?.cancel()
        sessionScope = null
    }

    private fun bindCreateSession() {
        prepareView.onExit = { onClose?.invoke() }
        prepareView.onStart = { input ->
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                if (LiveDevicePermission.requestMicrophonePermission(
                        context, showSettingTips = true
                    ) && stage == Stage.PREPARE && !isReleased
                ) {
                    enterLiving(input)
                }
            }
        }
        prepareView.onCaptureVolumeChange = { volume -> livingView.setCaptureVolume(volume) }
        prepareView.onSkinChanged = { skin -> roomSettings.config = roomSettings.config.copy(skin = skin) }
        livingView.onClose = {
            val online = LiveAudienceStore.create(liveID).liveAudienceState.audienceCount.value
            endPanel.show(maxOf(0, online))
        }
        endPanel.onConfirmEnd = { confirmEndLive() }
        summaryView.onExit = { closeSummary() }
        bindLivingActions()
        giftRankStore.onPublish = { syncRoomMetaToAudience() }
    }

    private fun loadHostUserInfo() {
        if (stage == Stage.PREPARE) {
            prepareView.updateHost(
                roomSettings.hostAvatarURL, roomSettings.hostName.ifEmpty { roomSettings.hostUserID })
        }
        roomSettings.notifyLocalProfileChanged()
        syncHostInfo()
    }

    private fun openPreviewMicrophone() {
        if (!isCreating || stage != Stage.PREPARE || isReleased || hasRequestedPreviewMicrophone) return
        hasRequestedPreviewMicrophone = true
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            if (LiveDevicePermission.requestMicrophonePermission(context)) {
                mainHandler.post { openGrantedPreviewMicrophone() }
            }
        }
    }

    private fun openGrantedPreviewMicrophone() {
        if (stage != Stage.PREPARE || isReleased) return
        if (DeviceStore.shared().deviceState.microphoneStatus.value == DeviceStatus.ON) {
            applyPreviewAudioEffects()
            return
        }
        DeviceStore.shared().openLocalMicrophone(object : CompletionHandler {
            override fun onSuccess() {
                mainHandler.post {
                    if (isReleased) {
                        DeviceStore.shared().closeLocalMicrophone()
                        return@post
                    }
                    if (stage == Stage.PREPARE) applyPreviewAudioEffects()
                }
            }

            override fun onFailure(code: Int, desc: String) {
                LOGGER.error("open preview microphone failed code=$code desc=$desc")
            }
        })
    }

    private fun applyPreviewAudioEffects() {
        livingView.setCaptureVolume(prepareView.captureVolume)
        livingView.reapplySavedAudioEffects()
    }

    private fun syncHostMicOff() {
        seatUIStore.isHostMicOff = isMuted
    }

    private fun enterLiving(input: VoiceLoungeConfig) {
        loadHostUserInfo()
        val roomName = input.roomName.ifEmpty { prepareView.title }
        stage = Stage.LIVING
        updateScreenAwake()
        liveClock.start()
        isEndingLive = false
        roomSettings.config = input.copy(roomName = roomName)
        prepareView.deactivate()
        livingView.setCaptureVolume(prepareView.captureVolume)
        loadHostUserInfo()
        syncHostMicOff()
        applyStageVisibility()
        startPush(roomSettings.displayRoomName)
    }

    private fun confirmEndLive() {
        if (isEndingLive) return
        isEndingLive = true
        if (lounge.state.connectState.value == ConnectState.DISCONNECTED) {
            // stopPush is refused while disconnected and no liveEnded follows, so finish locally.
            enterSummary()
            return
        }
        lounge.end(liveID)
    }

    private fun enterSummary(summary: LoungeSummary? = null) {
        if (stage != Stage.LIVING) return
        stage = Stage.SUMMARY
        coGuest.deactivate(roomEnded = true)
        updateScreenAwake()
        summaryView.bind(
            VoiceLoungeSummaryData(startTimeMillis = liveClock.startTimeMillis, summary = summary)
        )
        livingView.dismissOverlays()
        livingView.releaseVoiceChanger()
        if (endPanel.isShowing) endPanel.dismiss()
        alertView.dismiss()
        applyStageVisibility()
        stopAudioService()
    }

    private fun closeSummary() {
        stage = Stage.PREPARE
        updateScreenAwake()
        applyStageVisibility()
        liveClock.stop()
        releasePushSession()
        onClose?.invoke()
    }

    private fun startPush(liveName: String) {
        didCloseOccupiedMicrophone = false
        isReopeningMicrophone = false
        subscribeLounge()
        hasConnected = false
        val config = LoungeInfo().apply {
            this.liveID = this@VoiceLoungeView.liveID
            this.liveName = liveName
            this.coverURL = roomSettings.config.coverURL
            this.notice = roomSettings.config.topic
            metaData =
                roomSettings.config.metaData + (VoiceLoungeConfig.hostNameMetaKey to roomSettings.hostName.ifEmpty { selfUserID })
        }
        loungeConfig = config
        lounge.create(config)
        seatStore = LiveSeatStore.create(liveID)
        seatUIStore.activate()
        seatUIStore.activateAudienceList()
        openHostMicrophone()
    }

    private fun openHostMicrophone() {
        val scope = sessionScope ?: return
        scope.launch {
            val granted = LiveDevicePermission.requestMicrophonePermission(context, showSettingTips = true)
            if (sessionScope !== scope || stage != Stage.LIVING || isReleased) return@launch
            if (granted) openGrantedMicrophone() else isReopeningMicrophone = false
        }
    }

    private fun openGrantedMicrophone() {
        val scope = sessionScope ?: return
        if (stage != Stage.LIVING || isReleased || (didCloseOccupiedMicrophone && !isReopeningMicrophone)) return
        val isManualRetry = isReopeningMicrophone
        if (!isManualRetry && DeviceStore.shared().deviceState.microphoneStatus.value == DeviceStatus.ON) {
            if (!isMuted) seatStore?.unmuteMicrophone(null)
            livingView.reapplySavedAudioEffects()
            startAudioService()
            return
        }
        DeviceStore.shared().openLocalMicrophone(object : CompletionHandler {
            override fun onSuccess() {
                mainHandler.post {
                    if (sessionScope !== scope || stage != Stage.LIVING || isReleased) return@post
                    if (didCloseOccupiedMicrophone && !(isManualRetry && isReopeningMicrophone)) return@post
                    isReopeningMicrophone = false
                    if (isManualRetry) {
                        didCloseOccupiedMicrophone = false
                        isMuted = false
                        seatStore?.unmuteMicrophone(null)
                        syncHostMicOff()
                    }
                    livingView.reapplySavedAudioEffects()
                    if (isMuted) seatStore?.muteMicrophone()
                    startAudioService()
                }
            }

            override fun onFailure(code: Int, desc: String) {
                LOGGER.error("openLocalMicrophone failed code=$code desc=$desc")
                mainHandler.post {
                    if (sessionScope !== scope || stage != Stage.LIVING || isReleased) return@post
                    isReopeningMicrophone = false
                    if (DeviceStore.shared().deviceState.microphoneLastError.value == DeviceError.OCCUPIED_ERROR) {
                        closeOccupiedMicrophone()
                    }
                }
            }
        })
    }

    private fun startAudioService() {
        if (ownsAudioService) return
        ownsAudioService = true
        LiveForegroundService.start(context)
    }

    private fun stopAudioService() {
        if (!ownsAudioService) return
        ownsAudioService = false
        LiveForegroundService.stop(context)
    }

    private fun syncRoomMetaToAudience() {
        val config = loungeConfig ?: return
        config.metaData = config.metaData + roomSettings.config.metaData + giftRankStore.publishedMetaData()
        lounge.setMetaData(config.metaData)
    }

    private fun subscribeLounge() {
        clearLoungeSubscriptions()
        val listener = object : LoungeListener() {
            override fun loungeError(code: LoungeCode, message: String) {
                mainHandler.post {
                    if (loungeListener !== this || code == LoungeCode.OK) return@post
                    LOGGER.error("lounge error code=$code message=$message")
                    if (code == LoungeCode.ERROR_CREATE_FAILED && !hasConnected && !isEndingLive) {
                        returnToPrepareAfterStartFailure()
                    }
                    LiveToast.show(context, loungeErrorMessage(code, message))
                }
            }

            override fun onLoungeEnded(reason: EndedReason, summary: LoungeSummary?) {
                mainHandler.post {
                    if (loungeListener !== this) return@post
                    enterSummary(summary)
                }
            }

            override fun onKickedOut(reason: KickedOutReason, message: String) {
                mainHandler.post {
                    if (loungeListener !== this) return@post
                    enterSummary()
                }
            }
        }
        loungeListener = listener
        lounge.addListener(listener)
        val scope = newSessionScope()
        scope.launch {
            lounge.state.connectState.collect { connect ->
                if (connect == ConnectState.CONNECTED) onLoungeConnected()
            }
        }
        val microphoneError = DeviceStore.shared().deviceState.microphoneLastError
        var previousError = microphoneError.value
        scope.launch {
            microphoneError.collect { error ->
                if (error != previousError && error == DeviceError.OCCUPIED_ERROR) closeOccupiedMicrophone()
                previousError = error
            }
        }
    }

    private fun closeOccupiedMicrophone() {
        if (!isCreating || stage != Stage.LIVING || isReleased || (didCloseOccupiedMicrophone && !isReopeningMicrophone)) return
        didCloseOccupiedMicrophone = true
        isReopeningMicrophone = false
        isMuted = true
        DeviceStore.shared().closeLocalMicrophone()
        seatStore?.muteMicrophone()
        syncHostMicOff()
        stopAudioService()
    }

    private fun onLoungeConnected() {
        val seatStore = seatStore ?: return
        hasConnected = true
        if (hasConfiguredSeatMode || stage != Stage.LIVING) return
        hasConfiguredSeatMode = true
        applyHifiAudioConfig()
        livingView.reapplySavedAudioEffects()
        coGuest.activate()
        activateInteractions(selfUserID)
        seatStore.setSeatMode(SeatMode.APPLY, object : CompletionHandler {
            override fun onSuccess() = Unit

            override fun onFailure(code: Int, desc: String) {
                LOGGER.error("setSeatMode failed code=$code desc=$desc")
                mainHandler.post { ErrorLocalized.onError(code) }
            }
        })
    }

    private fun loungeErrorMessage(code: LoungeCode, message: String): String {
        val resourceID = when (code) {
            LoungeCode.ERROR_CREATE_FAILED, LoungeCode.ERROR_UPDATE_FAILED -> {
                val isContentRejected = Regex("""^\s*error_code:\s*100026(?:\s*[,|]|\s*$)""").containsMatchIn(message)
                when {
                    isContentRejected -> R.string.livekit_voicelounge_error_content_rejected
                    code == LoungeCode.ERROR_CREATE_FAILED -> R.string.livekit_voicelounge_error_start_failed
                    else -> R.string.livekit_voicelounge_error_update_failed
                }
            }

            else -> R.string.livekit_voicelounge_error_operation_failed
        }
        return context.getString(resourceID)
    }

    private fun clearLoungeSubscriptions() {
        cancelSessionScope()
        loungeListener?.let { lounge.removeListener(it) }
        loungeListener = null
    }

    private fun returnToPrepareAfterStartFailure() {
        // The SDK already stops the failed attempt; keep the shared pusher available for a retry.
        clearLoungeSubscriptions()
        stopAudioService()
        coGuest.deactivate()
        deactivateInteractions()
        seatUIStore.deactivate()
        seatStore = null
        loungeConfig = null
        hasConnected = false
        hasConfiguredSeatMode = false
        liveClock.stop()
        stage = Stage.PREPARE
        updateScreenAwake()
        applyStageVisibility()
    }

    private fun releasePushSession() {
        clearLoungeSubscriptions()
        coGuest.deactivate()
        deactivateInteractions()
        resetAudioEffects()
        DeviceStore.shared().closeLocalMicrophone()
        stopAudioService()
        hasConnected = false
        hasConfiguredSeatMode = false
        loungeConfig = null
        seatStore = null
        seatUIStore.deactivate()
    }

    private fun resetAudioEffects() {
        AudioEffectStore.shared().reset()
        livingView.setCaptureVolume(DEFAULT_CAPTURE_VOLUME)
    }

    private fun bindLivingActions() {
        livingActions.isMuted = { isMuted }
        livingActions.toggleMute = { handleLivingToggleMute() }
        livingActions.changeLayout = { layout ->
            if (layout == VoiceLoungeSeatLayout.DUO) {
                livingView.dismissOverlays()
                confirmSwitchToDuo(layout)
            } else {
                applyLivingLayout(layout)
            }
        }
        livingActions.changeTopic = { topic -> commitTopic(topic) }
        livingActions.confirm = { title, message, confirmTitle, action ->
            alertView.show(title, message, confirmTitle, roomSettings.skin, onConfirm = action)
        }
    }

    private fun handleLivingToggleMute() {
        if (stage != Stage.LIVING || isReleased || isEndingLive || isReopeningMicrophone) return
        if (didCloseOccupiedMicrophone) {
            isReopeningMicrophone = true
            openHostMicrophone()
            return
        }
        isMuted = !isMuted
        seatStore?.let { if (isMuted) it.muteMicrophone() else it.unmuteMicrophone(null) }
        syncHostMicOff()
    }

    private fun applyLivingLayout(layout: VoiceLoungeSeatLayout) {
        kickGuestsOutsideLayout(layout)
        roomSettings.config = roomSettings.config.copy(seatLayout = layout)
        syncRoomMetaToAudience()
    }

    private fun kickGuestsOutsideLayout(layout: VoiceLoungeSeatLayout) {
        val store = seatStore ?: return
        val capacity = VoiceLoungeSeatTemplate.seats(layout, "", "").size
        val selfID = selfUserID
        store.liveSeatState.seatList.value.filter { it.index >= capacity }.map { it.userInfo.userID }
            .filter { it.isNotEmpty() && it != selfID }.forEach { store.kickUserOutOfSeat(it, null) }
    }

    private fun confirmSwitchToDuo(layout: VoiceLoungeSeatLayout) {
        alertView.show(
            context.getString(R.string.livekit_voicelounge_layout_duo_confirm_title),
            context.getString(R.string.livekit_voicelounge_layout_duo_confirm_message),
            context.getString(R.string.livekit_voicelounge_layout_duo_confirm_ok),
            roomSettings.skin,
        ) { kickAllGuestsThenApply(layout) }
    }

    private fun kickAllGuestsThenApply(layout: VoiceLoungeSeatLayout) {
        seatStore?.let { store ->
            val selfID = selfUserID
            store.liveSeatState.seatList.value.map { it.userInfo.userID }.filter { it.isNotEmpty() && it != selfID }
                .forEach { store.kickUserOutOfSeat(it, null) }
        }
        applyLivingLayout(layout)
    }

    private fun commitTopic(topic: String) {
        val trimmed = topic.trim()
        if (trimmed == roomSettings.topic) return
        roomSettings.config = roomSettings.config.copy(topic = trimmed)
        syncRoomMetaToAudience()
        loungeConfig?.let { config ->
            config.notice = trimmed
            lounge.updateLoungeInfo(config, listOf(LoungeInfo.ModifyFlag.NOTICE))
        }
        val text = if (trimmed.isEmpty()) {
            context.getString(R.string.livekit_voicelounge_topic_cleared)
        } else {
            context.getString(R.string.livekit_voicelounge_topic_changed, trimmed)
        }
        BarrageStore.create(liveID).sendTextMessage(text, null, object : CompletionHandler {
            override fun onSuccess() = Unit

            override fun onFailure(code: Int, desc: String) {
                LOGGER.error("send topic barrage failed liveID=$liveID code=$code message=$desc")
            }
        })
    }

    private fun bindJoinSession() {
        livingView.onClose = { leaveRoom() }
        coGuest.onMicOpenRequested = handler@{
            if (!coGuest.isOnSeat) return@handler
            val selfID = selfUserID
            val seatList = seatStore?.liveSeatState?.seatList?.value.orEmpty()
            val info = seatList.firstOrNull { it.userInfo.userID == selfID }?.userInfo
            if (info?.allowOpenMicrophone == false) return@handler
            val isDeviceOn = DeviceStore.shared().deviceState.microphoneStatus.value == DeviceStatus.ON
            if (info?.microphoneStatus == DeviceStatus.ON && isDeviceOn) return@handler
            LOGGER.info("mic open requested, unmute self microphone")
            seatUIStore.openSelfMicrophone()
        }
    }

    private fun joinLiving() {
        isLiving = true
        updateScreenAwake()
        liveClock.start()
        roomSettings.config = VoiceLoungeConfig(
            roomName = context.getString(R.string.livekit_voicelounge_room_loading_name),
        )
        syncHostInfo()
        startPlay()
        subscribeRoom()
    }

    private fun leaveRoom() {
        if (!isLiving) return
        isLiving = false
        updateScreenAwake()
        liveClock.stop()
        releasePlaySession()
        onClose?.invoke()
    }

    private fun startPlay() {
        sessionToken += 1
        isPlaying = true
        lounge.join(liveID)
        seatStore = LiveSeatStore.create(liveID)
        seatUIStore.activate()
    }

    private fun onAudienceJoined() {
        if (!isLiving || hasJoinedLive) return
        hasJoinedLive = true
        val info = lounge.state.currentLounge.value
        applyHifiAudioConfig()
        activateInteractions(info.ownerInfo.userID.ifEmpty { latestLoungeInfo.ownerInfo.userID })
        coGuest.activate()
        seatUIStore.activateAudienceList()
        applyLoungeInfo(info)
        applyStageVisibility()
    }

    private fun subscribeRoom() {
        val scope = newSessionScope()
        scope.launch {
            lounge.state.currentLounge.collect { info ->
                if (info.liveID.isNotEmpty() && info.liveID == liveID) applyLoungeInfo(info)
            }
        }
        if (!isCreating) {
            scope.launch {
                lounge.state.connectState.collect { connect ->
                    if (connect == ConnectState.CONNECTED) onAudienceJoined()
                }
            }
        }

        val seatEvents = object : LiveSeatListener() {
            override fun onLocalMicrophoneClosedByAdmin() {
                mainHandler.post {
                    if (!coGuest.isOnSeat) return@post
                    val selfID = selfUserID
                    val seatList = seatStore?.liveSeatState?.seatList?.value.orEmpty()
                    val info = seatList.firstOrNull { it.userInfo.userID == selfID }?.userInfo
                    if (info?.microphoneStatus == DeviceStatus.ON) return@post
                    LOGGER.warn("mic closed by admin, mute local microphone")
                    seatStore?.muteMicrophone()
                }
            }

            override fun onLocalMicrophoneOpenedByAdmin(policy: DeviceControlPolicy) {
                mainHandler.post {
                    if (!coGuest.isOnSeat) return@post
                    LOGGER.warn("mic opened by admin, unmute self microphone")
                    seatUIStore.openSelfMicrophone()
                }
            }
        }
        seatListener = seatEvents
        seatStore?.addLiveSeatEventListener(seatEvents)

        val loungeEvents = object : LoungeListener() {
            override fun loungeError(code: LoungeCode, message: String) {
                mainHandler.post {
                    if (loungeListener !== this || code == LoungeCode.OK) return@post
                    LOGGER.error("audience lounge error liveID=$liveID code=$code message=$message")
                    if (code == LoungeCode.ERROR_JOIN_FAILED && !hasJoinedLive) showAudienceEnd(null)
                }
            }

            override fun onLoungeEnded(reason: EndedReason, summary: LoungeSummary?) {
                mainHandler.post {
                    if (loungeListener !== this) return@post
                    if (isCreating) leaveRoom() else showAudienceEnd(null)
                }
            }

            override fun onKickedOut(reason: KickedOutReason, message: String) {
                mainHandler.post {
                    if (loungeListener !== this) return@post
                    val resID = when (reason) {
                        KickedOutReason.BY_ADMIN -> R.string.livekit_player_interruption_removed
                        KickedOutReason.BY_LOGGED_ON_OTHER_DEVICE -> R.string.livekit_player_interruption_other_device
                        KickedOutReason.BY_SERVER -> R.string.livekit_player_interruption_server
                        KickedOutReason.FOR_NETWORK_DISCONNECTED -> R.string.livekit_player_interruption_network
                        KickedOutReason.FOR_LOUNGE_CHANNEL_EXPIRED -> R.string.livekit_player_interruption_expired
                    }
                    val text = context.getString(resID)
                    showAudienceEnd(text)
                }
            }
        }
        loungeListener?.let { lounge.removeListener(it) }
        loungeListener = loungeEvents
        lounge.addListener(loungeEvents)
    }

    private fun applyLoungeInfo(info: LoungeInfo) {
        val ownerID = info.ownerInfo.userID
        if (ownerID.isNotEmpty()) {
            if (ownerID != latestLoungeInfo.ownerInfo.userID) {
                livingView.updateHostUserID(ownerID)
            }
            val name = info.metaData[VoiceLoungeConfig.hostNameMetaKey].orEmpty()
            latestLoungeInfo = if (name.isEmpty()) info else info.copy(ownerInfo = info.ownerInfo.copy(userName = name))
        }
        syncHostInfo()

        var config = roomSettings.config.copy(roomName = info.liveName.ifEmpty { liveID })
        if (VoiceLoungeConfig.hasMeta(info.metaData)) config = config.applyingMeta(info.metaData)
        if (!VoiceLoungeConfig.hasTopicMeta(info.metaData) && info.notice.isNotEmpty()) {
            config = config.copy(topic = info.notice)
        }
        roomSettings.config = config
    }

    private fun showAudienceEnd(reason: String?) {
        if (isCreating || !isLiving) return
        isLiving = false
        coGuest.deactivate(roomEnded = true)
        updateScreenAwake()
        liveClock.stop()
        livingView.dismissOverlays()
        alertView.dismiss()
        livingView.deactivateInteractions()
        applyStageVisibility()
        audienceEndView.show(endPageLoungeInfo(), reason?.ifEmpty { null })
        audienceEndView.bringToFront()
    }

    private fun endPageLoungeInfo(): LoungeInfo {
        if (latestLoungeInfo.ownerInfo.userID.isNotEmpty()) return latestLoungeInfo
        val cached = LiveListStore.shared().liveState.liveList.value.firstOrNull { it.liveID == liveID }
        return LoungeInfo(liveID = liveID).apply { cached?.let { ownerInfo = it.liveOwner } }
    }

    private fun switchToNextLive() {
        if (isFetchingNextLive || !isAttachedToWindow || onSwitchLive == null) return
        isFetchingNextLive = true
        val selfID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        fetchNextLive("", emptySet(), sessionToken, selfID)
    }

    private fun fetchNextLive(cursor: String, visitedCursors: Set<String>, token: Int, selfID: String) {
        val visited = visitedCursors + cursor
        LiveListStore.shared().fetchLiveList(cursor, FETCH_LIST_COUNT, object : CompletionHandler {
            override fun onSuccess() {
                mainHandler.post {
                    val onSwitchLive = onSwitchLive
                    if (!isAttachedToWindow || sessionToken != token || onSwitchLive == null) {
                        isFetchingNextLive = false
                        return@post
                    }
                    val state = LiveListStore.shared().liveState
                    val next = state.liveList.value.firstOrNull {
                        it.liveID.isNotEmpty() && it.liveID != liveID && (selfID.isEmpty() || it.liveOwner.userID != selfID)
                    }
                    val nextCursor = state.liveListCursor.value
                    when {
                        next != null -> {
                            isFetchingNextLive = false
                            onSwitchLive(next)
                        }

                        nextCursor.isEmpty() -> {
                            isFetchingNextLive = false
                            LiveToast.show(context, context.getString(R.string.livekit_voicelounge_no_more_live))
                        }

                        nextCursor in visited -> {
                            isFetchingNextLive = false
                            LOGGER.error("fetchLiveList returned a repeated cursor")
                            LiveToast.show(
                                context, context.getString(R.string.livekit_voicelounge_error_operation_failed)
                            )
                        }

                        else -> fetchNextLive(nextCursor, visited, token, selfID)
                    }
                }
            }

            override fun onFailure(code: Int, desc: String) {
                LOGGER.error("fetchLiveList failed code=$code message=$desc")
                mainHandler.post {
                    isFetchingNextLive = false
                    if (isAttachedToWindow && sessionToken == token && onSwitchLive != null) ErrorLocalized.onError(
                        code
                    )
                }
            }
        })
    }

    private fun releasePlaySession() {
        sessionToken += 1
        coGuest.deactivate()
        deactivateInteractions()
        resetAudioEffects()
        cancelSessionScope()
        seatListener?.let { seatStore?.removeLiveSeatEventListener(it) }
        seatListener = null
        loungeListener?.let { lounge.removeListener(it) }
        loungeListener = null
        isPlaying = false
        if (hasJoinedLive) {
            lounge.leave()
            hasJoinedLive = false
        }
        livingView.setHifiEnabled(false)
        seatStore = null
        seatUIStore.deactivate()
    }

    private fun applyHifiAudioConfig() {
        // AIVC 新模型不再需要这些参数下发（见「使用最新的AIVC模型」）；主干的 HiFi 标识同步不点亮。
        // val cloud = TRTCCloud.sharedInstance(context) ?: return
        // cloud.callExperimentalAPI(HIFI_AUDIO_QUALITY_JSON)
        // cloud.callExperimentalAPI(HIFI_PRIVATE_CONFIG_JSON)
        // livingView.setHifiEnabled(true)
        // // AI 降噪：开启 + 切到最新降噪版本 + 降噪风格（LiteAV 12.2.0.2589 定制包支持）。
        // cloud.callExperimentalAPI(AI_DENOISE_ENABLE_JSON)
        // cloud.callExperimentalAPI(AI_DENOISE_VERSION_JSON)
        // cloud.callExperimentalAPI(AI_DENOISE_STYLE_JSON)
    }

    private companion object {
        val LOGGER = LiveKitLog.getComponentLogger("VoiceLoungeView")
        const val FETCH_LIST_COUNT = 20
        const val DEFAULT_CAPTURE_VOLUME = 100
        const val HIFI_AUDIO_QUALITY_JSON = "{\"api\":\"setAudioQualityEx\",\"params\":{\"audioScene\":18}}"
        const val HIFI_PRIVATE_CONFIG_JSON =
            "{\"api\":\"setPrivateConfig\",\"params\":{\"configs\":[" + "{\"key\":\"Liteav.Audio.common.agc.version\",\"default\":\"0\",\"value\":\"6\"}," + "{\"key\":\"Liteav.Audio.common.ai.ec.model.type\",\"default\":\"0\",\"value\":\"6\"}" + "]}}"
        const val AI_DENOISE_ENABLE_JSON = "{\"api\":\"enableAIDenoise\",\"params\":{\"enable\":true}}"
        const val AI_DENOISE_VERSION_JSON =
            "{\"api\":\"setPrivateConfig\",\"params\":{\"configs\":[" + "{\"key\":\"Liteav.Audio.common.ans.version\",\"default\":\"0\",\"value\":\"4\"}]}}"
        const val AI_DENOISE_STYLE_JSON = "{\"api\":\"setAudioAINSStyle\",\"params\":{\"style\":4}}"
    }
}
