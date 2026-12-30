package com.shiftcal.app.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * Expands recurring [CalendarEvent] definitions into concrete per-day occurrences
 * covering the requested [dates] window while preserving local wall-clock times across DST.
 */
object RecurrenceExpander {

    fun expand(
        events: List<CalendarEvent>,
        dates: List<LocalDate>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<CalendarEvent> {
        if (events.isEmpty() || dates.isEmpty()) return events
        val sortedDates = dates.distinct().sorted()
        val result = ArrayList<CalendarEvent>(events.size)

        for (event in events) {
            if (event.recurrenceRule == EventRecurrence.NONE) {
                result.add(event)
                continue
            }

            val eventStartDate = ShiftScheduleMerger.eventStartDate(event, zoneId)
            val untilDate: LocalDate? = event.recurrenceUntilMillis?.let { ms ->
                Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
            }

            val startLocalTime = if (event.isAllDay) {
                null
            } else {
                Instant.ofEpochMilli(event.startMillis).atZone(zoneId).toLocalTime()
            }
            val durationMillis = (event.endMillis - event.startMillis).coerceAtLeast(15 * 60_000L)

            for (candidate in sortedDates) {
                if (candidate.isBefore(eventStartDate)) continue
                if (untilDate != null && candidate.isAfter(untilDate)) continue
                if (!matchesRule(event.recurrenceRule, eventStartDate, candidate)) continue

                val (occStart, occEnd) = if (event.isAllDay || startLocalTime == null) {
                    val s = candidate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    val e = candidate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    s to e
                } else {
                    val s = candidate.atTime(startLocalTime).atZone(zoneId).toInstant().toEpochMilli()
                    s to (s + durationMillis)
                }

                result.add(
                    event.copy(
                        startMillis = occStart,
                        endMillis = occEnd,
                    ),
                )
            }
        }
        return result
    }

    private fun matchesRule(
        rule: EventRecurrence,
        startDate: LocalDate,
        candidate: LocalDate,
    ): Boolean = when (rule) {
        EventRecurrence.NONE -> candidate == startDate
        EventRecurrence.DAILY -> true
        EventRecurrence.WEEKLY -> ChronoUnit.DAYS.between(startDate, candidate) % 7L == 0L
        EventRecurrence.MONTHLY -> {
            val targetDay = minOf(startDate.dayOfMonth, candidate.lengthOfMonth())
            candidate.dayOfMonth == targetDay
        }
        EventRecurrence.YEARLY -> {
            candidate.month == startDate.month &&
                candidate.dayOfMonth == minOf(startDate.dayOfMonth, candidate.lengthOfMonth())
        }
    }
}
