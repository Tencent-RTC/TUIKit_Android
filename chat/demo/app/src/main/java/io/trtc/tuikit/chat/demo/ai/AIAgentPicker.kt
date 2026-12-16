package io.trtc.tuikit.chat.demo.ai

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.trtc.tuikit.chat.app.R
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIAssistantAgent
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore

/**
 * AI 聊天页标题的助手下拉菜单：服务器内置的助手 + 最后一项「自定义 AI 助手」。
 *
 * 选中项写入 [SupportAgentCatalog]，变化后回调 [onSelectionChanged] 让页面重新加载助手。
 */
class AIAgentPicker(
    private val context: Context,
    private val onSelectionChanged: () -> Unit,
) {

    private val themeStore = ChatThemeStore.shared(context)
    private val density = context.resources.displayMetrics.density
    private var popup: PopupWindow? = null

    fun dismiss() {
        popup?.dismiss()
    }

    // region menu

    /** 在 [anchor] 下方弹出助手菜单，水平居中对齐。 */
    fun show(anchor: View) {
        popup?.dismiss()
        val colors = themeStore.themeState.value.colors
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(colors.bgColorDialog)
                setStroke(dp(1), colors.strokeColorSecondary)
            }
        }
        val window = PopupWindow(card, dp(MENU_WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            elevation = dp(12).toFloat()
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            setOnDismissListener { popup = null }
        }
        popup = window

        card.addView(
            TextView(context).apply {
                text = context.getString(R.string.demo_ai_agent_picker_title)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(colors.textColorSecondary)
                setPadding(dp(16), dp(6), dp(16), dp(4))
            },
        )

        val customSelected = SupportAgentCatalog.isCustomSelected
        val boundId = SupportAgentCatalog.agents.firstOrNull()?.imUserId
        SupportAgentCatalog.directory.forEach { agent ->
            card.addView(
                buildRow(
                    colors = colors,
                    icon = builtInIcon(agent),
                    title = agent.displayName,
                    subtitle = null,
                    selected = !customSelected && agent.imUserId == boundId,
                    trailing = null,
                ) {
                    window.dismiss()
                    selectBuiltIn(agent)
                },
            )
        }

        card.addView(
            View(context).apply { setBackgroundColor(colors.strokeColorSecondary) },
            LinearLayout.LayoutParams(-1, dp(1).coerceAtLeast(1)).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
                marginStart = dp(16)
                marginEnd = dp(16)
            },
        )

        val customId = SupportAgentCatalog.customBotUserId
        val configured = customId.isNotEmpty()
        val editAction = TextView(context).apply {
            text = context.getString(if (configured) R.string.demo_ai_agent_custom_edit else R.string.demo_ai_agent_custom_go)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(colors.buttonColorPrimaryDefault)
            setPadding(dp(8), dp(6), dp(4), dp(6))
            setOnClickListener {
                window.dismiss()
                openCustomDialog()
            }
        }
        card.addView(
            buildRow(
                colors = colors,
                icon = customIcon(),
                title = context.getString(R.string.demo_ai_agent_custom_title),
                subtitle = if (configured) {
                    SupportAgentCatalog.customAgent?.displayName ?: customId
                } else {
                    context.getString(R.string.demo_ai_agent_custom_desc)
                },
                selected = customSelected,
                trailing = editAction,
            ) {
                window.dismiss()
                if (configured) selectCustom() else openCustomDialog()
            },
        )

        window.showAsDropDown(anchor, (anchor.width - MENU_WIDTH_DP * density).toInt() / 2, dp(4))
    }

    private fun buildRow(
        colors: ChatColorTokens,
        icon: View,
        title: String,
        subtitle: String?,
        selected: Boolean,
        trailing: View?,
        onClick: () -> Unit,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(12), dp(10))
            if (selected) setBackgroundColor(colors.listColorHover)
            setOnClickListener { onClick() }
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(32), dp(32)))
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(
            TextView(context).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(colors.textColorPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        if (!subtitle.isNullOrEmpty()) {
            texts.addView(
                TextView(context).apply {
                    text = subtitle
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(colors.textColorSecondary)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        if (selected) {
            row.addView(
                TextView(context).apply {
                    text = "✓"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(colors.buttonColorPrimaryDefault)
                },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) },
            )
        }
        trailing?.let { row.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }) }
        return row
    }

    /** 内置助手：主色浅底圆 + 名称首字，跟主题走，不用固定品牌渐变。 */
    private fun builtInIcon(agent: AIAssistantAgent): TextView {
        val primary = themeStore.themeState.value.colors.buttonColorPrimaryDefault
        return TextView(context).apply {
            text = agent.displayName.trim().take(1)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(primary)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ColorUtils.setAlphaComponent(primary, PRIMARY_TILE_ALPHA))
            }
        }
    }

    /** 自定义助手：虚线圆框 + 加号，和内置助手区分开。 */
    private fun customIcon(): TextView {
        val primary = themeStore.themeState.value.colors.buttonColorPrimaryDefault
        return TextView(context).apply {
            text = "+"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(primary)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(1), ColorUtils.setAlphaComponent(primary, PRIMARY_TILE_ALPHA), dp(3).toFloat(), dp(2).toFloat())
            }
        }
    }

    // endregion

    // region selection

    private fun selectBuiltIn(agent: AIAssistantAgent) {
        SupportAgentCatalog.selectedBotUserId = agent.imUserId
        onSelectionChanged()
    }

    private fun selectCustom() {
        val customId = SupportAgentCatalog.customBotUserId
        SupportAgentCatalog.selectedBotUserId = customId
        onSelectionChanged()
    }

    private fun openCustomDialog() {
        CustomBotDialog.show(context) { selectCustom() }
    }

    // endregion

    private fun dp(value: Int): Int = (value * density).toInt()

    private companion object {
        const val MENU_WIDTH_DP = 280
        /** 头像/加号底色的主色透明度，浅到不抢文本。 */
        const val PRIMARY_TILE_ALPHA = 28
    }
}
