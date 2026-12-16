package io.trtc.tuikit.chat.uikit.components.messagelist.ui.popups
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import androidx.core.graphics.ColorUtils
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.emojipicker.EmojiManager
import io.trtc.tuikit.chat.uikit.components.messagelist.config.MessageListConfigProtocol
import io.trtc.tuikit.chat.uikit.components.messagelist.model.MessageCustomAction
import io.trtc.tuikit.chat.uikit.components.messagelist.viewmodel.MessageListViewModel
import io.trtc.tuikit.atomicxcore.api.message.MessageInfo
import io.trtc.tuikit.atomicxcore.api.message.MessageStatus
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens

internal class MessageLongPressPopup(
    private val context: Context,
    private val anchorView: View,
    private val messageListView: View,
    private val message: MessageInfo,
    private val viewModel: MessageListViewModel,
    private val config: MessageListConfigProtocol,
    actions: List<MessageCustomAction>
) {

    private val density = context.resources.displayMetrics.density
    private val colors: ChatColorTokens
        get() = ChatThemeStore.shared(context).themeState.value.colors

    private var supportsQuickReaction: Boolean = false
    private val allActions = buildPopupActions(actions)
    private var popupWindow: PopupWindow? = null

    private var bubbleLayout: BubbleMenuLayout? = null
    private var popupRoot: FrameLayout? = null

    private var showAbove: Boolean = true
    private var popupX: Int = 0
    private var popupY: Int = 0

    private var menuSwitchHeightPx: Int = 0

    fun show() {
        if (allActions.isEmpty()) {
            return
        }

        val bubbleLayout = BubbleMenuLayout(context)
        this.bubbleLayout = bubbleLayout
        val shadowPadH = bubbleLayout.getShadowPadH()
        val shadowPadTop = bubbleLayout.getShadowPadTop()
        val shadowPadBottom = bubbleLayout.getShadowPadBottom()
        val arrowHeightPx = bubbleLayout.getArrowHeight()
        val popupCard = buildCard()
        val card = popupCard.view
        card.measure(
            View.MeasureSpec.makeMeasureSpec(popupCard.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val contentW = card.measuredWidth

        val anchorLocation = IntArray(2)
        anchorView.getLocationOnScreen(anchorLocation)
        val anchorScreenX = anchorLocation[0]
        val anchorScreenY = anchorLocation[1]
        val anchorW = anchorView.width
        val anchorH = anchorView.height

        val listLocation = IntArray(2)
        messageListView.getLocationOnScreen(listLocation)
        val listTop = listLocation[1]
        val listBottom = listLocation[1] + messageListView.height

        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenMargin = LongPressDimens.screenMargin(density)
        val visualGap = LongPressDimens.visualGap(density)

        val maxSwitchH = menuSwitchHeightPx
        val chromeH = arrowHeightPx + shadowPadTop + shadowPadBottom
        val maxBubbleH = maxSwitchH + chromeH

        val position = LongPressPositionCalculator.calculate(
            anchor = LongPressPositionCalculator.AnchorBounds(
                screenX = anchorScreenX,
                screenY = anchorScreenY,
                width = anchorW,
                height = anchorH
            ),
            list = LongPressPositionCalculator.ListBounds(
                top = listTop,
                bottom = listBottom
            ),
            screenWidth = screenWidth,
            contentWidth = contentW,
            maxBubbleHeight = maxBubbleH,
            screenMargin = screenMargin,
            visualGap = visualGap,
            chrome = LongPressPositionCalculator.Chrome(
                shadowPadH = shadowPadH,
                shadowPadTop = shadowPadTop,
                shadowPadBottom = shadowPadBottom
            )
        )
        val popupW = position.popupWidth
        this.showAbove = position.showAbove
        this.popupX = position.popupX
        this.popupY = position.popupY

        bubbleLayout.setBubbleStyle(
            bubbleColor = colors.floatingColorDefault,
            isArrowOnTop = !position.showAbove,
            arrowCenterX = position.arrowCenterX
        )
        bubbleLayout.addView(
            card,
            FrameLayout.LayoutParams(contentW, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val popupRoot = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(popupW, maxBubbleH)
            clipChildren = false
            clipToPadding = false
            addView(
                bubbleLayout,
                FrameLayout.LayoutParams(
                    popupW,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    if (position.showAbove) Gravity.BOTTOM else Gravity.TOP
                )
            )
        }
        this.popupRoot = popupRoot

        popupRoot.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                val bubble = this.bubbleLayout
                if (bubble != null) {
                    val x = event.x.toInt()
                    val y = event.y.toInt()
                    val insideBubble = x >= bubble.left && x < bubble.right &&
                        y >= bubble.top && y < bubble.bottom
                    if (!insideBubble) {
                        dismiss()
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }

        val popup = PopupWindow(
            popupRoot,
            popupW,
            maxBubbleH,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(0))
            isOutsideTouchable = true
            isFocusable = false
            animationStyle = android.R.style.Animation_Dialog
            elevation = 0f
            setOnDismissListener {
                if (popupWindow == this) {
                    popupWindow = null
                }
            }
        }
        popupWindow = popup
        popup.showAtLocation(anchorView, Gravity.NO_GRAVITY, position.popupX, position.popupY)
    }

    fun dismiss() {
        popupWindow?.dismiss()
        popupWindow = null
        bubbleLayout = null
        popupRoot = null
    }

    private fun buildPopupActions(actions: List<MessageCustomAction>): List<LongPressPopupAction> {
        val popupActions = toLongPressPopupActions(actions).toMutableList()
        if (actions.isNotEmpty() &&
            config.isSupportReaction &&
            message.status == MessageStatus.SEND_SUCCESS &&
            EmojiManager.reactionEmojiListForPicker().isNotEmpty()
        ) {
            supportsQuickReaction = true
        }
        return popupActions
    }

    private fun buildCard(): PopupCard {
        val gridContent = LongPressActionMenuBuilder(
            context = context,
            density = density,
            colors = colors,
            message = message,
            actions = allActions,
            onDismiss = ::dismiss,
            onReactionEntry = ::showAllEmojiPicker
        ).build(forceFullColumns = supportsQuickReaction)
        val menuContent = if (supportsQuickReaction) wrapWithQuickReactionRow(gridContent) else gridContent
        val cardWidth = menuContent.width

        val switchArea = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                cardWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(
                menuContent.view,
                FrameLayout.LayoutParams(
                    menuContent.contentWidth,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_HORIZONTAL
                )
            )
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(
                cardWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(
                switchArea,
                LinearLayout.LayoutParams(
                    cardWidth,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        root.measure(
            View.MeasureSpec.makeMeasureSpec(cardWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        menuSwitchHeightPx = menuContent.height
        return PopupCard(
            view = root,
            width = root.measuredWidth
        )
    }

    private fun wrapWithQuickReactionRow(grid: LongPressPopupContent): LongPressPopupContent {
        val rowHeight = LongPressDimens.quickEmojiRowHeight(density)
        val dividerHeight = maxOf(1, (QUICK_ROW_DIVIDER_HEIGHT_DP * density).toInt())
        val horizontalPadding = LongPressDimens.popupCardHorizontalPadding(density)
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (QUICK_ROW_TOP_PADDING_DP * density).toInt(), 0, 0)
            addView(
                emojiPanelBuilder().buildQuickRow(::showAllEmojiPicker, grid.contentWidth),
                LinearLayout.LayoutParams(grid.contentWidth, rowHeight)
            )
            addView(
                View(context).apply {
                    setBackgroundColor(
                        ColorUtils.setAlphaComponent(colors.textColorFloating, QUICK_ROW_DIVIDER_ALPHA)
                    )
                },
                LinearLayout.LayoutParams(grid.contentWidth - horizontalPadding * 2, dividerHeight).apply {
                    marginStart = horizontalPadding
                }
            )
            addView(grid.view, LinearLayout.LayoutParams(grid.contentWidth, grid.height))
        }
        return grid.copy(
            view = wrapper,
            height = grid.height + rowHeight + dividerHeight + (QUICK_ROW_TOP_PADDING_DP * density).toInt()
        )
    }

    // 02-07: the quick row "more" opens the full emoji page directly; no secondary panel in the popup.
    private fun showAllEmojiPicker() {
        dismiss()
        viewModel.showEmojiPicker(message)
    }

    private fun emojiPanelBuilder(): LongPressEmojiPanelBuilder {
        return LongPressEmojiPanelBuilder(
            context = context,
            density = density,
            colors = colors,
            message = message,
            viewModel = viewModel,
            onDismiss = ::dismiss,
            onCollapse = {},
            onShowAllEmoji = ::showAllEmojiPicker
        )
    }

    private companion object {
        const val QUICK_ROW_TOP_PADDING_DP = 4
        const val QUICK_ROW_DIVIDER_HEIGHT_DP = 0.5f
        const val QUICK_ROW_DIVIDER_ALPHA = 20
    }

    private data class PopupCard(
        val view: View,
        val width: Int
    )
}