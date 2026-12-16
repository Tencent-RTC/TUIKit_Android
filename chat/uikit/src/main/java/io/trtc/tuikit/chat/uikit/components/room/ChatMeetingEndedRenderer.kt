package io.trtc.tuikit.chat.uikit.components.room

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.trtc.tuikit.atomicxcore.api.message.CustomMessagePayload
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.MessageCellRenderer
import io.trtc.tuikit.chat.uikit.components.messagelist.ui.MessageRenderContext

internal class ChatMeetingEndedRenderer : MessageCellRenderer {
    override fun createView(context: Context, parent: ViewGroup): View = TextView(context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        gravity = Gravity.CENTER
        val density = resources.displayMetrics.density
        setPadding((16 * density).toInt(), (8 * density).toInt(), (16 * density).toInt(), (8 * density).toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, ChatThemeStore.shared(context).themeState.value.fonts.tip.size)
    }

    override fun bindView(view: View, context: MessageRenderContext) {
        val text = view as TextView
        val message = ChatMeetingMessage.decode((context.message.messagePayload as? CustomMessagePayload)?.customData)
        text.text = message?.let { text.context.getString(R.string.demo_meeting_ended_format, it.title) }.orEmpty()
        text.setTextColor(context.colors.textColorTertiary)
    }
}
