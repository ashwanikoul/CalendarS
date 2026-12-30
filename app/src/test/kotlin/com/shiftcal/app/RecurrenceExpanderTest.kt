package com.shiftcal.app

import com.shiftcal.app.domain.model.CalendarEvent
import com.shiftcal.app.domain.model.EventRecurrence
import com.shiftcal.app.domain.model.RecurrenceExpander
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class RecurrenceExpanderTest {
    private val zone = ZoneId.of("UTC")

    private fun sampleEvent(
        startDate: LocalDate,
        rule: EventRecurrence,
        untilDate: LocalDate? = null,
        isAllDay: Boolean = false,
    ): CalendarEvent {
        val startMs = if (isAllDay) {
            startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            startDate.atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
        }
        val endMs = if (isAllDay) {
            startDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            startMs + 60 * 60_000L
        }
        return CalendarEvent(
            eventId = 42L,
            calendarId = 1L,
            calendarName = "CalendarS NAS",
            accountName = "Local / NAS",
            title = "Standup",
            startMillis = startMs,
            endMillis = endMs,
            isAllDay = isAllDay,
            colorArgb = 0xFF3B82F6L,
            recurrenceRule = rule,
            recurrenceUntilMillis = untilDate?.atTime(23, 59)?.atZone(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
    }

    @Test
    fun dailyRecurrenceFillsDatesUntilCutoff() {
        val ev = sampleEvent(
            startDate = LocalDate.of(2026, 12, 10),
            rule = EventRecurrence.DAILY,
            untilDate = LocalDate.of(2026, 12, 13),
        )
        val window = (8..15).map { LocalDate.of(2026, 12, it) }
        val expanded = RecurrenceExpander.expand(listOf(ev), window, zone)
        assertEquals(4, expanded.size)
    }

    @Test
    fun weeklyRecurrenceMatchesSameWeekday() {
        val ev = sampleEvent(
            startDate = LocalDate.of(2026, 12, 1), // Tuesday
            rule = EventRecurrence.WEEKLY,
        )
        val window = (1..31).map { LocalDate.of(2026, 12, it) }
        val expanded = RecurrenceExpander.expand(listOf(ev), window, zone)
        // Dec 2026 has 5 Tuesdays: 1, 8, 15, 22, 29
        assertEquals(5, expanded.size)
    }

    @Test
    fun monthlyRecurrenceClampsMonthEndToFeb28() {
        val ev = sampleEvent(
            startDate = LocalDate.of(2027, 1, 31),
            rule = EventRecurrence.MONTHLY,
            isAllDay = true,
        )
        val window = listOf(
            LocalDate.of(2027, 1, 31),
            LocalDate.of(2027, 2, 27),
            LocalDate.of(2027, 2, 28),
            LocalDate.of(2027, 3, 30),
            LocalDate.of(2027, 3, 31),
        )
        val expanded = RecurrenceExpander.expand(listOf(ev), window, zone)
        assertEquals(3, expanded.size) // Jan 31, Feb 28, Mar 31
    }
}
