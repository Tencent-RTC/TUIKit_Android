package io.trtc.tuikit.chat.uikit.components.room

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.trtc.tuikit.atomicxcore.api.device.DeviceStatus
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.room.ChatMeetingCoordinator.ChatMeetingSession

internal class ChatMeetingForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val coordinator = ChatMeetingCoordinator
        val current = coordinator.session
        val types = current?.backgroundMediaTypes ?: 0
        if (intent?.getStringExtra(EXTRA_MEETING_ID) != current?.message?.meetingID ||
            intent?.getLongExtra(EXTRA_ACCOUNT_GENERATION, -1) != coordinator.accountGeneration) {
            if (types == 0) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (current == null || !current.joined || types == 0 || !Settings.canDrawOverlays(this) ||
            RoomStore.shared().state.currentRoom.value?.roomID != current.message.roomID) {
            current?.backgroundMediaTypes = 0
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        try {
            val notification = buildNotification(current)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) startForeground(NOTIFICATION_ID, notification, types)
            else startForeground(NOTIFICATION_ID, notification)
        } catch (_: RuntimeException) {
            current.backgroundMediaTypes = 0
            stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(current: ChatMeetingSession): android.app.Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, getString(R.string.demo_meeting_meeting), NotificationManager.IMPORTANCE_LOW,
            ))
        }
        val returnToMeeting = PendingIntent.getActivity(this, NOTIFICATION_ID,
            ChatMeetingActivity.restoreIntent(this, current.message), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.demo_meeting_camera_shared)
            .setContentTitle(current.message.title)
            .setContentText(getString(R.string.demo_meeting_return_meeting))
            .setContentIntent(returnToMeeting)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
    }

    internal companion object {
        private const val CHANNEL_ID = "chat_meeting_media"
        private const val NOTIFICATION_ID = 0x43484D
        private const val EXTRA_MEETING_ID = "meeting_id"
        private const val EXTRA_ACCOUNT_GENERATION = "account_generation"

        internal fun update(context: Context, current: ChatMeetingSession, activityVisible: Boolean) {
            val types = if (current.joined && ChatMeetingOverlay.canShow(context)) activeMediaTypes(context) else 0
            if (types == current.backgroundMediaTypes) return
            if (types == 0) {
                stop(context, current)
                return
            }
            if (!activityVisible) return
            val intent = Intent(context, ChatMeetingForegroundService::class.java)
                .putExtra(EXTRA_MEETING_ID, current.message.meetingID)
                .putExtra(EXTRA_ACCOUNT_GENERATION, ChatMeetingCoordinator.accountGeneration)
            val previousTypes = current.backgroundMediaTypes
            current.backgroundMediaTypes = types
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: RuntimeException) {
                current.backgroundMediaTypes = previousTypes
            }
        }

        internal fun stop(context: Context, current: ChatMeetingSession) {
            if (current.backgroundMediaTypes == 0) return
            current.backgroundMediaTypes = 0
            context.stopService(Intent(context, ChatMeetingForegroundService::class.java))
        }

        private fun activeMediaTypes(context: Context): Int {
            val state = DeviceStore.shared().deviceState
            val microphone = state.microphoneStatus.value == DeviceStatus.ON && hasPermission(context, Manifest.permission.RECORD_AUDIO)
            val camera = state.cameraStatus.value == DeviceStatus.ON && hasPermission(context, Manifest.permission.CAMERA)
            return (if (microphone) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or
                (if (camera) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0)
        }

        private fun hasPermission(context: Context, permission: String): Boolean =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
