package io.trtc.tuikit.chat.uikit.components.widgets

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updateLayoutParams
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

data class ActionItem(
    val text: String,
    val isDestructive: Boolean = false,
    val isEnabled: Boolean = true,
    val value: Any? = null
)

/** WeChat-style bottom action sheet (01-05 / 04-03): optional hint title, options, 8dp gap, cancel. */
class ActionSheet private constructor(
    context: Context,
    private val options: List<ActionItem>,
    private val title: String?,
    private val extendIntoNavigationBar: Boolean,
    private val onActionSelected: (ActionItem) -> Unit
) {

    companion object {
        private const val TITLE_PADDING_H_DP = 24
        private const val TITLE_PADDING_V_DP = 16
        private const val CANCEL_GAP_DP = 8
        private const val MAX_HEIGHT_RATIO = 0.8f
        private const val ENTER_DURATION_MS = 300L
        private const val EXIT_DURATION_MS = 200L

        fun show(
            context: Context,
            options: List<ActionItem>,
            title: String? = null,
            onActionSelected: (ActionItem) -> Unit
        ) = show(context, options, title, extendIntoNavigationBar = false, onActionSelected = onActionSelected)

        fun show(
            context: Context,
            options: List<ActionItem>,
            title: String? = null,
            extendIntoNavigationBar: Boolean,
            onActionSelected: (ActionItem) -> Unit
        ) {
            ActionSheet(context, options, title, extendIntoNavigationBar, onActionSelected).showInternal()
        }
    }

    // 非浮动窗口主题：默认 Dialog 主题是浮动窗口，会带左右边距，弹框撑不满屏幕宽度
    private val dialog: Dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
    private val colors: ChatColorTokens
        get() = ChatThemeStore.shared(dialog.context).themeState.value.colors
    private var viewScope: CoroutineScope? = null
    private var contentColumnRef: View? = null
    private var isDismissing = false

    private val themedTexts = mutableListOf<Pair<TextView, (ChatColorTokens) -> Int>>()
    private val themedSurfaces = mutableListOf<View>()
    private val dividers = mutableListOf<View>()

    private fun showInternal() {
        val activity = dialog.context as? Activity
        if (activity?.isFinishing == true || activity?.isDestroyed == true) {
            return
        }
        val context = dialog.context
        val dm = context.resources.displayMetrics

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(Color.alpha(colors.bgColorMask) / 255f)
            decorView.setPadding(0, 0, 0, 0)
            setWindowAnimations(0)
        }

        val rootContainer = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val scrimView = View(context).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            isClickable = true
            isFocusable = true
            setOnClickListener { dismissWithAnimation(rootContainer) }
        }
        rootContainer.addView(scrimView)

        val radius = ChatMetrics.pxF(ChatMetrics.SHEET_RADIUS)
        val contentColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
            background = GradientDrawable().apply {
                setColor(this@ActionSheet.colors.bgColorBottomBar)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            // 只有上两角圆角的 GradientDrawable 轮廓不能用于裁剪，子项白底会盖住圆角；
            // 用向下多出 radius 的圆角矩形轮廓裁剪，只保留上两角圆角
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height + radius.toInt(), radius)
                }
            }
            clipToOutline = true
            isClickable = true
        }

        val optionsColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (!title.isNullOrEmpty()) {
            optionsColumn.addView(createTitleView(context, title))
            optionsColumn.addView(createDivider(context))
        }
        options.forEachIndexed { index, option ->
            optionsColumn.addView(createOptionItemView(context, option, rootContainer))
            if (index < options.size - 1) {
                optionsColumn.addView(createDivider(context))
            }
        }
        val optionsScrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(optionsColumn)
        }
        val itemHeight = ChatMetrics.px(ChatMetrics.SHEET_ITEM_HEIGHT)
        val gapHeight = ChatMetrics.px(CANCEL_GAP_DP)
        val maxOptionsHeight = (dm.heightPixels * MAX_HEIGHT_RATIO).toInt() - itemHeight - gapHeight
        optionsColumn.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val scrollHeight = if (optionsColumn.measuredHeight > maxOptionsHeight) {
            maxOptionsHeight
        } else {
            LinearLayout.LayoutParams.WRAP_CONTENT
        }
        contentColumn.addView(
            optionsScrollView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, scrollHeight)
        )
        contentColumn.addView(View(context), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, gapHeight))

        val cancelText = createSheetText(context, context.getString(R.string.uikit_cancel)) { it.textColorPrimary }.apply {
            setOnClickListener { dismissWithAnimation(rootContainer) }
        }
        contentColumn.addView(cancelText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, itemHeight))
        if (extendIntoNavigationBar) {
            val navigationBarSurface = View(context).apply {
                setBackgroundColor(colors.bgColorDialog)
                themedSurfaces.add(this)
            }
            contentColumn.addView(navigationBarSurface, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0))
            configureNavigationBar(rootContainer, navigationBarSurface)
        }

        rootContainer.addView(contentColumn)
        contentColumnRef = contentColumn
        observeTheme(contentColumn)

        contentColumn.translationY = dm.heightPixels.toFloat()
        dialog.setContentView(rootContainer)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setCancelable(false)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                dismissWithAnimation(rootContainer)
                true
            } else {
                false
            }
        }
        dialog.show()
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        if (extendIntoNavigationBar) ViewCompat.requestApplyInsets(rootContainer)

        contentColumn.post {
            contentColumn.translationY = contentColumn.height.toFloat()
            contentColumn.animate()
                .translationY(0f)
                .setDuration(ENTER_DURATION_MS)
                .setInterpolator(PathInterpolator(0.2f, 1f, 0.3f, 1f))
                .start()
        }
    }

    @Suppress("DEPRECATION")
    private fun configureNavigationBar(root: View, surface: View) {
        val window = dialog.window ?: return
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) window.navigationBarDividerColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(bars.left, 0, bars.right, 0)
            if (surface.layoutParams.height != bars.bottom) {
                surface.updateLayoutParams { height = bars.bottom }
            }
            insets
        }
    }

    private fun updateNavigationBarAppearance(colors: ChatColorTokens) {
        val window = dialog.window ?: return
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightNavigationBars =
            ColorUtils.calculateLuminance(colors.bgColorDialog) >= 0.5
    }

    private fun dismissWithAnimation(rootContainer: View, onDismissed: (() -> Unit)? = null) {
        if (isDismissing) {
            return
        }
        isDismissing = true
        val finishDismiss = {
            if (dialog.isShowing) {
                dialog.dismiss()
            }
            viewScope?.cancel()
            viewScope = null
            contentColumnRef = null
            onDismissed?.invoke()
        }
        val contentColumn = contentColumnRef ?: run {
            finishDismiss()
            return
        }
        contentColumn.animate()
            .translationY(contentColumn.height.toFloat())
            .setDuration(EXIT_DURATION_MS)
            .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
            .withEndAction { finishDismiss() }
            .start()
    }

    private fun createTitleView(context: Context, text: String): TextView {
        val padH = ChatMetrics.px(TITLE_PADDING_H_DP)
        val padV = ChatMetrics.px(TITLE_PADDING_V_DP)
        return TextView(context).apply {
            this.text = text
            applyChatFont(ChatThemeStore.shared(context).themeState.value.fonts.summary)
            gravity = Gravity.CENTER
            setPadding(padH, padV, padH, padV)
            setBackgroundColor(colors.bgColorDialog)
            setTextColor(colors.textColorSecondary)
            themedSurfaces.add(this)
            themedTexts.add(this to { c: ChatColorTokens -> c.textColorSecondary })
        }
    }

    private fun createOptionItemView(context: Context, option: ActionItem, rootContainer: View): TextView {
        val colorOf = { c: ChatColorTokens ->
            when {
                option.isDestructive -> c.textColorError
                !option.isEnabled -> c.textColorDisable
                else -> c.textColorPrimary
            }
        }
        return createSheetText(context, option.text, colorOf).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ChatMetrics.px(ChatMetrics.SHEET_ITEM_HEIGHT)
            )
            isEnabled = option.isEnabled
            isClickable = option.isEnabled
            if (option.isEnabled) {
                setOnClickListener {
                    dismissWithAnimation(rootContainer) { onActionSelected(option) }
                }
            }
        }
    }

    private fun createSheetText(context: Context, text: String, colorOf: (ChatColorTokens) -> Int): TextView {
        return TextView(context).apply {
            this.text = text
            applyChatFont(ChatThemeStore.shared(context).themeState.value.fonts.body)
            gravity = Gravity.CENTER
            setTextColor(colorOf(colors))
            setBackgroundColor(colors.bgColorDialog)
            themedSurfaces.add(this)
            themedTexts.add(this to colorOf)
        }
    }

    private fun createDivider(context: Context): View {
        return View(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, DIVIDER_HEIGHT_PX)
            setBackgroundColor(colors.strokeColorPrimary)
            dividers.add(this)
        }
    }

    private fun observeTheme(contentColumn: View) {
        viewScope?.cancel()
        viewScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        viewScope?.launch {
            ChatThemeStore.shared(dialog.context).themeState.collectLatest { state ->
                val c = state.colors
                if (extendIntoNavigationBar) updateNavigationBarAppearance(c)
                (contentColumn.background as? GradientDrawable)?.setColor(c.bgColorBottomBar)
                themedSurfaces.forEach { it.setBackgroundColor(c.bgColorDialog) }
                themedTexts.forEach { (view, colorOf) -> view.setTextColor(colorOf(c)) }
                dividers.forEach { it.setBackgroundColor(c.strokeColorPrimary) }
            }
        }
    }
}

// Hairline divider (design 0.5pt) rendered as a single physical pixel.
private const val DIVIDER_HEIGHT_PX = 1