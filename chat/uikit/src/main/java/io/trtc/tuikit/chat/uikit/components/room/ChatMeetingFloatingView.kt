package io.trtc.tuikit.chat.uikit.components.room

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import io.trtc.tuikit.atomicx.R as AtomicXR
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

internal class ChatMeetingFloatingView(
    context: Context,
    private val startedAt: Long,
    private val systemDragListener: OnTouchListener? = null,
    private val onRestore: () -> Unit,
) : FrameLayout(context) {
    data class Position(val horizontal: Float = 1f, val vertical: Float = 0.35f)
    private val theme = ChatThemeStore.shared(context)
    private val card = FrameLayout(context)
    private val icon = ImageView(context)
    private val time = TextView(context)
    private var subscriptions: CoroutineScope? = null
    private var position = Position()
    private var dragging = false
    private var snapping = false
    private var downX = 0f
    private var downY = 0f
    private var originX = 0f
    private var originY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        clipChildren = false
        clipToPadding = false
        isClickable = false
        card.isClickable = true
        card.isFocusable = true
        card.clipChildren = false
        card.elevation = dp(6).toFloat()
        card.contentDescription = context.getString(R.string.demo_meeting_return_meeting)
        card.setOnClickListener { onRestore() }
        addView(card, LayoutParams(
            resources.getDimensionPixelSize(AtomicXR.dimen.spacing_56) + resources.getDimensionPixelSize(AtomicXR.dimen.spacing_8),
            resources.getDimensionPixelSize(AtomicXR.dimen.spacing_72) + resources.getDimensionPixelSize(AtomicXR.dimen.spacing_8)))
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.setImageResource(R.drawable.demo_meeting_camera_shared)
        val iconWidth = resources.getDimensionPixelSize(AtomicXR.dimen.spacing_24)
        val iconHeight = resources.getDimensionPixelSize(AtomicXR.dimen.spacing_16)
        val iconTop = resources.getDimensionPixelSize(AtomicXR.dimen.spacing_20)
        card.addView(icon, LayoutParams(iconWidth, iconHeight, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = iconTop
        })
        time.gravity = Gravity.CENTER
        time.includeFontPadding = false
        time.fontFeatureSettings = "tnum"
        time.setSingleLine()
        card.addView(time, LayoutParams(-1, resources.getDimensionPixelSize(AtomicXR.dimen.spacing_20), Gravity.TOP).apply {
            topMargin = iconTop + iconHeight + dp(io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics.CHAT_AVATAR_SPACING)
            leftMargin = resources.getDimensionPixelSize(AtomicXR.dimen.spacing_4)
            rightMargin = leftMargin
        })
        if (systemDragListener != null) card.setOnTouchListener(systemDragListener)
        else card.setOnTouchListener { _, event -> drag(event) }
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets -> requestLayout(); insets }
        applyTheme()
        updateTime()
    }

    internal val cardWidth: Int get() = card.layoutParams.width
    internal val cardHeight: Int get() = card.layoutParams.height

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    fun getPosition(): Position = position
    fun setPosition(value: Position) {
        position = Position(value.horizontal.coerceIn(0f, 1f), value.vertical.coerceIn(0f, 1f))
        requestLayout()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        subscriptions?.cancel()
        val observer = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        subscriptions = observer
        observer.launch { theme.themeState.collect { applyTheme() } }
        observer.launch { while (true) { updateTime(); delay(1000) } }
        ViewCompat.requestApplyInsets(this)
    }
    override fun onDetachedFromWindow() {
        card.animate().cancel()
        dragging = false
        snapping = false
        subscriptions?.cancel()
        subscriptions = null
        super.onDetachedFromWindow()
    }

    private fun applyTheme() {
        val state = theme.themeState.value
        val colors = state.colors
        card.background = GradientDrawable().apply {
            cornerRadius = resources.getDimension(AtomicXR.dimen.radius_12)
            setColor(colors.bgColorOperate)
            setStroke(dp(1), colors.strokeColorPrimary)
        }
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            card.outlineAmbientShadowColor = colors.shadowColor
            card.outlineSpotShadowColor = colors.shadowColor
        }
        icon.imageTintList = ColorStateList.valueOf(state.primaryColor)
        time.setTextColor(state.primaryColor)
        card.contentDescription = context.getString(R.string.demo_meeting_return_meeting) + ", " + time.text
    }

    private fun updateTime() {
        val seconds = ((SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0) / 1000).coerceAtMost(315_360_000)
        time.text = if (seconds >= 3600) String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            else String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
        val fonts = theme.themeState.value.fonts
        val candidates = listOf(fonts.caption, fonts.tag, fonts.tab)
        val availableWidth = time.width - time.paddingLeft - time.paddingRight
        for ((index, font) in candidates.withIndex()) {
            time.applyChatFont(font)
            if (availableWidth <= 0 || time.paint.measureText(time.text.toString()) <= availableWidth || index == candidates.lastIndex) break
        }
        card.contentDescription = context.getString(R.string.demo_meeting_return_meeting) + ", " + time.text
    }

    private fun safeBounds(): RectF {
        val inset = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val margin = resources.getDimension(AtomicXR.dimen.spacing_8)
        val left = (inset?.left ?: 0) + margin
        val top = (inset?.top ?: 0) + margin
        val right = (width - (inset?.right ?: 0) - margin).coerceAtLeast(left)
        val bottom = (height - (inset?.bottom ?: 0) - margin).coerceAtLeast(top)
        return RectF(left, top, right, bottom)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (systemDragListener == null && !dragging && !snapping) applyPosition()
    }

    private fun applyPosition() {
        val safe = safeBounds()
        card.x = safe.left + (safe.width() - card.width).coerceAtLeast(0f) * position.horizontal
        card.y = safe.top + (safe.height() - card.height).coerceAtLeast(0f) * position.vertical
    }

    private fun drag(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                card.animate().cancel()
                snapping = false
                dragging = false
                downX = event.rawX; downY = event.rawY
                originX = card.x; originY = card.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (abs(dx) > slop || abs(dy) > slop) dragging = true
                if (dragging) {
                    val safe = safeBounds()
                    card.x = (originX + dx).coerceIn(safe.left, (safe.right - card.width).coerceAtLeast(safe.left))
                    card.y = (originY + dy).coerceIn(safe.top, (safe.bottom - card.height).coerceAtLeast(safe.top))
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                    card.performClick()
                } else if (dragging) {
                    val safe = safeBounds()
                    val horizontal = if (card.x + card.width / 2f >= safe.centerX()) 1f else 0f
                    val available = (safe.height() - card.height).coerceAtLeast(0f)
                    position = Position(horizontal, if (available > 0) ((card.y - safe.top) / available).coerceIn(0f, 1f) else 0f)
                    val x = safe.left + (safe.width() - card.width).coerceAtLeast(0f) * horizontal
                    snapping = true
                    card.animate().x(x).setDuration(200).withEndAction { snapping = false }.start()
                }
                dragging = false
                return true
            }
        }
        return true
    }
}
