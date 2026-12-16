package io.trtc.tuikit.chat.uikit.components.common.theme

import io.trtc.tuikit.atomicx.common.util.ScreenUtil

/** UIKit Metrics of the WeChat-style design, in dp (design pt == Android dp). */
object ChatMetrics {
    const val NAV_BAR_HEIGHT = 44
    const val TAB_BAR_HEIGHT = 49
    const val CONV_ITEM_HEIGHT = 72
    const val CONV_AVATAR = 48
    const val CONV_AVATAR_RADIUS = 5
    const val CONTACT_ITEM_HEIGHT = 56
    const val CONTACT_AVATAR = 40
    const val SETTING_CELL_HEIGHT = 56
    const val GROUP_GAP = 8
    const val SEARCH_BAR_HEIGHT = 36
    const val SEARCH_BAR_RADIUS = 6
    const val SEARCH_BAR_MARGIN_H = 8
    const val AVATAR_RADIUS = 4
    const val CHAT_AVATAR = 40
    const val CHAT_AVATAR_SPACING = 10
    const val CHAT_CELL_SPACING = 16
    const val CHAT_BUBBLE_RADIUS = 4
    const val CHAT_BUBBLE_TAIL_W = 6
    const val CHAT_BUBBLE_PADDING_V = 9
    const val CHAT_BUBBLE_PADDING_H = 12
    const val CHAT_BUBBLE_MAX_W = 240
    /**
     * Inline emoji inside text bubbles and the input field: face ~1.3x the CJK glyph and
     * advance ~1.4x (WeChat on-device), transparent padding cropped by EmojiTrim.
     */
    const val CHAT_BUBBLE_INLINE_EMOJI = 22
    const val SCREEN_PADDING_H = 16
    const val INPUT_BAR_MIN_HEIGHT = 56
    const val INPUT_FIELD_MIN_HEIGHT = 40
    const val INPUT_FIELD_RADIUS = 4
    const val INPUT_ICON_SIZE = 30
    const val MORE_PANEL_ITEM_SIZE = 64
    const val MORE_PANEL_ITEM_RADIUS = 12
    const val BUTTON_HEIGHT = 48
    const val BUTTON_WIDTH = 184
    const val BUTTON_RADIUS = 8
    const val SMALL_BUTTON_HEIGHT = 30
    const val SMALL_BUTTON_RADIUS = 4
    const val DIALOG_WIDTH = 300
    const val DIALOG_RADIUS = 12
    const val SHEET_RADIUS = 12
    const val SHEET_ITEM_HEIGHT = 56
    const val BADGE_HEIGHT = 18
    const val MENU_ITEM_SIZE = 64
    const val DIVIDER_INSET = 16
    const val LIST_ICON_SIZE = 24
    const val ARROW_ICON_SIZE = 16

    fun px(dp: Int): Int = ScreenUtil.dip2px(dp.toFloat())

    fun pxF(dp: Int): Float = ScreenUtil.dip2px(dp.toFloat()).toFloat()
}