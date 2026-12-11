package com.trtc.uikit.livekit.player

import com.trtc.uikit.livekit.common.LiveScreenAwake
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.COMPONENT_LIVE_STREAM
import com.trtc.uikit.livekit.common.LIVE_INTEGRATION_SUCCESSFUL
import com.trtc.uikit.livekit.common.log.LiveKitLog
import com.trtc.uikit.livekit.common.reportAtomicMetrics
import com.trtc.uikit.livekit.common.setComponent
import com.trtc.uikit.livekit.common.setDebounceClickListener
import com.trtc.uikit.livekit.common.beauty.AdvancedBeautySession
import com.trtc.uikit.livekit.common.beauty.BeautyPreferences
import com.trtc.uikit.livekit.common.theme.popover.AtomicPopover
import com.trtc.uikit.livekit.player.living.PortraitLivingView
import com.trtc.uikit.livekit.player.floating.FloatingPlayerManager
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.common.theme.ScreenUtil.dp
import com.trtc.uikit.livekit.player.living.LandscapeLivingView
import com.trtc.uikit.livekit.common.PlayerOrientation
import com.trtc.uikit.livekit.common.LandscapeManager
import com.trtc.uikit.livekit.player.living.coguest.CoGuestStatus
import com.trtc.uikit.livekit.player.preview.PreviewView
import com.trtc.uikit.livekit.player.summary.SummaryView
import com.trtc.uikit.livekit.player.video.PlayerVideoView
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.live.CoGuestStore
import io.trtc.tuikit.atomicxcore.api.live.LiveSeatStore
import io.trtc.tuikit.atomicxcore.api.live.LiveInfo
import io.trtc.tuikit.atomicxcore.api.live.LiveInfoCompletionHandler
import io.trtc.tuikit.atomicxcore.api.live.AtomicPlayer
import io.trtc.tuikit.atomicxcore.api.live.PlayerListener
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal class PlayerViewImpl(
    private val host: PlayerView,
    private val liveID: String,
) {
    private val logger = LiveKitLog.Companion.getComponentLogger("PlayerViewImpl")
    private val context: Context = host.context
    private val videoView: PlayerVideoView
    private val overlayView: PortraitLivingView
    private val summaryView: SummaryView
    private val previewView: PreviewView
    private val closeButton: ImageButton
    private var isPlaying = false
    private var isJoinedChannel = false
    private var isPlayerHandedOver = false
    private var liveInfo: LiveInfo? = null
    private var joinLiveEntranceEnabled = true
    private var isEntranceInitiatedJoin = false

    private data class BackgroundCamera(val liveID: String, val isFront: Boolean)

    private var backgroundCamera: BackgroundCamera? = null
    private var cameraRestoreID: UUID? = null
    private var backgroundMicrophone: String? = null
    private var microphoneRestoreID: UUID? = null
    private var lifecycleOwner: LifecycleOwner? = null
    private val screenAwake = LiveScreenAwake(host)
    private var screenActive = true
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isLandscapeAvailable = false
    private val orientationToggle = ImageView(context).apply {
        setImageResource(R.drawable.livekit_landscape_switch)
        scaleType = ImageView.ScaleType.FIT_CENTER
        visibility = View.GONE
    }
    private val landscapeOverlay = LandscapeLivingView(context)
    private val playerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statisticsJob: Job? = null
    private var orientation: PlayerOrientation = PlayerOrientation.PORTRAIT
    private val player: AtomicPlayer = FloatingPlayerManager.getAtomicPlayer(liveID) { playing, joined ->
        isPlaying = playing
        isJoinedChannel = joined
    } ?: AtomicPlayer()
    private val captureLifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_STOP -> {
                screenActive = false
                updateKeepScreenOn()
                suspendCapture()
            }

            Lifecycle.Event.ON_RESUME -> {
                screenActive = true
                updateKeepScreenOn()
                startCoGuestAudioServiceIfNeeded()
                restoreCaptureIfNeeded()
                restoreMicrophoneIfNeeded()
            }

            else -> Unit
        }
    }

    private val _status: MutableStateFlow<PlayerStatus> = MutableStateFlow(
        when {
            isJoinedChannel -> PlayerStatus.IN_ROOM
            isPlaying -> PlayerStatus.PLAYING
            else -> PlayerStatus.IDLE
        }
    )
    val status: StateFlow<PlayerStatus> = _status.asStateFlow()
    private val _isLandscape = MutableStateFlow(false)
    val isLandscape: StateFlow<Boolean> = _isLandscape.asStateFlow()

    init {
        LayoutInflater.from(context).inflate(R.layout.livekit_player_item, host, true)
        videoView = host.findViewById(R.id.video_view)
        overlayView = host.findViewById(R.id.player_overlay_view)
        summaryView = host.findViewById(R.id.player_summary_view)
        previewView = host.findViewById(R.id.player_preview_view)
        closeButton = host.findViewById(R.id.iv_close_live)

        videoView.setLiveInfo(LiveInfo(liveID))
        closeButton.setDebounceClickListener {
            handleCloseClick()
        }
        previewView.onTapEnter = {
            handleJoinLiveEntranceTap()
        }
        overlayView.onCoGuestUiStateChanged = ::handleCoGuestUiState
        overlayView.onFloatingWindowRequested = ::handleFloatingWindowRequested
        overlayView.player = player
        overlayView.videoSeatRegions = {
            val status = currentStatus()
            if (isJoinedChannel && (status == PlayerStatus.IN_ROOM || status == PlayerStatus.CO_GUEST)) {
                videoView.visibleSeatRegions(overlayView)
            } else {
                emptyList()
            }
        }
        videoView.onGeometryChanged = {
            videoView.refreshConnectionPresentation()
            overlayView.setCoHostConnected(videoView.isCoHostConnected)
            overlayView.refreshVideoGeometry()
        }
        bindLandscape()
        applyStatusPresentation()
    }

    private fun bindLandscape() {
        val toggleSize = 28.dp()
        host.addView(
            landscapeOverlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        host.addView(
            orientationToggle,
            FrameLayout.LayoutParams(toggleSize, toggleSize, Gravity.CENTER_VERTICAL or Gravity.END).apply {
                rightMargin = ScreenUtil.dip2px(20f)
                topMargin = ScreenUtil.dip2px(70f)
            },
        )
        landscapeOverlay.visibility = View.GONE
        landscapeOverlay.player = player
        orientationToggle.setDebounceClickListener { applyOrientation(PlayerOrientation.LANDSCAPE) }
        landscapeOverlay.onExitLandscape = { applyOrientation(PlayerOrientation.PORTRAIT) }
    }

    private fun applyOrientation(next: PlayerOrientation) {
        if (next == PlayerOrientation.LANDSCAPE && !isLandscapeAvailable) return
        if (orientation == next) return
        orientation = next
        // liveInfo must already be initialized before the landscape view owns the screen.
        if (next == PlayerOrientation.LANDSCAPE) liveInfo?.let(landscapeOverlay::bindHostInfo)
        LandscapeManager.apply(host.context, next)
        val landscape = next == PlayerOrientation.LANDSCAPE
        _isLandscape.value = landscape
        landscapeOverlay.visibility = if (landscape) View.VISIBLE else View.GONE
        orientationToggle.visibility = if (isLandscapeAvailable && !landscape) View.VISIBLE else View.GONE
        overlayView.setLandscapeMode(landscape)
        if (landscape) landscapeOverlay.showControls() else landscapeOverlay.closePanel()
        applyStatusPresentation()
    }

    private fun startStatisticsObservation() {
        statisticsJob?.cancel()
        statisticsJob = playerScope.launch {
            logger.info("开始监听分辨率：")
            player.state.statistics.collect { statistics ->
                logger.info("分辨率发生变化：width:${statistics.videoWidth}, height:${statistics.videoHeight}")
                handleStatistics(statistics.videoWidth, statistics.videoHeight)
            }
        }
    }

    private fun update(videoWidth: Int, videoHeight: Int): Boolean {
        val value = videoWidth > 0 && videoHeight > 0 && videoWidth > videoHeight
        if (value == isLandscapeAvailable) return false
        isLandscapeAvailable = value
        return true
    }

    private fun reset() {
        isLandscapeAvailable = false
    }

    private fun handleStatistics(videoWidth: Int, videoHeight: Int) {
        if (!update(videoWidth, videoHeight)) return
        logger.info("handleStatistics:")
        val available = isLandscapeAvailable
        orientationToggle.visibility =
            if (available && orientation == PlayerOrientation.PORTRAIT) View.VISIBLE else View.GONE
        if (!available && orientation == PlayerOrientation.LANDSCAPE) {
            applyOrientation(PlayerOrientation.PORTRAIT)
        }
    }

    private fun resetOrientation() {
        reset()
        applyOrientation(PlayerOrientation.PORTRAIT)
        orientationToggle.visibility = View.GONE
    }

    fun setLiveInfo(liveInfo: LiveInfo) {
        if (this.liveInfo?.liveID != liveInfo.liveID) {
            backgroundCamera = null
            cameraRestoreID = null
            clearBackgroundMicrophone()
            resetOrientation()
        }
        this.liveInfo = liveInfo
        videoView.setLiveInfo(liveInfo)
        previewView.bind(liveInfo)
        overlayView.bind(liveInfo)
        landscapeOverlay.bindHostInfo(liveInfo)
        overlayView.setJoinedChannel(isJoinedChannel)
    }

    fun setJoinLiveEntranceEnabled(enabled: Boolean) {
        if (joinLiveEntranceEnabled == enabled) return
        joinLiveEntranceEnabled = enabled
        applyStatusPresentation()
    }

    fun startPlay() {
        if (isPlayerHandedOver) return
        val currentLiveInfo = liveInfo ?: run {
            logger.error("startPlay failed, liveInfo is null")
            return
        }

        val liveID = currentLiveInfo.liveID
        if (TextUtils.isEmpty(liveID)) {
            logger.error("startPlay failed, roomId is empty")
            return
        }

        clearEndedState()

        if (isPlaying) {
            logger.info("startPlay skipped, already playing, roomId:$liveID")
            return
        }

        logger.info("startPlay, roomId:$liveID")
        player.setView(videoView.coreView)
        player.startPlay("livekit://liveid=${liveID}")

        isPlaying = true
        if (!isJoinedChannel && currentStatus() == PlayerStatus.IDLE) {
            updateStatus(PlayerStatus.PLAYING)
        }
    }

    fun stopPlay() {
        if (isPlayerHandedOver) return
        val currentLiveInfo = liveInfo ?: run {
            logger.error("stopPlay failed, liveInfo is null")
            return
        }

        val liveID = currentLiveInfo.liveID
        if (TextUtils.isEmpty(liveID)) {
            logger.error("stopPlay failed, roomId is empty")
            return
        }

        logger.info("stopPlay, roomId:$liveID, isPlaying:$isPlaying")
        if (isPlaying) {
            player.stopPlay()
            resetOrientation()
            isPlaying = false
            if (currentStatus() == PlayerStatus.PLAYING) {
                updateStatus(PlayerStatus.IDLE)
            }
        }
    }

    fun joinChannel(callback: LiveInfoCompletionHandler?) {
        if (isPlayerHandedOver) return
        val currentLiveInfo = liveInfo ?: run {
            logger.error("joinChannel failed, liveInfo is null")
            return
        }
        if (isJoinedChannel) {
            callback?.onSuccess(currentLiveInfo)
            return
        }
        val joiningLiveID = currentLiveInfo.liveID
        reportAtomicMetrics(LIVE_INTEGRATION_SUCCESSFUL)
        setComponent(COMPONENT_LIVE_STREAM)
        player.joinChannel(joiningLiveID, object : CompletionHandler {
            override fun onSuccess() {
                if (isPlayerHandedOver) return
                if (liveInfo?.liveID != joiningLiveID) {
                    logger.info("joinChannel succeeded for outdated room, leaving, roomId:$joiningLiveID")
                    player.leaveChannel()
                    return
                }
                CoGuestStore.create(joiningLiveID).disconnect(null)
                val entranceInitiated = isEntranceInitiatedJoin
                isEntranceInitiatedJoin = false
                setLiveInfo(currentLiveInfo)
                setJoinedChannel(true)
                updateStatus(PlayerStatus.IN_ROOM)
                if (entranceInitiated) {
                    host.onJoinLiveClicked()
                }
                callback?.onSuccess(currentLiveInfo)
            }

            override fun onFailure(code: Int, desc: String) {
                if (isPlayerHandedOver) return
                logger.error("joinChannel failed, code:$code, desc:$desc")
                if (liveInfo?.liveID != joiningLiveID) return
                isEntranceInitiatedJoin = false
                showSummaryView()
                callback?.onFailure(code, desc)
            }
        })
    }

    fun leaveChannel() {
        performLeave()
    }

    fun setVolume(volume: Int) {
        if (isPlayerHandedOver) return
        player.setVolume(volume)
    }

    fun onAttached() {
        if (isPlayerHandedOver) return
        screenActive = true
        AdvancedBeautySession.acquire(host)
        player.addListener(playerListener)
        startStatisticsObservation()
        if (isPlaying || isJoinedChannel) player.setView(videoView.coreView)
        host.findViewTreeLifecycleOwner()?.let { owner ->
            lifecycleOwner = owner
            screenActive = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            owner.lifecycle.addObserver(captureLifecycleObserver)
            overlayView.startCoGuestAudioServiceIfNeeded()
            restoreCaptureIfNeeded()
            restoreMicrophoneIfNeeded()
        }
        updateKeepScreenOn()
    }

    fun onDetached() {
        screenActive = false
        updateKeepScreenOn()
        AdvancedBeautySession.release(host)
        lifecycleOwner?.lifecycle?.removeObserver(captureLifecycleObserver)
        lifecycleOwner = null
        backgroundCamera = null
        cameraRestoreID = null
        clearBackgroundMicrophone()
        player.removeListener(playerListener)
        statisticsJob?.cancel()
        statisticsJob = null
        if (!isPlayerHandedOver) {
            overlayView.deactivateCoGuest()
            overlayView.deactivateRoomFeatures()
        }
    }

    private fun handleJoinLiveEntranceTap() {
        if (isJoinedChannel) return
        previewView.setJoinEnabled(false)
        isEntranceInitiatedJoin = true
        joinChannel(null)
    }

    private fun startCoGuestAudioServiceIfNeeded() = overlayView.startCoGuestAudioServiceIfNeeded()

    private fun isCurrentGuest(roomID: String): Boolean {
        val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        return userID.isNotEmpty() && CoGuestStore.create(
            roomID
        ).coGuestState.connected.value.any { it.userID == userID }
    }

    private fun suspendCapture() {
        val roomID = liveInfo?.liveID ?: return
        if (!host.isAttachedToWindow || !isJoinedChannel || currentStatus() != PlayerStatus.CO_GUEST) return
        val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        val seat = CoGuestStore.create(roomID).coGuestState.connected.value.find { it.userID == userID }
        val onSeat = seat != null
        val state = DeviceStore.shared().deviceState
        if (onSeat && backgroundCamera == null && state.cameraStatus.value == DeviceStatus.ON) {
            backgroundCamera = BackgroundCamera(roomID, state.isFrontCamera.value)
        }
        cameraRestoreID = null
        val wasOpening = overlayView.invalidateCoGuestCameraRequests(backgroundCamera != null)
        if ((onSeat && backgroundCamera != null) || wasOpening) {
            DeviceStore.shared().closeLocalCamera()
        }
        microphoneRestoreID = null
        if (seat?.microphoneStatus == DeviceStatus.ON) {
            if (backgroundMicrophone == null) backgroundMicrophone = roomID
            LiveSeatStore.create(roomID).muteMicrophone()
        }
    }

    private fun restoreCaptureIfNeeded() {
        val camera = backgroundCamera ?: return
        val owner = lifecycleOwner ?: return
        if (!host.isAttachedToWindow || cameraRestoreID != null || !isJoinedChannel || currentStatus() != PlayerStatus.CO_GUEST || liveInfo?.liveID != camera.liveID || !owner.lifecycle.currentState.isAtLeast(
                Lifecycle.State.RESUMED
            ) || !isCurrentGuest(camera.liveID)
        ) return
        val operationID = UUID.randomUUID()
        cameraRestoreID = operationID
        BeautyPreferences.restore(context)
        DeviceStore.shared().openLocalCamera(camera.isFront, object : CompletionHandler {
            override fun onSuccess() {
                mainHandler.post { completeCameraRestore(camera, operationID, true) }
            }

            override fun onFailure(code: Int, desc: String) {
                mainHandler.post { completeCameraRestore(camera, operationID, false) }
            }
        })
    }

    private fun completeCameraRestore(camera: BackgroundCamera, operationID: UUID, succeeded: Boolean) {
        if (cameraRestoreID != operationID) {
            if (lifecycleOwner?.lifecycle?.currentState?.isAtLeast(
                    Lifecycle.State.RESUMED
                ) != true || (liveInfo?.liveID == camera.liveID && (!isJoinedChannel || currentStatus() != PlayerStatus.CO_GUEST))
            ) {
                DeviceStore.shared().closeLocalCamera()
            }
            return
        }
        cameraRestoreID = null
        if (!succeeded || backgroundCamera != camera || !host.isAttachedToWindow || !isJoinedChannel || currentStatus() != PlayerStatus.CO_GUEST || liveInfo?.liveID != camera.liveID || lifecycleOwner?.lifecycle?.currentState?.isAtLeast(
                Lifecycle.State.RESUMED
            ) != true || !isCurrentGuest(camera.liveID)
        ) {
            backgroundCamera = null
            DeviceStore.shared().closeLocalCamera()
            return
        }
        backgroundCamera = null
    }

    private fun clearBackgroundMicrophone() {
        backgroundMicrophone = null
        microphoneRestoreID = null
    }

    private fun restoreMicrophoneIfNeeded() {
        val roomID = backgroundMicrophone ?: return
        val owner = lifecycleOwner ?: return
        if (!host.isAttachedToWindow || microphoneRestoreID != null || !isJoinedChannel || currentStatus() != PlayerStatus.CO_GUEST || liveInfo?.liveID != roomID || !owner.lifecycle.currentState.isAtLeast(
                Lifecycle.State.RESUMED
            )
        ) return
        val userID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        val seat = CoGuestStore.create(roomID).coGuestState.connected.value.find { it.userID == userID } ?: return
        if (!seat.allowOpenMicrophone) {
            clearBackgroundMicrophone()
            return
        }
        val operationID = UUID.randomUUID()
        microphoneRestoreID = operationID
        LiveSeatStore.create(roomID).unmuteMicrophone(object : CompletionHandler {
            override fun onSuccess() {
                mainHandler.post {
                    if (microphoneRestoreID != operationID) {
                        if (backgroundMicrophone == roomID && lifecycleOwner?.lifecycle?.currentState?.isAtLeast(
                                Lifecycle.State.RESUMED
                            ) != true
                        ) {
                            LiveSeatStore.create(roomID).muteMicrophone()
                        }
                        return@post
                    }
                    microphoneRestoreID = null
                    if (backgroundMicrophone != roomID || !host.isAttachedToWindow || !isJoinedChannel || currentStatus() != PlayerStatus.CO_GUEST || liveInfo?.liveID != roomID || lifecycleOwner?.lifecycle?.currentState?.isAtLeast(
                            Lifecycle.State.RESUMED
                        ) != true || !isCurrentGuest(roomID)
                    ) {
                        clearBackgroundMicrophone()
                        if (isCurrentGuest(roomID)) LiveSeatStore.create(roomID).muteMicrophone()
                        return@post
                    }
                    backgroundMicrophone = null
                }
            }

            override fun onFailure(code: Int, desc: String) {
                mainHandler.post { if (microphoneRestoreID == operationID) clearBackgroundMicrophone() }
            }
        })
    }

    private fun handleCoGuestUiState(uiState: CoGuestStatus) {
        if (isPlayerHandedOver) return
        if (liveInfo == null) return
        if (!isJoinedChannel) return
        when (uiState) {
            CoGuestStatus.REQUESTING, CoGuestStatus.COGUESTING -> {
                updateStatus(PlayerStatus.CO_GUEST)
                if (uiState == CoGuestStatus.COGUESTING) restoreMicrophoneIfNeeded()
            }

            CoGuestStatus.IDLE -> {
                backgroundCamera = null
                cameraRestoreID = null
                clearBackgroundMicrophone()
                if (currentStatus() == PlayerStatus.CO_GUEST) {
                    updateStatus(PlayerStatus.IN_ROOM)
                }
            }
        }
    }

    private fun setJoinedChannel(isJoinedChannel: Boolean) {
        if (this.isJoinedChannel == isJoinedChannel) return
        this.isJoinedChannel = isJoinedChannel
        overlayView.setJoinedChannel(isJoinedChannel)
    }

    private fun performLeave() {
        if (isPlayerHandedOver) return
        backgroundCamera = null
        cameraRestoreID = null
        clearBackgroundMicrophone()
        if (!isJoinedChannel) return
        logger.info("leaveChannel, roomId:${liveInfo?.liveID}")
        overlayView.deactivateCoGuest()
        overlayView.deactivateRoomFeatures()
        player.leaveChannel()
        setJoinedChannel(false)
        if (currentStatus() != PlayerStatus.END) {
            updateStatus(if (isPlaying) PlayerStatus.PLAYING else PlayerStatus.IDLE)
        }
    }

    private fun showSummaryView(reason: String? = null) {
        val currentLiveInfo = liveInfo ?: return
        summaryView.bind(currentLiveInfo, reason)
        updateStatus(PlayerStatus.END)
        applyStatusPresentation()
    }

    private fun clearEndedState() {
        if (currentStatus() != PlayerStatus.END) return
        updateStatus(if (isPlaying) PlayerStatus.PLAYING else PlayerStatus.IDLE)
    }

    private fun handleFloatingWindowRequested() {
        val currentLiveID = liveInfo?.liveID?.takeIf { it.isNotEmpty() } ?: liveID
        FloatingPlayerManager.enterFloatingView(context, player, currentLiveID, isPlaying, isJoinedChannel) {
            isPlayerHandedOver = true
            player.removeListener(playerListener)
            lifecycleOwner?.lifecycle?.removeObserver(captureLifecycleObserver)
            overlayView.deactivateCoGuest()
            setJoinedChannel(false)
        }
    }

    private fun handleCloseClick() {
        performLeave()
        host.onCloseClicked()
    }

    private fun updateKeepScreenOn() {
        val playing =
            currentStatus() == PlayerStatus.PLAYING || currentStatus() == PlayerStatus.IN_ROOM || currentStatus() == PlayerStatus.CO_GUEST
        screenAwake.setEnabled(host.isAttachedToWindow && screenActive && playing)
    }

    private fun updateStatus(next: PlayerStatus) {
        if (_status.value == next) return
        _status.value = next
        updateKeepScreenOn()
        if (next == PlayerStatus.END) resetOrientation()
        applyStatusPresentation()
    }

    private fun applyStatusPresentation() {
        val current = currentStatus()
        val showsEntrance = joinLiveEntranceEnabled && (current == PlayerStatus.IDLE || current == PlayerStatus.PLAYING)
        val showsOverlay = current == PlayerStatus.IN_ROOM || current == PlayerStatus.CO_GUEST
        val showsSummary = current == PlayerStatus.END

        videoView.setPlayerStatus(current)
        previewView.visibility = if (showsEntrance) View.VISIBLE else View.GONE
        overlayView.visibility = if (showsOverlay) View.VISIBLE else View.GONE
        summaryView.visibility = if (showsSummary) View.VISIBLE else View.GONE
        videoView.visibility = if (showsSummary) View.GONE else View.VISIBLE
        closeButton.visibility =
            if (showsOverlay && orientation == PlayerOrientation.PORTRAIT) View.VISIBLE else View.GONE

        if (showsSummary) {
            summaryView.bringToFront()
        }
        if (showsEntrance) {
            previewView.setJoinEnabled(true)
        }
    }

    private fun currentStatus(): PlayerStatus = _status.value

    private val playerListener = object : PlayerListener() {
        override fun liveEnded(reason: EndedReason) {
            if (isPlayerHandedOver) return
            logger.info("onLiveEnded, liveId:$liveID, reason:$reason,")
            if (currentStatus() == PlayerStatus.END) return
            finishRoom()
            showSummaryView()
            AtomicPopover.dismissAll()
        }

        override fun kickedOut(reason: KickedOutReason, message: String) {
            if (isPlayerHandedOver) return
            logger.info("onKickedOut, liveId:$liveID, reason:$reason, message:$message")
            if (!isJoinedChannel) return
            val messageResID = when (reason) {
                KickedOutReason.BY_ADMIN -> R.string.livekit_player_interruption_removed
                KickedOutReason.BY_LOGGED_ON_OTHER_DEVICE -> R.string.livekit_player_interruption_other_device
                KickedOutReason.BY_SERVER -> R.string.livekit_player_interruption_server
                KickedOutReason.FOR_NETWORK_DISCONNECTED -> R.string.livekit_player_interruption_network
                KickedOutReason.FOR_LIVE_CHANNEL_EXPIRED -> R.string.livekit_player_interruption_expired
            }
            val reasonText = context.getString(messageResID)
            finishRoom()
            showSummaryView(reasonText)
            AtomicPopover.dismissAll()
        }
    }

    private fun finishRoom() {
        if (isPlayerHandedOver) return
        isEntranceInitiatedJoin = false
        backgroundCamera = null
        cameraRestoreID = null
        clearBackgroundMicrophone()
        overlayView.deactivateCoGuest()
        overlayView.deactivateRoomFeatures()
        if (isPlaying) {
            player.stopPlay()
            isPlaying = false
        }
        if (isJoinedChannel) {
            player.leaveChannel()
            setJoinedChannel(false)
        }
    }
}
