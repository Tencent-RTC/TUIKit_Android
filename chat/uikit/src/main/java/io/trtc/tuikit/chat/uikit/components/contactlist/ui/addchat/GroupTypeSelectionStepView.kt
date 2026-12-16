package io.trtc.tuikit.chat.uikit.components.contactlist.ui.addchat
import android.content.Context
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.atomicx.common.util.ScreenUtil.dp2px
import io.trtc.tuikit.chat.uikit.components.contactlist.viewmodel.GroupTypeOption
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics

// Ardot 01-10：独立页面，灰底 + 白色列表；每项 类型名 17 primary + 说明 14 secondary（多行），选中项右侧绿色对勾 22
internal class GroupTypeSelectionStepView(
    context: Context,
    currentType: GroupTypeOption,
    groupTypes: List<GroupTypeOption>,
    private val onTypeSelected: (GroupTypeOption) -> Unit
) : LinearLayout(context) {

    private companion object {
        const val ROW_GAP_DP = 12f
        const val TITLE_DESC_GAP_DP = 6f
        const val CHECK_ICON_SIZE_DP = 22f
        const val DESC_LINE_SPACING_MULTIPLIER = 1.43f
    }

    init {
        val colors = getColors()
        val dm = context.resources.displayMetrics

        orientation = VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(colors.bgColorDefault)

        val scrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            isVerticalScrollBarEnabled = false
        }

        val container = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dp2px(ChatMetrics.GROUP_GAP.toFloat(), dm).toInt(), 0, 0)
        }
        val listGroup = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundColor(colors.listColorDefault)
        }

        groupTypes.forEachIndexed { index, option ->
            if (index > 0) {
                listGroup.addView(
                    View(context).apply { setBackgroundColor(colors.strokeColorSecondary) },
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp2px(0.5f, dm).toInt().coerceAtLeast(1)
                    )
                )
            }
            listGroup.addView(
                createGroupTypeRow(
                    option = option,
                    isSelected = currentType.type == option.type
                )
            )
        }

        container.addView(
            listGroup,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        scrollView.addView(container)
        addView(scrollView)
    }

    private fun createGroupTypeRow(
        option: GroupTypeOption,
        isSelected: Boolean
    ): View {
        val colors = getColors()
        val fonts = ChatThemeStore.shared(context).themeState.value.fonts
        val dm = context.resources.displayMetrics
        val padding = dp2px(ChatMetrics.SCREEN_PADDING_H.toFloat(), dm).toInt()
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.TOP
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPaddingRelative(padding, padding, padding, padding)
            isClickable = true
            isFocusable = true
            this.isSelected = isSelected
            setOnClickListener { onTypeSelected(option) }

            addView(
                LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(TextView(context).apply {
                        text = context.getString(option.displayNameResID)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.body.size)
                        setTextColor(colors.textColorPrimary)
                    })
                    addView(
                        TextView(context).apply {
                            text = context.getString(option.descriptionResID)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.summary.size)
                            setTextColor(colors.textColorSecondary)
                            setLineSpacing(0f, DESC_LINE_SPACING_MULTIPLIER)
                        },
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            topMargin = dp2px(TITLE_DESC_GAP_DP, dm).toInt()
                        }
                    )
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            val checkSize = dp2px(CHECK_ICON_SIZE_DP, dm).toInt()
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.contact_list_ic_group_type_checked)
                    imageTintList = ColorStateList.valueOf(colors.buttonColorPrimaryDefault)
                    visibility = if (isSelected) View.VISIBLE else View.INVISIBLE
                },
                LinearLayout.LayoutParams(checkSize, checkSize).apply {
                    marginStart = dp2px(ROW_GAP_DP, dm).toInt()
                }
            )
        }
    }

    private fun getColors(): ChatColorTokens {
        return ChatThemeStore.shared(context).themeState.value.colors
    }
}
