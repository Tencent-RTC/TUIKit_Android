package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.content.Context
import android.view.inputmethod.InputMethodManager
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.widgets.ActionItem
import io.trtc.tuikit.chat.uikit.components.widgets.ActionSheet

internal object ChatMeetingStartSheet {
    fun show(activity: Activity, onConfirm: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        activity.currentFocus?.clearFocus()
        ActionSheet.show(
            context = activity,
            options = listOf(ActionItem(text = activity.getString(R.string.demo_meeting_start))),
            title = activity.getString(R.string.demo_meeting_confirm_description),
            extendIntoNavigationBar = true,
        ) {
            if (!activity.isFinishing && !activity.isDestroyed) onConfirm()
        }
    }
}
