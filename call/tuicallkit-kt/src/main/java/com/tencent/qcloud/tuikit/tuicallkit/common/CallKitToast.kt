package com.tencent.qcloud.tuikit.tuicallkit.common

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import com.tencent.qcloud.tuikit.tuicallkit.R
import kotlin.math.roundToInt

internal object CallKitToast {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentToast: Toast? = null

    fun show(text: CharSequence) {
        if (text.isEmpty()) {
            return
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { show(text) }
            return
        }
        val context = CallKitContext.requireContext()
        val density = context.resources.displayMetrics.density
        val label = TextView(context).apply {
            this.text = text
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            val horizontalPadding = (16 * density).roundToInt()
            val verticalPadding = (10 * density).roundToInt()
            setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
            setBackgroundResource(R.drawable.tuicallkit_bg_toast)
        }
        currentToast?.cancel()
        currentToast = Toast(context).apply {
            @Suppress("DEPRECATION")
            view = label
            duration = Toast.LENGTH_SHORT
            setGravity(Gravity.CENTER, 0, 0)
            show()
        }
    }
}
