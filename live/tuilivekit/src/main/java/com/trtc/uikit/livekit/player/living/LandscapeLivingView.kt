package com.trtc.uikit.livekit.player.living

import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.barrage.BarrageInputView
import com.trtc.uikit.livekit.common.barrage.BarrageStreamView
import com.trtc.uikit.livekit.common.barrage.BarrageUIStore
import com.trtc.uikit.livekit.common.gift.GiftBarrageStore
import com.trtc.uikit.livekit.common.gift.send.GiftSendPanelView
import com.trtc.uikit.livekit.common.like.LikeAnimationView
import com.trtc.uikit.livekit.common.like.LikeUIStore
import com.trtc.uikit.livekit.common.setDebounceClickListener
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.player.living.hostinfo.HostInfoView
import com.trtc.uikit.livekit.player.living.more.QualityPanel
import io.trtc.tuikit.atomicxcore.api.live.AtomicPlayer
import io.trtc.tuikit.atomicxcore.api.live.LiveInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.collections.plusAssign

class LandscapeLivingView(context: Context) : FrameLayout(context) {

    var onExitLandscape: (() -> Unit)? = null
    var player: AtomicPlayer? = null

    /** Same member shape as the portrait LivingView; ready before landscape is entered. */
    private var liveInfo: LiveInfo? = null
    private var qualityPanel: QualityPanel? = null

    /** Panels and stores are owned by the landscape view itself. */
    private val commentComposerView = BarrageInputView(context)
    private val barrageStore = BarrageUIStore(context)
    private val giftBarrageStore = GiftBarrageStore()
    private var activatedLiveID = ""
    private var lifecycleOwner: LifecycleOwner? = null
    private val lifecycleObserver = LifecycleEventObserver { _, _ -> updateGiftBarrageCollection() }
    private val likeUIStore: LikeUIStore

    val drawerContainer: FrameLayout

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideControlsTask = Runnable { applyControlsVisibility(false) }
    private val topBar: LinearLayout
    private val bottomBar: LinearLayout
    private val likeAnimationView: LikeAnimationView
    private val likeView: ImageView
    private val hostInfoView: HostInfoView
    private val barrageToggle: ImageView
    private val commentEntryContainer: View
    private val danmakuSettings: View
    private val messageListView: BarrageStreamView
    private var commentScope: CoroutineScope? = null
    private var barrageEnabled = true
    private val gradientLayers = mutableListOf<View>()
    private var giftPanelShown = false
    private var controlsVisible = true

    init {
        LayoutInflater.from(context).inflate(R.layout.livekit_player_landscape_overlay, this, true)
        drawerContainer = findViewById(R.id.livekit_landscape_drawer)
        messageListView = findViewById(R.id.livekit_landscape_message_list)
        drawerContainer.layoutParams = (drawerContainer.layoutParams as LayoutParams).apply {
            width = LayoutParams.MATCH_PARENT
        }
        drawerContainer.addView(commentComposerView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        commentComposerView.visibility = GONE
        commentComposerView.onSend = { text -> barrageStore.sendComment(text) }
        commentComposerView.onPresentationChanged = { isPresented, _, _ ->
            if (!isPresented) drawerContainer.visibility = GONE
        }
        topBar = findViewById(R.id.livekit_landscape_top_bar)
        bottomBar = findViewById(R.id.livekit_landscape_bottom_bar)
        hostInfoView = findViewById(R.id.livekit_landscape_host_info)
        barrageToggle = findViewById(R.id.livekit_landscape_danmaku_toggle)
        likeView = findViewById(R.id.livekit_landscape_like)
        gradientLayers += findViewById<View>(R.id.livekit_landscape_top_gradient)
        gradientLayers += findViewById<View>(R.id.livekit_landscape_bottom_gradient)
        likeAnimationView = findViewById(R.id.livekit_overlay_like_animation)
        likeUIStore = LikeUIStore { count -> likeAnimationView.emit(count) }
        likeAnimationView.setLikeStore(likeUIStore)
        findViewById<View>(R.id.livekit_landscape_back).setDebounceClickListener { onExitLandscape?.invoke() }
        findViewById<View>(R.id.livekit_landscape_quality).setDebounceClickListener { openQualityPanel() }
        findViewById<View>(R.id.livekit_landscape_comment_entry).setDebounceClickListener { openComment() }
        findViewById<View>(R.id.livekit_landscape_comment_emoji)
            .setDebounceClickListener { openComment(emojiDirectly = true) }
        barrageToggle.setDebounceClickListener { toggleBarrage() }
        commentEntryContainer = findViewById(R.id.livekit_landscape_comment_entry_container)
        danmakuSettings = findViewById(R.id.livekit_landscape_danmaku_settings)
        danmakuSettings.setDebounceClickListener { showStayTuned() }
        findViewById<View>(R.id.livekit_landscape_gift).setDebounceClickListener { openGift() }
        likeView.setDebounceClickListener { sendLike() }
        setDebounceClickListener { toggleControls() }
        showControls()
    }

    private fun openQualityPanel() {
        val player = player ?: return
        val liveID = liveInfo?.liveID ?: return
        val panel = qualityPanel ?: QualityPanel(context, player, liveID, landscape = true).also { qualityPanel = it }
        panel.refresh()
        panel.show()
    }

    private fun openComment(emojiDirectly: Boolean = false) {
        GiftSendPanelView.Companion.dismiss()
        drawerContainer.visibility = VISIBLE
        commentComposerView.show(emojiDirectly, landscape = true)
    }

    private fun openGift() {
        commentComposerView.dismiss()
        commentComposerView.visibility = GONE
        drawerContainer.visibility = GONE
        val info = liveInfo ?: return
        GiftSendPanelView.Companion.show(
            context,
            info.liveID,
            hostUserID = info.liveOwner.userID,
            landscape = true,
            onDismiss = { onGiftPanelDismissed() },
        )
        giftPanelShown = true
        mainHandler.removeCallbacks(hideControlsTask)
        applyControlsVisibility(controlsVisible)
    }

    private fun onGiftPanelDismissed() {
        if (!giftPanelShown) return
        giftPanelShown = false
        applyControlsVisibility(controlsVisible)
        scheduleControlsHide()
    }

    private fun sendLike() {
        val buttonLocation = IntArray(2)
        val canvasLocation = IntArray(2)
        likeView.getLocationInWindow(buttonLocation)
        getLocationInWindow(canvasLocation)
        likeAnimationView.showButtonLike(
            PointF(
                (buttonLocation[0] - canvasLocation[0]) + likeView.width / 2f,
                (buttonLocation[1] - canvasLocation[1]).toFloat(),
            )
        )
        likeUIStore.sendLike()
    }

    private fun toggleBarrage() {
        barrageEnabled = !barrageEnabled
        barrageToggle.setImageResource(
            if (barrageEnabled) R.drawable.livekit_barrage_toggle_on
            else R.drawable.livekit_barrage_toggle_off
        )
        val visibility = if (barrageEnabled) VISIBLE else GONE
        commentEntryContainer.visibility = visibility
        danmakuSettings.visibility = visibility
        messageListView.visibility = visibility
    }

    private fun showStayTuned() {
        LiveToast.show(context, context.getString(R.string.livekit_stay_tuned))
    }

    fun bindHostInfo(liveInfo: LiveInfo) {
        val liveIDChanged = this.liveInfo?.liveID != liveInfo.liveID
        this.liveInfo = liveInfo
        hostInfoView.bind(liveInfo)
        hostInfoView.activateLikeCount(liveInfo.liveID)
        if (!liveIDChanged && commentScope != null) {
            updateGiftBarrageCollection()
            return
        }
        activatedLiveID = ""
        giftBarrageStore.deactivate()
        commentScope?.cancel()
        val liveID = liveInfo.liveID
        commentComposerView.bind(liveID)
        barrageStore.activate(liveID, liveInfo.liveOwner?.userID.orEmpty())
        likeUIStore.setLiveID(liveID)
        commentScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope ->
            scope.launch {
                barrageStore.state.collectLatest { state ->
                    if (this@LandscapeLivingView.liveInfo?.liveID == liveID && state.liveID == liveID) {
                        renderComments(state.comments)
                    }
                }
            }
            scope.launch {
                giftBarrageStore.giftBarrages.collectLatest { gift ->
                    if (activatedLiveID == liveID && this@LandscapeLivingView.liveInfo?.liveID == liveID) {
                        barrageStore.appendGiftComment(gift)
                    }
                }
            }
        }
        updateGiftBarrageCollection()
    }

    private fun updateGiftBarrageCollection() {
        val liveID = liveInfo?.liveID.orEmpty()
        if (!isAttachedToWindow || !isShown || windowVisibility != VISIBLE || liveID.isEmpty()) {
            activatedLiveID = ""
            giftBarrageStore.deactivate()
            return
        }
        if (activatedLiveID != liveID) {
            giftBarrageStore.activate(liveID)
            activatedLiveID = liveID
        }
        giftBarrageStore.setApplicationActive(
            lifecycleOwner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true,
        )
    }

    private fun renderComments(comments: List<BarrageUIStore.Comment>) {
        val announcement = BarrageStreamView.Message(
            id = "player-system-announcement",
            userName = "",
            content = context.getString(R.string.livekit_player_system_announcement),
            level = 0,
            isSystemAnnouncement = true,
        )
        messageListView.bind(listOf(announcement) + comments.map { comment ->
            BarrageStreamView.Message(
                id = comment.id,
                userName = comment.senderName,
                content = comment.text,
                level = comment.level,
                role = comment.role,
                gift = comment.gift,
            )
        })
        messageListView.visibility = if (barrageEnabled) VISIBLE else GONE
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) scheduleControlsHide()
        return super.dispatchTouchEvent(event)
    }

    fun showControls() {
        applyControlsVisibility(true)
        scheduleControlsHide()
    }

    fun hideControls() {
        mainHandler.removeCallbacks(hideControlsTask)
        applyControlsVisibility(false)
    }

    fun closePanel() {
        commentComposerView.dismiss()
        commentComposerView.visibility = GONE
        GiftSendPanelView.Companion.dismiss()
        qualityPanel?.dismiss()
        drawerContainer.visibility = GONE
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lifecycleOwner = findViewTreeLifecycleOwner()
        lifecycleOwner?.lifecycle?.addObserver(lifecycleObserver)
        liveInfo?.let(::bindHostInfo)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) updateGiftBarrageCollection()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow) updateGiftBarrageCollection()
    }

    override fun onDetachedFromWindow() {
        activatedLiveID = ""
        giftBarrageStore.deactivate()
        lifecycleOwner?.lifecycle?.removeObserver(lifecycleObserver)
        lifecycleOwner = null
        mainHandler.removeCallbacks(hideControlsTask)
        commentScope?.cancel()
        commentScope = null
        barrageStore.deactivate()
        likeUIStore.release()
        GiftSendPanelView.Companion.dismiss()
        qualityPanel?.dismiss()
        super.onDetachedFromWindow()
    }

    private fun toggleControls() {
        if (giftPanelShown) return
        if (controlsVisible) hideControls() else showControls()
    }

    private fun scheduleControlsHide() {
        mainHandler.removeCallbacks(hideControlsTask)
        if (giftPanelShown) return
        mainHandler.postDelayed(hideControlsTask, 4000L)
    }

    private fun applyControlsVisibility(visible: Boolean) {
        controlsVisible = visible
        val alpha = if (visible && !giftPanelShown) 1f else 0f
        topBar.alpha = alpha
        bottomBar.alpha = alpha
        val interactive = visible && !giftPanelShown
        setBarInteractive(topBar, interactive)
        setBarInteractive(bottomBar, interactive)
        gradientLayers.forEach { it.alpha = alpha }
    }

    private fun setBarInteractive(view: View, interactive: Boolean) {
        view.isEnabled = interactive
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                setBarInteractive(view.getChildAt(index), interactive)
            }
        }
    }
}