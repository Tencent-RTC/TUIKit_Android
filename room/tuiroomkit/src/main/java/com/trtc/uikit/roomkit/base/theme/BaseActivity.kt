package com.trtc.uikit.roomkit.base.theme

import android.content.res.Configuration
import android.os.Bundle
import android.view.MotionEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.trtc.uikit.roomkit.base.util.dismissKeyboardOnOutsideTouch

abstract class BaseActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        RoomTheme.apply(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        RoomTheme.register(this, BaseActivity::applyTheme)
        applyTheme()
    }

    private fun applyTheme() {
        RoomTheme.apply(this)
        RoomTheme.applySystemBars(window)
        RoomTheme.applyToHierarchy(window.decorView)
    }

    override fun onDestroy() {
        RoomTheme.unregister(this)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        RoomTheme.applySystemBars(window)
        RoomTheme.dispatchThemeChanged()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        dismissKeyboardOnOutsideTouch(event)
        return super.dispatchTouchEvent(event)
    }
}
