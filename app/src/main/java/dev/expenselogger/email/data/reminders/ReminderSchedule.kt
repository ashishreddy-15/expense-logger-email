package dev.expenselogger.email.data.reminders

import dev.expenselogger.email.data.ReminderSettings
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The three scheduled reminders. Pure Kotlin: no Android types. */
enum class ReminderKind(
    /** Alarm and content PendingIntent request code, and notification id. Distinct per reminder. */
    val requestCode: Int,
    /** Tab the notification opens (name of ui.Tab). */
    val defaultTab: String,
) {
    DAILY_REVIEW(2101, "REVIEW"),
    MORNING_BRIEF(2102, "TODAY"),
    WEEKLY_RECAP(2103, "INSIGHTS");

    val action: String get() = "dev.expenselogger.email.reminders.$name"

    companion object {
        fun fromAction(action: String?): ReminderKind? = entries.firstOrNull { it.action == action }
    }
}

object ReminderSchedule {
    /** A reminder whose time passed less than this long ago (and hasn't gone off today) still goes off now. */
    const val CATCH_UP_MILLIS = 2 * 60 * 60_000L

    /** Inexact window handed to AlarmManager.setWindow (10 minutes is the platform minimum). */
    const val WINDOW_MILLIS = 10 * 60_000L

    private const val LAST_MINUTE = 24 * 60 - 1

    fun enabled(kind: ReminderKind, s: ReminderSettings): Boolean = when (kind) {
        ReminderKind.DAILY_REVIEW -> s.dailyReview
        ReminderKind.MORNING_BRIEF -> s.morningBrief
        ReminderKind.WEEKLY_RECAP -> s.weeklyRecap
    }

    /** Minutes after midnight. The weekly recap comes 5 minutes after the check-in, but never past Sunday. */
    fun minuteOfDay(kind: ReminderKind, s: ReminderSettings): Int = when (kind) {
        ReminderKind.DAILY_REVIEW -> s.dailyReviewAt
        ReminderKind.MORNING_BRIEF -> s.morningBriefAt
        ReminderKind.WEEKLY_RECAP -> s.dailyReviewAt + 5
    }.coerceIn(0, LAST_MINUTE)

    /**
     * When [kind] should next go off, or null if it's turned off.
     *
     * Normally the next slot strictly after [nowMillis]. If today's slot passed less than [CATCH_UP_MILLIS] ago
     * and it hasn't gone off today ([lastFired] != today), returns [nowMillis] so it goes off right away: this
     * covers a reboot or an app resume that replaced the pending alarm just before it went off.
     */
    fun nextTrigger(
        kind: ReminderKind,
        settings: ReminderSettings,
        nowMillis: Long,
        zone: ZoneId,
        lastFired: LocalDate? = null,
    ): Long? {
        if (!enabled(kind, settings)) return null
        val minute = minuteOfDay(kind, settings)
        val time = LocalTime.of(minute / 60, minute % 60)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        for (i in 0..7) {
            val day = today.plusDays(i.toLong())
            if (kind == ReminderKind.WEEKLY_RECAP && day.dayOfWeek != DayOfWeek.SUNDAY) continue
            val t = day.atTime(time).atZone(zone).toInstant().toEpochMilli()
            if (t > nowMillis) return t
            if (i == 0 && lastFired != today && nowMillis - t < CATCH_UP_MILLIS) return nowMillis
        }
        return null // unreachable: a Sunday always comes within 8 days
    }
}
