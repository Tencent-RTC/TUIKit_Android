package io.trtc.tuikit.chat.uikit.components.room

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Looper
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import io.trtc.tuikit.atomicx.common.util.PublishParams
import io.trtc.tuikit.atomicx.common.util.TUIEventBus
import io.trtc.tuikit.chat.uikit.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

internal enum class ChatRoomBehavior(internal val eventValue: String) {
    CREATE_AND_JOIN("createAndJoin"), JOIN("join"), ATTACH_TO_JOINED("attachToJoinedRoom"),
}

internal enum class ChatRoomParticipantStatus { CALLING, DISCONNECTED }

public object ChatRoomEventPublisher {
    public const val OPEN_MEETING_EVENT: String = "room.openMeeting"
    public const val ROOM_ID_KEY: String = "roomId"
    public const val TITLE_KEY: String = "title"
    public const val BEHAVIOR_KEY: String = "behavior"
    public const val HOST_KEY: String = "host"
    public const val RESTORING_KEY: String = "restoring"
    public const val BACKGROUND_COLOR_KEY: String = "backgroundColor"
    public const val CREATE_VIEW_KEY: String = "createView"
    public const val INITIALIZE_VIEW_KEY: String = "initializeView"
    private const val VIEW_REQUEST_TIMEOUT_MS = 1_500L

    internal fun hasSubscriber(): Boolean = TUIEventBus.shared.hasSubscriber(OPEN_MEETING_EVENT, null)

    internal suspend fun requestMeetingView(
        host: Activity, roomID: String, title: String, behavior: ChatRoomBehavior, restoring: Boolean,
    ): ChatRoomViewContent? {
        if (!hasSubscriber()) return null
        val request = ChatRoomViewRequest(host)
        return try {
            val data = mapOf(HOST_KEY to host, ROOM_ID_KEY to roomID, TITLE_KEY to title,
                BEHAVIOR_KEY to behavior.eventValue, RESTORING_KEY to restoring)
            TUIEventBus.shared.publish(OPEN_MEETING_EVENT, null,
                PublishParams(isSticky = false, data = data, callback = request::provideView))
            withTimeoutOrNull(VIEW_REQUEST_TIMEOUT_MS) { request.awaitContent() }
        } finally {
            request.cancel()
        }
    }
}

private class ChatRoomViewRequest(private val host: Activity) {
    private val result = CompletableDeferred<ChatRoomViewContent?>()
    private var handled = false

    @Suppress("UNCHECKED_CAST")
    internal fun provideView(response: Map<String, Any?>) {
        if (Looper.myLooper() != Looper.getMainLooper() || handled || !result.isActive || host.isDestroyed || host.isFinishing) return
        val backgroundColor = response[ChatRoomEventPublisher.BACKGROUND_COLOR_KEY] as? Int ?: return
        val createView = response[ChatRoomEventPublisher.CREATE_VIEW_KEY] as? (() -> View) ?: return
        val initialize = response[ChatRoomEventPublisher.INITIALIZE_VIEW_KEY] as? ((View) -> Unit) ?: return
        handled = true
        result.complete(runCatching { ChatRoomViewContent(createView(), backgroundColor, initialize) }.getOrNull())
    }

    internal suspend fun awaitContent(): ChatRoomViewContent? = result.await()

    internal fun cancel() { result.cancel() }
}

internal class ChatRoomViewContent internal constructor(
    internal val view: View,
    internal val backgroundColor: Int,
    internal val initialize: (View) -> Unit,
)

internal class ChatMeetingParticipantStatusOverlay(
    context: Context,
    private val status: ChatRoomParticipantStatus,
    private val cornerRadius: Float,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handset = if (status == ChatRoomParticipantStatus.DISCONNECTED) {
        ContextCompat.getDrawable(context, R.drawable.uikit_ai_ic_call_hangup)
    } else null
    private var progress = 0f
    private val pulse = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { animation ->
            progress = animation.animatedFraction
            invalidate()
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    protected override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimation()
    }

    protected override fun onDetachedFromWindow() {
        pulse.cancel()
        super.onDetachedFromWindow()
    }

    protected override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) updateAnimation()
    }

    protected override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow) updateAnimation()
    }

    private fun updateAnimation() {
        if (status == ChatRoomParticipantStatus.CALLING && isShown && windowVisibility == VISIBLE &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())) {
            if (!pulse.isStarted) pulse.start()
        } else {
            pulse.cancel()
            progress = 0f
        }
    }

    protected override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        val centerX = width / 2f
        val centerY = height / 2f
        paint.color = Color.argb(115, 0, 0, 0)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), cornerRadius, cornerRadius, paint)
        if (status == ChatRoomParticipantStatus.CALLING) {
            paint.color = Color.WHITE
            for (index in 0..2) {
                val phase = (progress - index / 3f + 1f) % 1f
                val intensity = (1f - abs(phase * 6f - 1f)).coerceAtLeast(0f)
                paint.alpha = if (pulse.isRunning) (255 * (0.35f + 0.65f * intensity)).toInt() else 255
                canvas.drawCircle(centerX + (index - 1) * side / 6, centerY, side / 20, paint)
            }
        } else {
            val radius = side / 3
            handset?.setBounds((centerX - radius).toInt(), (centerY - radius).toInt(),
                (centerX + radius).toInt(), (centerY + radius).toInt())
            handset?.draw(canvas)
        }
    }
}
