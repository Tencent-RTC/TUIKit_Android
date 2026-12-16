package com.trtc.uikit.roomkit.base.theme

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.util.applyTopWindowInsets

class RoomNavigationBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var title: CharSequence = ""
        set(value) {
            field = value
            titleText.text = value
        }

    val moreButton: ImageView

    var onBack: (() -> Unit)? = null

    private val titleText: TextView

    init {
        LayoutInflater.from(context).inflate(R.layout.roomkit_navigation_bar, this, true)
        titleText = findViewById(R.id.navigation_title)
        moreButton = findViewById(R.id.navigation_more_button)
        findViewById<FrameLayout>(R.id.navigation_bar).applyTopWindowInsets()
        findViewById<ImageView>(R.id.navigation_back_button).setOnClickListener {
            onBack?.invoke() ?: (context as? Activity)?.finish()
        }
        RoomTheme.bind(this, ::applyTheme)
    }

    internal fun applyTheme() {
        findViewById<FrameLayout>(R.id.navigation_bar).setBackgroundColor(
            ContextCompat.getColor(context, R.color.roomkit_bg_surface),
        )
        titleText.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        findViewById<ImageView>(R.id.navigation_back_button).setImageDrawable(
            AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_back),
        )
        moreButton.setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.roomkit_icon_more))
        moreButton.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(context, R.color.roomkit_fg_secondary),
        )
    }
}
