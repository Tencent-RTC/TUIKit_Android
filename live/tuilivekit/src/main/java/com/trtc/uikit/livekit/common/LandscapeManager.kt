package com.trtc.uikit.livekit.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo

enum class PlayerOrientation {
    PORTRAIT,
    LANDSCAPE,
}


object LandscapeManager {
    fun apply(context: Context, orientation: PlayerOrientation) {
        val activity = context.findHostActivity() ?: return
        activity.requestedOrientation = when (orientation) {
            PlayerOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            PlayerOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    private fun Context.findHostActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}
