package com.trtc.uikit.livekit.voicelounge.living.bottombar

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.common.theme.BottomSheetView
import com.trtc.uikit.livekit.common.theme.LiveTheme
import com.trtc.uikit.livekit.voicelounge.MATCH
import com.trtc.uikit.livekit.voicelounge.WRAP
import com.trtc.uikit.livekit.voicelounge.dp
import com.trtc.uikit.livekit.voicelounge.frameParams
import com.trtc.uikit.livekit.voicelounge.linearParams
import com.trtc.uikit.livekit.voicelounge.living.VoiceLoungeLivingActions
import com.trtc.uikit.livekit.voicelounge.ovalDrawable
import com.trtc.uikit.livekit.voicelounge.setPressAlpha
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSeatLayout
import com.trtc.uikit.livekit.voicelounge.settings.VoiceLoungeSettings
import com.trtc.uikit.livekit.voicelounge.settings.theme.VoiceLoungeColor
import com.trtc.uikit.livekit.voicelounge.tint
import com.trtc.uikit.livekit.voicelounge.voiceLoungeActivity
import com.trtc.uikit.livekit.voicelounge.voiceLoungeText
import com.trtc.uikit.livekit.voicelounge.whiteAlpha

internal class VoiceLoungeLivingMorePanel(
    context: Context,
    private val settings: VoiceLoungeSettings,
    private val livingActions: VoiceLoungeLivingActions,
) : BottomSheetView(context) {
    var onComment: (() -> Unit)? = null

    private val layoutPanel by lazy {
        com.trtc.uikit.livekit.voicelounge.settings.seatlayout.VoiceLoungeSeatLayoutPanel(context).apply {
            onConfirm = { livingActions.changeLayout(it) }
        }
    }
    private var bottomInset = 0
    private lateinit var transcriberIcon: ImageView
    private lateinit var transcriberBackground: FrameLayout

    override val sheetHeight: Int get() = context.dp(CONTENT_HEIGHT_DP) + bottomInset

    init {
        sheetTitle = null
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val hInset = context.dp(HORIZONTAL_INSET_DP)
        contentView.addView(
            row, frameParams(MATCH, WRAP, Gravity.TOP, start = hInset, end = hInset, top = context.dp(TOP_INSET_DP)),
        )

        val layoutItem = makeItem(R.drawable.livekit_living_more, R.string.livekit_voicelounge_living_layout_setting)
        val transcriberItem =
            makeItem(R.drawable.livekit_voicelounge_transcriber, R.string.livekit_voicelounge_caption_title)
        transcriberBackground = transcriberItem.getChildAt(0) as FrameLayout
        transcriberIcon = transcriberBackground.getChildAt(0) as ImageView
        val commentItem =
            makeItem(R.drawable.livekit_living_setting_comment, R.string.livekit_voicelounge_living_comment)
        val items = listOf<View>(layoutItem, commentItem)
        items.forEach { row.addView(it, linearParams(0, WRAP, 1f)) }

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
        bottomInset = navigationBarHeight()
        updateSheetHeight(animated = false)
        applyTranscriberState()
        super.show()
    }

    private fun applyTranscriberState() {
        val isOn = settings.isTranscriberEnabled
        transcriberBackground.background =
            if (isOn) ovalDrawable(Color.WHITE) else ovalDrawable(VoiceLoungeColor.overlaySoft)
        transcriberIcon.tint(if (isOn) Color.BLACK else whiteAlpha(0.92f))
    }

    fun dismissChildren() {
        if (layoutPanel.isShowing) layoutPanel.dismiss()
    }

    private fun navigationBarHeight(): Int {
        val insets = context.voiceLoungeActivity()?.window?.decorView?.rootWindowInsets ?: return 0
        return androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets)
            .getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
    }

    private fun makeItem(@DrawableRes icon: Int, @StringRes title: Int): LinearLayout = makeItem(
        iconFactory = {
            ImageView(context).apply {
                setImageResource(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        },
        title = title,
    )

    private fun makeItem(iconFactory: () -> View, @StringRes title: Int): LinearLayout {
        val item = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val backgroundSize = context.dp(ICON_PLATE_DP)
        val iconSize = context.dp(ICON_SIZE_DP)
        val iconBackground = FrameLayout(context).apply { background = ovalDrawable(VoiceLoungeColor.overlaySoft) }
        iconBackground.addView(iconFactory(), frameParams(iconSize, iconSize, Gravity.CENTER))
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
        const val TOP_INSET_DP = 30
        const val ICON_PLATE_DP = 50
        const val ICON_SIZE_DP = 26
        const val CONTENT_HEIGHT_DP = 124
    }
}
