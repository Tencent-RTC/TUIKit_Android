package com.tencent.qcloud.tuikit.tuicallkit.common

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.tencent.qcloud.tuikit.tuicallkit.R

internal class LightSheetHeader @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    internal var onClose: (() -> Unit)? = null
        set(value) {
            field = value
            closeButton.isVisible = value != null
        }

    private val titleLabel: TextView
    private val closeButton: TextView

    init {
        LayoutInflater.from(context).inflate(R.layout.tuicallkit_light_sheet_header, this, true)
        titleLabel = findViewById(R.id.sheet_title)
        closeButton = findViewById(R.id.close_button)
        closeButton.setOnClickListener { onClose?.invoke() }
    }

    fun setTitle(title: CharSequence) {
        titleLabel.text = title
    }
}
