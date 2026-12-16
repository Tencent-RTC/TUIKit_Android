package io.trtc.tuikit.chat.uikit.components.widgets

import android.app.Dialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.view.setPadding
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatColorTokens
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeState
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import android.graphics.Color

class ChatAlertDialog(
    private val context: Context,
    private val gravity: ChatPopover.PanelGravity = ChatPopover.PanelGravity.CENTER,
) {
    private val DIVIDER_THICKNESS_PX = 1

    private companion object {
        const val DIALOG_PADDING_H = 24
        const val DIALOG_PADDING_V = 32
        const val DIALOG_CONTENT_GAP = 8
        const val DIALOG_ICON_SIZE = 20
        const val DIALOG_ICON_GAP = 8
    }

    private lateinit var rootLayout: LinearLayout
    private lateinit var config: DialogConfig
    private var atomicPopover: ChatPopover? = null
    private var dialogScope: CoroutineScope? = null
    private var countdownJob: Job? = null
    private var cancelButtonView: TextView? = null
    private var originalCancelText: String = ""

    enum class TextColorPreset {
        PRIMARY, GREY, BLUE, RED
    }

    data class DialogConfig(
        var title: String = "",
        var content: String? = null,
        var iconView: View? = null,
        var autoDismiss: Boolean = false,
        var countdownDuration: Long = 0,
        var confirmConfig: ButtonConfig? = null,
        var cancelConfig: ButtonConfig? = null,
        val itemList: MutableList<ButtonConfig> = mutableListOf(),
    )

    class ButtonConfig(
        var text: String,
        var type: TextColorPreset,
        var onClick: ((Dialog) -> Unit)?,
        var isBold: Boolean,
    )

    fun init(block: DialogConfig.() -> Unit) {
        config = DialogConfig().apply(block)
        val tokens = getCurrentTokens(context)
        rootLayout = createRootLayout(tokens)
        renderDialogContent(rootLayout, config, null, tokens)
    }

    fun show(): Dialog {
        atomicPopover?.dismiss()
        dialogScope?.cancel()
        countdownJob?.cancel()
        dialogScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

        val panel = ChatPopover(context, gravity)

        atomicPopover = panel.apply {
            setContent(rootLayout)
            setCancelable(config.autoDismiss)
            setCanceledOnTouchOutside(config.autoDismiss)
            setOnDismissListener {
                atomicPopover = null
                dialogScope?.cancel()
                dialogScope = null
                countdownJob?.cancel()
                countdownJob = null
            }
        }

        dialogScope?.launch {
            ChatThemeStore.shared(context).themeState.collectLatest {
                if (panel.isShowing) {
                    val newTokens = getCurrentTokens(context)
                    updateDialogTheme(rootLayout, config, panel, newTokens)
                }
            }
        }

        atomicPopover?.show()
        
        if (config.countdownDuration > 0 && cancelButtonView != null) {
            startCountdown(config.countdownDuration)
        }
        
        return atomicPopover!!
    }

    fun dismiss() {
        dialogScope?.cancel()
        dialogScope = null
        countdownJob?.cancel()
        countdownJob = null
        atomicPopover?.dismiss()
        atomicPopover = null
    }

    fun isShowing(): Boolean {
        return atomicPopover?.isShowing == true
    }

    private fun getCurrentTokens(context: Context): ChatThemeState {
        return ChatThemeStore.shared(context).themeState.value
    }

    private fun createRootLayout(tokens: ChatThemeState): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
    }

    private fun renderDialogContent(
        root: LinearLayout,
        config: DialogConfig,
        dialog: Dialog?,
        tokens: ChatThemeState,
    ) {
        root.removeAllViews()
        renderHeaderSection(root, config, tokens)
        renderBottomSection(root, config, dialog, tokens)
    }

    private fun updateDialogTheme(
        root: LinearLayout,
        config: DialogConfig,
        dialog: Dialog,
        tokens: ChatThemeState,
    ) {
        root.removeAllViews()
        renderDialogContent(root, config, dialog, tokens)
    }

    private fun renderHeaderSection(
        root: LinearLayout,
        config: DialogConfig,
        tokens: ChatThemeState,
    ) {
        val headerContainer = createHeaderContainer()
        root.addView(headerContainer)
        val hasTitle = !config.title.isNullOrEmpty()
        if (hasTitle || config.iconView != null) {
            val titleWrapper = createTitleWrapper()
            headerContainer.addView(titleWrapper)
            renderIconIfPresent(titleWrapper, config)
            if (hasTitle) {
                renderTitleText(titleWrapper, config, tokens)
            }
        }
        renderMessageContentIfPresent(headerContainer, config, tokens, hasTitle)
    }

    private fun createHeaderContainer(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val paddingPx = ChatMetrics.px(DIALOG_PADDING_H)
            val paddingVPx = ChatMetrics.px(DIALOG_PADDING_V)
            setPadding(paddingPx, paddingVPx, paddingPx, paddingVPx)
        }
    }

    private fun createTitleWrapper(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun renderIconIfPresent(
        parent: ViewGroup,
        config: DialogConfig,
    ) {
        val iconView = config.iconView
        if (iconView != null) {
            val size = ChatMetrics.px(DIALOG_ICON_SIZE)
            iconView.layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = ChatMetrics.px(DIALOG_ICON_GAP)
            }
            (iconView.parent as? ViewGroup)?.removeView(iconView)
            parent.addView(iconView)
        }
    }

    private fun renderTitleText(parent: ViewGroup, config: DialogConfig, tokens: ChatThemeState) {
        val tvTitle = TextView(context).apply {
            text = config.title
            applyChatFont(tokens.fonts.semibold17)
            setTextColor(tokens.colors.textColorPrimary)
            gravity = Gravity.CENTER
        }
        parent.addView(tvTitle)
    }

    private fun renderMessageContentIfPresent(
        parent: ViewGroup,
        config: DialogConfig,
        tokens: ChatThemeState,
        hasTitle: Boolean,
    ) {
        if (!config.content.isNullOrEmpty()) {
            val tvContent = TextView(context).apply {
                text = config.content
                applyChatFont(tokens.fonts.subBody)
                setTextColor(tokens.colors.textColorSecondary)
                gravity = Gravity.CENTER
                val topPaddingPx = if (hasTitle) ChatMetrics.px(DIALOG_CONTENT_GAP) else 0
                setPadding(0, topPaddingPx, 0, 0)
            }
            parent.addView(tvContent)
        }
    }

    private fun renderBottomSection(
        root: LinearLayout,
        config: DialogConfig,
        dialog: Dialog?,
        tokens: ChatThemeState,
    ) {
        if (config.itemList.isNotEmpty()) {
            renderVerticalListMode(root, config, dialog, tokens)
        } else if (config.confirmConfig != null || config.cancelConfig != null) {
            renderStandardButtonMode(root, config, dialog, tokens)
        }
    }

    private fun renderVerticalListMode(
        root: LinearLayout,
        config: DialogConfig,
        dialog: Dialog?,
        tokens: ChatThemeState,
    ) {
        if (config.itemList.isNotEmpty()) {
            addHorizontalDivider(root, tokens.colors)
        }
        config.itemList.forEachIndexed { index, itemConfig ->
            if (index > 0) addHorizontalDivider(root, tokens.colors)
            val isLastItem = index == config.itemList.lastIndex
            val itemBtn = createButtonView(
                itemConfig,
                tokens,
                isBottomLeftRounded = isLastItem && gravity == ChatPopover.PanelGravity.CENTER,
                isBottomRightRounded = isLastItem && gravity == ChatPopover.PanelGravity.CENTER
            )
            val heightPx = ChatMetrics.px(ChatMetrics.SHEET_ITEM_HEIGHT)
            itemBtn.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heightPx
            )
            itemBtn.setOnClickListener {
                itemConfig.onClick?.invoke(dialog!!)
                dialog?.dismiss()
            }
            root.addView(itemBtn)
        }
    }

    private fun renderStandardButtonMode(
        root: LinearLayout,
        config: DialogConfig,
        dialog: Dialog?,
        tokens: ChatThemeState,
    ) {
        addHorizontalDivider(root, tokens.colors)

        val heightPx = ChatMetrics.px(ChatMetrics.SHEET_ITEM_HEIGHT)
        val buttonContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heightPx
            )
        }
        root.addView(buttonContainer)

        val hasCancel = config.cancelConfig != null
        val hasConfirm = config.confirmConfig != null
        val isCenterGravity = gravity == ChatPopover.PanelGravity.CENTER

        config.cancelConfig?.let { btnConfig ->
            val isOnlyCancel = !hasConfirm
            originalCancelText = btnConfig.text
            val displayText = if (config.countdownDuration > 0) {
                "$originalCancelText (${config.countdownDuration})"
            } else {
                btnConfig.text
            }
            val displayConfig = ButtonConfig(displayText, btnConfig.type, btnConfig.onClick, btnConfig.isBold)
            val btnView = createButtonView(
                displayConfig,
                tokens,
                isBottomLeftRounded = isCenterGravity,
                isBottomRightRounded = isOnlyCancel && isCenterGravity
            )
            cancelButtonView = btnView
            btnView.setOnClickListener {
                btnConfig.onClick?.invoke(dialog ?: return@setOnClickListener)
                dialog?.dismiss()
            }
            buttonContainer.addView(
                btnView,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            )
        }

        if (hasCancel && hasConfirm) {
            addVerticalDivider(buttonContainer, tokens.colors)
        }

        config.confirmConfig?.let { btnConfig ->
            val isOnlyConfirm = !hasCancel
            val btnView = createButtonView(
                btnConfig,
                tokens,
                isBottomLeftRounded = isOnlyConfirm && isCenterGravity,
                isBottomRightRounded = isCenterGravity
            )
            btnView.setOnClickListener {
                btnConfig.onClick?.invoke(dialog ?: return@setOnClickListener)
                dialog?.dismiss()
            }
            buttonContainer.addView(
                btnView,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            )
        }
    }

    private fun addHorizontalDivider(root: ViewGroup, colorTokens: ChatColorTokens) {
        val view = View(context).apply {
            layoutParams =
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, DIVIDER_THICKNESS_PX)
            setBackgroundColor(colorTokens.strokeColorPrimary)
        }
        root.addView(view)
    }

    private fun addVerticalDivider(root: ViewGroup, colorTokens: ChatColorTokens) {
        val view = View(context).apply {
            layoutParams =
                LinearLayout.LayoutParams(DIVIDER_THICKNESS_PX, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(colorTokens.strokeColorPrimary)
        }
        root.addView(view)
    }

    private fun createButtonView(
        config: ButtonConfig,
        tokens: ChatThemeState,
        isBottomLeftRounded: Boolean = false,
        isBottomRightRounded: Boolean = false,
    ): TextView {
        val buttonView = TextView(context).apply {
            text = config.text
            applyChatFont(if (config.isBold) tokens.fonts.semibold17 else tokens.fonts.body)
            gravity = Gravity.CENTER
            setTextColor(resolveButtonTextColor(config.type, tokens.colors))
        }

        buttonView.setBackgroundColor(Color.TRANSPARENT)

        if (isBottomLeftRounded || isBottomRightRounded) {
            val cornerRadiusPx = ChatMetrics.pxF(ChatMetrics.DIALOG_RADIUS)
            val br = if (isBottomRightRounded) cornerRadiusPx else 0f
            val bl = if (isBottomLeftRounded) cornerRadiusPx else 0f

            val radii = floatArrayOf(
                0f, 0f,
                0f, 0f,
                br, br,
                bl, bl
            )

            val drawable = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadii = radii
            }
            buttonView.background = drawable
        }

        return buttonView
    }

    @ColorInt
    private fun resolveButtonTextColor(type: TextColorPreset, colorTokens: ChatColorTokens): Int {
        return when (type) {
            TextColorPreset.RED -> colorTokens.textColorError
            TextColorPreset.BLUE -> colorTokens.textColorLink
            TextColorPreset.PRIMARY -> colorTokens.textColorPrimary
            TextColorPreset.GREY -> colorTokens.textColorSecondary
        }
    }

    private fun startCountdown(durationSeconds: Long) {
        countdownJob?.cancel()
        countdownJob = dialogScope?.launch {
            var remaining = durationSeconds
            while (remaining >= 1 && atomicPopover?.isShowing == true) {
                cancelButtonView?.text = "$originalCancelText ($remaining)"
                delay(1000)
                remaining--
            }
            if (atomicPopover?.isShowing == true) {
                atomicPopover?.dismiss()
            }
        }
    }
}

fun ChatAlertDialog.DialogConfig.init(
    title: String,
    content: String? = null,
    iconView: View? = null,
    autoDismiss: Boolean = false,
) {
    this.title = title
    this.content = content
    this.iconView = iconView
    this.autoDismiss = autoDismiss
}

fun ChatAlertDialog.DialogConfig.addItem(
    text: String,
    type: ChatAlertDialog.TextColorPreset = ChatAlertDialog.TextColorPreset.GREY,
    isBold: Boolean = false,
    onClick: ((Dialog) -> Unit)? = null,
) {
    val config = ChatAlertDialog.ButtonConfig(text, type, onClick, isBold)
    itemList.add(config)
}

fun ChatAlertDialog.DialogConfig.items(
    items: List<Pair<String, ChatAlertDialog.TextColorPreset>>,
    isBold: Boolean = false,
    onClick: (Dialog, Int, String) -> Unit,
) {
    items.forEachIndexed { index, (text, type) ->
        addItem(text, type, isBold) { dialog -> onClick(dialog, index, text) }
    }
}

fun ChatAlertDialog.DialogConfig.confirmButton(
    text: String,
    type: ChatAlertDialog.TextColorPreset = ChatAlertDialog.TextColorPreset.BLUE,
    isBold: Boolean = false,
    onClick: ((Dialog) -> Unit)? = null,
) {
    this.confirmConfig = ChatAlertDialog.ButtonConfig(text, type, onClick, isBold)
}

fun ChatAlertDialog.DialogConfig.cancelButton(
    text: String,
    type: ChatAlertDialog.TextColorPreset = ChatAlertDialog.TextColorPreset.GREY,
    isBold: Boolean = false,
    onClick: ((Dialog) -> Unit)? = null,
) {
    this.cancelConfig = ChatAlertDialog.ButtonConfig(text, type, onClick, isBold)
}