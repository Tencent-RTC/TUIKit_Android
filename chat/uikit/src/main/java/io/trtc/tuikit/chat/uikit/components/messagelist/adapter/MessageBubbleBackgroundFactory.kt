package io.trtc.tuikit.chat.uikit.components.messagelist.adapter
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import io.trtc.tuikit.chat.uikit.components.messagelist.config.MessageBubbleAppearance
import io.trtc.tuikit.chat.uikit.components.messagelist.config.MessageBubbleBackground
import io.trtc.tuikit.chat.uikit.components.messagelist.config.MessageBubbleStroke
import io.trtc.tuikit.chat.uikit.components.messagelist.config.MessageListConfigProtocol
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.BubbleStyle
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics

internal class MessageBubbleBackgroundFactory(
    private val context: Context,
    private val config: MessageListConfigProtocol,
    private val density: Float,
    private val bubbleContainer: MaxWidthFrameLayout,
    private val bubbleContentContainer: LinearLayout
) {
    fun apply(
        bubbleStyle: BubbleStyle,
        isLeftAligned: Boolean,
        isSelf: Boolean,
        colors: ChatColorTokens,
        isInMergedDetailView: Boolean = false
    ): FloatArray {
        val bubbleBinding = MessageBubbleBinder.resolveBubbleStyle(
            bubbleStyle = bubbleStyle,
            config = config,
            isLeftAligned = isLeftAligned,
            isSelf = isSelf
        )
        val effectiveStyle = bubbleBinding.effectiveStyle
        val highlightCornerRadii = resolveCornerRadii(
            appearance = bubbleBinding.appearance,
            fallbackRadii = computeHighlightCornerRadii(effectiveStyle, isLeftAligned, density),
            density = density
        )

        when (effectiveStyle) {
            BubbleStyle.DEFAULT -> {
                val minimumSize = bubbleBinding.appearance?.minimumSize
                val defaultMinSize = (DEFAULT_BUBBLE_MIN_SIZE_DP * density).toInt()
                bubbleContainer.minimumWidth = minimumSize?.width?.dpToPx() ?: defaultMinSize
                bubbleContainer.minimumHeight = minimumSize?.height?.dpToPx() ?: defaultMinSize
                bubbleContainer.background = createDefaultBubbleBackground(
                    appearance = bubbleBinding.appearance,
                    fallbackColor = if (isSelf) colors.bgColorBubbleOwn else colors.bgColorBubbleReciprocal,
                    cornerRadii = highlightCornerRadii,
                    isLeftAligned = isLeftAligned
                )
                val contentInsets = bubbleBinding.appearance?.contentInsets
                if (contentInsets != null) {
                    bubbleContentContainer.setPadding(
                        contentInsets.left.dpToPx(),
                        contentInsets.top.dpToPx(),
                        contentInsets.right.dpToPx(),
                        contentInsets.bottom.dpToPx()
                    )
                } else {
                    bubbleContentContainer.setPadding(0, 0, 0, 0)
                }
            }

            BubbleStyle.CARD -> {
                bubbleContainer.minimumWidth = 0
                bubbleContainer.minimumHeight = 0
                // 卡片（合并转发/文件）无论收发都用对方气泡白底（Ardot 02-02/02-04）；
                // 合并详情页在浅色模式下底色也为纯白（listColorDefault），此时卡片改用 bgColorDefault 区分。
                val cardColor = if (isInMergedDetailView && colors.bgColorBubbleReciprocal == colors.listColorDefault) {
                    colors.bgColorDefault
                } else {
                    colors.bgColorBubbleReciprocal
                }
                bubbleContainer.background = if (isInMergedDetailView) {
                    createShapeBubbleBackground(
                        background = null,
                        fallbackColor = cardColor,
                        cornerRadii = highlightCornerRadii,
                        stroke = null
                    )
                } else {
                    createTailBubble(cardColor, isLeftAligned)
                }
                bubbleContentContainer.setPadding(0, 0, 0, 0)
            }

            BubbleStyle.NONE -> {
                bubbleContainer.minimumWidth = 0
                bubbleContainer.minimumHeight = 0
                bubbleContainer.background = null
                bubbleContentContainer.setPadding(0, 0, 0, 0)
            }

            else -> {
                val minimumSize = bubbleBinding.appearance?.minimumSize
                val defaultMinSize = (DEFAULT_BUBBLE_MIN_SIZE_DP * density).toInt()
                bubbleContainer.minimumWidth = minimumSize?.width?.dpToPx() ?: defaultMinSize
                bubbleContainer.minimumHeight = minimumSize?.height?.dpToPx() ?: defaultMinSize
                bubbleContainer.background = createDefaultBubbleBackground(
                    appearance = bubbleBinding.appearance,
                    fallbackColor = if (isSelf) colors.bgColorBubbleOwn else colors.bgColorBubbleReciprocal,
                    cornerRadii = highlightCornerRadii,
                    isLeftAligned = isLeftAligned
                )
                val contentInsets = bubbleBinding.appearance?.contentInsets
                if (contentInsets != null) {
                    bubbleContentContainer.setPadding(
                        contentInsets.left.dpToPx(),
                        contentInsets.top.dpToPx(),
                        contentInsets.right.dpToPx(),
                        contentInsets.bottom.dpToPx()
                    )
                } else {
                    bubbleContentContainer.setPadding(0, 0, 0, 0)
                }
            }
        }

        applyTailInset(bubbleContainer.background is ChatBubbleDrawable, isLeftAligned)
        return highlightCornerRadii
    }

    // 尾巴画在容器内侧留白里，再用等宽负边距把它推进头像间距，使气泡主体与昵称/回应条对齐
    private fun applyTailInset(hasTail: Boolean, isLeftAligned: Boolean) {
        val tail = if (hasTail) ChatMetrics.px(ChatMetrics.CHAT_BUBBLE_TAIL_W) else 0
        if (isLeftAligned) {
            bubbleContainer.setPadding(tail, 0, 0, 0)
        } else {
            bubbleContainer.setPadding(0, 0, tail, 0)
        }
        val params = bubbleContainer.layoutParams as? LinearLayout.LayoutParams ?: return
        val left = if (isLeftAligned) -tail else 0
        val right = if (isLeftAligned) 0 else -tail
        if (params.leftMargin != left || params.rightMargin != right) {
            params.leftMargin = left
            params.rightMargin = right
            bubbleContainer.layoutParams = params
        }
    }

    private fun createTailBubble(color: Int, isLeftAligned: Boolean): Drawable {
        return ChatBubbleDrawable(
            color = color,
            cornerRadius = ChatMetrics.pxF(ChatMetrics.CHAT_BUBBLE_RADIUS),
            tailWidth = ChatMetrics.pxF(ChatMetrics.CHAT_BUBBLE_TAIL_W),
            tailHeight = ChatMetrics.pxF(BUBBLE_TAIL_HEIGHT_DP),
            tailTop = ChatMetrics.pxF(BUBBLE_TAIL_TOP_DP),
            tailOnLeft = isLeftAligned
        )
    }

    private fun createDefaultBubbleBackground(
        appearance: MessageBubbleAppearance?,
        fallbackColor: Int,
        cornerRadii: FloatArray,
        isLeftAligned: Boolean
    ): Drawable {
        if (appearance == null || (appearance.background == null && appearance.cornerRadius == null &&
                appearance.stroke == null)
        ) {
            return createTailBubble(fallbackColor, isLeftAligned)
        }
        return when (val background = appearance.background) {
            is MessageBubbleBackground.DrawableResource -> {
                ContextCompat.getDrawable(context, background.resId)?.copyForBubbleOrNull()
                    ?: createShapeBubbleBackground(background = null, fallbackColor, cornerRadii, appearance.stroke)
            }

            is MessageBubbleBackground.DrawableValue -> {
                background.drawable.copyForBubbleOrNull()
                    ?: createShapeBubbleBackground(background = null, fallbackColor, cornerRadii, appearance.stroke)
            }

            else -> createShapeBubbleBackground(background, fallbackColor, cornerRadii, appearance.stroke)
        }
    }

    private fun createShapeBubbleBackground(
        background: MessageBubbleBackground?,
        fallbackColor: Int,
        cornerRadii: FloatArray,
        stroke: MessageBubbleStroke?
    ): GradientDrawable {
        return when (background) {
            is MessageBubbleBackground.Gradient -> {
                GradientDrawable(background.direction.toGradientOrientation(), background.colors.toIntArray())
            }

            else -> GradientDrawable().apply {
                val color = (background as? MessageBubbleBackground.Color)?.color ?: fallbackColor
                setColor(color)
            }
        }.apply {
            shape = GradientDrawable.RECTANGLE
            this.cornerRadii = cornerRadii.copyOf()
            if (stroke != null) {
                setStroke(stroke.width.dpToPx(), stroke.color)
            }
        }
    }

    private fun Drawable.copyForBubbleOrNull(): Drawable? {
        return constantState?.newDrawable()?.mutate()
    }

    private fun MessageBubbleBackground.GradientDirection.toGradientOrientation(): GradientDrawable.Orientation {
        return when (this) {
            MessageBubbleBackground.GradientDirection.TOP_BOTTOM -> GradientDrawable.Orientation.TOP_BOTTOM
            MessageBubbleBackground.GradientDirection.BOTTOM_TOP -> GradientDrawable.Orientation.BOTTOM_TOP
            MessageBubbleBackground.GradientDirection.LEFT_RIGHT -> GradientDrawable.Orientation.LEFT_RIGHT
            MessageBubbleBackground.GradientDirection.RIGHT_LEFT -> GradientDrawable.Orientation.RIGHT_LEFT
            MessageBubbleBackground.GradientDirection.TOP_LEFT_BOTTOM_RIGHT -> GradientDrawable.Orientation.TL_BR
            MessageBubbleBackground.GradientDirection.BOTTOM_RIGHT_TOP_LEFT -> GradientDrawable.Orientation.BR_TL
            else -> GradientDrawable.Orientation.TOP_BOTTOM
        }
    }

    private fun Int.dpToPx(): Int {
        return (this * density).toInt()
    }

    companion object {
        private const val BUBBLE_TAIL_HEIGHT_DP = 11
        private const val BUBBLE_TAIL_TOP_DP = 13

        internal fun resolveCornerRadii(
            appearance: MessageBubbleAppearance?,
            fallbackRadii: FloatArray,
            density: Float
        ): FloatArray {
            val radius = appearance?.cornerRadius ?: return fallbackRadii
            return floatArrayOf(
                (radius.topLeft?.dpToPx(density)?.toFloat()) ?: fallbackRadii[0],
                (radius.topLeft?.dpToPx(density)?.toFloat()) ?: fallbackRadii[1],
                (radius.topRight?.dpToPx(density)?.toFloat()) ?: fallbackRadii[2],
                (radius.topRight?.dpToPx(density)?.toFloat()) ?: fallbackRadii[3],
                (radius.bottomRight?.dpToPx(density)?.toFloat()) ?: fallbackRadii[4],
                (radius.bottomRight?.dpToPx(density)?.toFloat()) ?: fallbackRadii[5],
                (radius.bottomLeft?.dpToPx(density)?.toFloat()) ?: fallbackRadii[6],
                (radius.bottomLeft?.dpToPx(density)?.toFloat()) ?: fallbackRadii[7]
            )
        }

        internal fun computeHighlightCornerRadii(
            bubbleStyle: BubbleStyle,
            isLeftAligned: Boolean,
            density: Float
        ): FloatArray {
            return when (bubbleStyle) {
                BubbleStyle.DEFAULT -> {
                    FloatArray(8) { ChatMetrics.CHAT_BUBBLE_RADIUS * density }
                }

                BubbleStyle.CARD -> FloatArray(8) { ChatMetrics.CHAT_BUBBLE_RADIUS * density }

                BubbleStyle.NONE -> FloatArray(8) { HIGHLIGHT_DEFAULT_CORNER_RADIUS_DP * density }

                else -> {
                    FloatArray(8) { ChatMetrics.CHAT_BUBBLE_RADIUS * density }
                }
            }
        }

        private fun Int.dpToPx(density: Float): Int {
            return (this * density).toInt()
        }
    }
}