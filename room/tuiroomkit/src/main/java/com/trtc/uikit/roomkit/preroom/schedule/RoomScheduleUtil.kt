package com.trtc.uikit.roomkit.preroom.schedule

import android.content.Context
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.core.impl.RoomKitManagerImpl
import io.trtc.tuikit.atomicxcore.api.room.RoomInfo
import io.trtc.tuikit.atomicxcore.api.room.ScheduleRoomOptions
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

object RoomScheduleUtil {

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
        val timestamp = RoomScheduleUtil.toEpochMillis(dateValue, 12, 0, timeZoneValue)
        return formatter(context, R.string.roomkit_schedule_picker_date_pattern, RoomScheduleUtil.timeZone(timeZoneValue))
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

    fun formatRoomID(roomID: String): String = roomID.filterNot { it.isWhitespace() }.chunked(3).joinToString(" ")

    fun invitationText(context: Context, roomInfo: RoomInfo, roomID: String): String {
        val separator = context.getString(R.string.roomkit_schedule_label_separator)
        val lines = mutableListOf(
            "${context.getString(R.string.roomkit_pre_room_meeting_name)}$separator${roomInfo.roomName}",
            "${context.getString(R.string.roomkit_schedule_start_time)}$separator" +
                formatDateTime(context, roomInfo.scheduledStartTime * 1000L),
            "${context.getString(R.string.roomkit_invitation_room_id)}$separator${formatRoomID(roomInfo.roomID.ifEmpty { roomID })}",
        )
        if (!roomInfo.password.isNullOrEmpty()) {
            lines.add("${context.getString(R.string.roomkit_schedule_password)}$separator${roomInfo.password}")
        }
        val shareLink = RoomKitManagerImpl.instance?.shareLinkFor(roomInfo.roomID.ifEmpty { roomID })
        if (!shareLink.isNullOrEmpty()) {
            lines.add("${context.getString(R.string.roomkit_invitation_link)}$separator$shareLink")
        }
        return lines.joinToString("\n")
    }

    private fun formatter(context: Context, patternResource: Int, timeZone: TimeZone): SimpleDateFormat =
        SimpleDateFormat(context.getString(patternResource), Locale.getDefault()).apply {
            this.timeZone = timeZone
        }

    val timeZones = listOf(
        "UTC-12:00", "UTC-11:00", "UTC-10:00", "UTC-09:00", "UTC-08:00", "UTC-07:00",
        "UTC-06:00", "UTC-05:00", "UTC-04:00", "UTC-03:00", "UTC-02:00", "UTC-01:00",
        "UTC+00:00", "UTC+01:00", "UTC+02:00", "UTC+03:00", "UTC+04:00", "UTC+05:00",
        "UTC+05:30", "UTC+06:00", "UTC+07:00", "UTC+08:00", "UTC+09:00", "UTC+10:00",
        "UTC+11:00", "UTC+12:00",
    )

    val durationOptions = listOf(15, 30, 45, 60, 120, 180)

    fun defaultStartTime(nowMillis: Long, timeZone: TimeZone): Long =
        Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            add(Calendar.MINUTE, 5)
            set(Calendar.MINUTE, get(Calendar.MINUTE) - get(Calendar.MINUTE) % 5)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    fun toEpochMillis(dateValue: String, hour: Int, minute: Int, timeZoneValue: String): Long {
        val parts = dateValue.split("-").map { it.toInt() }
        return Calendar.getInstance(timeZone(timeZoneValue)).apply {
            clear()
            set(parts[0], parts[1] - 1, parts[2], hour, minute, 0)
        }.timeInMillis
    }

    fun dateValue(timestampMillis: Long, timeZoneValue: String): String =
        dateValue(timestampMillis, timeZone(timeZoneValue))

    fun dateValue(timestampMillis: Long, timeZone: TimeZone): String {
        val calendar = Calendar.getInstance(timeZone).apply { timeInMillis = timestampMillis }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH),
        )
    }

    fun hour(timestampMillis: Long, timeZoneValue: String): Int =
        Calendar.getInstance(timeZone(timeZoneValue)).apply { timeInMillis = timestampMillis }
            .get(Calendar.HOUR_OF_DAY)

    fun minute(timestampMillis: Long, timeZoneValue: String): Int =
        Calendar.getInstance(timeZone(timeZoneValue)).apply { timeInMillis = timestampMillis }
            .get(Calendar.MINUTE)

    fun dateOptions(nowMillis: Long, timeZone: TimeZone): List<String> {
        val calendar = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return List(14) {
            if (it > 0) calendar.add(Calendar.DAY_OF_YEAR, 1)
            dateValue(calendar.timeInMillis, timeZone)
        }
    }

    fun durationMinutes(startSeconds: Int, endSeconds: Int): Int =
        (max(0L, endSeconds.toLong() - startSeconds.toLong()) / 60L).toInt()

    fun modifyFlags(
        originalName: String,
        originalStartTime: Int,
        originalEndTime: Int,
        roomName: String,
        scheduleStartTime: Int,
        scheduleEndTime: Int,
    ): List<ScheduleRoomOptions.ModifyFlag> = buildList {
        if (roomName != originalName) add(ScheduleRoomOptions.ModifyFlag.ROOM_NAME)
        if (scheduleStartTime != originalStartTime) add(ScheduleRoomOptions.ModifyFlag.SCHEDULE_START_TIME)
        if (scheduleEndTime != originalEndTime) add(ScheduleRoomOptions.ModifyFlag.SCHEDULE_END_TIME)
    }

    fun currentTimeZoneValue(
        timeZone: TimeZone = TimeZone.getDefault(),
        timestampMillis: Long = System.currentTimeMillis(),
    ): String {
        val totalMinutes = timeZone.getOffset(timestampMillis) / 60_000
        val sign = if (totalMinutes < 0) "-" else "+"
        val absoluteMinutes = kotlin.math.abs(totalMinutes)
        return String.format(Locale.US, "UTC%s%02d:%02d", sign, absoluteMinutes / 60, absoluteMinutes % 60)
    }

    fun timeZone(value: String): TimeZone = TimeZone.getTimeZone(value.replace("UTC", "GMT"))
}
