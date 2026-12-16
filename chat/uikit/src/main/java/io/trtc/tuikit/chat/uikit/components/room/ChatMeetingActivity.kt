package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import kotlin.math.abs
import kotlinx.coroutines.launch

public class ChatMeetingActivity : AppCompatActivity() {

    private var sessionMessage: ChatMeetingMessage? = null
    private var rootContainer: FrameLayout? = null
    private var createsRoom = false
    private var initialized = false
    private var restoringHost = false
    private var closing = false
    private var slidingOut = false
    private var closeAfterSlide = false
    private var hostLossReported = false
    private var accountID = ""
    private var accountGeneration = INVALID_ACCOUNT_GENERATION
    private var edgeVelocity: VelocityTracker? = null
    private var edgeStartX = 0f
    private var edgeStartY = 0f
    private var edgeGestureIntercepted = false
    private val edgeTouchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    internal val isStarted: Boolean get() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWindow()
        onBackPressedDispatcher.addCallback(this) {
            val message = sessionMessage ?: return@addCallback
            if (isCurrentSession(message) && ChatMeetingCoordinator.snapshot(message).joined) {
                ChatMeetingCoordinator.minimize(this@ChatMeetingActivity)
            }
        }
        val message = decodeIntent(intent)
        accountID = intent.getStringExtra(EXTRA_ACCOUNT_ID).orEmpty()
        accountGeneration = intent.getLongExtra(EXTRA_ACCOUNT_GENERATION, INVALID_ACCOUNT_GENERATION)
        if (message == null || !isCurrentSession(message)) {
            forceClose()
            return
        }
        sessionMessage = ChatMeetingCoordinator.sessionMessage ?: message
        createsRoom = ChatMeetingCoordinator.createsRoom
        if (intent.getBooleanExtra(EXTRA_CREATES_ROOM, false) != createsRoom) {
            forceClose()
            return
        }
        if (savedInstanceState?.getBoolean(STATE_INITIALIZED) == true && !ChatMeetingCoordinator.hasActiveMembership(message)) {
            ChatMeetingCoordinator.attachHost(this, message)
            closeLostHost()
            return
        }
        restoringHost = ChatMeetingCoordinator.snapshot(message).joined
        ChatMeetingCoordinator.attachHost(this, message)
        requestMeetingView(message)
    }

    private fun configureWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
    }

    private fun requestMeetingView(message: ChatMeetingMessage) {
        val behavior = when {
            restoringHost || ChatMeetingCoordinator.hasActiveMembership(message) || ChatMeetingCoordinator.attachesToJoinedRoom ->
                ChatRoomBehavior.ATTACH_TO_JOINED
            createsRoom -> ChatRoomBehavior.CREATE_AND_JOIN
            else -> ChatRoomBehavior.JOIN
        }
        lifecycleScope.launch {
            val content = ChatRoomEventPublisher.requestMeetingView(
                host = this@ChatMeetingActivity, roomID = message.roomID, title = message.title,
                behavior = behavior, restoring = restoringHost,
            )
            if (closing || isFinishing || isDestroyed || !isCurrentSession(message)) return@launch
            if (content == null) ChatMeetingCoordinator.onMeetingViewUnavailable(this@ChatMeetingActivity)
            else attachMeetingView(content)
        }
    }

    private fun attachMeetingView(content: ChatRoomViewContent) {
        val root = FrameLayout(this).apply {
            setBackgroundColor(content.backgroundColor)
            visibility = if (createsRoom && !restoringHost) View.INVISIBLE else View.VISIBLE
            isSaveEnabled = false
        }
        val meeting = content.view.apply { isSaveEnabled = false }
        root.addView(meeting, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        rootContainer = root
        setContentView(root)
        if (!createsRoom) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        meeting.doOnAttach { attached -> attached.post { initializeMeeting(content) } }
    }

    private fun initializeMeeting(content: ChatRoomViewContent) {
        val message = sessionMessage ?: return
        if (initialized || closing || isFinishing || isDestroyed || !content.view.isAttachedToWindow) return
        if (!isCurrentSession(message)) {
            forceClose()
            return
        }
        if (ChatMeetingCoordinator.snapshot(message).joined && !ChatMeetingCoordinator.hasActiveMembership(message)) {
            closeLostHost()
            return
        }
        initialized = true
        content.initialize(content.view)
    }

    public override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val incoming = decodeIntent(intent) ?: return
        val current = sessionMessage ?: return
        if (!isCurrentSession(current)) {
            forceClose()
            return
        }
        if (!sameMeeting(current, incoming) || intent.getStringExtra(EXTRA_ACCOUNT_ID) != accountID
            || intent.getLongExtra(EXTRA_ACCOUNT_GENERATION, INVALID_ACCOUNT_GENERATION) != accountGeneration
        ) return
        setIntent(intent)
        if (hasWindowFocus()) ChatMeetingCoordinator.onMeetingHostVisible(this)
    }

    public override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        val message = sessionMessage ?: return
        if (hasFocus && isCurrentSession(message)) ChatMeetingCoordinator.onMeetingHostVisible(this)
    }

    public override fun onStop() {
        super.onStop()
        ChatMeetingCoordinator.onMeetingHostStopped(this)
    }

    public fun showMeeting() {
        val message = sessionMessage ?: return
        if (closing || isFinishing || isDestroyed || !isCurrentSession(message)
            || !ChatMeetingCoordinator.snapshot(message).joined
        ) return
        cancelSlideOut()
        rootContainer?.visibility = View.VISIBLE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    public fun minimizeToChat() {
        if (closing || slidingOut || isFinishing || isDestroyed) return
        slideOutToRight {
            if (!closing && !isFinishing && !isDestroyed) {
                rootContainer?.visibility = View.INVISIBLE
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                moveTaskToBack(true)
            }
        }
    }

    public override fun finish() {
        if (closing) return
        if (ChatMeetingCoordinator.onHostClose(this)) forceClose(animated = true)
    }

    public fun forceClose(animated: Boolean = false) {
        if (closing || isFinishing || isDestroyed) return
        closing = true
        if (animated && slidingOut) {
            closeAfterSlide = true
        } else if (animated) {
            slideOutToRight(::finishWindow)
        } else {
            cancelSlideOut()
            finishWindow()
        }
    }

    private fun slideOutToRight(onEnd: () -> Unit) {
        val root = rootContainer
        if (root == null || !root.isShown || !root.isAttachedToWindow || !hasWindowFocus() || root.width <= 0) {
            onEnd()
            return
        }
        slidingOut = true
        root.animate().translationX(root.width.toFloat())
            .setDuration(EXIT_DURATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                slidingOut = false
                if (closeAfterSlide) {
                    closeAfterSlide = false
                    finishWindow()
                } else {
                    onEnd()
                    if (!closing) root.translationX = 0f
                }
            }
            .start()
    }

    private fun cancelSlideOut() {
        slidingOut = false
        closeAfterSlide = false
        rootContainer?.let { root ->
            root.animate().cancel()
            root.translationX = 0f
        }
    }

    @Suppress("DEPRECATION")
    private fun finishWindow() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        super.finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overridePendingTransition(0, 0)
        }
    }

    public override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_INITIALIZED, initialized)
        super.onSaveInstanceState(outState)
    }

    public override fun onDestroy() {
        cancelSlideOut()
        recycleEdgeVelocity()
        super.onDestroy()
        if (!hostLossReported) ChatMeetingCoordinator.onHostDestroyed(this, isChangingConfigurations)
    }

    private fun closeLostHost() {
        if (hostLossReported) return
        hostLossReported = true
        ChatMeetingCoordinator.onHostDestroyed(this, false)
        forceClose()
    }

    public override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (closing || slidingOut) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            recycleEdgeVelocity()
            if (canStartEdgeGesture(event)) {
                edgeStartX = event.rawX
                edgeStartY = event.rawY
                edgeVelocity = VelocityTracker.obtain()
            }
        }
        edgeVelocity?.addMovement(event)
        if (event.actionMasked == MotionEvent.ACTION_MOVE && shouldInterceptEdgeGesture(event)) {
            if (!edgeGestureIntercepted) dispatchChildCancel(event)
            edgeGestureIntercepted = true
        }
        val intercepted = edgeGestureIntercepted
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val minimize = isCompletedEdgeGesture(event)
            if (minimize && !intercepted) dispatchChildCancel(event)
            recycleEdgeVelocity()
            if (minimize) {
                ChatMeetingCoordinator.minimize(this)
                return true
            }
        } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            recycleEdgeVelocity()
        } else if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            edgeVelocity?.recycle()
            edgeVelocity = null
        }
        return intercepted || super.dispatchTouchEvent(event)
    }

    private fun dispatchChildCancel(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private fun shouldInterceptEdgeGesture(event: MotionEvent): Boolean {
        if (edgeVelocity == null || event.pointerCount != 1 || !isMeetingRootVisible()) return false
        val distanceX = event.rawX - edgeStartX
        return distanceX > edgeTouchSlop && distanceX > abs(event.rawY - edgeStartY)
    }

    private fun canStartEdgeGesture(event: MotionEvent): Boolean {
        if (!isMeetingRootVisible()) return false
        val root = rootContainer ?: return false
        val position = IntArray(2)
        root.getLocationOnScreen(position)
        val distance = event.rawX - position[0]
        return distance >= 0f && distance <= EDGE_WIDTH_DP * resources.displayMetrics.density
    }

    private fun isCompletedEdgeGesture(event: MotionEvent): Boolean {
        val velocity = edgeVelocity ?: return false
        if (!isMeetingRootVisible()) return false
        val distanceX = event.rawX - edgeStartX
        val distanceY = abs(event.rawY - edgeStartY)
        val density = resources.displayMetrics.density
        if (distanceX <= distanceY) return false
        if (distanceX >= MINIMUM_SWIPE_DISTANCE_DP * density) return true
        velocity.computeCurrentVelocity(VELOCITY_UNITS)
        return distanceX >= MINIMUM_FLING_DISTANCE_DP * density
            && velocity.xVelocity >= MINIMUM_FLING_VELOCITY_DP * density
    }

    private fun isMeetingRootVisible(): Boolean {
        val message = sessionMessage ?: return false
        val root = rootContainer ?: return false
        val content = findViewById<ViewGroup>(android.R.id.content) ?: return false
        return !closing && !isFinishing && hasWindowFocus()
            && root.visibility == View.VISIBLE && root.isAttachedToWindow
            && content.childCount == 1 && content.getChildAt(0) === root && root.childCount > 0
            && isCurrentSession(message) && ChatMeetingCoordinator.snapshot(message).joined
    }

    private fun recycleEdgeVelocity() {
        edgeVelocity?.recycle()
        edgeVelocity = null
        edgeGestureIntercepted = false
    }

    private fun isCurrentSession(message: ChatMeetingMessage): Boolean {
        val current = ChatMeetingCoordinator.sessionMessage ?: return false
        val loggedInID = LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty()
        return !closing && accountID.isNotEmpty() && accountID == loggedInID
            && accountGeneration == ChatMeetingCoordinator.accountGeneration.toLong()
            && sameMeeting(current, message)
    }

    private fun sameMeeting(first: ChatMeetingMessage, second: ChatMeetingMessage): Boolean =
        first.meetingID == second.meetingID && first.roomID == second.roomID
            && first.conversationID == second.conversationID && first.creatorID == second.creatorID

    private fun decodeIntent(intent: Intent): ChatMeetingMessage? = ChatMeetingCoordinator.sessionMessage?.takeIf {
        it.meetingID == intent.getStringExtra(EXTRA_MEETING_ID) && it.roomID == intent.getStringExtra(EXTRA_ROOM_ID)
    }

    public companion object {
        private const val EXTRA_MEETING_ID = "demo.meeting.meetingID"
        private const val EXTRA_ROOM_ID = "demo.meeting.roomID"
        private const val EXTRA_CREATES_ROOM = "demo.meeting.createsRoom"
        private const val EXTRA_ACCOUNT_ID = "demo.meeting.accountID"
        private const val EXTRA_ACCOUNT_GENERATION = "demo.meeting.accountGeneration"
        private const val INVALID_ACCOUNT_GENERATION = -1L
        private const val STATE_INITIALIZED = "demo.meeting.initialized"
        private const val EDGE_WIDTH_DP = 20f
        private const val MINIMUM_SWIPE_DISTANCE_DP = 80f
        private const val MINIMUM_FLING_DISTANCE_DP = 20f
        private const val MINIMUM_FLING_VELOCITY_DP = 500f
        private const val VELOCITY_UNITS = 1000
        private const val EXIT_DURATION_MS = 260L

        public fun start(context: Context, message: ChatMeetingMessage, createsRoom: Boolean) {
            context.startActivity(launchIntent(context, message, createsRoom))
        }

        public fun restore(activity: Activity, message: ChatMeetingMessage) {
            activity.startActivity(restoreIntent(activity, message))
        }

        internal fun restoreIntent(context: Context, message: ChatMeetingMessage): Intent =
            launchIntent(context, message, ChatMeetingCoordinator.createsRoom)

        private fun launchIntent(context: Context, message: ChatMeetingMessage, createsRoom: Boolean): Intent =
            Intent(context, ChatMeetingActivity::class.java).apply {
            putExtra(EXTRA_MEETING_ID, message.meetingID)
            putExtra(EXTRA_ROOM_ID, message.roomID)
            putExtra(EXTRA_CREATES_ROOM, createsRoom)
            putExtra(EXTRA_ACCOUNT_ID, LoginStore.shared.loginState.loginUserInfo.value?.userID.orEmpty())
            putExtra(EXTRA_ACCOUNT_GENERATION, ChatMeetingCoordinator.accountGeneration.toLong())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
