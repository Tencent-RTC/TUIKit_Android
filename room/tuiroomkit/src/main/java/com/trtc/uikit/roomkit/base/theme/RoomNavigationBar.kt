package com.trtc.uikit.roomkit.base.theme

import android.app.Activity
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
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
    }
}
