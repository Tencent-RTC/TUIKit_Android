package com.trtc.uikit.livekit.pusher.living

import com.trtc.uikit.livekit.pusher.living.cohost.PusherCoHostStore
import com.trtc.uikit.livekit.pusher.living.cohost.PusherCoHostActionsView
import com.trtc.uikit.livekit.pusher.living.cohost.PusherCoHostCandidateListView
import com.trtc.uikit.livekit.pusher.living.cohost.PusherCoHostIncomingInviteView
import com.trtc.uikit.livekit.common.theme.BottomSheetView

import io.trtc.tuikit.atomicxcore.api.live.CoGuestLayoutTemplate
import com.trtc.uikit.livekit.common.audience.AudienceWelcome
import android.content.Context
import android.graphics.RectF
import android.graphics.Rect
import android.view.ViewTreeObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.barrage.BarrageUIStore
import com.trtc.uikit.livekit.common.barrage.BarrageInputView
import com.trtc.uikit.livekit.common.barrage.BarrageStreamView
import com.trtc.uikit.livekit.common.barrage.BarrageStreamView.Message
import com.trtc.uikit.livekit.common.barrage.LiveInteractionLayout
import com.trtc.uikit.livekit.common.gift.display.GiftDisplayView
import com.trtc.uikit.livekit.common.gift.GiftBarrageStore
import com.trtc.uikit.livekit.pusher.living.coguest.controlpanel.PusherCoGuestSettingsView
import com.trtc.uikit.livekit.pusher.living.coguest.controlpanel.PusherCoGuestAudienceManageView
import com.trtc.uikit.livekit.pusher.living.coguest.PusherCoGuestActionHandling
import com.trtc.uikit.livekit.pusher.living.coguest.PusherCoGuestStore
import com.trtc.uikit.livekit.common.audience.AudienceWelcomeView
import com.trtc.uikit.livekit.pusher.living.audience.PusherAudienceListView
import com.trtc.uikit.livekit.pusher.living.audience.PusherAudienceManageView
import com.trtc.uikit.livekit.pusher.living.audience.PusherAudienceStore
import com.trtc.uikit.livekit.common.like.LikeSender
import com.trtc.uikit.livekit.common.like.LikeAnimationView
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.pusher.living.music.PusherMusicView
import com.trtc.uikit.livekit.pusher.living.pause.PusherPauseOverlayView
import com.trtc.uikit.livekit.pusher.living.endconfirm.PusherEndConfirmationView
import com.trtc.uikit.livekit.pusher.living.status.PusherLiveStatusView
import com.trtc.uikit.livekit.pusher.living.status.PusherDeviceStatusState
import com.trtc.uikit.livekit.pusher.settings.PusherSettingsActionHandling
import com.trtc.uikit.livekit.pusher.settings.PusherSettingsState
import io.trtc.tuikit.atomicxcore.api.live.LikeListener
import io.trtc.tuikit.atomicxcore.api.live.LikeStore
import io.trtc.tuikit.atomicxcore.api.live.LiveUserInfo
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.device.NetworkQuality
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Living stage of the host entry; owns audience, likes, comments and their presentation. */
class PusherLivingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {
    internal var settingsActionHandler: PusherSettingsActionHandling?
        get() = settingsActionHandlerReference?.get()
        set(value) {
            settingsActionHandlerReference = value?.let(::WeakReference)
            settingsView.settingsActionHandler = value
        }
    internal var coGuestActionHandler: PusherCoGuestActionHandling?
        get() = coGuestActionHandlerReference?.get()
        set(value) {
            coGuestActionHandlerReference = value?.let(::WeakReference)
            coGuestSettingsView.actionHandler = value
            coGuestAudienceManageView.actionHandler = value
        }
    internal var onShowBeauty: (() -> Unit)? = null
    internal var onRefreshSettings: (() -> Unit)? = null
    internal var onEnd: (() -> Unit)? = null
    internal var onToggleMute: (() -> Unit)? = null
    internal var onPause: (() -> Unit)? = null
    internal var onResume: (() -> Unit)? = null
    internal var onFlipCamera: (() -> Unit)? = null
    internal var coGuestSmallWindowRegions: (() -> List<RectF>)? = null
    internal var coGuestGridRegions: (() -> List<RectF>)? = null
    private val geometryListener = ViewTreeObserver.OnPreDrawListener {
        updateInteractionLayout()
        true
    }

    internal var onCoGuestStageTap: ((PointF) -> Boolean)? = null

    companion object {
        private const val CONTINUOUS_TAP_WINDOW_MS = 420L
    }

    private var lastStageTapTimeMillis = 0L

    private val headerView: LiveHeaderView
    private val messageListView: BarrageStreamView
    private val audienceWelcomeView: AudienceWelcomeView
    private val audienceListView = PusherAudienceListView(context)
    private val audienceManageView = PusherAudienceManageView(context)
    private val bottomToolbarView: LiveBottomToolbarView
    private val likeAnimationView: LikeAnimationView
    private val giftDisplayView: GiftDisplayView
    private val settingsView = PusherLivingSettingsView(context)
    private val musicView = PusherMusicView(context)
    private val pauseOverlay: PusherPauseOverlayView
    private val endConfirmationView = PusherEndConfirmationView(context)
    private val liveStatusView = PusherLiveStatusView(context)
    internal var coHostStore: PusherCoHostStore? = null
    private var coHostState = PusherCoHostStore.State()
    private val coHostCandidates = PusherCoHostCandidateListView(context)
    private val coHostActions = PusherCoHostActionsView(context)
    private val coHostIncoming = PusherCoHostIncomingInviteView(context)
    private val coHostStatus: androidx.appcompat.widget.AppCompatTextView
    private var coHostTransitioning = false
    private var coHostPresentationGeneration = 0L

    internal fun updateCoHost(state: PusherCoHostStore.State) {
        val connectionChanged = coHostState.isConnected != state.isConnected
        coHostState = state
        coHostCandidates.bind(state)
        coHostActions.bind(state)
        coHostIncoming.bind(state)
        updateCoHostStatus()
        if (connectionChanged) dismissCoHost()
        showPendingCoHostInvitation()
    }

    private fun updateCoHostStatus() {
        val start = coHostState.connectionStartedAt
        val top =
            coGuestGridRegions?.invoke()?.filter { !it.isEmpty && it.bottom > 0 && it.top < height }?.minOfOrNull { it.top }
        coHostStatus.isVisible = coHostState.isConnected && start != null && top != null && top >= dp(22)
        if (top != null) coHostStatus.translationY = top - dp(22)
        if (start != null) {
            val seconds = ((System.currentTimeMillis() - start) / 1000).coerceAtLeast(0)
            val duration = String.format(java.util.Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
            coHostStatus.text = context.getString(R.string.livekit_cohost_duration, duration)
        }
    }

    private fun coHostSheets() = listOf<BottomSheetView>(coHostCandidates, coHostActions, coHostIncoming)
    private fun normalSheets() =
        listOf<BottomSheetView>(settingsView, musicView, audienceListView, audienceManageView, endConfirmationView,
            liveStatusView, coGuestSettingsView, coGuestAudienceManageView)

    private fun showCoHost() {
        if (coHostStore == null || (coGuestState.connected.isNotEmpty() && !coHostState.isConnected)) return
        if (coHostState.applicant != null) {
            showPendingCoHostInvitation(); return
        }
        if (coHostState.isConnected) transitionCoHost { coHostActions.show() }
        else transitionCoHost { coHostCandidates.show(false); coHostStore?.refresh() }
    }

    private fun transitionCoHost(present: () -> Unit) {
        if (coHostTransitioning || !isAttachedToWindow || !isShown) return
        coHostTransitioning = true
        val generation = ++coHostPresentationGeneration
        val showing = (coHostSheets() + normalSheets()).filter { it.isShowing }
        commentComposerView.dismiss()
        fun finish() {
            if (generation != coHostPresentationGeneration) return
            coHostTransitioning = false
            if (isAttachedToWindow && isShown) present()
        }
        if (showing.isEmpty()) {
            finish(); return
        }
        var count = showing.size
        showing.forEach { it.dismiss { if (--count == 0) finish() } }
    }

    internal fun showPendingCoHostInvitation() {
        if (coHostState.applicant == null) {
            if (coHostIncoming.isShowing) coHostIncoming.dismiss(); return
        }
        if (coGuestState.connected.isNotEmpty()) return
        if (!isAttachedToWindow || !isShown || windowVisibility != VISIBLE || coHostIncoming.isShowing || coHostTransitioning) return
        val activityState = findViewTreeLifecycleOwner()?.lifecycle?.currentState
        if (activityState != null && !activityState.isAtLeast(Lifecycle.State.RESUMED)) return
        transitionCoHost {
            if (coHostState.applicant != null && coGuestState.connected.isEmpty() && (coHostState.applicantDeadline
                    ?: 0) > System.currentTimeMillis()
            ) coHostIncoming.show()
        }
    }

    private fun dismissCoHostIfShowing(sheet: BottomSheetView): Boolean {
        if (!sheet.isShowing) return false
        sheet.dismiss()
        return true
    }

    private fun dismissCoHost() {
        coHostPresentationGeneration++
        coHostTransitioning = false
        coHostSheets().forEach { it.dismiss() }
    }

    private val coGuestSettingsView = PusherCoGuestSettingsView(context)
    private val coGuestAudienceManageView = PusherCoGuestAudienceManageView(context)
    private val commentComposerView: BarrageInputView
    private var headerSafeTop = 0
    private var messageListBottom: Int
    private val messageListHeight: Int
    private var navigationBottom = 0
    private var isComposerPresented = false
    private var composerBottom: Int? = null
    private var composerCommentHeight = 0
    private var normalCommentContentHeight = 0
    private val welcomeClipBounds = Rect()
    private var showsSystemAnnouncement = false

    private var liveID = ""
    private var renderedAudienceState: PusherAudienceStore.State? = null
    private var settingsActionHandlerReference: WeakReference<PusherSettingsActionHandling>? = null
    private var coGuestActionHandlerReference: WeakReference<PusherCoGuestActionHandling>? = null
    private var coGuestState = PusherCoGuestStore.State()
    private var isPaused = false
    private var viewerCount = 0
    private var audienceState = PusherAudienceStore.State()
    private var audienceStore: PusherAudienceStore? = null
    private var audienceScope: CoroutineScope? = null
    private var audienceStateJob: Job? = null
    private var audienceEnteredJob: Job? = null
    private var audienceActionJob: Job? = null
    private var likeStore: LikeStore? = null
    private var likeScope: CoroutineScope? = null
    private var likeStateJob: Job? = null
    private val likeSender = LikeSender()
    internal var likeCount = 0
        private set
    private var isLikeActive = false
    private val commentStore = BarrageUIStore(context)
    private var commentToast: android.widget.Toast? = null
    private val giftBarrageStore = GiftBarrageStore()
    private var commentScope: CoroutineScope? = null
    private var isCommentActive = false
    private var isMusicInBackground = false
    private var lifecycleOwner: LifecycleOwner? = null
    private val lifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> giftBarrageStore.setApplicationActive(true)
            Lifecycle.Event.ON_RESUME -> {
                isMusicInBackground = false
                updateMusicSuspension()
            }

            Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                giftBarrageStore.setApplicationActive(false)
                isMusicInBackground = true
                updateMusicSuspension()
            }

            else -> Unit
        }
    }
    private val likeListener = object : LikeListener() {
        override fun onReceiveLikesMessage(
            liveID: String,
            totalLikesReceived: Long,
            sender: LiveUserInfo,
        ) {
            val activeScope = likeScope ?: return
            activeScope.launch {
                if (!isLikeActive || liveID != this@PusherLivingView.liveID) return@launch
                showReceivedLikes(totalLikesReceived.coerceAtMost(6L).toInt())
            }
        }
    }

    init {
        LayoutInflater.from(context).inflate(R.layout.livekit_pusher_living_view, this, true)
        headerView = findViewById(R.id.livekit_pusher_living_header)
        messageListView = findViewById(R.id.livekit_pusher_living_message_list)
        audienceWelcomeView = findViewById(R.id.livekit_pusher_living_audience_welcome)
        coHostStatus = findViewById(R.id.livekit_pusher_cohost_status)
        bottomToolbarView = findViewById(R.id.livekit_pusher_living_bottom_toolbar)
        likeAnimationView = findViewById(R.id.livekit_pusher_living_like_animation)
        giftDisplayView = findViewById(R.id.livekit_pusher_living_gift_overlay)
        giftDisplayView.setActive(false)
        pauseOverlay = findViewById(R.id.livekit_pusher_living_pause_overlay)
        commentComposerView = findViewById(R.id.livekit_pusher_living_comment_composer)
        headerView.onRequestEnd = ::showEndConfirmation
        headerView.onShowStatus = liveStatusView::show
        headerView.onShowAudience = audienceListView::show
        audienceListView.onRefresh = { audienceStore?.refresh() }
        audienceListView.onSelectAudience = { user ->
            audienceManageView.show(user, audienceState)
            audienceStore?.refreshFollowStatus(user.userID)
        }
        audienceManageView.onToggleFollow = { audienceStore?.toggleFollow(it) }
        audienceManageView.onToggleMessagePermission = {
            audienceStore?.toggleMessagePermission(it)
        }
        audienceManageView.onRemoveFromRoom = { audienceStore?.removeFromRoom(it) }
        bottomToolbarView.onShowCoHost = {
            if (coGuestState.connected.isNotEmpty() && !coHostState.isConnected) {
                LiveToast.show(context, context.getString(R.string.livekit_coguest_end_before_cohost))
            } else {
                showCoHost()
            }
        }
        coHostCandidates.onInvite = { coHostStore?.invite(it) }
        coHostCandidates.onCancel = { coHostStore?.cancelInvitation(it) }
        coHostCandidates.onRefresh = { coHostStore?.refresh() }
        coHostCandidates.onLoadMore = { coHostStore?.loadMore() }
        coHostCandidates.onBack = { transitionCoHost { coHostActions.show() } }
        coHostActions.onInviteMore = { transitionCoHost { coHostCandidates.show(true); coHostStore?.refresh() } }
        coHostActions.onEnd = { coHostStore?.exitConnection() }
        coHostIncoming.onAccept = { coHostStore?.acceptInvitation() }
        coHostIncoming.onReject = { coHostStore?.rejectInvitation() }
        bottomToolbarView.onShowCoGuest = {
            if (coHostState.isConnected) {
                LiveToast.show(context, context.getString(R.string.livekit_cohost_end_before_coguest))
            } else {
                coGuestSettingsView.show()
                coGuestActionHandler?.markApplicantsSeen()
            }
        }
        bottomToolbarView.onShowLivingSettings = {
            onRefreshSettings?.invoke()
            settingsView.show()
        }
        commentComposerView.onPresentationChanged = { isPresented, _, messageListBottom ->
            updateCommentComposerLayout(isPresented, messageListBottom)
        }
        commentComposerView.onSend = ::sendComment
        settingsView.onShowBeauty = { onShowBeauty?.invoke() }
        settingsView.onPause = { onPause?.invoke() }
        settingsView.onToggleMute = { onToggleMute?.invoke() }
        settingsView.onShowComment = commentComposerView::show
        bottomToolbarView.onShowMusic = musicView::show
        bottomToolbarView.onFlipCamera = { onFlipCamera?.invoke() }
        liveStatusView.onSetCaptureVolume = { settingsActionHandler?.setCaptureVolume(it) }
        pauseOverlay.onResume = { onResume?.invoke() }
        endConfirmationView.onConfirmEnd = { onEnd?.invoke() }
        messageListBottom = messageListView.layoutParams.let { (it as MarginLayoutParams).bottomMargin }
        messageListHeight = messageListView.layoutParams.height
        composerCommentHeight = messageListHeight
        messageListView.onContentHeightChanged = { requestLayout() }
        audienceWelcomeView.onOccupancyChanged = { updateInteractionLayout() }
        giftDisplayView.onNoticeContentHeightChanged = { updateInteractionLayout() }
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                handleStageTap(event)
            }
            true
        }
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            navigationBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            messageListBottom = dp(82) + navigationBottom
            findViewById<View>(R.id.livekit_pusher_living_bottom_scrim).apply {
                layoutParams = layoutParams.apply { height = dp(152) + navigationBottom }
            }
            headerSafeTop =
                insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()).top
            updateHeaderTop()
            updateInteractionLayout()
            insets
        }
    }

    private fun handleStageTap(event: MotionEvent) {
        if (!isVisible || isPaused || commentComposerView.visibility == VISIBLE || settingsView.isShowing || musicView.isShowing || liveStatusView.isShowing || endConfirmationView.isShowing || audienceListView.isShowing || audienceManageView.isShowing || coGuestSettingsView.isShowing || coGuestAudienceManageView.isShowing) {
            lastStageTapTimeMillis = 0L
            return
        }

        if (onCoGuestStageTap?.invoke(PointF(event.x, event.y)) == true) {
            lastStageTapTimeMillis = 0L
            return
        }
        val tapTimeMillis = event.eventTime
        val isContinuousTap =
            lastStageTapTimeMillis > 0L && tapTimeMillis - lastStageTapTimeMillis <= CONTINUOUS_TAP_WINDOW_MS
        lastStageTapTimeMillis = tapTimeMillis
        if (!isContinuousTap) return

        likeAnimationView.showStageLike(
            PointF(event.x, event.y),
            bottomToolbarView.likeAnimationOriginIn(likeAnimationView),
        )
        registerLike()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateInteractionLayout()
        updateCoHostStatus()
        if (!isComposerPresented && !messageListView.isLayoutRequested) {
            val contentHeight = messageListView.contentHeight
            if (normalCommentContentHeight != contentHeight) {
                normalCommentContentHeight = contentHeight
                updateInteractionLayout()
            }
        }
    }

    fun bind(liveID: String) {
        deactivateLikes(resetState = true)
        likeStore = null
        deactivateComments(resetState = true)
        audienceStore?.deactivate(true)
        audienceStateJob?.cancel()
        audienceEnteredJob?.cancel()
        audienceActionJob?.cancel()
        audienceScope?.cancel()
        audienceStore = null
        audienceScope = null
        audienceState = PusherAudienceStore.State()
        commentComposerView.dismiss()
        this.liveID = liveID
        bottomToolbarView.bind(liveID)
        commentComposerView.bind(liveID)
        giftDisplayView.bind(liveID)
        musicView.bind(liveID)
        liveStatusView.bind(liveID)
        if (liveID.isNotEmpty()) {
            likeStore = LikeStore.create(liveID)
            val store = PusherAudienceStore(liveID)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            audienceStore = store
            audienceScope = scope
            audienceStateJob = scope.launch {
                store.state.collectLatest {
                    audienceState = it
                    renderAudience()
                }
            }
            audienceEnteredJob = scope.launch {
                store.audienceEntered.collectLatest(::showAudienceWelcome)
            }
            audienceActionJob = scope.launch {
                store.actionCompleted.collectLatest(::completeAudienceAction)
            }
        }
        renderAudience()
        renderComments(emptyList())
    }

    fun handleBackPressed(): Boolean =
        dismissCoHostIfShowing(coHostIncoming) || dismissCoHostIfShowing(coHostCandidates) || dismissCoHostIfShowing(
            coHostActions) || pauseOverlay.isVisible || coGuestAudienceManageView.dismissIfShowing() || coGuestSettingsView.dismissIfShowing() || liveStatusView.dismissIfShowing() || endConfirmationView.dismissIfShowing() || audienceManageView.dismissIfShowing() || audienceListView.dismissIfShowing() || musicView.dismissIfShowing() || settingsView.dismissIfShowing() || commentComposerView.dismiss()

    fun dismissTransientUi() {
        dismissCoHost()
        lastStageTapTimeMillis = 0L
        settingsView.cancelPendingAction()
        audienceListView.cancelPendingSelection()
        commentComposerView.dismiss()
        settingsView.dismiss()
        musicView.dismiss()
        likeAnimationView.removeAllAnimations()
        audienceWelcomeView.reset()
        giftDisplayView.reset()
        audienceListView.dismissIfShowing()
        audienceManageView.dismissIfShowing()
        pauseOverlay.bind(false, 0)
        endConfirmationView.dismiss()
        liveStatusView.dismiss()
        coGuestSettingsView.dismiss()
        coGuestAudienceManageView.dismiss()
    }

    internal fun resetAfterStartFailure() {
        deactivateAudience(resetState = true)
        deactivateLikes(resetState = true, discardPending = true)
        deactivateComments(resetState = true)
        deactivateMusic()
        updatePause(isPaused = false, seconds = 0)
        updateElapsedSeconds(0)
        dismissTransientUi()
        isComposerPresented = false
        composerBottom = null
        composerCommentHeight = messageListHeight
        normalCommentContentHeight = 0
        updateInteractionLayout()
    }

    internal fun updateHost(name: String, avatarURL: String) {
        coHostCandidates.bindHostAvatar(avatarURL)
        headerView.updateHost(name, avatarURL)
    }

    internal fun updateSettings(settings: PusherSettingsState) {
        settingsView.bind(settings)
    }

    internal fun updateDeviceStatus(
        status: PusherDeviceStatusState,
        isMuted: Boolean,
        captureVolume: Int,
    ) {
        headerView.updateNetworkQuality(when (status.networkQuality) {
            1 -> NetworkQuality.EXCELLENT
            2 -> NetworkQuality.GOOD
            3 -> NetworkQuality.POOR
            4 -> NetworkQuality.BAD
            5 -> NetworkQuality.VERY_BAD
            6 -> NetworkQuality.DOWN
            else -> NetworkQuality.UNKNOWN
        })
        liveStatusView.updateDeviceStatus(status, isMuted, captureVolume)
    }

    internal fun updateElapsedSeconds(seconds: Int) {
        updateCoHostStatus()
        showPendingCoHostInvitation()
        headerView.updateElapsedSeconds(seconds)
        liveStatusView.updateElapsedSeconds(seconds)
    }

    internal fun updatePause(isPaused: Boolean, seconds: Int) {
        val wasPaused = this.isPaused
        this.isPaused = isPaused
        pauseOverlay.bind(isPaused, seconds)
        giftDisplayView.setSuspended(isPaused)
        updateMusicSuspension()
        if (isPaused && !wasPaused) {
            lastStageTapTimeMillis = 0L
            settingsView.dismiss()
            musicView.dismiss()
            commentComposerView.dismiss()
            audienceListView.dismissIfShowing()
            audienceManageView.dismissIfShowing()
            endConfirmationView.dismiss()
            liveStatusView.dismiss()
            coGuestSettingsView.dismiss()
            coGuestAudienceManageView.dismiss()
            likeAnimationView.removeAllAnimations()
        }
    }

    fun bindCoGuest(state: PusherCoGuestStore.State) = updateCoGuest(state)

    internal fun showCoGuestToast(message: String) {
        // Settings use a separate window, so page-level toasts would be obscured.
        val toastContainer = if (coGuestSettingsView.isShowing) {
            coGuestSettingsView.window?.decorView as? ViewGroup
        } else null
        LiveToast.show(context, message)
    }

    internal fun updateCoGuest(state: PusherCoGuestStore.State) {
        val needsLayoutUpdate =
            coGuestState.layout != state.layout || coGuestState.connected.size != state.connected.size
        coGuestState = state
        if (needsLayoutUpdate) updateInteractionLayout()
        bottomToolbarView.setCoGuestUnread(state.hasUnreadApplicant)
        if (state.hasUnreadApplicant && coGuestSettingsView.isShowing) {
            coGuestActionHandler?.markApplicantsSeen()
        }
        coGuestSettingsView.bind(state)
        coGuestAudienceManageView.bind(state)
    }

    fun showCoGuestActions(userID: String) {
        val user = coGuestState.connected.firstOrNull { it.userID == userID } ?: return
        coGuestAudienceManageView.show(user, userID in coGuestState.pendingUserIDs)
    }

    fun setCoGuestStageActive(isActive: Boolean) {
        bottomToolbarView.setCoGuestStageActive(isActive)
    }

    internal fun showAudienceWelcome(welcome: AudienceWelcome) {
        if (isPaused || visibility != VISIBLE) return
        audienceWelcomeView.enqueue(welcome)
    }

    private fun showReceivedLikes(count: Int) {
        if (isPaused || visibility != VISIBLE) return
        likeAnimationView.showReceivedLikes(
            count,
            bottomToolbarView.likeAnimationOriginIn(likeAnimationView),
        )
    }

    private fun updateHeaderTop() {
        // Ardot 77:405 在 844 高页面的 y=46；只适配顶部留白，不缩放控件。
        val top = maxOf(headerSafeTop, (height * 46f / 844f + 0.5f).toInt())
        val params = headerView.layoutParams as MarginLayoutParams
        if (params.topMargin != top) {
            params.topMargin = top
            headerView.layoutParams = params
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateHeaderTop()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
        viewTreeObserver.addOnPreDrawListener(geometryListener)
        val owner = findViewTreeLifecycleOwner() ?: return
        lifecycleOwner = owner
        owner.lifecycle.addObserver(lifecycleObserver)
        giftBarrageStore.setApplicationActive(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    override fun onDetachedFromWindow() {
        dismissCoHost()
        lifecycleOwner?.lifecycle?.removeObserver(lifecycleObserver)
        lifecycleOwner = null
        giftBarrageStore.setApplicationActive(false)
        audienceStore?.deactivate(true)
        audienceStore = null
        audienceStateJob?.cancel()
        audienceStateJob = null
        audienceEnteredJob?.cancel()
        audienceEnteredJob = null
        audienceActionJob?.cancel()
        audienceActionJob = null
        audienceScope?.cancel()
        audienceScope = null
        deactivateLikes(resetState = true)
        deactivateComments(resetState = true)
        deactivateMusic()
        coGuestSettingsView.dismiss()
        audienceListView.dismissIfShowing()
        audienceManageView.dismissIfShowing()
        viewTreeObserver.removeOnPreDrawListener(geometryListener)
        super.onDetachedFromWindow()
    }

    private fun showEndConfirmation() {
        endConfirmationView.show(viewerCount)
    }

    private fun completeAudienceAction(result: PusherAudienceStore.ActionResult) {
        audienceManageView.completeAction(result)
        if (!result.succeeded || visibility != VISIBLE) {
            return
        }
        val messageRes = when (result.action) {
            PusherAudienceStore.Action.MUTE -> R.string.livekit_pusher_audience_muted_toast
            PusherAudienceStore.Action.UNMUTE -> R.string.livekit_pusher_audience_unmuted_toast
            PusherAudienceStore.Action.REMOVE -> R.string.livekit_pusher_audience_removed_toast
            PusherAudienceStore.Action.FOLLOW,
            PusherAudienceStore.Action.UNFOLLOW,
            -> return
        }
        val user = audienceState.users.firstOrNull { it.userID == result.userID }
        val name = user?.userName?.ifEmpty { user.userID } ?: result.userID
        LiveToast.show(context, context.getString(messageRes, name))
    }

    internal fun activateAudience() {
        audienceStore?.activate()
    }

    internal fun refreshAudience() {
        audienceStore?.refresh()
    }

    internal fun deactivateAudience(resetState: Boolean) {
        audienceStore?.deactivate(resetState)
        audienceWelcomeView.reset()
    }

    internal fun activateMusic() {
        isMusicInBackground = lifecycleOwner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) != true
        musicView.activate()
        updateMusicSuspension()
    }

    private fun updateMusicSuspension() {
        musicView.setSuspended(isPaused || isMusicInBackground)
    }

    internal fun deactivateMusic() {
        musicView.deactivate()
    }

    internal fun activateLikes() {
        if (isLikeActive) return
        val store = likeStore ?: return
        isLikeActive = true
        likeSender.activate { store.sendLike(it, null) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        likeScope = scope
        updateLikeCount(store.likeState.totalLikeCount.value)
        store.addLikeListener(likeListener)
        likeStateJob = scope.launch {
            store.likeState.totalLikeCount.collectLatest { count ->
                if (isLikeActive) updateLikeCount(count)
            }
        }
    }

    internal fun deactivateLikes(resetState: Boolean, discardPending: Boolean = false) {
        isLikeActive = false
        likeSender.deactivate(discardPending)
        likeStore?.removeLikeListener(likeListener)
        likeStateJob?.cancel()
        likeStateJob = null
        likeScope?.cancel()
        likeScope = null
        if (resetState) {
            likeCount = 0
            renderLikes()
        }
    }

    internal fun activateComments() {
        if (isCommentActive || liveID.isEmpty()) return
        isCommentActive = true
        giftDisplayView.setActive(true)
        commentStore.activate(
            liveID,
            LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty(),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        commentScope = scope
        scope.launch {
            commentStore.state.collectLatest { state ->
                if (isCommentActive && state.liveID == liveID) renderComments(state.comments)
            }
        }
        scope.launch {
            commentStore.sendErrors.collectLatest { messageRes ->
                if (isCommentActive && isAttachedToWindow && isShown && windowVisibility == VISIBLE) {
                    commentToast?.cancel()
                    commentToast = LiveToast.showScoped(context, context.getString(messageRes))
                }
            }
        }
        scope.launch {
            giftBarrageStore.giftBarrages.collectLatest { gift ->
                if (isCommentActive) commentStore.appendGiftComment(gift)
            }
        }
        giftBarrageStore.activate(liveID)
        giftBarrageStore.setCollectionEnabled(!isPaused)
        giftBarrageStore.setApplicationActive(
            lifecycleOwner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true)
    }

    internal fun pauseComments() {
        if (!isCommentActive) return
        giftBarrageStore.setCollectionEnabled(false)
    }

    internal fun resumeComments() {
        if (!isCommentActive) return
        giftBarrageStore.setCollectionEnabled(true)
    }

    internal fun deactivateComments(resetState: Boolean) {
        isCommentActive = false
        showsSystemAnnouncement = false
        giftDisplayView.setActive(false)
        commentStore.deactivate()
        commentToast?.cancel()
        commentToast = null
        commentComposerView.reset()
        commentScope?.cancel()
        commentScope = null
        giftBarrageStore.deactivate()
        if (!resetState) return
        isComposerPresented = false
        composerBottom = null
        composerCommentHeight = messageListHeight
        normalCommentContentHeight = 0
        messageListView.prepareForReuse()
        updateInteractionLayout()
    }

    internal val audienceCount: Int
        get() = audienceState.count

    private fun renderAudience() {
        val state = audienceState
        val previous = renderedAudienceState
        if (previous == state) return
        renderedAudienceState = state
        viewerCount = state.count
        if (previous?.users != state.users) audienceListView.bind(state.users)
        audienceManageView.bind(state)
        if (previous?.users != state.users || previous.count != state.count) {
            headerView.updateAudience(state.users, state.count)
        }
        liveStatusView.updateAudienceCount(state.count)
    }

    private fun updateLikeCount(count: Long) {
        val value = count.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        if (likeCount == value) return
        likeCount = value
        renderLikes()
    }

    private fun renderLikes() {
        val count = likeCount
        headerView.updateLikeCount(count)
        liveStatusView.updateLikeCount(count)
    }

    private fun registerLike() {
        if (!isLikeActive || isPaused) return
        likeSender.sendLike()
    }

    private fun sendComment(text: String) {
        if (isCommentActive) commentStore.sendComment(text)
    }

    private fun renderComments(comments: List<BarrageUIStore.Comment>) {
        val announcement = if (showsSystemAnnouncement) listOf(
            Message(
                id = "pusher-system-announcement",
                userName = "",
                content = context.getString(R.string.livekit_pusher_system_announcement),
                level = 0,
                isSystemAnnouncement = true,
            ),
        ) else emptyList()
        messageListView.bind(announcement + comments.map { comment ->
            Message(
                id = comment.id,
                userName = comment.senderName,
                content = comment.text,
                level = comment.level,
                role = comment.role,
                gift = comment.gift,
            )
        })
    }

    internal fun showSystemAnnouncement() {
        if (!isCommentActive || showsSystemAnnouncement) return
        showsSystemAnnouncement = true
        renderComments(commentStore.state.value.comments)
    }

    internal fun refreshCoGuestGeometry() {
        updateCoHostStatus()
        updateInteractionLayout()
    }

    private fun updateCommentWidth() {
        if (width <= 0) return
        val defaultWidth = minOf((width * BarrageStreamView.DEFAULT_WIDTH_RATIO).toInt(), width - dp(24))
        val params = messageListView.layoutParams as MarginLayoutParams
        val viewportBottom = height - params.bottomMargin
        val viewportTop = viewportBottom - params.height
        val smallWindows =
            coGuestState.layout == CoGuestLayoutTemplate.floatLayout || coGuestState.layout == CoGuestLayoutTemplate.columnLayout
        val edge =
            if (smallWindows) coGuestSmallWindowRegions?.invoke()?.filter { it.bottom > viewportTop && it.top < viewportBottom }?.minOfOrNull {
                it.left.toInt() - dp(8)
            } else null
        val resolved = maxOf(dp(17), minOf(defaultWidth, edge?.minus(dp(12)) ?: defaultWidth))
        if (params.width == resolved) return
        params.width = resolved
        messageListView.layoutParams = params
    }

    private val usesGridCommentLayout: Boolean
        get() = when (coGuestState.layout) {
            CoGuestLayoutTemplate.gridLayout -> true
            CoGuestLayoutTemplate.dynamicLayout -> coGuestState.connected.isNotEmpty()
            else -> false
        }

    private fun interactionTopBoundary(): Int? {
        if (!usesGridCommentLayout) return null
        val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val bottom = coGuestGridRegions?.invoke()?.filter {
            !it.isEmpty && RectF.intersects(it, bounds)
        }?.maxOfOrNull { it.bottom } ?: height.toFloat()
        // Keep the stage clear while SDK seats are waiting for their first valid layout.
        return (bottom.toInt() + dp(8)).coerceIn(0, height)
    }

    private fun updateCommentComposerLayout(
        isComposerPresented: Boolean,
        composerBottom: Int,
    ) {
        if (isComposerPresented && !this.isComposerPresented) {
            composerCommentHeight = if (ViewCompat.isLaidOut(messageListView)) {
                messageListView.visibleHeight
            } else messageListHeight
        }
        this.isComposerPresented = isComposerPresented
        this.composerBottom = if (isComposerPresented) composerBottom else null
        updateInteractionLayout()
    }

    private fun updateInteractionLayout() {
        if (width <= 0 || height <= 0) return
        val topBoundary = interactionTopBoundary()
        val normalBottom = if (bottomToolbarView.height > 0) {
            bottomToolbarView.top - dp(14)
        } else height - messageListBottom
        val layout = LiveInteractionLayout(
            topBoundary = topBoundary,
            bottom = normalBottom,
            defaultCommentHeight = messageListHeight,
            contentHeight = normalCommentContentHeight,
            isWelcomeVisible = audienceWelcomeView.isOccupied,
            giftNoticeHeight = giftDisplayView.noticeContentHeight,
            safeBottom = height - navigationBottom,
            density = resources.displayMetrics.density,
        )
        val params = messageListView.layoutParams as MarginLayoutParams
        // Input moves only the captured comment viewport; notices retain their normal stage positions.
        val bottom = if (isComposerPresented) height - (composerBottom ?: messageListBottom) else normalBottom
        val bottomMargin = height - bottom
        val commentHeight = if (isComposerPresented) composerCommentHeight else layout.commentHeight
        if (params.height != commentHeight || params.bottomMargin != bottomMargin) {
            params.height = commentHeight
            params.bottomMargin = bottomMargin
            messageListView.layoutParams = params
        }
        messageListView.setVisibleHeight(if (isComposerPresented) null else layout.visibleCommentHeight)
        updateCommentWidth()

        val welcomeParams = audienceWelcomeView.layoutParams as MarginLayoutParams
        val welcomeBottomMargin = height - normalBottom - layout.welcomeBottomOffset
        if (welcomeParams.bottomMargin != welcomeBottomMargin) {
            welcomeParams.bottomMargin = welcomeBottomMargin
            audienceWelcomeView.layoutParams = welcomeParams
        }
        if (topBoundary == null) {
            if (audienceWelcomeView.clipBounds != null) audienceWelcomeView.clipBounds = null
        } else {
            val welcomeTop = height - welcomeBottomMargin - welcomeParams.height
            welcomeClipBounds.set(
                0, (topBoundary - welcomeTop).coerceIn(0, welcomeParams.height), width, welcomeParams.height,
            )
            if (audienceWelcomeView.clipBounds != welcomeClipBounds) audienceWelcomeView.clipBounds = welcomeClipBounds
        }
        giftDisplayView.updateNoticeLayout(layout.giftNoticeBottom, topBoundary)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

}

/**
 * Vertical dim above the video so the header and the bottom toolbar stay readable.
 * Inflated from the living layout, which selects the edge through `android:tag`.
 */
class LivingScrimView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val direction = attrs?.getAttributeValue(ANDROID_NAMESPACE, "tag") ?: "top"
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        val edgeColor = ContextCompat.getColor(
            context,
            if (direction == "bottom") {
                R.color.livekit_pusher_living_scrim_bottom
            } else {
                R.color.livekit_pusher_living_scrim_top
            },
        )
        val colors = if (direction == "bottom") {
            intArrayOf(Color.TRANSPARENT, edgeColor)
        } else {
            intArrayOf(edgeColor, Color.TRANSPARENT)
        }
        paint.shader = LinearGradient(
            0f,
            0f,
            0f,
            height.toFloat(),
            colors,
            null,
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private companion object {
        const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    }
}
