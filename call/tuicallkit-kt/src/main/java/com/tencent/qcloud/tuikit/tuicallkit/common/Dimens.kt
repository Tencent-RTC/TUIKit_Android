package com.tencent.qcloud.tuikit.tuicallkit.common

import android.content.Context
import android.util.TypedValue

internal const val IOS_BOTTOM_SAFE_AREA_DP = 34

internal fun Float.dp(context: Context): Int {
    return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, this, context.resources.displayMetrics).toInt()
}

internal fun Int.dp(context: Context): Int {
    return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, this.toFloat(), context.resources.displayMetrics).toInt()
}
