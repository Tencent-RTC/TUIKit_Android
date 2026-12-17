package com.trtc.uikit.roomkit.inroom.features.setting

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.theme.RoomTheme
import com.trtc.uikit.roomkit.inroom.views.TitleDisplaying

class RoomVideoEffectButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr), TitleDisplaying {

    var onRequestDismiss: (() -> Unit)? = null
    var onRequestShow: (() -> Unit)? = null

    override var showsTitle: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            labelView.isVisible = value
        }

    private val iconView: ImageView
    private val labelView: AppCompatTextView

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_video_effect_button, this, true)
        iconView = findViewById(R.id.icon)
        labelView = findViewById(R.id.label)
        setOnClickListener {
            onRequestDismiss?.invoke()
            onRequestShow?.invoke()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
        applyTheme()
    }

    private fun applyTheme() {
        (iconView.parent as View).background =
            AppCompatResources.getDrawable(context, R.drawable.roomkit_bg_toolbar_button)
        iconView.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_virtual_bg))
        labelView.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        val scale = if (pressed) PRESSED_SCALE else 1f
        animate().setDuration(PRESSED_DURATION.toLong()).scaleX(scale).scaleY(scale)
    }

    private companion object {
        const val PRESSED_SCALE = 0.92f
        const val PRESSED_DURATION = 80
    }
}
