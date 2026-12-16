package io.trtc.tuikit.chat.uikit.components.messagelist.ui.popups
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.reactions.MessageReactionPanelPolicy
import kotlin.math.min
import kotlin.math.roundToInt

internal object LongPressDimens {
    const val COLUMNS = 5
    const val MAX_ROWS = 2
    const val PAGE_SIZE = COLUMNS * MAX_ROWS

    const val SWITCH_ANIMATION_DURATION = 220L

    const val PAGE_INDICATOR_INACTIVE_ALPHA = 64

    fun screenMargin(density: Float): Int = 8.dp(density)

    fun visualGap(density: Float): Int = 4.dp(density)

    fun pageIndicatorDotSize(density: Float): Int = 5.dp(density)

    fun pageIndicatorDotSpacing(density: Float): Int = 4.dp(density)

    fun pageIndicatorVerticalPadding(density: Float): Int = 6.dp(density)

    fun pageIndicatorAreaHeight(density: Float): Int {
        return pageIndicatorDotSize(density) + pageIndicatorVerticalPadding(density) * 2
    }

    // Ardot 02-05 #271:93：5 列 64x64 图标格，卡片左右内边距 8、上下 4。
    // 窄屏自适应：单元格宽 = min(64dp, (屏宽 − 2×边距 − 2×阴影 − 2×卡片内边距) / 5)，保证整张卡片放得下。
    fun popupItemCellWidth(density: Float, screenWidthPx: Int = Int.MAX_VALUE): Int {
        val designWidth = 64.dp(density)
        if (screenWidthPx == Int.MAX_VALUE) {
            return designWidth
        }
        val available = screenWidthPx -
            screenMargin(density) * 2 -
            popupShadowHorizontalPadding(density) * 2 -
            popupCardHorizontalPadding(density) * 2
        return min(designWidth, available / COLUMNS).coerceAtLeast(1)
    }

    // 气泡卡片左右阴影留白（BubbleMenuLayout 的 shadowPadH）
    fun popupShadowHorizontalPadding(density: Float): Int = 8.dp(density)

    fun popupItemCellHeight(density: Float): Int = 64.dp(density)

    fun popupPageVerticalPadding(density: Float): Int = 4.dp(density) * 2

    fun popupDividerHeight(): Int = 0

    fun popupPageHeight(rowCount: Int, density: Float): Int {
        val safeRowCount = rowCount.coerceAtLeast(1)
        return popupPageVerticalPadding(density) +
            popupItemCellHeight(density) * safeRowCount +
            popupDividerHeight() * (safeRowCount - 1)
    }

    fun popupPagerVerticalPadding(): Int = 0

    fun resolveSinglePageColumnCount(itemCount: Int): Int {
        return itemCount.coerceIn(1, COLUMNS)
    }

    fun popupCardWidth(columnCount: Int, density: Float, screenWidthPx: Int = Int.MAX_VALUE): Int {
        return popupItemCellWidth(density, screenWidthPx) * columnCount + popupCardHorizontalPadding(density) * 2
    }

    fun popupCardHorizontalPadding(density: Float): Int = 8.dp(density)

    // Ardot 02-05 #271:81：顶部快捷表情行高 52，6 个 30pt 表情 + 更多按钮
    const val QUICK_EMOJI_COUNT = 6

    fun quickEmojiRowHeight(density: Float): Int = 52.dp(density)

    fun quickEmojiSize(density: Float): Int = 30.dp(density)

    // 快捷表情行：6 个表情 + 更多 平分内容宽，表情尺寸不超过单格宽，窄屏同步缩小
    fun quickEmojiSize(density: Float, rowContentWidthPx: Int): Int {
        val slotCount = QUICK_EMOJI_COUNT + 1
        val slotWidth = (rowContentWidthPx - quickEmojiRowHorizontalPadding(density) * 2) / slotCount
        return min(quickEmojiSize(density), slotWidth).coerceAtLeast(1)
    }

    fun quickEmojiRowHorizontalPadding(density: Float): Int = 8.dp(density)

    fun cardWidthForColumns(columnCount: Int, density: Float, screenWidthPx: Int = Int.MAX_VALUE): Int {
        return popupCardWidth(columnCount, density, screenWidthPx)
    }

    fun emojiPanelHorizontalPadding(density: Float): Int = 12.dp(density)

    fun emojiPanelTopPadding(density: Float): Int = 12.dp(density)

    fun emojiPanelHeaderHeight(density: Float): Int = 14.dp(density)

    fun emojiPanelHeaderGap(density: Float): Int = 8.dp(density)

    fun emojiPanelBottomPadding(density: Float): Int = 8.dp(density)

    fun emojiPanelCollapseIconSize(density: Float): Int = 14.dp(density)

    fun emojiRowDividerHeight(density: Float): Int = 1 + 3.dp(density) * 2

    fun emojiCellSize(density: Float): Int = 34.dp(density)

    fun emojiPanelPageHeight(density: Float): Int {
        return emojiCellSize(density) * MessageReactionPanelPolicy.ROWS +
            emojiRowDividerHeight(density)
    }

    fun emojiPanelContentWidth(density: Float): Int {
        return emojiPanelHorizontalPadding(density) * 2 +
            emojiCellSize(density) * MessageReactionPanelPolicy.COLUMNS
    }

    private fun Int.dp(density: Float): Int = (this * density).roundToInt()
}
