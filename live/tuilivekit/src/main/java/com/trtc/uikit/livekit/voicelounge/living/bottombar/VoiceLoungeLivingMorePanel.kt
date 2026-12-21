package com.trtc.uikit.livekit.voicelounge.living.bottombar

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.WindowInsetsCompat
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.BottomSheetView
import com.trtc.uikit.livekit.common.theme.LiveSwitch
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.common.theme.ScreenUtil
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeLivingActions
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeRole
import com.trtc.uikit.livekit.voicelounge.living.confirm.VoiceLoungeAlertView
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.roundedDrawable
import com.trtc.uikit.livekit.voicelounge.setPressAlpha
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSeatLayout
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSettings
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeColor
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeSkin
import com.trtc.uikit.livekit.voicelounge.tint
import com.trtc.uikit.livekit.voicelounge.voiceLoungeActivity
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import com.trtc.uikit.livekit.voicelounge.whiteAlpha

/**
 * 房内「更多」面板：观众使用音效和礼物设置，主播保留原有分组。
 */
internal class VoiceLoungeLivingMorePanel(
    context: Context,
    private val settings: VoiceLoungeSettings,
    private val livingActions: VoiceLoungeLivingActions,
    private val role: VoiceLoungeRole,
) : BottomSheetView(context) {
    var onComment: (() -> Unit)? = null
    var onBackgroundMusic: (() -> Unit)? = null
    var onAudioEffects: (() -> Unit)? = null
    var onGiftSettings: (() -> Unit)? = null

    private val layoutPanel by lazy {
        com.trtc.uikit.livekit.voicelounge.settings.seatlayout.VoiceLoungeSeatLayoutPanel(context).apply {
            onConfirm = { livingActions.changeLayout(it) }
        }
    }
    private var bottomInset = 0
    private lateinit var transcriberIcon: ImageView
    private lateinit var transcriberBackground: FrameLayout
    private var giftSettingsGeneration = 0

    override val sheetHeight: Int
        get() = ScreenUtil.dip2px(
            if (role == VoiceLoungeRole.HOST) CONTENT_HEIGHT_DP else AUDIENCE_HEIGHT_DP
        ) + bottomInset

    init {
        sheetTitle = null
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val hInset = context.dp(HORIZONTAL_INSET_DP)
        contentView.addView(
            root, frameParams(MATCH, WRAP, Gravity.TOP, start = hInset, end = hInset, top = context.dp(TOP_INSET_DP)),
        )

        val isHost = role == VoiceLoungeRole.HOST
        val audioItem = makeItem(
            if (isHost) R.drawable.livekit_voiceroom_more_audio_effect else R.drawable.livekit_voicelounge_audience_audio,
            if (isHost) R.string.livekit_voicelounge_living_host_audio_effects else R.string.livekit_pusher_audio_effects,
            compact = !isHost,
        )
        val giftSettingsItem = makeItem(
            if (isHost) R.drawable.livekit_voicelounge_gift_settings else R.drawable.livekit_voicelounge_audience_gift_settings,
            R.string.livekit_voicelounge_gift_settings_title, compact = !isHost,
        )
        audioItem.setOnClickListener { dismiss(); onAudioEffects?.invoke() }
        giftSettingsItem.setOnClickListener {
            val request = giftSettingsGeneration
            dismiss {
                if (request == giftSettingsGeneration) {
                    giftSettingsGeneration++
                    onGiftSettings?.invoke()
                }
            }
        }

        if (isHost) {
            setupHostItems(root, audioItem, giftSettingsItem)
        } else {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            root.addView(row, linearParams(MATCH, WRAP))
            listOf(audioItem, giftSettingsItem).forEach { row.addView(it, linearParams(0, WRAP, weight = 1f)) }
        }
    }

    private fun setupHostItems(root: LinearLayout, audioItem: View, giftSettingsItem: View) {
        root.addView(groupTitle(R.string.livekit_voicelounge_more_sound_group), linearParams(MATCH, WRAP))
        // 原型：每项固定列宽、整体左对齐（不按 1/3 均分铺满整行）。
        val soundRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        root.addView(soundRow, linearParams(MATCH, WRAP, top = context.dp(12)))
        val musicItem = makeItem(R.drawable.livekit_living_setting_music, R.string.livekit_voicelounge_living_bgm)
        addRowItems(soundRow, listOf(musicItem, audioItem))
        musicItem.setOnClickListener { dismiss(); onBackgroundMusic?.invoke() }

        // 互动功能
        root.addView(
            groupTitle(R.string.livekit_voicelounge_more_interact_group),
            linearParams(MATCH, WRAP, top = context.dp(20)),
        )
        val interactRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        root.addView(interactRow, linearParams(MATCH, WRAP, top = context.dp(12)))
        val layoutItem = makeItem(R.drawable.livekit_living_more, R.string.livekit_voicelounge_living_layout_setting)
        val transcriberItem =
            makeItem(R.drawable.livekit_voicelounge_transcriber, R.string.livekit_voicelounge_caption_title)
        transcriberBackground = transcriberItem.getChildAt(0) as FrameLayout
        transcriberIcon = transcriberBackground.getChildAt(0) as ImageView
        val commentItem =
            makeItem(R.drawable.livekit_living_setting_comment, R.string.livekit_voicelounge_living_comment)
        // 实时字幕当前随主干隐藏：仍构造以保持 applyTranscriberState 的引用，但不加入可见行。
        addRowItems(interactRow, listOf(layoutItem, commentItem, giftSettingsItem))

        layoutItem.setOnClickListener {
            dismiss()
            layoutPanel.show(
                settings.seatLayout,
                setAsDefault = VoiceLoungeSeatLayout.savedDefault(context) != null,
                skin = settings.skin,
            )
        }
        transcriberItem.setOnClickListener {
            val nextEnabled = !settings.isTranscriberEnabled
            livingActions.updateTranscriber(
                com.trtc.uikit.livekit.voicelounge.settings.aitranscriber.VoiceLoungeAITranscriberPanel.State(
                    isEnabled = nextEnabled,
                    showOriginal = settings.transcriberShowOriginal,
                    scale = settings.transcriberScale,
                    language = settings.transcriberLanguage,
                    saveAsDefault = false,
                ),
            )
            applyTranscriberState()
        }
        commentItem.setOnClickListener {
            dismiss()
            onComment?.invoke()
        }
    }

    override fun show() {
        giftSettingsGeneration++
        bottomInset = navigationBarHeight(context)
        updateSheetHeight(animated = false)
        if (role == VoiceLoungeRole.HOST) applyTranscriberState()
        super.show()
    }

    private fun addRowItems(row: LinearLayout, items: List<View>) {
        items.forEachIndexed { i, item ->
            row.addView(
                item, linearParams(context.dp(ITEM_WIDTH_DP), WRAP, start = if (i == 0) 0 else context.dp(ITEM_GAP_DP))
            )
        }
    }

    private fun groupTitle(@StringRes title: Int): View = voiceLoungeText(
        context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.TERTIARY, Gravity.START, emphasized = true,
        text = context.getString(title),
    )

    private fun applyTranscriberState() {
        val isOn = settings.isTranscriberEnabled
        transcriberBackground.background =
            if (isOn) ovalDrawable(Color.WHITE) else ovalDrawable(VoiceLoungeColor.overlaySoft)
        transcriberIcon.tint(if (isOn) Color.BLACK else whiteAlpha(0.92f))
    }

    fun cancelGiftSettingsLaunch() {
        giftSettingsGeneration++
    }

    fun dismissChildren() {
        if (layoutPanel.isShowing) layoutPanel.dismiss()
    }

    private fun makeItem(@DrawableRes icon: Int, @StringRes title: Int, compact: Boolean = false): LinearLayout {
        val item = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val backgroundSize = ScreenUtil.dip2px(if (compact) 44f else ICON_PLATE_DP.toFloat())
        val iconSize = ScreenUtil.dip2px(if (compact) 22f else ICON_SIZE_DP.toFloat())
        val iconBackground = FrameLayout(context).apply { background = ovalDrawable(VoiceLoungeColor.overlaySoft) }
        val image = ImageView(context).apply {
            setImageResource(icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        iconBackground.addView(image, frameParams(iconSize, iconSize, Gravity.CENTER))
        item.addView(iconBackground, linearParams(backgroundSize, backgroundSize, top = context.dp(4)))
        val label = voiceLoungeText(
            context, LiveTheme.TextRole.CONTROL, LiveTheme.TextTone.SECONDARY, Gravity.CENTER,
            text = context.getString(title),
        )
        label.setSingleLine(true)
        item.addView(label, linearParams(MATCH, WRAP, top = context.dp(8)))
        item.setPressAlpha()
        return item
    }

    private companion object {
        const val HORIZONTAL_INSET_DP = 20
        const val TOP_INSET_DP = 28
        const val ICON_PLATE_DP = 56
        const val ICON_SIZE_DP = 26
        const val ITEM_WIDTH_DP = 72
        const val ITEM_GAP_DP = 14
        const val CONTENT_HEIGHT_DP = 320f
        const val AUDIENCE_HEIGHT_DP = 140f
    }
}

internal class VoiceLoungeGiftSettingsPanel(context: Context, private val role: VoiceLoungeRole) :
    BottomSheetView(context) {
    var onToggleCardEffects: (() -> Unit)? = null
    var onToggleFullscreenEffects: ((Boolean) -> Unit)? = null

    private var cardEffectsAlert: VoiceLoungeAlertView? = null
    private val cardEffectsSwitch = LiveSwitch(context)
    private val fullscreenEffectsSwitch = LiveSwitch(context)
    private var cardEffectsEnabled = true
    private val rowBackgroundColor = 0xFF16171F.toInt()
    private var bottomInset = 0

    override val sheetHeight: Int
        get() = ScreenUtil.dip2px(if (role == VoiceLoungeRole.HOST) 190f else 132f) + bottomInset

    init {
        sheetTitle = context.getString(R.string.livekit_voicelounge_gift_settings_title)
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val inset = ScreenUtil.dip2px(16f)
        contentView.addView(
            rows, frameParams(MATCH, WRAP, Gravity.TOP, start = inset, end = inset, top = ScreenUtil.dip2px(60f)),
        )
        if (role == VoiceLoungeRole.HOST) {
            rows.addView(
                switchRow(R.string.livekit_voicelounge_gift_settings_voice_cards, cardEffectsSwitch),
                linearParams(MATCH, ScreenUtil.dip2px(48f))
            )
            cardEffectsSwitch.onCheckedChange = {
                // 保留上一次确认的显示状态，直到收到同房动效设置。
                cardEffectsSwitch.setChecked(cardEffectsEnabled, animate = false)
                if (cardEffectsSwitch.isEnabled) onToggleCardEffects?.invoke()
            }
        }
        rows.addView(
            switchRow(R.string.livekit_voicelounge_gift_settings_fullscreen, fullscreenEffectsSwitch),
            linearParams(
                MATCH, ScreenUtil.dip2px(48f), top = if (role == VoiceLoungeRole.HOST) ScreenUtil.dip2px(10f) else 0
            ),
        )
        fullscreenEffectsSwitch.onCheckedChange = { onToggleFullscreenEffects?.invoke(it) }
    }

    fun show(skin: VoiceLoungeSkin) {
        bottomInset = navigationBarHeight(context)
        cardEffectsSwitch.onTrackColor = skin.mid
        fullscreenEffectsSwitch.onTrackColor = skin.mid
        show()
    }

    fun showCardEffectsConfirmation(
        title: String,
        message: String,
        confirmTitle: String,
        skin: VoiceLoungeSkin,
        destructive: Boolean,
        onConfirm: () -> Unit,
    ) {
        if (!isShowing) return
        val alert = cardEffectsAlert ?: VoiceLoungeAlertView(context).also {
            window?.addContentView(it, frameParams(MATCH, MATCH)) ?: return
            val accessibility = contentView.importantForAccessibility
            val focusability = contentView.descendantFocusability
            it.onDismiss = {
                contentView.importantForAccessibility = accessibility
                contentView.descendantFocusability = focusability
            }
            cardEffectsAlert = it
        }
        contentView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        contentView.descendantFocusability = FrameLayout.FOCUS_BLOCK_DESCENDANTS
        alert.show(title, message, confirmTitle, skin, destructive, onConfirm)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val alert = cardEffectsAlert
        if (alert?.visibility == View.VISIBLE) alert.dismiss() else super.onBackPressed()
    }

    override fun sheetWillDismiss() {
        cardEffectsAlert?.dismiss()
    }

    override fun sheetDidDismiss() {
        cardEffectsAlert?.dismiss(immediately = true)
    }

    fun setCardEffects(disabled: Boolean, updating: Boolean) {
        cardEffectsEnabled = !disabled
        cardEffectsSwitch.setChecked(cardEffectsEnabled, animate = false)
        cardEffectsSwitch.isEnabled = !updating
        cardEffectsSwitch.alpha = if (updating) 0.5f else 1f
    }

    fun setFullscreenEffectsState(enabled: Boolean) = fullscreenEffectsSwitch.setChecked(enabled, animate = false)

    private fun switchRow(@StringRes title: Int, toggle: LiveSwitch): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val inset = ScreenUtil.dip2px(14f)
        setPaddingRelative(inset, 0, inset, 0)
        background = roundedDrawable(rowBackgroundColor, ScreenUtil.dip2px(14f).toFloat())
        val text = context.getString(title)
        val label = voiceLoungeText(context, LiveTheme.TextRole.BODY, LiveTheme.TextTone.PRIMARY, text = text)
        label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(label, linearParams(0, WRAP, weight = 1f, end = ScreenUtil.dip2px(8f)))
        toggle.contentDescription = text
        addView(toggle, linearParams(WRAP, WRAP))
    }
}

private fun navigationBarHeight(context: Context): Int {
    val insets = context.voiceLoungeActivity()?.window?.decorView?.rootWindowInsets ?: return 0
    return WindowInsetsCompat.toWindowInsetsCompat(insets).getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
}
