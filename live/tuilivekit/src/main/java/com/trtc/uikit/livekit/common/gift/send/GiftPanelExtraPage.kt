package com.trtc.uikit.livekit.common.gift.send

import android.content.Context
import android.view.View
import io.trtc.tuikit.atomicxcore.api.gift.Gift
import io.trtc.tuikit.atomicxcore.api.gift.GiftCategory

/**
 * 礼物面板的扩展页：排在分类最前的自定义 tab（当前只给语聊房「魔音卡」用）。
 *
 * 语聊房要求把后台多数分类并成一个「热门」，这类归组只属于语聊房，所以放在扩展页里，
 * 公共面板只负责「本页用这个 View 渲染」。直播与播放器不传扩展页，面板行为完全不变。
 */
internal interface GiftPanelExtraPage {
    /** tab 名称。 */
    val title: String

    val isVisible: Boolean

    /** 用后台分类排一次 tab 列表；仅可见时，第 0 项是扩展页自己的占位分类。 */
    fun arrange(categories: List<GiftCategory>): List<GiftCategory>

    /** 创建本页视图；[onSend] 与普通礼物格子一致，交由宿主发送。 */
    fun createView(context: Context, onSend: (Gift) -> Unit): View

    /** 扩展页发送前检查面板当前接收人；空字符串表示默认收礼人。 */
    fun canSendGift(receiverID: String): Boolean = true

    /** 面板关闭时释放试听等资源。 */
    fun release()
}
