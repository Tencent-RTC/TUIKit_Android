package com.trtc.uikit.roomkit.inroom.features.chat.roomchat

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.popup.RoomPopover
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.base.util.dp

data class RoomChatPopoverAction(
    val title: String,
    val iconRes: Int,
    val isDestructive: Boolean,
    val handler: () -> Unit,
)

class RoomChatActionPopoverView(anchor: View, actions: List<RoomChatPopoverAction>) {

    var onDismiss: (() -> Unit)? = null

    private val popover = RoomPopover(anchor)
    private val actions: List<RoomChatPopoverAction> = actions
    private val buttons: List<View>
    private var isDismissed = false

    init {
        val context = anchor.context
        popover.placement = RoomPopover.Placement.TOP
        popover.align = RoomPopover.Align.CENTER
        popover.showsArrow = true
        popover.showsShadow = false
        popover.gap = context.dp(8)
        popover.minWidth = 0
        popover.contentInset = context.dp(4)
        LayoutInflater.from(context).inflate(R.layout.roomkit_chat_action_popover, popover.contentView, true)
        buttons = listOf(R.id.copy_button, R.id.retry_button, R.id.revoke_button, R.id.delete_button)
            .map(popover.contentView::findViewById)
        buttons.forEachIndexed { index, button ->
            val action = actions.getOrNull(index)
            bindButton(button, action)
        }
        popover.onClose = { close() }
        RoomTheme.bind(popover.contentView, ::applyTheme)
    }

    fun show(inHost: ViewGroup) {
        equalizeButtonWidths()
        popover.show(inHost)
    }

    fun close(animated: Boolean = true) {
        if (isDismissed) return
        isDismissed = true
        buttons.forEach { it.isEnabled = false }
        popover.close(animated)
        onDismiss?.invoke()
    }

    private fun bindButton(button: View, action: RoomChatPopoverAction?) {
        button.visibility = if (action == null) View.GONE else View.VISIBLE
        if (action == null) return
        val title = button.findViewById<TextView>(R.id.action_title)
        title.text = action.title
        applyButtonTheme(button, action)
        button.contentDescription = action.title
        button.setOnClickListener {
            if (isDismissed) return@setOnClickListener
            close()
            action.handler()
        }
    }

    private fun applyTheme() {
        buttons.forEachIndexed { index, button ->
            applyButtonTheme(button, actions.getOrNull(index))
        }
    }

    private fun applyButtonTheme(button: View, action: RoomChatPopoverAction?) {
        if (action == null) return
        val color = ContextCompat.getColor(
            button.context,
            if (action.isDestructive) R.color.roomkit_danger else R.color.roomkit_fg_primary,
        )
        val icon = button.findViewById<ImageView>(R.id.action_icon)
        icon.setImageDrawable(ContextCompat.getDrawable(button.context, action.iconRes))
        ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(color))
        button.findViewById<TextView>(R.id.action_title).setTextColor(color)
    }

    private fun equalizeButtonWidths() {
        val visibleButtons = buttons.filter { it.visibility == View.VISIBLE }
        visibleButtons.forEach { it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED) }
        val itemWidth = visibleButtons.maxOfOrNull { it.measuredWidth } ?: return
        visibleButtons.forEach { button ->
            button.layoutParams = button.layoutParams.apply { width = itemWidth }
        }
    }
}
