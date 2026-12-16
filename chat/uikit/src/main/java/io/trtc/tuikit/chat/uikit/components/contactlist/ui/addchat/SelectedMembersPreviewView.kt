package io.trtc.tuikit.chat.uikit.components.contactlist.ui.addchat
import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.atomicx.common.util.ScreenUtil.dp2px
import io.trtc.tuikit.chat.uikit.components.common.displayName
import io.trtc.tuikit.chat.uikit.components.widgets.Avatar
import io.trtc.tuikit.atomicxcore.api.contact.ContactInfo
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics

// Ardot 01-09 #265:67/#265:69：「已选择的群成员」14 号灰色分组标题 + 白底成员区（56 头像圆角 4 + 12 号名字，间距 20，内边距 16）
internal class SelectedMembersPreviewView(
    context: Context,
    selectedContacts: List<ContactInfo>
) : LinearLayout(context) {

    private companion object {
        const val MEMBER_AVATAR_SIZE_DP = 56f
        const val MEMBER_SPACING_DP = 20f
        const val NAME_TOP_GAP_DP = 6f
        const val SECTION_TITLE_TOP_PADDING_DP = 24f
        const val SECTION_TITLE_BOTTOM_PADDING_DP = 8f
    }

    private val avatarsRow: LinearLayout

    init {
        val colors = getColors()
        val fonts = ChatThemeStore.shared(context).themeState.value.fonts
        val dm = context.resources.displayMetrics
        val horizontalPadding = dp2px(ChatMetrics.SCREEN_PADDING_H.toFloat(), dm).toInt()

        orientation = VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        addView(TextView(context).apply {
            text = context.getString(R.string.contact_list_selected_group_member)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.summary.size)
            setTextColor(colors.textColorSecondary)
            setPaddingRelative(
                horizontalPadding,
                dp2px(SECTION_TITLE_TOP_PADDING_DP, dm).toInt(),
                horizontalPadding,
                dp2px(SECTION_TITLE_BOTTOM_PADDING_DP, dm).toInt()
            )
        })

        val scrollView = HorizontalScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setBackgroundColor(colors.listColorDefault)
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPaddingRelative(horizontalPadding, horizontalPadding, horizontalPadding, horizontalPadding)
        }
        avatarsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.TOP
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        scrollView.addView(avatarsRow)
        addView(scrollView)

        update(selectedContacts)
    }

    fun update(selectedContacts: List<ContactInfo>) {
        val colors = getColors()
        val fonts = ChatThemeStore.shared(context).themeState.value.fonts
        val dm = context.resources.displayMetrics
        avatarsRow.removeAllViews()

        val avatarSize = dp2px(MEMBER_AVATAR_SIZE_DP, dm).toInt()
        val memberSpacing = dp2px(MEMBER_SPACING_DP, dm).toInt()

        selectedContacts.forEachIndexed { index, contact ->
            val item = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LayoutParams(avatarSize, LayoutParams.WRAP_CONTENT).apply {
                    if (index > 0) marginStart = memberSpacing
                }
            }
            item.addView(
                Avatar(context).apply {
                    // AvatarSize.M 圆角 4；实际尺寸由 56 的 layoutParams 决定
                    setSize(Avatar.AvatarSize.M)
                    setShape(Avatar.AvatarShape.RoundRectangle)
                    val avatarUrl = contact.avatarURL
                    if (avatarUrl.isNullOrEmpty()) {
                        setContent(Avatar.AvatarContent.Text(contact.displayName))
                    } else {
                        setContent(Avatar.AvatarContent.Image(avatarUrl, contact.displayName))
                    }
                },
                LayoutParams(avatarSize, avatarSize)
            )
            item.addView(
                TextView(context).apply {
                    text = contact.displayName
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.caption.size)
                    setTextColor(colors.textColorSecondary)
                    gravity = Gravity.CENTER_HORIZONTAL
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp2px(NAME_TOP_GAP_DP, dm).toInt()
                }
            )
            avatarsRow.addView(item)
        }
    }

    private fun getColors(): ChatColorTokens {
        return ChatThemeStore.shared(context).themeState.value.colors
    }
}
