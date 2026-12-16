package io.trtc.tuikit.chat.uikit.components.messagelist.listen
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.cardview.widget.CardView
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens

// Floating playback status bar for "listen from here". Collapsed by default (a
// small round button); tap to expand and show the currently spoken text; the
// close button stops playback. Colors come from semantic theme tokens and are
// refreshed by the host via [applyColors].
class ListenPlaybackBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val cardView: CardView
    private val borderDrawable: GradientDrawable
    private val iconView: ImageView
    private val loadingView: ProgressBar
    private val textView: TextView
    private val closeView: ImageView
    private val contentView: LinearLayout

    private var expanded = false
    private var isLoading = false
    private var currentText = ""
    private var onCloseClick: () -> Unit = {}

    init {
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val iconSize = dp(ICON_SIZE_DP)

        // Allow the card's rounded elevation shadow to render fully. Without this
        // the default child clipping cuts the soft shadow off at the card's
        // rectangular bounds, leaving a hard rectangular shadow.
        clipChildren = false
        clipToPadding = false
        val shadowPadding = dp(8f)
        setPadding(shadowPadding, shadowPadding, shadowPadding, shadowPadding)

        cardView = CardView(context).apply {
            radius = dp(LISTEN_BAR_RADIUS_DP).toFloat()
            cardElevation = dp(4f).toFloat()
            preventCornerOverlap = false
            useCompatPadding = false
            isClickable = true
            isFocusable = true
        }
        // CardView has no native stroke, so the thin border is drawn by a
        // rounded GradientDrawable behind the content; its color is refreshed in
        // [applyColors].
        borderDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(LISTEN_BAR_RADIUS_DP).toFloat()
            setColor(Color.TRANSPARENT)
        }
        contentView = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = borderDrawable
            // Fixed row height with horizontal-only padding so the full-height
            // close target does not change the bar height.
            setPaddingRelative(dp(12f), 0, dp(2f), 0)
        }
        val iconContainer = FrameLayout(context)
        iconView = ImageView(context).apply {
            setImageResource(R.drawable.message_list_listen_bar_icon)
        }
        loadingView = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        iconContainer.addView(iconView, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        iconContainer.addView(loadingView, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))

        textView = TextView(context).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ChatThemeStore.shared(context).themeState.value.fonts.summary.size)
            visibility = View.GONE
        }
        closeView = ImageView(context).apply {
            setImageResource(R.drawable.message_list_listen_close_icon)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            // Keep the icon visually ~16dp but expand the tappable area so a
            // single tap reliably stops playback instead of hitting the
            // surrounding text (collapse) or card (no-op) by mistake.
            val closeTouchPadding = dp(10f)
            setPadding(closeTouchPadding, closeTouchPadding, closeTouchPadding, closeTouchPadding)
            visibility = View.GONE
        }

        contentView.addView(iconContainer, LinearLayout.LayoutParams(wrap, wrap))
        contentView.addView(
            textView,
            LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(10f) }
        )
        contentView.addView(
            closeView,
            LinearLayout.LayoutParams(dp(36f), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                marginStart = dp(4f)
            }
        )
        cardView.addView(contentView, FrameLayout.LayoutParams(wrap, dp(ROW_HEIGHT_DP)))
        addView(cardView, LayoutParams(wrap, wrap))

        cardView.setOnClickListener {
            if (!expanded) {
                expanded = true
                updateViews()
            }
        }
        textView.setOnClickListener {
            if (expanded) {
                expanded = false
                updateViews()
            }
        }
        closeView.setOnClickListener { onCloseClick() }

        updateViews()
        applyColors(ChatThemeStore.shared(context).themeState.value.colors)
    }

    fun setOnCloseClickListener(listener: () -> Unit) {
        onCloseClick = listener
    }

    fun render(loading: Boolean, text: String) {
        isLoading = loading
        currentText = text
        updateViews()
    }

    fun collapse() {
        expanded = false
        updateViews()
    }

    fun applyColors(colors: ChatColorTokens) {
        // Ardot 02-14 #280:74：白卡片、圆角 8、主色图标、14 号主文本、次要色关闭
        cardView.setCardBackgroundColor(colors.listColorDefault)
        borderDrawable.setStroke(0, Color.TRANSPARENT)
        iconView.imageTintList = ColorStateList.valueOf(colors.buttonColorPrimaryDefault)
        loadingView.indeterminateTintList = ColorStateList.valueOf(colors.buttonColorPrimaryDefault)
        textView.setTextColor(colors.textColorPrimary)
        closeView.imageTintList = ColorStateList.valueOf(colors.textColorSecondary)
    }

    // Cap the expanded bar at 320dp wide to match the Flutter playback bar; the
    // inner text then ellipsizes instead of pushing the bar off-screen.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxWidth = dp(MAX_EXPANDED_WIDTH_DP)
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val cappedSpec = when {
            widthMode == MeasureSpec.UNSPECIFIED ->
                MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST)
            widthSize > maxWidth ->
                MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST)
            else -> widthMeasureSpec
        }
        super.onMeasure(cappedSpec, heightMeasureSpec)
    }

    private fun updateViews() {
        loadingView.visibility = if (isLoading) View.VISIBLE else View.GONE
        iconView.visibility = if (isLoading) View.GONE else View.VISIBLE
        textView.visibility = if (expanded) View.VISIBLE else View.GONE
        closeView.visibility = if (expanded) View.VISIBLE else View.GONE
        textView.text = currentText
        // 收起时只有 20dp 图标：左右对称留白使卡片成为 36x36 方块、图标/转圈居中；
        // 展开时保留左 12、右 2（关闭按钮自带触控留白）。
        // 收起留白按像素由 (行高 - 图标) / 2 计算，避免 dp 分别取整造成左右/上下差 1px；
        // 用 relative padding，RTL 下展开态 12/2 跟随起止边。
        val collapsedPadding = (dp(ROW_HEIGHT_DP) - dp(ICON_SIZE_DP)) / 2
        val startPadding = if (expanded) dp(12f) else collapsedPadding
        val endPadding = if (expanded) dp(2f) else collapsedPadding
        contentView.setPaddingRelative(startPadding, 0, endPadding, 0)
    }

    private fun dp(value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics
        ).toInt()
    }

    private companion object {
        const val MAX_EXPANDED_WIDTH_DP = 351f
        const val LISTEN_BAR_RADIUS_DP = 8f
        const val ROW_HEIGHT_DP = 36f
        const val ICON_SIZE_DP = 20f
    }
}
