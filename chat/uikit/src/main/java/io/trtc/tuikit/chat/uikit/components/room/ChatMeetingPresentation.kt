package io.trtc.tuikit.chat.uikit.components.room

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingSession
import io.trtc.tuikit.chat.uikit.components.widgets.ChatToast
import java.lang.ref.WeakReference

internal fun ChatMeetingCoordinator.toast(resource: Int) = dispatch {
    if (!isRegistered) return@dispatch
    meetingToast?.cancel()
    if (resource == R.string.demo_meeting_busy) {
        meetingToast = null
        ChatToast.show(
            app,
            app.getString(resource),
            style = ChatToast.Style.ERROR,
            position = ChatToast.Position.CENTER,
        )
        return@dispatch
    }
    val toast = Toast.makeText(app, resource, Toast.LENGTH_SHORT)
    meetingToast = toast
    val hide = Runnable {
        if (meetingToast === toast) {
            toast.cancel()
            meetingToast = null
        }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        toast.addCallback(object : Toast.Callback() {
            public override fun onToastShown() {
                if (meetingToast === toast) mainHandler.postDelayed(hide, ChatMeetingCoordinator.TOAST_DURATION_MS)
            }

            public override fun onToastHidden() {
                mainHandler.removeCallbacks(hide)
                if (meetingToast === toast) meetingToast = null
            }
        })
    }
    toast.show()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) mainHandler.postDelayed(hide, ChatMeetingCoordinator.TOAST_DURATION_MS)
}

internal fun ChatMeetingCoordinator.getActivity(context: Context?): Activity? {
    var current = context
    val seen = mutableSetOf<Context>()
    while (current != null && seen.add(current)) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}

internal fun ChatMeetingCoordinator.minimize(host: ChatMeetingActivity) {
    val current = session?.takeIf { it.host?.get() === host && it.joined } ?: return
    current.minimized = true
    ChatMeetingForegroundService.update(app, current, activityVisible = host.isStarted)
    updateMeetingFloating(current, foregroundActivity?.get() ?: current.source?.get())
    host.minimizeToChat()
    notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.onMeetingHostStopped(host: ChatMeetingActivity) {
    val current = session?.takeIf { it.host?.get() === host && it.joined } ?: return
    if (current.minimized || host.isFinishing || host.isChangingConfigurations || !ChatMeetingOverlay.canShow(app)) return
    current.minimized = true
    if (!updateMeetingFloating(current, foregroundActivity?.get())) {
        current.minimized = false
        return
    }
    notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.onChatActivityResumed(activity: Activity) {
    val current = session?.takeIf { it.joined && !it.releasing } ?: return
    if (activity is ChatMeetingInviteActivity && !current.minimized) return
    current.source = WeakReference(activity)
    ChatMeetingForegroundService.update(app, current, activityVisible = true)
    val wasMinimized = current.minimized
    current.minimized = true
    updateMeetingFloating(current, activity)
    if (!wasMinimized) notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.updateMeetingFloating(current: ChatMeetingSession, activity: Activity?): Boolean {
    if (session !== current || !current.joined || !current.minimized || current.releasing ||
        RoomStore.shared().state.currentRoom.value?.roomID != current.message.roomID) return false
    if (ChatMeetingOverlay.canShow(app) && showSystemMeetingOverlay(current)) return true
    current.systemOverlay?.dismiss()
    current.systemOverlay = null
    if (!ChatMeetingOverlay.canShow(app)) ChatMeetingForegroundService.stop(app, current)
    if (activity != null && !activity.isFinishing && !activity.isDestroyed) attachFloating(current, activity)
    return current.floating?.parent != null
}

private fun ChatMeetingCoordinator.showSystemMeetingOverlay(current: ChatMeetingSession): Boolean {
    if (current.systemOverlay?.isShowing == true) return true
    current.systemOverlay?.dismiss()
    current.floating?.let { current.floatingPosition = it.getPosition() }
    val generation = accountGeneration
    current.systemOverlay = runCatching {
        ChatMeetingOverlay(app, current.joinedAt, current.floatingPosition,
            onRestore = { if (isCurrentSession(current, generation)) restore(app) },
            onPositionChanged = { current.floatingPosition = it },
        ).takeIf { it.show() }
    }.getOrNull()
    if (current.systemOverlay == null) return false
    (current.floating?.parent as? ViewGroup)?.removeView(current.floating)
    current.floating = null
    return true
}

private fun ChatMeetingCoordinator.attachFloating(current: ChatMeetingSession, activity: Activity) {
    if (activity is ChatMeetingActivity) return
    val decor = activity.window.decorView as? ViewGroup ?: return
    var floating = current.floating
    if (floating == null || getActivity(floating.context) !== activity) {
        current.floatingPosition = floating?.getPosition() ?: current.floatingPosition
        (floating?.parent as? ViewGroup)?.removeView(floating)
        floating = ChatMeetingFloatingView(activity, current.joinedAt) { restore(activity) }
        floating.setPosition(current.floatingPosition)
        current.floating = floating
    }
    if (floating.parent !== decor) {
        (floating.parent as? ViewGroup)?.removeView(floating)
        decor.addView(floating, FrameLayout.LayoutParams(-1, -1))
    }
    floating.bringToFront()
}

internal fun ChatMeetingCoordinator.hideMeetingFloating(current: ChatMeetingSession) {
    current.floating?.let { current.floatingPosition = it.getPosition() }
    (current.floating?.parent as? ViewGroup)?.removeView(current.floating)
    current.floating = null
    current.systemOverlay?.dismiss()
    current.systemOverlay = null
}

internal fun ChatMeetingCoordinator.onMeetingHostVisible(host: ChatMeetingActivity) {
    val current = session?.takeIf { it.host?.get() === host && it.joined } ?: return
    val wasMinimized = current.minimized
    current.minimized = false
    hideMeetingFloating(current)
    host.showMeeting()
    ChatMeetingForegroundService.update(app, current, activityVisible = true)
    if (wasMinimized) notifyMeetingChanged()
}

internal fun ChatMeetingCoordinator.restore(context: Context) {
    synchronizeAccount()
    val current = session?.takeIf { it.joined && !it.releasing } ?: return
    if (RoomStore.shared().state.currentRoom.value?.roomID != current.message.roomID) {
        finishSession(current, current.endedConfirmed)
        return
    }
    getActivity(context)?.let { current.source = WeakReference(it) }
    runCatching { context.startActivity(ChatMeetingActivity.restoreIntent(context, current.message)) }
}
