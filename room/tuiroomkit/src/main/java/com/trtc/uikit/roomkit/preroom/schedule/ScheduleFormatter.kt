package com.trtc.uikit.roomkit.preroom.schedule

import android.content.Context
import com.trtc.uikit.roomkit.R
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object ScheduleFormatter {

    fun formatDateTime(
        context: Context,
        timestampMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String = formatter(context, R.string.roomkit_schedule_date_time_pattern, timeZone).format(Date(timestampMillis))

    fun formatDateGroup(
        context: Context,
        timestampMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String = formatter(context, R.string.roomkit_schedule_date_group_pattern, timeZone).format(Date(timestampMillis))

    fun formatPickerDate(context: Context, dateValue: String, timeZoneValue: String): String {
        val timestamp = ScheduleTime.toEpochMillis(dateValue, 12, 0, timeZoneValue)
        return formatter(context, R.string.roomkit_schedule_picker_date_pattern, ScheduleTime.timeZone(timeZoneValue))
            .format(Date(timestamp))
    }

    fun formatTime(
        context: Context,
        timestampMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String = formatter(context, R.string.roomkit_schedule_time_pattern, timeZone).format(Date(timestampMillis))

    fun formatDuration(context: Context, totalMinutes: Int): String {
        val safeMinutes = totalMinutes.coerceAtLeast(0)
        val hours = safeMinutes / 60
        val minutes = safeMinutes % 60
        val hourText = context.getString(
            if (hours == 1) R.string.roomkit_schedule_duration_hour else R.string.roomkit_schedule_duration_hours,
            hours.toString(),
        )
        val minuteText = context.getString(R.string.roomkit_schedule_duration_minutes, minutes.toString())
        return when {
            hours == 0 -> minuteText
            minutes == 0 -> hourText
            else -> "$hourText $minuteText"
        }
    }

    fun formatTimeZone(context: Context, value: String): String {
        val resourceID = when (value) {
            "UTC-12:00" -> R.string.roomkit_schedule_tz_utcm12_00
            "UTC-11:00" -> R.string.roomkit_schedule_tz_utcm11_00
            "UTC-10:00" -> R.string.roomkit_schedule_tz_utcm10_00
            "UTC-09:00" -> R.string.roomkit_schedule_tz_utcm09_00
            "UTC-08:00" -> R.string.roomkit_schedule_tz_utcm08_00
            "UTC-07:00" -> R.string.roomkit_schedule_tz_utcm07_00
            "UTC-06:00" -> R.string.roomkit_schedule_tz_utcm06_00
            "UTC-05:00" -> R.string.roomkit_schedule_tz_utcm05_00
            "UTC-04:00" -> R.string.roomkit_schedule_tz_utcm04_00
            "UTC-03:00" -> R.string.roomkit_schedule_tz_utcm03_00
            "UTC-02:00" -> R.string.roomkit_schedule_tz_utcm02_00
            "UTC-01:00" -> R.string.roomkit_schedule_tz_utcm01_00
            "UTC+00:00" -> R.string.roomkit_schedule_tz_utcp00_00
            "UTC+01:00" -> R.string.roomkit_schedule_tz_utcp01_00
            "UTC+02:00" -> R.string.roomkit_schedule_tz_utcp02_00
            "UTC+03:00" -> R.string.roomkit_schedule_tz_utcp03_00
            "UTC+04:00" -> R.string.roomkit_schedule_tz_utcp04_00
            "UTC+05:00" -> R.string.roomkit_schedule_tz_utcp05_00
            "UTC+05:30" -> R.string.roomkit_schedule_tz_utcp05_30
            "UTC+06:00" -> R.string.roomkit_schedule_tz_utcp06_00
            "UTC+07:00" -> R.string.roomkit_schedule_tz_utcp07_00
            "UTC+08:00" -> R.string.roomkit_schedule_tz_utcp08_00
            "UTC+09:00" -> R.string.roomkit_schedule_tz_utcp09_00
            "UTC+10:00" -> R.string.roomkit_schedule_tz_utcp10_00
            "UTC+11:00" -> R.string.roomkit_schedule_tz_utcp11_00
            "UTC+12:00" -> R.string.roomkit_schedule_tz_utcp12_00
            else -> return value
        }
        return context.getString(resourceID)
    }

    fun currentTimeZoneValue(
        timeZone: TimeZone = TimeZone.getDefault(),
        timestampMillis: Long = System.currentTimeMillis(),
    ): String = ScheduleTime.currentTimeZoneValue(timeZone, timestampMillis)

    fun formatRoomID(roomID: String): String = roomID.filterNot { it.isWhitespace() }.chunked(3).joinToString(" ")

    fun invitationText(context: Context, roomInfo: RoomInfo): String {
        val separator = context.getString(R.string.roomkit_schedule_label_separator)
        val lines = mutableListOf(
            "${context.getString(R.string.roomkit_pre_room_meeting_name)}$separator${roomInfo.roomName}",
            "${context.getString(R.string.roomkit_schedule_start_time)}$separator" +
                formatDateTime(context, roomInfo.scheduledStartTime * 1000L),
            "${context.getString(R.string.roomkit_invitation_room_id)}$separator${formatRoomID(roomInfo.roomID)}",
        )
        if (!roomInfo.password.isNullOrEmpty()) {
            lines.add("${context.getString(R.string.roomkit_schedule_password)}$separator${roomInfo.password}")
        }
        lines.add(
            "${context.getString(R.string.roomkit_invitation_link)}$separator" +
                context.getString(R.string.roomkit_schedule_invitation_link, roomInfo.roomID),
        )
        return lines.joinToString("\n")
    }

    private fun formatter(context: Context, patternResource: Int, timeZone: TimeZone): SimpleDateFormat =
        SimpleDateFormat(context.getString(patternResource), Locale.getDefault()).apply {
            this.timeZone = timeZone
        }
}
