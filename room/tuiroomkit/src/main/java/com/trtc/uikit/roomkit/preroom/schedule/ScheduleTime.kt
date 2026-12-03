package com.trtc.uikit.roomkit.preroom.schedule

import io.trtc.tuikit.atomicxcore.api.room.ScheduleRoomOptions
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

object ScheduleTime {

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

    fun currentTimeZoneValue(timeZone: TimeZone, timestampMillis: Long): String {
        val totalMinutes = timeZone.getOffset(timestampMillis) / 60_000
        val sign = if (totalMinutes < 0) "-" else "+"
        val absoluteMinutes = kotlin.math.abs(totalMinutes)
        return String.format(Locale.US, "UTC%s%02d:%02d", sign, absoluteMinutes / 60, absoluteMinutes % 60)
    }

    fun timeZone(value: String): TimeZone = TimeZone.getTimeZone(value.replace("UTC", "GMT"))
}
