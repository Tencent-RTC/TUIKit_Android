package io.trtc.tuikit.chat.uikit.components.messagelist.ui.auxiliary
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.emojipicker.EmojiSpanHelper
import io.trtc.tuikit.chat.uikit.components.messagelist.adapter.MaxWidthLinearLayout
import kotlin.math.roundToInt
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore

class AuxiliaryTextBubbleView(
    context: Context
) : MaxWidthLinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val progressView = ProgressBar(context).apply {
        visibility = View.GONE
    }
    private val contentView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, ChatThemeStore.shared(context).themeState.value.fonts.body.size)
        setLineSpacing(0f, 1.2f)
    }
    private val footerView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT
        visibility = View.GONE
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.START
        addView(progressView, LayoutParams(18.dp, 18.dp))
        addView(contentView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = 0
        })
        addView(footerView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = 6.dp
        })
    }

    fun bind(
        isSelf: Boolean,
        isLoading: Boolean,
        contentText: String?,
        footerText: String?,
        colors: ChatColorTokens
    ) {
        // Ardot 02-14 #280:37：翻译/转文字结果为独立白底气泡（圆角 4、内边距 12/9），收发一致
        setPadding(12.dp, 9.dp, 12.dp, 9.dp)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ChatMetrics.CHAT_BUBBLE_RADIUS.dp.toFloat()
            setColor(colors.bgColorBubbleReciprocal)
        }
        // ProgressBar 默认取主题 colorAccent（静态品牌色），显式染色才能跟随切换后的主题
        progressView.indeterminateTintList = ColorStateList.valueOf(colors.buttonColorPrimaryDefault)
        progressView.visibility = if (isLoading) View.VISIBLE else View.GONE
        bindContentText(contentText)
        contentView.setTextColor(colors.textColorPrimary)
        val footerVisible = !footerText.isNullOrBlank()
        footerView.visibility = if (footerVisible) View.VISIBLE else View.GONE
        footerView.text = footerText.orEmpty()
        footerView.setTextColor(colors.textColorTertiary)
    }

    private fun bindContentText(contentText: String?) {
        val rawText = contentText.orEmpty()
        val bindToken = "$rawText|${contentView.textSize}"
        contentView.setTag(R.id.message_list_text_bind_token_tag, bindToken)
        contentView.text = rawText
        if (rawText.isEmpty()) {
            return
        }
        EmojiSpanHelper.setEmojiSpanText(
            context = contentView.context,
            text = rawText,
            textSizePx = contentView.textSize,
            requestView = contentView,
            inlineEmojiSizePx = EmojiSpanHelper.inlineEmojiSizePx(contentView)
        ) { spanned ->
            if (contentView.getTag(R.id.message_list_text_bind_token_tag) == bindToken) {
                contentView.text = spanned
            }
        }
    }

    private val Int.dp: Int
        get() = (this * density).roundToInt()
}
