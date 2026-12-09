package dev.expenselogger.email.reminders

import dev.expenselogger.email.data.ReminderSettings
import dev.expenselogger.email.data.reminders.ReminderKind
import dev.expenselogger.email.data.reminders.ReminderSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderScheduleTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(m: Int, d: Int, h: Int, min: Int = 0) =
        LocalDateTime.of(2026, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private val defaults = ReminderSettings()
    private val thu = LocalDate.of(2026, 12, 10) // Thursday
    private val sun = LocalDate.of(2026, 12, 13) // Sunday

    private fun next(kind: ReminderKind, now: Long, s: ReminderSettings = defaults, last: LocalDate? = null) =
        ReminderSchedule.nextTrigger(kind, s, now, zone, last)

    // ---- evening check-in

    @Test fun eveningLaterToday() {
        assertEquals(at(12, 10, 21), next(ReminderKind.DAILY_REVIEW, at(12, 10, 10)))
    }

    @Test fun eveningAfterItWentOffIsTomorrow() {
        assertEquals(at(12, 11, 21), next(ReminderKind.DAILY_REVIEW, at(12, 10, 21, 5), last = thu))
        // Exactly at the slot, already fired: strictly later.
        assertEquals(at(12, 11, 21), next(ReminderKind.DAILY_REVIEW, at(12, 10, 21), last = thu))
    }

    @Test fun missedEveningCatchesUpRightAway() {
        val now = at(12, 10, 21, 30)
        assertEquals(now, next(ReminderKind.DAILY_REVIEW, now))
        assertEquals(now, next(ReminderKind.DAILY_REVIEW, now, last = thu.minusDays(1)))
    }

    @Test fun noCatchUpWhenTooLate() {
        assertEquals(at(12, 11, 21), next(ReminderKind.DAILY_REVIEW, at(12, 10, 23, 30)))
    }

    @Test fun customTimeAndDisabled() {
        val s = defaults.copy(dailyReviewAt = 19 * 60 + 45)
        assertEquals(at(12, 10, 19, 45), next(ReminderKind.DAILY_REVIEW, at(12, 10, 8), s))
        assertNull(next(ReminderKind.DAILY_REVIEW, at(12, 10, 8), defaults.copy(dailyReview = false)))
    }

    @Test fun crossesMonthAndYearEnd() {
        assertEquals(
            LocalDateTime.of(2027, 1, 1, 21, 0).atZone(zone).toInstant().toEpochMilli(),
            next(ReminderKind.DAILY_REVIEW, at(12, 31, 22), last = LocalDate.of(2026, 12, 31)),
        )
    }

    // ---- morning brief

    @Test fun morningIsOffByDefault() {
        assertNull(next(ReminderKind.MORNING_BRIEF, at(12, 10, 6)))
    }

    @Test fun morningWhenOn() {
        val s = defaults.copy(morningBrief = true, morningBriefAt = 7 * 60 + 30)
        assertEquals(at(12, 10, 7, 30), next(ReminderKind.MORNING_BRIEF, at(12, 10, 6), s))
        assertEquals(at(12, 11, 7, 30), next(ReminderKind.MORNING_BRIEF, at(12, 10, 7, 31), s, last = thu))
        assertEquals(at(12, 11, 7, 30), next(ReminderKind.MORNING_BRIEF, at(12, 10, 12), s))
    }

    // ---- weekly recap (Sundays, 5 minutes after the check-in)

    @Test fun weeklyIsNextSundayAfterCheckIn() {
        assertEquals(at(12, 13, 21, 5), next(ReminderKind.WEEKLY_RECAP, at(12, 10, 10)))
    }

    @Test fun weeklyOnSundayBeforeItsTime() {
        assertEquals(at(12, 13, 21, 5), next(ReminderKind.WEEKLY_RECAP, at(12, 13, 21, 1)))
    }

    @Test fun weeklyOnSundayAfterItWentOffIsNextWeek() {
        assertEquals(at(12, 20, 21, 5), next(ReminderKind.WEEKLY_RECAP, at(12, 13, 21, 10), last = sun))
    }

    @Test fun weeklyMissedOnSundayCatchesUp() {
        val now = at(12, 13, 22)
        assertEquals(now, next(ReminderKind.WEEKLY_RECAP, now))
    }

    @Test fun weeklyOnMondayDoesNotCatchUp() {
        assertEquals(at(12, 20, 21, 5), next(ReminderKind.WEEKLY_RECAP, at(12, 14, 0, 30)))
    }

    @Test fun weeklyNeverSpillsIntoMonday() {
        val s = defaults.copy(dailyReviewAt = 23 * 60 + 58)
        assertEquals(23 * 60 + 59, ReminderSchedule.minuteOfDay(ReminderKind.WEEKLY_RECAP, s))
        assertEquals(at(12, 13, 23, 59), next(ReminderKind.WEEKLY_RECAP, at(12, 10, 10), s))
    }

    @Test fun weeklyFollowsItsOwnToggle() {
        assertNull(next(ReminderKind.WEEKLY_RECAP, at(12, 10, 10), defaults.copy(weeklyRecap = false)))
        // Still on even if the daily check-in is off.
        assertEquals(at(12, 13, 21, 5), next(ReminderKind.WEEKLY_RECAP, at(12, 10, 10), defaults.copy(dailyReview = false)))
    }

    @Test fun kindsHaveDistinctCodesAndActions() {
        val kinds = ReminderKind.entries
        assertEquals(kinds.size, kinds.map { it.requestCode }.toSet().size)
        for (k in kinds) assertEquals(k, ReminderKind.fromAction(k.action))
        assertNull(ReminderKind.fromAction("android.intent.action.BOOT_COMPLETED"))
        assertNull(ReminderKind.fromAction(null))
    }
}
