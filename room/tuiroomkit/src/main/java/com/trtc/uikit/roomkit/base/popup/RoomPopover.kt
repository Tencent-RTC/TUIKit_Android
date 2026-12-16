package com.trtc.uikit.roomkit.base.popup

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.dp
import com.trtc.uikit.roomkit.base.util.dpF
import kotlin.math.max

class RoomPopover(private val anchor: View) {

    enum class Placement { TOP, BOTTOM }
    enum class Align { START, CENTER, END }

    var placement: Placement = Placement.TOP
    var align: Align = Align.CENTER
    var showsArrow: Boolean = false
    var showsShadow: Boolean = true
    var gap: Int = anchor.context.dp(DEFAULT_GAP_DP)
    var minWidth: Int = anchor.context.dp(DEFAULT_MIN_WIDTH_DP)
    var contentInset: Int = anchor.context.dp(DEFAULT_CONTENT_INSET_DP)
    var onClose: (() -> Unit)? = null

    val contentView: FrameLayout

    private val root: View
    private val bubble: RoomPopoverBubbleView
    private var host: ViewGroup? = null
    private var isClosing = false

    init {
        root = LayoutInflater.from(anchor.context).inflate(R.layout.roomkit_popover, null, false)
        contentView = root.findViewById(R.id.popover_content)
        bubble = root.findViewById(R.id.popover_bubble)
        root.findViewById<View>(R.id.popover_mask).setOnClickListener { onClose?.invoke() }
        RoomTheme.bind(bubble, bubble::invalidate)
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!isClosing) host?.let { layoutBubble(it) }
        }
    }

    fun show(inHost: ViewGroup) {
        if (host != null || isClosing || inHost.width <= 0 || inHost.height <= 0 || !isDescendantOf(inHost)) return
        host = inHost
        setEnabledRecursively(root, true)
        inHost.addView(root)
        RoomTheme.applyToHierarchy(root)
        bubble.placement = placement
        bubble.showsArrow = showsArrow
        bubble.showsShadow = showsShadow
        layoutBubble(inHost)
        bubble.alpha = 0f
        bubble.translationY = anchor.context.dpF(if (placement == Placement.TOP) ENTER_OFFSET_DP else -ENTER_OFFSET_DP)
        bubble.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(ANIM_DURATION)
            .setInterpolator(ENTER_INTERPOLATOR)
            .start()
    }

    private fun isDescendantOf(inHost: ViewGroup): Boolean {
        var current: ViewParent? = anchor.parent
        while (current != null) {
            if (current === inHost) return true
            current = current.parent
        }
        return false
    }

    private fun layoutBubble(inHost: ViewGroup) {
        contentView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val screenMargin = anchor.context.dp(SCREEN_MARGIN_DP)
        val systemBars = ViewCompat.getRootWindowInsets(inHost)
            ?.getInsets(WindowInsetsCompat.Type.systemBars())
        val safeLeft = systemBars?.left ?: 0
        val safeRight = systemBars?.right ?: 0
        val availableWidth = max(inHost.width - safeLeft - safeRight - screenMargin * 2, 0)
        val bubbleWidth = max(minWidth, contentView.measuredWidth + contentInset * 2).coerceAtMost(availableWidth)
        val arrowArea = if (showsArrow) bubble.arrowArea else 0
        val bubbleHeight = contentView.measuredHeight + contentInset * 2 + arrowArea
        val anchorLocation = IntArray(2).also(anchor::getLocationInWindow)
        val hostLocation = IntArray(2).also(inHost::getLocationInWindow)
        val anchorLeft = anchorLocation[0] - hostLocation[0]
        val anchorTop = anchorLocation[1] - hostLocation[1]
        val anchorCenter = anchorLeft + anchor.width / 2
        bubble.placement = placement
        val params = contentView.layoutParams as FrameLayout.LayoutParams
        val topArrowArea = if (placement == Placement.BOTTOM) arrowArea else 0
        val bottomArrowArea = if (placement == Placement.TOP) arrowArea else 0
        params.leftMargin = contentInset
        params.rightMargin = contentInset
        params.topMargin = contentInset + topArrowArea
        params.bottomMargin = contentInset + bottomArrowArea
        contentView.layoutParams = params
        val desiredLeft = when (align) {
            Align.START -> anchorLeft
            Align.CENTER -> anchorCenter - bubbleWidth / 2
            Align.END -> anchorLeft + anchor.width - bubbleWidth
        }
        val minLeft = safeLeft + screenMargin
        val maxLeft = max(minLeft, inHost.width - safeRight - screenMargin - bubbleWidth)
        val left = desiredLeft.coerceIn(minLeft, maxLeft)
        val top = if (placement == Placement.TOP) {
            anchorTop - gap - bubbleHeight + arrowArea
        } else {
            anchorTop + anchor.height + gap - arrowArea
        }
        bubble.layoutParams = FrameLayout.LayoutParams(bubbleWidth, bubbleHeight).apply {
            leftMargin = left
            topMargin = top
        }
        val arrowCenter = when (align) {
            Align.START -> left + anchor.context.dp(ARROW_EDGE_INSET_DP)
            Align.CENTER -> anchorCenter
            Align.END -> left + bubbleWidth - anchor.context.dp(ARROW_EDGE_INSET_DP)
        }
        bubble.arrowOffset = arrowCenter - left - bubbleWidth / 2f
    }

    fun close(animated: Boolean = true) {
        if (isClosing) return
        val currentHost = host ?: return
        isClosing = true
        host = null
        setEnabledRecursively(root, false)
        bubble.animate().cancel()
        if (!animated) {
            currentHost.removeView(root)
            isClosing = false
            return
        }
        bubble.animate()
            .alpha(0f)
            .translationY(anchor.context.dpF(if (placement == Placement.TOP) ENTER_OFFSET_DP else -ENTER_OFFSET_DP))
            .setDuration(ANIM_DURATION)
            .setInterpolator(ENTER_INTERPOLATOR)
            .withEndAction {
                currentHost.removeView(root)
                isClosing = false
            }
            .start()
    }

    private fun setEnabledRecursively(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) setEnabledRecursively(view.getChildAt(index), enabled)
        }
    }

    private companion object {
        const val DEFAULT_GAP_DP = 12
        const val DEFAULT_MIN_WIDTH_DP = 160
        const val DEFAULT_CONTENT_INSET_DP = 9
        const val SCREEN_MARGIN_DP = 12
        const val ARROW_EDGE_INSET_DP = 28
        const val ENTER_OFFSET_DP = 8f
        const val ANIM_DURATION = 200L
        val ENTER_INTERPOLATOR = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    }
}

class RoomPopoverBubbleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var placement: RoomPopover.Placement = RoomPopover.Placement.TOP
        set(value) {
            field = value
            invalidate()
        }
    var showsArrow: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    var showsShadow: Boolean = true
        set(value) {
            field = value
            invalidate()
        }
    var arrowOffset: Float = 0f
        set(value) {
            field = value
            invalidate()
        }

    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val arrowArea = context.dp(ARROW_AREA_DP)
    private val arrowHalf = context.dpF(ARROW_HALF_DP)

    init {
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val stroke = resources.displayMetrics.density
        val inset = stroke / 2f
        val radius = context.dp(BUBBLE_RADIUS_DP) - inset
        val arrowHeight = if (showsArrow) arrowArea.toFloat() else 0f
        val topArrowHeight = if (placement == RoomPopover.Placement.BOTTOM) arrowHeight else 0f
        val bottomArrowHeight = if (placement == RoomPopover.Placement.TOP) arrowHeight else 0f
        val bodyBottom = height - inset - bottomArrowHeight
        val bodyTop = inset + topArrowHeight
        val arrowX = (width / 2f + arrowOffset).coerceIn(
            inset + radius + arrowHalf,
            width - inset - radius - arrowHalf,
        )
        path.reset()
        path.moveTo(inset + radius, bodyTop)
        if (placement == RoomPopover.Placement.BOTTOM && showsArrow) {
            path.lineTo(arrowX - arrowHalf, bodyTop)
            path.lineTo(arrowX, bodyTop - arrowHeight)
            path.lineTo(arrowX + arrowHalf, bodyTop)
        }
        path.lineTo(width - inset - radius, bodyTop)
        path.arcTo(width - inset - radius * 2, bodyTop, width - inset, bodyTop + radius * 2, -90f, 90f, false)
        path.lineTo(width - inset, bodyBottom - radius)
        path.arcTo(width - inset - radius * 2, bodyBottom - radius * 2, width - inset, bodyBottom, 0f, 90f, false)
        if (placement == RoomPopover.Placement.TOP && showsArrow) {
            path.lineTo(arrowX + arrowHalf, bodyBottom)
            path.lineTo(arrowX, bodyBottom + arrowHeight)
            path.lineTo(arrowX - arrowHalf, bodyBottom)
        }
        path.lineTo(inset + radius, bodyBottom)
        path.arcTo(inset, bodyBottom - radius * 2, inset + radius * 2, bodyBottom, 90f, 90f, false)
        path.lineTo(inset, bodyTop + radius)
        path.arcTo(inset, bodyTop, inset + radius * 2, bodyTop + radius * 2, 180f, 90f, false)
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = ContextCompat.getColor(context, R.color.roomkit_bg_popover_solid)
        if (showsShadow) {
            paint.setShadowLayer(
                context.dpF(SHADOW_RADIUS_DP),
                0f,
                context.dpF(SHADOW_OFFSET_Y_DP),
                ContextCompat.getColor(context, R.color.roomkit_shadow_lg),
            )
        } else {
            paint.clearShadowLayer()
        }
        canvas.drawPath(path, paint)
        paint.clearShadowLayer()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = ContextCompat.getColor(context, R.color.roomkit_border_strong)
        canvas.drawPath(path, paint)
    }

    private companion object {
        const val BUBBLE_RADIUS_DP = 14
        const val ARROW_AREA_DP = 8
        const val ARROW_HALF_DP = 7.5f
        const val SHADOW_RADIUS_DP = 12f
        const val SHADOW_OFFSET_Y_DP = 8f
    }
}
