package com.trtc.uikit.roomkit.inroom.features.roomview

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.inroom.features.device.micbutton.RoomMicLevelView
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.NetworkInfo
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipant
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantState
import io.trtc.tuikit.atomicxcore.api.room.RoomParticipantStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

class RoomView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val recyclerView: RecyclerView by lazy { findViewById(R.id.room_pager) }
    private val emptyView: TextView by lazy { findViewById(R.id.empty_text) }
    private val pageIndicator: RoomPageIndicatorView by lazy { findViewById(R.id.page_indicator) }

    private val flowLayout = RoomParticipantLayout()
    private val participantAdapter = RoomParticipantAdapter(::configure, ::decidePlayablePage)
    private val floatingView = RoomParticipantFloatView(context)

    private var boundState: RoomParticipantState? = null
    private var targetPageKey: String? = null
    private var speakerID: String? = null
    private var speakerSilentSinceMs: Long? = null

    private var pageBeforeDrag = 0
    private var reportedPageIndex = 0
    private var isUserSwiping = false

    private var floatingParticipant: RoomParticipant? = null
    private var localParticipantID: String? = null
    private var volumes: Map<String, Int> = emptyMap()
    private var networkQualities: Map<String, NetworkInfo> = emptyMap()
    private var pageKeys: List<String> = emptyList()
    private var playingPageKey: String? = null

    private var subscribeJob: Job? = null
    private var touchStartX = 0f
    private var touchStartY = 0f
    private var touchOnControl = false

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_room_view, this, true)
        recyclerView.layoutManager = flowLayout
        recyclerView.adapter = participantAdapter
        recyclerView.itemAnimator = null
        recyclerView.overScrollMode = OVER_SCROLL_NEVER
        recyclerView.onFlingListener = object : RecyclerView.OnFlingListener() {
            override fun onFling(velocityX: Int, velocityY: Int): Boolean {
                scrollToPageInternal(flowLayout.targetPageForFling(velocityX), true)
                return true
            }
        }
        pageIndicator.onPreviousPage = { scrollToPage(currentPageIndex - 1) }
        pageIndicator.onNextPage = { scrollToPage(currentPageIndex + 1) }
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val index = currentPageIndex
                if (index == reportedPageIndex) return
                reportedPageIndex = index
                updatePageIndicator()
                decidePlayablePage()
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                when (newState) {
                    RecyclerView.SCROLL_STATE_DRAGGING -> {
                        isUserSwiping = true
                        pageBeforeDrag = currentPageIndex
                        decidePlayablePage()
                    }
                    RecyclerView.SCROLL_STATE_IDLE -> {
                        if (isUserSwiping) {
                            scrollToPageInternal(currentPageIndex, true)
                            if (currentPageIndex != pageBeforeDrag) pageIndicator.show()
                            isUserSwiping = false
                        }
                        decidePlayablePage()
                    }
                }
            }
        })
    }

    fun init(roomID: String) {
        if (roomID.isBlank()) return
        updateState(RoomParticipantStore.create(roomID).state)
    }

    internal fun updateState(state: RoomParticipantState) {
        subscribeJob?.cancel()
        boundState = state
        targetPageKey = null
        speakerID = null
        speakerSilentSinceMs = null
        flowLayout.floatingPosition = RoomParticipantLayout.FloatingWindowPosition()
        setPlayingPage(null)
        networkQualities = emptyMap()
        applyVideo(emptyList(), null, null, null, emptyMap())
        emptyView.visibility = VISIBLE
        updatePageIndicator()
        if (isAttachedToWindow) observeState(state)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
        boundState?.let(::observeState)
        showTargetPage()
        decidePlayablePage()
    }

    private fun applyTheme() {
        emptyView.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
    }

    override fun onDetachedFromWindow() {
        subscribeJob?.cancel()
        subscribeJob = null
        removeCallbacks(syncPlaybackRunnable)
        setPlayingPage(null)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        decidePlayablePage()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        decidePlayablePage()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val draggingFrame = if (floatingView.parent === this && floatingView.isDragging) {
            intArrayOf(floatingView.left, floatingView.top, floatingView.right, floatingView.bottom)
        } else {
            null
        }
        super.onLayout(changed, left, top, right, bottom)
        if (draggingFrame != null) {
            layoutFloating(draggingFrame[0], draggingFrame[1], draggingFrame[2], draggingFrame[3])
        } else {
            updateFloatingFrame()
        }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeState(state: RoomParticipantState) {
        subscribeJob?.cancel()
        subscribeJob = CoroutineScope(Dispatchers.Main).launch {
            val volumes = state.speakingUsers.sample(RoomMicLevelView.UPDATE_INTERVAL_MS.milliseconds)
            val networkQualities = state.networkQualities.sample(RoomMicLevelView.UPDATE_INTERVAL_MS.milliseconds)
            combine(
                state.participantList,
                state.participantWithScreen,
                state.localParticipant,
                volumes,
            ) { participants, screenParticipant, localParticipant, volumes ->
                val merged = volumes.toMutableMap()
                localParticipant?.userID?.takeIf { it.isNotBlank() }?.let { id ->
                    volumes[LOCAL_VOLUME_KEY]?.let { merged[id] = it }
                }
                updatePages(participants, screenParticipant, localParticipant, merged)
            }.collect()
            launch {
                networkQualities.collect { qualities ->
                    this@RoomView.networkQualities = qualities
                    refreshVisibleCells()
                }
            }
        }
    }

    private fun updatePages(
        participants: List<RoomParticipant>,
        screenParticipant: RoomParticipant?,
        localParticipant: RoomParticipant?,
        volumes: Map<String, Int>,
    ) {
        val validLocal = localParticipant?.takeIf { it.userID.isNotBlank() }
        val speaker = selectSpeaker(participants, validLocal, volumes)
        speakerID = speaker?.userID
        val members = participants.filter { it.userID.isNotBlank() }.distinctBy { it.userID }
        val screen = screenParticipant?.takeIf { it.userID.isNotBlank() }
        val floating = if (screen == null) null else speaker ?: validLocal

        decideTargetPage(makePageKeys(members, screen))
        applyVideo(members, screen, floating, validLocal?.userID, volumes)
        configureFloating()
    }

    private fun makePageKeys(participants: List<RoomParticipant>, screen: RoomParticipant?): List<String> {
        val screenKeys = screen?.let { listOf("screen:${it.userID}") } ?: emptyList()
        val pageCount = (participants.size + RoomParticipantLayout.PAGE_CAPACITY - 1) / RoomParticipantLayout.PAGE_CAPACITY
        return screenKeys + (0 until pageCount).map { "participants:$it" }
    }

    private fun decideTargetPage(nextKeys: List<String>) {
        val previousKeys = pageKeys
        if (previousKeys == nextKeys) return

        val startedSharing = nextKeys.firstOrNull()?.startsWith("screen:") == true &&
            nextKeys.firstOrNull() != previousKeys.firstOrNull()
        if (startedSharing) {
            targetPageKey = nextKeys.firstOrNull()
            flowLayout.floatingPosition = RoomParticipantLayout.FloatingWindowPosition()
            return
        }

        val currentPageKey = previousKeys.getOrNull(currentPageIndex)
        val keyToKeep = targetPageKey ?: currentPageKey
        val matchingIndex = nextKeys.indexOfFirst { it == keyToKeep }
        val targetIndex = if (matchingIndex >= 0) matchingIndex else currentPageIndex.coerceAtMost((nextKeys.size - 1).coerceAtLeast(0))
        val nextTargetPageKey = nextKeys.getOrNull(targetIndex)
        targetPageKey = nextTargetPageKey?.takeIf { it != currentPageKey }
    }

    private fun showTargetPage() {
        val key = targetPageKey ?: return
        recyclerView.doOnPreDraw {
            targetPageKey = null
            val index = pageKeys.indexOfFirst { it == key }
            if (index >= 0) scrollToPageInternal(index, false)
            updatePageIndicator()
            decidePlayablePage()
        }
    }

    private fun applyVideo(
        nextParticipants: List<RoomParticipant>,
        screen: RoomParticipant?,
        floating: RoomParticipant?,
        localParticipantID: String?,
        volumes: Map<String, Int>,
    ) {
        val nextPageKeys = makePageKeys(nextParticipants, screen)
        this.localParticipantID = localParticipantID
        this.volumes = volumes
        if (!nextPageKeys.contains(playingPageKey)) setPlayingPage(null)
        floatingParticipant = floating
        pageKeys = nextPageKeys

        if (floating == null) {
            floatingView.release()
            if (floatingView.parent === this) removeView(floatingView)
        }

        participantAdapter.submit(nextParticipants, screen, localParticipantID) {
            flowLayout.update(nextParticipants.size, screen != null, floating != null)
            refreshVisibleCells()
            emptyView.visibility = if (flowLayout.pageCount > 0) GONE else VISIBLE
            updatePageIndicator()
            showTargetPage()
            decidePlayablePage()
        }
    }

    private fun refreshVisibleCells() {
        for (index in 0 until recyclerView.childCount) {
            val cell = recyclerView.getChildAt(index) as? RoomParticipantCell ?: continue
            val position = recyclerView.getChildAdapterPosition(cell)
            if (position != RecyclerView.NO_POSITION) configure(cell, position)
        }
    }

    private fun isPlayingPosition(position: Int): Boolean {
        val page = flowLayout.pageIndexForPosition(position)
        return pageKeys.getOrNull(page) == playingPageKey
    }

    private fun setPlayingPage(pageKey: String?) {
        playingPageKey = pageKey
        syncPlayback()
    }

    private fun syncPlayback() {
        for (index in 0 until recyclerView.childCount) {
            val cell = recyclerView.getChildAt(index) as? RoomParticipantCell ?: continue
            val position = recyclerView.getChildAdapterPosition(cell)
            if (position == RecyclerView.NO_POSITION) continue
            cell.setPlaying(playingPageKey != null && isPlayingPosition(position))
        }
        updateFloatingVisibility()
        val floatingPageKey = pageKeys.firstOrNull { it.startsWith("screen:") }
        floatingView.setPlaying(floatingView.visibility == VISIBLE && floatingPageKey == playingPageKey)
    }

    private fun configureFloating() {
        val participant = floatingParticipant ?: return
        val needsInitialLayout = floatingView.parent !== this
        if (needsInitialLayout) {
            addView(floatingView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        floatingView.bind(
            participant,
            localParticipantID,
            volumes[participant.userID] ?: 0,
            networkQualities[participant.userID]?.quality,
        )
        if (floatingView.onFloatingPan == null) {
            floatingView.onFloatingPan = { action, translationX, translationY ->
                flowLayout.handleFloatingPan(floatingView, action, translationX, translationY)
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    requestLayout()
                }
            }
        }
        updateFloatingVisibility()
        if (needsInitialLayout) requestLayout()
    }

    private fun updateFloatingVisibility() {
        val floatingPageKey = pageKeys.firstOrNull { it.startsWith("screen:") }
        val isScreenPage = floatingPageKey != null && pageKeys.getOrNull(currentPageIndex) == floatingPageKey
        floatingView.visibility = if (floatingView.parent === this && isScreenPage) VISIBLE else GONE
    }

    private fun updateFloatingFrame() {
        if (floatingView.parent !== this || floatingView.isDragging) return
        val frame = flowLayout.floatingFrame()
        if (frame.width() <= 0f || frame.height() <= 0f) return
        val width = frame.width().toInt()
        val height = frame.height().toInt()
        val params = floatingView.layoutParams
        if (params.width != width || params.height != height) {
            params.width = width
            params.height = height
            floatingView.layoutParams = params
        }
        layoutFloating(frame.left.toInt(), frame.top.toInt(), frame.right.toInt(), frame.bottom.toInt())
    }

    private fun layoutFloating(left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        floatingView.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        floatingView.layout(left, top, right, bottom)
    }

    private fun configure(cell: RoomParticipantCell, position: Int) {
        val participant = participantAdapter.participantAt(position) ?: return
        cell.bind(
            participant,
            localParticipantID,
            volumes[participant.userID] ?: 0,
            networkQualities[participant.userID]?.quality,
        )
        cell.setPlaying(playingPageKey != null && isPlayingPosition(position))
    }

    private val currentPageIndex: Int
        get() = flowLayout.currentPageIndex()

    private fun updatePageIndicator() {
        pageIndicator.update(currentPageIndex, flowLayout.pageCount)
    }

    private fun scrollToPage(index: Int) {
        pageIndicator.show()
        decidePlayablePage()
        scrollToPageInternal(index, true)
    }

    private fun scrollToPageInternal(index: Int, animated: Boolean) {
        val target = flowLayout.offsetForPage(index)
        val delta = target - flowLayout.currentScrollOffset
        if (delta == 0) return
        if (animated) recyclerView.smoothScrollBy(delta, 0) else recyclerView.scrollBy(delta, 0)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchStartX = event.x
                touchStartY = event.y
                touchOnControl = hitClickableChild(this, event.x, event.y)
            }
            MotionEvent.ACTION_UP -> {
                val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
                val moved = abs(event.x - touchStartX) > slop || abs(event.y - touchStartY) > slop
                if (!moved && !touchOnControl) pageIndicator.handleStageTap()
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun hitClickableChild(root: View, x: Float, y: Float): Boolean {
        if (x < 0f || y < 0f || x >= root.width || y >= root.height) return false
        if (root.isClickable) return true
        if (root is ViewGroup) {
            for (index in root.childCount - 1 downTo 0) {
                val child = root.getChildAt(index)
                if (hitClickableChild(child, x - child.left, y - child.top)) return true
            }
        }
        return false
    }

    private fun decidePlayablePage() {
        removeCallbacks(syncPlaybackRunnable)
        post(syncPlaybackRunnable)
    }

    private val syncPlaybackRunnable = Runnable {
        val isPageReady = targetPageKey == null
        val isViewVisible = isAttachedToWindow && isShown && windowVisibility == VISIBLE
        val hasActiveSubscription = subscribeJob?.isActive == true
        val currentKey = pageKeys.getOrNull(currentPageIndex)
        setPlayingPage(if (isPageReady && isViewVisible && hasActiveSubscription) currentKey else null)
    }

    private fun selectSpeaker(
        participants: List<RoomParticipant>,
        localParticipant: RoomParticipant?,
        volumes: Map<String, Int>,
    ): RoomParticipant? {
        val candidates = (participants + listOfNotNull(localParticipant))
            .filter { it.userID.isNotBlank() }
            .distinctBy { it.userID }
            .filter { it.microphoneStatus == DeviceStatus.ON }

        val current = candidates.firstOrNull { it.userID == speakerID }
        val loudest = candidates
            .filter { (volumes[it.userID] ?: 0) > 0 }
            .maxByOrNull { volumes[it.userID] ?: 0 }

        if (current != null && (volumes[current.userID] ?: 0) > 0) {
            speakerSilentSinceMs = null
            return current
        }
        if (current != null) {
            if (loudest == null) {
                speakerSilentSinceMs = null
                return current
            }
            val now = SystemClock.elapsedRealtime()
            val since = speakerSilentSinceMs ?: now.also { speakerSilentSinceMs = it }
            if (now - since < SPEAKER_HOLD_MS) return current
            speakerSilentSinceMs = null
            return loudest
        }
        return loudest
    }

    companion object {
        private const val SPEAKER_HOLD_MS = 1000L
        private const val LOCAL_VOLUME_KEY = ""
    }
}
