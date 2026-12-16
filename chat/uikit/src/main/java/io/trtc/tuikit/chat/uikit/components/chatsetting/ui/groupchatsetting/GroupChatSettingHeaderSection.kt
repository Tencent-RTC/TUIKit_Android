package io.trtc.tuikit.chat.uikit.components.chatsetting.ui.groupchatsetting
import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.chatsetting.ui.TextInputDialog
import io.trtc.tuikit.atomicx.common.util.ScreenUtil.dp2px
import io.trtc.tuikit.chat.uikit.components.widgets.Avatar
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens

internal class GroupChatSettingHeaderSection(
    private val context: Context
) {
    val rootView: LinearLayout

    private val avatarView: Avatar
    private val nameRow: ConstraintLayout
    private val nameView: TextView
    private val nameEditView: ImageView
    private val idView: TextView

    init {
        val dm = context.resources.displayMetrics
        rootView = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = android.view.View.LAYOUT_DIRECTION_LOCALE
            gravity = Gravity.CENTER_VERTICAL
            val horizontalPadding = dp2px(16f, dm).toInt()
            val verticalPadding = dp2px(12f, dm).toInt()
            setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
            setBackgroundColor(getColors().bgColorOperate)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        avatarView = Avatar(context).apply {
            setSize(Avatar.AvatarSize.L)
        }
        rootView.addView(avatarView)

        val textInfoLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val leftMargin = dp2px(16f, dm).toInt()
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                marginStart = leftMargin
            }
        }

        nameRow = ConstraintLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        nameView = TextView(context).apply {
            id = View.generateViewId()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ChatThemeStore.shared(context).themeState.value.fonts.profileName.size)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        nameRow.addView(nameView)

        nameEditView = ImageView(context).apply {
            id = View.generateViewId()
            setImageResource(R.drawable.chat_setting_group_name_edit_icon)
            contentDescription = context.getString(R.string.chat_setting_edit)
            visibility = View.GONE
        }
        nameRow.addView(nameEditView)

        nameView.layoutParams = ConstraintLayout.LayoutParams(
            0,
            ConstraintLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToStart = nameEditView.id
            topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            matchConstraintDefaultWidth = ConstraintLayout.LayoutParams.MATCH_CONSTRAINT_WRAP
            constrainedWidth = true
            horizontalChainStyle = ConstraintLayout.LayoutParams.CHAIN_PACKED
            horizontalBias = 0f
        }
        nameEditView.layoutParams = ConstraintLayout.LayoutParams(
            dp2px(15f, dm).toInt(),
            dp2px(15f, dm).toInt()
        ).apply {
            startToEnd = nameView.id
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            marginStart = dp2px(16f, dm).toInt()
        }
        textInfoLayout.addView(nameRow)

        idView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ChatThemeStore.shared(context).themeState.value.fonts.summary.size)
            val topMargin = dp2px(4f, dm).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                this.topMargin = topMargin
            }
        }
        textInfoLayout.addView(idView)

        rootView.addView(textInfoLayout)
    }

    fun update(
        state: GroupChatSettingUiState,
        onAvatarClick: () -> Unit,
        onGroupNameConfirmed: (String) -> Unit,
        onGroupIdClick: () -> Unit
    ) {
        val permissions = state.permissions
        val headerDisplayName = state.headerDisplayName
        nameView.text = headerDisplayName
        idView.text = "${context.getString(R.string.chat_setting_group_id)}: ${state.groupID}"
        avatarView.setContent(
            Avatar.AvatarContent.Image(
                url = state.avatarURL.ifEmpty { null },
                fallbackName = headerDisplayName
            )
        )

        if (permissions.canEditGroupAvatar) {
            avatarView.setOnAvatarClickListener { onAvatarClick() }
        } else {
            avatarView.setOnAvatarClickListener(null)
        }

        nameEditView.visibility = if (permissions.canEditGroupName) View.VISIBLE else View.GONE
        if (permissions.canEditGroupName) {
            nameRow.isClickable = true
            nameRow.isFocusable = true
            nameRow.setOnClickListener {
                TextInputDialog(
                    context = context,
                    title = context.getString(R.string.chat_setting_modify_group_name),
                    initialText = state.groupName,
                    onConfirm = { value ->
                        if (value.isNotBlank()) {
                            onGroupNameConfirmed(value)
                        }
                    }
                ).show()
            }
        } else {
            nameRow.isClickable = false
            nameRow.isFocusable = false
            nameRow.setOnClickListener(null)
        }

        idView.isClickable = true
        idView.setOnClickListener { onGroupIdClick() }
    }

    fun applyThemeColors(colors: ChatColorTokens) {
        rootView.setBackgroundColor(colors.bgColorOperate)
        nameView.setTextColor(colors.textColorPrimary)
        nameEditView.setColorFilter(colors.textColorPrimary)
        idView.setTextColor(colors.textColorTertiary)
    }

    private fun getColors(): ChatColorTokens {
        return ChatThemeStore.shared(context).themeState.value.colors
    }
}
