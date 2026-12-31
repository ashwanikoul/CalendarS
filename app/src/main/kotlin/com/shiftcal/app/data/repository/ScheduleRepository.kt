package com.shiftcal.app.data.repository

import com.shiftcal.app.data.calendar.CalendarProviderDataSource
import com.shiftcal.app.data.local.LocalEventEntity
import com.shiftcal.app.data.local.PreferencesRepository
import com.shiftcal.app.data.local.SecondaryTagEntity
import com.shiftcal.app.data.local.ShiftAssignmentEntity
import com.shiftcal.app.data.local.ShiftCalDao
import com.shiftcal.app.data.local.ShiftPresetEntity
import com.shiftcal.app.data.nas.NasAssignmentDto
import com.shiftcal.app.data.nas.NasAuthException
import com.shiftcal.app.data.nas.NasEventDto
import com.shiftcal.app.data.nas.NasPresetDto
import com.shiftcal.app.data.nas.NasSecondaryTagDto
import com.shiftcal.app.data.nas.NasSyncClient
import com.shiftcal.app.data.nas.NasSyncRequest
import com.shiftcal.app.domain.model.AppPreferences
import com.shiftcal.app.domain.model.CalendarEvent
import com.shiftcal.app.domain.model.DaySchedule
import com.shiftcal.app.domain.model.DeviceCalendar
import com.shiftcal.app.domain.model.EventRecurrence
import com.shiftcal.app.domain.model.NasConnectionState
import com.shiftcal.app.domain.model.NasSyncStatus
import com.shiftcal.app.domain.model.PaintUndoEntry
import com.shiftcal.app.domain.model.RecurrenceExpander
import com.shiftcal.app.domain.model.SecondaryTag
import com.shiftcal.app.domain.model.ShiftAssignment
import com.shiftcal.app.domain.model.ShiftPreset
import com.shiftcal.app.domain.model.ShiftScheduleMerger
import com.shiftcal.app.domain.model.ShiftTimeUtils
import com.shiftcal.app.domain.model.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleRepository(
    private val dao: ShiftCalDao,
    private val preferencesRepository: PreferencesRepository,
    private val calendarDataSource: CalendarProviderDataSource? = null,
    private val nasClient: NasSyncClient = NasSyncClient(),
    private val onScheduleMutated: suspend () -> Unit = {},
) {
    private val syncMutex = Mutex()
    private val _nasSyncStatus = MutableStateFlow(NasSyncStatus())
    val nasSyncStatus: StateFlow<NasSyncStatus> = _nasSyncStatus.asStateFlow()
    private val googleRefreshTick = MutableStateFlow(0L)

    /**
     * Generates a monotonically increasing timestamp strictly newer than both
     * the existing local entity and the last known NAS server time, preventing
     * clock skew between Android and the NAS/Web App from rejecting valid edits/deletes.
     */
    private suspend fun nextSyncTimestamp(existingUpdatedAt: Long = 0L): Long {
        val lastSync = preferencesRepository.currentPreferences().nasLastSyncAt
        return maxOf(System.currentTimeMillis(), lastSync + 1L, existingUpdatedAt + 1L)
    }

    val presets: Flow<List<ShiftPreset>> = dao.observePresets().map { list -> list.map { it.toDomain() } }
    val secondaryTags: Flow<List<SecondaryTag>> = dao.observeSecondaryTags().map { list -> list.map { it.toDomain() } }
    val recurringEvents: Flow<List<CalendarEvent>> =
        dao.observeRecurringEvents().map { list -> list.map { it.toCalendarEvent() } }
    val preferences: Flow<AppPreferences> = preferencesRepository.preferences

    fun hasCalendarReadPermission(): Boolean = calendarDataSource?.hasReadPermission() == true
    fun hasCalendarWritePermission(): Boolean = calendarDataSource?.hasWritePermission() == true

    suspend fun getDeviceCalendars(): List<DeviceCalendar> =
        calendarDataSource?.getDeviceCalendars().orEmpty()

    fun resolveDefaultGoogleCalendar(calendars: List<DeviceCalendar>, targetId: Long? = null): DeviceCalendar? {
        if (targetId != null) {
            calendars.firstOrNull { it.id == targetId && it.canWrite }?.let { return it }
        }
        val googleCals = calendars.filter { it.accountType.equals("com.google", ignoreCase = true) }
        return googleCals.firstOrNull { it.isPrimary && it.canWrite }
            ?: googleCals.firstOrNull { it.canWrite }
            ?: googleCals.firstOrNull { it.isPrimary }
            ?: calendars.firstOrNull { it.isPrimary && it.canWrite }
            ?: calendars.firstOrNull { it.canWrite }
            ?: calendars.firstOrNull()
    }

    private suspend fun fetchGoogleEventsIfEnabled(
        prefs: AppPreferences,
        startMillis: Long,
        endMillis: Long,
        assignments: List<ShiftAssignment>,
    ): List<CalendarEvent> {
        val ds = calendarDataSource ?: return emptyList()
        if (!prefs.googleCalendarSyncEnabled || !ds.hasReadPermission()) return emptyList()
        val calendars = ds.getDeviceCalendars()
        val visibleIds: Set<Long>? = when {
            prefs.visibleCalendarIds != null -> prefs.visibleCalendarIds
            else -> {
                // Default to all calendars belonging to the device's default Google account
                val defaultCal = resolveDefaultGoogleCalendar(calendars, prefs.targetSyncCalendarId)
                if (defaultCal != null && defaultCal.accountName.isNotBlank()) {
                    calendars
                        .filter { it.accountName.equals(defaultCal.accountName, ignoreCase = true) }
                        .map { it.id }
                        .toSet()
                } else {
                    null
                }
            }
        }
        val syncedShiftProviderIds = assignments.mapNotNull { it.providerEventId }.toSet()
        return ds.getEventsInRange(startMillis, endMillis, visibleIds)
            .filterNot { it.eventId in syncedShiftProviderIds }
    }

    fun observeSchedulesForDates(dates: List<LocalDate>): Flow<Map<LocalDate, DaySchedule>> {
        if (dates.isEmpty()) return MutableStateFlow(emptyMap())
        val minDate = dates.min().minusDays(1)
        val maxDate = dates.max()
        val zoneId = ZoneId.systemDefault()
        val startMillis = minDate.minusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMillis = maxDate.plusDays(2).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val assignmentsFlow = dao.observeAssignmentsInRange(minDate.toEpochDay(), maxDate.toEpochDay())
            .map { entities -> entities.map { it.toDomain() } }

        val eventsFlow = dao.observeEventsInRange(startMillis, endMillis)
            .map { entities -> entities.map { it.toCalendarEvent() } }

        val providerTriggerFlow: Flow<Long> = preferences.flatMapLatest { prefs ->
            if (prefs.googleCalendarSyncEnabled && calendarDataSource?.hasReadPermission() == true) {
                combine(calendarDataSource.observeCalendarChanges(), googleRefreshTick) { _, tick -> tick }
            } else {
                flowOf(0L)
            }
        }

        return combine(
            presets,
            assignmentsFlow,
            eventsFlow,
            preferences,
            providerTriggerFlow,
        ) { presetList, assignmentList, localEvents, prefs, _ ->
            val expandedLocal = RecurrenceExpander.expand(localEvents, dates, zoneId)
            val googleEvents = fetchGoogleEventsIfEnabled(prefs, startMillis, endMillis, assignmentList)
            ShiftScheduleMerger.buildSchedules(
                dates = dates,
                presets = presetList,
                assignments = assignmentList,
                calendarEvents = expandedLocal + googleEvents,
                autoMatchEnabled = false,
                zoneId = zoneId,
            )
        }
    }

    suspend fun getSchedulesSnapshot(dates: List<LocalDate>): Map<LocalDate, DaySchedule> {
        if (dates.isEmpty()) return emptyMap()
        val minDate = dates.min().minusDays(1)
        val maxDate = dates.max()
        val zoneId = ZoneId.systemDefault()
        val startMillis = minDate.minusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMillis = maxDate.plusDays(2).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val presetList = dao.getAllPresets().map { it.toDomain() }
        val assignmentList = dao.getAssignmentsInRange(minDate.toEpochDay(), maxDate.toEpochDay()).map { it.toDomain() }
        val localEvents = dao.getEventsInRange(startMillis, endMillis).map { it.toCalendarEvent() }
        val expandedLocal = RecurrenceExpander.expand(localEvents, dates, zoneId)
        val prefs = preferencesRepository.currentPreferences()
        val googleEvents = fetchGoogleEventsIfEnabled(prefs, startMillis, endMillis, assignmentList)
        return ShiftScheduleMerger.buildSchedules(
            dates = dates,
            presets = presetList,
            assignments = assignmentList,
            calendarEvents = expandedLocal + googleEvents,
            autoMatchEnabled = false,
            zoneId = zoneId,
        )
    }

    private suspend fun mirrorShiftToGoogleIfEnabled(
        date: LocalDate,
        title: String,
        shortCode: String,
        startMinute: Int,
        endMinute: Int,
        isAllDay: Boolean,
        isOvernight: Boolean,
        notes: String,
        reminderEnabled: Boolean,
        reminderMinutesBefore: Int,
        existingProviderEventId: Long?,
    ): Long? {
        val ds = calendarDataSource ?: return existingProviderEventId
        val prefs = preferencesRepository.currentPreferences()
        if (!prefs.googleCalendarSyncEnabled || !prefs.syncShiftsToGoogleCalendar || !ds.hasWritePermission()) {
            return existingProviderEventId
        }
        val calendars = ds.getDeviceCalendars()
        val target = resolveDefaultGoogleCalendar(calendars, prefs.targetSyncCalendarId) ?: return existingProviderEventId
        val (startMs, endMs) = ShiftTimeUtils.shiftInstantRange(date, startMinute, endMinute, isAllDay, isOvernight)
        return ds.upsertEvent(
            existingEventId = existingProviderEventId,
            calendarId = target.id,
            title = "$title [$shortCode]",
            description = notes,
            location = "",
            startMillis = startMs,
            endMillis = endMs,
            isAllDay = isAllDay,
            reminderMinutes = if (reminderEnabled) reminderMinutesBefore else null,
        ) ?: existingProviderEventId
    }

    private suspend fun deleteShiftFromGoogleIfPresent(providerEventId: Long?) {
        if (providerEventId == null) return
        val ds = calendarDataSource ?: return
        val prefs = preferencesRepository.currentPreferences()
        if (prefs.googleCalendarSyncEnabled && ds.hasWritePermission()) {
            ds.deleteEvent(providerEventId)
        }
    }

    // -------------------------------------------------------------------------
    // Shift Presets & Secondary Tags (Offline-first Room writes)
    // -------------------------------------------------------------------------

    suspend fun savePreset(preset: ShiftPreset): Long {
        val existing = if (preset.id != 0L) dao.getPresetById(preset.id) else null
        val entity = ShiftPresetEntity.fromDomain(
            preset = preset,
            syncId = existing?.syncId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            updatedAt = nextSyncTimestamp(existing?.updatedAt ?: 0L),
            deleted = false,
        )
        val id = dao.upsertPreset(entity)
        refreshPendingCount()
        onScheduleMutated()
        return id
    }

    suspend fun deletePreset(presetId: Long) {
        val existing = dao.getPresetById(presetId)
        val now = nextSyncTimestamp(existing?.updatedAt ?: 0L)
        dao.detachPresetFromAssignments(presetId, now)
        dao.softDeletePreset(presetId, now)
        refreshPendingCount()
        onScheduleMutated()
    }

    suspend fun saveSecondaryTag(tag: SecondaryTag): Long {
        val existing = if (tag.id != 0L) dao.getSecondaryTagById(tag.id) else null
        val entity = SecondaryTagEntity.fromDomain(
            tag = tag,
            syncId = existing?.syncId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            updatedAt = nextSyncTimestamp(existing?.updatedAt ?: 0L),
            deleted = false,
        )
        val id = dao.upsertSecondaryTag(entity)
        refreshPendingCount()
        onScheduleMutated()
        return id
    }

    suspend fun deleteSecondaryTag(tag: SecondaryTag) {
        val existing = dao.getSecondaryTagById(tag.id)
        dao.softDeleteSecondaryTag(tag.id, nextSyncTimestamp(existing?.updatedAt ?: 0L))
        refreshPendingCount()
        onScheduleMutated()
    }

    // -------------------------------------------------------------------------
    // Shift Assignments (Offline-first Room writes + Undo support)
    // -------------------------------------------------------------------------

    suspend fun assignPresetToDate(date: LocalDate, preset: ShiftPreset): PaintUndoEntry {
        val previous = dao.getActiveAssignmentForDate(date.toEpochDay())?.toDomain()
        val presetEntity = dao.getPresetById(preset.id)
        val providerId = mirrorShiftToGoogleIfEnabled(
            date = date,
            title = preset.name,
            shortCode = preset.shortCode,
            startMinute = preset.startMinute,
            endMinute = preset.endMinute,
            isAllDay = preset.isAllDay,
            isOvernight = preset.isOvernight,
            notes = previous?.notes.orEmpty(),
            reminderEnabled = preset.reminderEnabled,
            reminderMinutesBefore = preset.reminderMinutesBefore,
            existingProviderEventId = previous?.providerEventId,
        )
        val updated = ShiftAssignment(
            date = date,
            presetId = preset.id,
            secondaryTagName = previous?.secondaryTagName,
            secondaryTagCode = previous?.secondaryTagCode,
            secondaryTagColorArgb = previous?.secondaryTagColorArgb,
            notes = previous?.notes.orEmpty(),
            providerEventId = providerId,
            reminderEnabled = preset.reminderEnabled,
            reminderMinutesBefore = preset.reminderMinutesBefore,
        )
        val existingEntity = dao.getAssignmentForDate(date.toEpochDay())
        dao.upsertAssignment(
            ShiftAssignmentEntity.fromDomain(
                assignment = updated,
                presetSyncId = presetEntity?.syncId,
                updatedAt = nextSyncTimestamp(existingEntity?.updatedAt ?: 0L),
                deleted = false,
            ),
        )
        refreshPendingCount()
        onScheduleMutated()
        return PaintUndoEntry(date = date, previousAssignment = previous)
    }

    suspend fun assignCustomShiftToDate(
        date: LocalDate,
        name: String,
        shortCode: String,
        colorArgb: Long,
        startMinute: Int,
        endMinute: Int,
        isAllDay: Boolean,
        isOvernight: Boolean,
        notes: String = "",
        reminderEnabled: Boolean = false,
        reminderMinutesBefore: Int = 60,
    ): PaintUndoEntry {
        val previous = dao.getActiveAssignmentForDate(date.toEpochDay())?.toDomain()
        val cleanName = name.trim()
        val cleanCode = shortCode.trim().take(4).uppercase().ifBlank { cleanName.take(3).uppercase() }
        val providerId = mirrorShiftToGoogleIfEnabled(
            date = date,
            title = cleanName,
            shortCode = cleanCode,
            startMinute = startMinute,
            endMinute = endMinute,
            isAllDay = isAllDay,
            isOvernight = isOvernight,
            notes = notes,
            reminderEnabled = reminderEnabled,
            reminderMinutesBefore = reminderMinutesBefore,
            existingProviderEventId = previous?.providerEventId,
        )

        val updated = ShiftAssignment(
            date = date,
            presetId = null,
            customName = cleanName,
            customShortCode = cleanCode,
            customColorArgb = colorArgb,
            customStartMinute = startMinute,
            customEndMinute = endMinute,
            customIsAllDay = isAllDay,
            customIsOvernight = isOvernight,
            secondaryTagName = previous?.secondaryTagName,
            secondaryTagCode = previous?.secondaryTagCode,
            secondaryTagColorArgb = previous?.secondaryTagColorArgb,
            notes = notes,
            providerEventId = providerId,
            reminderEnabled = reminderEnabled,
            reminderMinutesBefore = reminderMinutesBefore,
        )
        val existingEntity = dao.getAssignmentForDate(date.toEpochDay())
        dao.upsertAssignment(
            ShiftAssignmentEntity.fromDomain(
                assignment = updated,
                presetSyncId = null,
                updatedAt = nextSyncTimestamp(existingEntity?.updatedAt ?: 0L),
                deleted = false,
            ),
        )
        refreshPendingCount()
        onScheduleMutated()
        return PaintUndoEntry(date = date, previousAssignment = previous)
    }

    suspend fun assignSecondaryTagToDate(
        date: LocalDate,
        tagName: String,
        shortCode: String,
        colorArgb: Long,
    ): PaintUndoEntry {
        val existingEntity = dao.getActiveAssignmentForDate(date.toEpochDay())
        val previous = existingEntity?.toDomain()
        val updated = (previous ?: ShiftAssignment(date = date)).copy(
            secondaryTagName = tagName.trim(),
            secondaryTagCode = shortCode.trim().take(3).uppercase(),
            secondaryTagColorArgb = colorArgb,
        )
        val existingAny = dao.getAssignmentForDate(date.toEpochDay())
        dao.upsertAssignment(
            ShiftAssignmentEntity.fromDomain(
                assignment = updated,
                presetSyncId = existingEntity?.presetSyncId,
                updatedAt = nextSyncTimestamp(existingAny?.updatedAt ?: 0L),
                deleted = false,
            ),
        )
        refreshPendingCount()
        onScheduleMutated()
        return PaintUndoEntry(date = date, previousAssignment = previous)
    }

    suspend fun clearSecondaryTagOnDate(date: LocalDate): PaintUndoEntry {
        val existingEntity = dao.getActiveAssignmentForDate(date.toEpochDay())
            ?: return PaintUndoEntry(date = date, previousAssignment = null)
        val previous = existingEntity.toDomain()
        val updated = previous.copy(
            secondaryTagName = null,
            secondaryTagCode = null,
            secondaryTagColorArgb = null,
        )
        val ts = nextSyncTimestamp(existingEntity?.updatedAt ?: 0L)
        if (!updated.hasPrimaryShift && updated.notes.isBlank()) {
            dao.softDeleteAssignmentForDate(date.toEpochDay(), ts)
        } else {
            dao.upsertAssignment(
                ShiftAssignmentEntity.fromDomain(
                    assignment = updated,
                    presetSyncId = existingEntity.presetSyncId,
                    updatedAt = ts,
                    deleted = false,
                ),
            )
        }
        refreshPendingCount()
        onScheduleMutated()
        return PaintUndoEntry(date = date, previousAssignment = previous)
    }

    suspend fun clearShiftOnDate(date: LocalDate): PaintUndoEntry {
        val existingEntity = dao.getActiveAssignmentForDate(date.toEpochDay())
        val previous = existingEntity?.toDomain()
        deleteShiftFromGoogleIfPresent(previous?.providerEventId)
        val ts = nextSyncTimestamp(existingEntity?.updatedAt ?: 0L)
        if (previous != null && previous.hasSecondaryTag) {
            val keepTagOnly = ShiftAssignment(
                date = date,
                secondaryTagName = previous.secondaryTagName,
                secondaryTagCode = previous.secondaryTagCode,
                secondaryTagColorArgb = previous.secondaryTagColorArgb,
                notes = previous.notes,
            )
            dao.upsertAssignment(
                ShiftAssignmentEntity.fromDomain(
                    assignment = keepTagOnly,
                    presetSyncId = null,
                    updatedAt = ts,
                    deleted = false,
                ),
            )
        } else {
            dao.softDeleteAssignmentForDate(date.toEpochDay(), ts)
        }
        refreshPendingCount()
        onScheduleMutated()
        return PaintUndoEntry(date = date, previousAssignment = previous)
    }

    suspend fun restoreUndoEntry(entry: PaintUndoEntry) {
        val prev = entry.previousAssignment
        if (prev == null) {
            dao.softDeleteAssignmentForDate(entry.date.toEpochDay(), System.currentTimeMillis())
        } else {
            val presetSyncId = prev.presetId?.let { dao.getPresetById(it)?.syncId }
            dao.upsertAssignment(
                ShiftAssignmentEntity.fromDomain(
                    assignment = prev,
                    presetSyncId = presetSyncId,
                    updatedAt = System.currentTimeMillis(),
                    deleted = false,
                ),
            )
        }
        refreshPendingCount()
        onScheduleMutated()
    }

    suspend fun updateNotesForDate(date: LocalDate, notes: String) {
        val existingEntity = dao.getActiveAssignmentForDate(date.toEpochDay())
        val existing = existingEntity?.toDomain() ?: ShiftAssignment(date = date)
        val updated = existing.copy(notes = notes)
        if (!updated.hasPrimaryShift && !updated.hasSecondaryTag && updated.notes.isBlank()) {
            dao.softDeleteAssignmentForDate(date.toEpochDay(), System.currentTimeMillis())
        } else {
            dao.upsertAssignment(
                ShiftAssignmentEntity.fromDomain(
                    assignment = updated,
                    presetSyncId = existingEntity?.presetSyncId,
                    updatedAt = System.currentTimeMillis(),
                    deleted = false,
                ),
            )
        }
        refreshPendingCount()
        onScheduleMutated()
    }

    // -------------------------------------------------------------------------
    // Local / NAS Events CRUD (100% Private, Offline-first)
    // -------------------------------------------------------------------------

    suspend fun saveLocalEvent(
        existingEventId: Long?,
        title: String,
        description: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
        isAllDay: Boolean,
        colorArgb: Long,
        reminderMinutes: Int?,
        recurrenceRule: EventRecurrence = EventRecurrence.NONE,
        recurrenceUntilMillis: Long? = null,
    ): Long {
        val existing = existingEventId?.let { dao.getEventById(it) }
        // If editing an occurrence of an already-recurring series, keep its original series start date
        val (finalStart, finalEnd) = if (existing != null && existing.recurrenceRule != null && recurrenceRule != EventRecurrence.NONE) {
            val zone = ZoneId.systemDefault()
            val origStartDate = if (existing.isAllDay) {
                java.time.Instant.ofEpochMilli(existing.startMillis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
            } else {
                java.time.Instant.ofEpochMilli(existing.startMillis).atZone(zone).toLocalDate()
            }
            if (isAllDay) {
                origStartDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() to
                    origStartDate.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            } else {
                val newTime = java.time.Instant.ofEpochMilli(startMillis).atZone(zone).toLocalTime()
                val duration = (endMillis - startMillis).coerceAtLeast(15 * 60_000L)
                val s = origStartDate.atTime(newTime).atZone(zone).toInstant().toEpochMilli()
                s to (s + duration)
            }
        } else {
            startMillis to endMillis
        }
        val entity = LocalEventEntity(
            id = existing?.id ?: 0L,
            syncId = existing?.syncId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            title = title.trim(),
            description = description.trim(),
            location = location.trim(),
            startMillis = finalStart,
            endMillis = finalEnd,
            isAllDay = isAllDay,
            colorArgb = colorArgb,
            reminderMinutes = reminderMinutes,
            recurrenceRule = recurrenceRule.toWireValue(),
            recurrenceUntilMillis = if (recurrenceRule == EventRecurrence.NONE) null else recurrenceUntilMillis,
            updatedAt = nextSyncTimestamp(existing?.updatedAt ?: 0L),
            deleted = false,
        )
        val savedId = dao.upsertEvent(entity)
        refreshPendingCount()
        onScheduleMutated()
        return savedId
    }

    suspend fun deleteLocalEvent(eventId: Long): Boolean {
        val existing = dao.getEventById(eventId)
        dao.softDeleteEvent(eventId, nextSyncTimestamp(existing?.updatedAt ?: 0L))
        refreshPendingCount()
        onScheduleMutated()
        return true
    }

    suspend fun saveGoogleCalendarEvent(
        existingEventId: Long?,
        calendarId: Long,
        title: String,
        description: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
        isAllDay: Boolean,
        reminderMinutes: Int?,
    ): Long? {
        val id = calendarDataSource?.upsertEvent(
            existingEventId = existingEventId,
            calendarId = calendarId,
            title = title,
            description = description,
            location = location,
            startMillis = startMillis,
            endMillis = endMillis,
            isAllDay = isAllDay,
            reminderMinutes = reminderMinutes,
        )
        googleRefreshTick.value = System.currentTimeMillis()
        onScheduleMutated()
        return id
    }

    suspend fun deleteGoogleCalendarEvent(eventId: Long): Boolean {
        val deleted = calendarDataSource?.deleteEvent(eventId) == true
        googleRefreshTick.value = System.currentTimeMillis()
        onScheduleMutated()
        return deleted
    }

    suspend fun syncGoogleCalendarNow(): String {
        val ds = calendarDataSource ?: return "Calendar provider unavailable"
        val prefs = preferencesRepository.currentPreferences()
        if (!prefs.googleCalendarSyncEnabled) return "Google Calendar sync is off"
        if (!ds.hasReadPermission()) return "Grant Calendar permission to sync"
        val calendars = ds.getDeviceCalendars()
        val target = resolveDefaultGoogleCalendar(calendars, prefs.targetSyncCalendarId)
            ?: return "No Google account calendar found on device"
        var mirrored = 0
        if (prefs.syncShiftsToGoogleCalendar && ds.hasWritePermission()) {
            val today = LocalDate.now()
            val presetsById = dao.getAllPresets().associateBy { it.id }
            val entities = dao.getAssignmentsInRange(
                today.minusDays(30).toEpochDay(),
                today.plusDays(90).toEpochDay(),
            )
            entities.forEach { ent ->
                val a = ent.toDomain()
                val preset = a.presetId?.let { presetsById[it]?.toDomain() }
                val title = preset?.name ?: a.customName ?: return@forEach
                val code = preset?.shortCode ?: a.customShortCode ?: title.take(3).uppercase()
                val startMin = preset?.startMinute ?: a.customStartMinute ?: (9 * 60)
                val endMin = preset?.endMinute ?: a.customEndMinute ?: (17 * 60)
                val allDay = preset?.isAllDay ?: a.customIsAllDay
                val overnight = preset?.isOvernight ?: a.customIsOvernight
                val remEn = a.reminderEnabled ?: preset?.reminderEnabled ?: false
                val remMin = a.reminderMinutesBefore ?: preset?.reminderMinutesBefore ?: 60
                val providerId = mirrorShiftToGoogleIfEnabled(
                    date = a.date,
                    title = title,
                    shortCode = code,
                    startMinute = startMin,
                    endMinute = endMin,
                    isAllDay = allDay,
                    isOvernight = overnight,
                    notes = a.notes,
                    reminderEnabled = remEn,
                    reminderMinutesBefore = remMin,
                    existingProviderEventId = a.providerEventId,
                )
                if (providerId != null && providerId != a.providerEventId) {
                    dao.upsertAssignment(ent.copy(providerEventId = providerId))
                    mirrored++
                }
            }
        }
        googleRefreshTick.value = System.currentTimeMillis()
        onScheduleMutated()
        val acct = target.accountName.ifBlank { target.displayName }
        return if (mirrored > 0) "Synced with $acct ($mirrored shifts updated)" else "Synced with $acct"
    }

    fun triggerGoogleCalendarRefresh() {
        googleRefreshTick.value = System.currentTimeMillis()
    }

    // -------------------------------------------------------------------------
    // Self-Hosted NAS Pairing & Two-Way Offline-First Sync (LAN + Tailscale)
    // -------------------------------------------------------------------------

    suspend fun updateNasUrls(lanUrl: String, tailscaleUrl: String) {
        preferencesRepository.updateNasUrls(
            lanUrl = nasClient.normalizeUrl(lanUrl),
            tailscaleUrl = nasClient.normalizeUrl(tailscaleUrl),
        )
    }

    suspend fun pairWithNas(lanUrl: String, tailscaleUrl: String, passphrase: String): Result<String> {
        _nasSyncStatus.value = _nasSyncStatus.value.copy(
            state = NasConnectionState.SYNCING,
            message = "Connecting to NAS…",
        )
        val pairResult = nasClient.pairWithFallback(lanUrl, tailscaleUrl, passphrase)
        return pairResult.fold(
            onSuccess = { outcome ->
                preferencesRepository.saveNasCredentials(
                    lanUrl = outcome.normalizedLanUrl,
                    tailscaleUrl = outcome.normalizedTailscaleUrl,
                    syncToken = outcome.response.token,
                    serverName = outcome.response.serverName,
                    route = outcome.route,
                )
                val status = syncWithNas(forceFull = true)
                if (status.state == NasConnectionState.SYNCED) {
                    Result.success("Connected to ${outcome.response.serverName} (${outcome.route})")
                } else {
                    Result.failure(Exception(status.message.ifBlank { "Paired, but sync failed" }))
                }
            },
            onFailure = { err ->
                val state = if (err is NasAuthException) NasConnectionState.AUTH_ERROR else NasConnectionState.OFFLINE
                _nasSyncStatus.value = _nasSyncStatus.value.copy(
                    state = state,
                    message = err.message ?: "Could not connect to NAS",
                )
                Result.failure(err)
            },
        )
    }

    suspend fun disconnectNas() {
        preferencesRepository.clearNasCredentials()
        _nasSyncStatus.value = NasSyncStatus(
            state = NasConnectionState.NOT_CONFIGURED,
            lastSyncAt = 0L,
            pendingChanges = 0,
            message = "Offline only",
        )
    }

    suspend fun refreshPendingCount() {
        val prefs = preferencesRepository.currentPreferences()
        if (!prefs.isNasConfigured) {
            _nasSyncStatus.value = NasSyncStatus(
                state = NasConnectionState.NOT_CONFIGURED,
                lastSyncAt = 0L,
                pendingChanges = 0,
                message = "Offline only",
            )
            return
        }
        val pending = dao.countModifiedSince(prefs.nasLastSyncAt)
        val current = _nasSyncStatus.value
        _nasSyncStatus.value = current.copy(
            lastSyncAt = prefs.nasLastSyncAt,
            pendingChanges = pending,
            state = if (current.state == NasConnectionState.NOT_CONFIGURED) NasConnectionState.OFFLINE else current.state,
        )
    }

    suspend fun syncWithNas(forceFull: Boolean = false): NasSyncStatus = syncMutex.withLock {
        val prefs = preferencesRepository.currentPreferences()
        if (!prefs.isNasConfigured) {
            val status = NasSyncStatus(
                state = NasConnectionState.NOT_CONFIGURED,
                lastSyncAt = 0L,
                pendingChanges = 0,
                message = "Offline only",
            )
            _nasSyncStatus.value = status
            return status
        }

        val lastSyncAt = if (forceFull) 0L else prefs.nasLastSyncAt
        val pendingBefore = dao.countModifiedSince(prefs.nasLastSyncAt)
        _nasSyncStatus.value = NasSyncStatus(
            state = NasConnectionState.SYNCING,
            lastSyncAt = prefs.nasLastSyncAt,
            pendingChanges = pendingBefore,
            message = "Syncing with ${prefs.nasServerName.ifBlank { "NAS" }}…",
        )

        // Collect all local entities (or changes since lastSyncAt)
        val allPresets = dao.getAllPresetsForSync()
        val presetSyncIdByLocalId = allPresets.associate { it.id to it.syncId }
        val allTags = dao.getAllSecondaryTagsForSync()
        val allAssignments = dao.getAllAssignmentsForSync()
        val allEvents = dao.getAllEventsForSync()

        val pushPresets = allPresets
            .filter { forceFull || lastSyncAt == 0L || it.updatedAt > lastSyncAt }
            .map {
                NasPresetDto(
                    syncId = it.syncId,
                    name = it.name,
                    shortCode = it.shortCode,
                    colorArgb = it.colorArgb,
                    startMinute = it.startMinute,
                    endMinute = it.endMinute,
                    isAllDay = it.isAllDay,
                    isOvernight = it.isOvernight,
                    reminderEnabled = it.reminderEnabled,
                    reminderMinutesBefore = it.reminderMinutesBefore,
                    sortOrder = it.sortOrder,
                    updatedAt = it.updatedAt,
                    deleted = it.deleted,
                )
            }

        val pushTags = allTags
            .filter { forceFull || lastSyncAt == 0L || it.updatedAt > lastSyncAt }
            .map {
                NasSecondaryTagDto(
                    syncId = it.syncId,
                    name = it.name,
                    shortCode = it.shortCode,
                    colorArgb = it.colorArgb,
                    updatedAt = it.updatedAt,
                    deleted = it.deleted,
                )
            }

        val pushAssignments = allAssignments
            .filter { forceFull || lastSyncAt == 0L || it.updatedAt > lastSyncAt }
            .map {
                val resolvedPresetSyncId = it.presetSyncId ?: it.presetId?.let { pid -> presetSyncIdByLocalId[pid] }
                NasAssignmentDto(
                    dateEpochDay = it.dateEpochDay,
                    presetSyncId = resolvedPresetSyncId,
                    customName = it.customName,
                    customShortCode = it.customShortCode,
                    customColorArgb = it.customColorArgb,
                    customStartMinute = it.customStartMinute,
                    customEndMinute = it.customEndMinute,
                    customIsAllDay = it.customIsAllDay,
                    customIsOvernight = it.customIsOvernight,
                    secondaryTagName = it.secondaryTagName,
                    secondaryTagCode = it.secondaryTagCode,
                    secondaryTagColorArgb = it.secondaryTagColorArgb,
                    notes = it.notes,
                    reminderEnabled = it.reminderEnabled,
                    reminderMinutesBefore = it.reminderMinutesBefore,
                    updatedAt = it.updatedAt,
                    deleted = it.deleted,
                )
            }

        val pushEvents = allEvents
            .filter {
                forceFull || lastSyncAt == 0L || it.updatedAt > lastSyncAt || (!it.deleted && it.recurrenceRule != null)
            }
            .map {
                NasEventDto(
                    syncId = it.syncId,
                    title = it.title,
                    description = it.description,
                    location = it.location,
                    startMillis = it.startMillis,
                    endMillis = it.endMillis,
                    isAllDay = it.isAllDay,
                    colorArgb = it.colorArgb,
                    reminderMinutes = it.reminderMinutes,
                    recurrenceRule = it.recurrenceRule,
                    recurrenceUntilMillis = it.recurrenceUntilMillis,
                    updatedAt = it.updatedAt,
                    deleted = it.deleted,
                )
            }

        val responseResult = nasClient.syncWithFallback(
            rawLanUrl = prefs.nasServerUrl,
            rawTailscaleUrl = prefs.nasTailscaleUrl,
            preferredRoute = prefs.nasLastRoute,
            token = prefs.nasSyncToken,
            request = NasSyncRequest(
                deviceId = "android",
                lastSyncAt = lastSyncAt,
                presets = pushPresets,
                secondaryTags = pushTags,
                assignments = pushAssignments,
                events = pushEvents,
            ),
        )

        return responseResult.fold(
            onSuccess = { outcome ->
                val resp = outcome.response
                val route = outcome.route
                // 1. Merge incoming presets (LWW on updatedAt)
                resp.presets.forEach { dto ->
                    val existing = dao.getPresetBySyncId(dto.syncId)
                    if (existing == null || dto.updatedAt > existing.updatedAt) {
                        dao.upsertPreset(
                            ShiftPresetEntity(
                                id = existing?.id ?: 0L,
                                syncId = dto.syncId,
                                name = dto.name,
                                shortCode = dto.shortCode,
                                colorArgb = dto.colorArgb,
                                startMinute = dto.startMinute,
                                endMinute = dto.endMinute,
                                isAllDay = dto.isAllDay,
                                isOvernight = dto.isOvernight,
                                reminderEnabled = dto.reminderEnabled,
                                reminderMinutesBefore = dto.reminderMinutesBefore,
                                syncToCalendar = true,
                                matchKeywordsCsv = existing?.matchKeywordsCsv.orEmpty(),
                                sortOrder = dto.sortOrder,
                                updatedAt = dto.updatedAt,
                                deleted = dto.deleted,
                            ),
                        )
                    }
                }

                // Rebuild syncId -> localId map after preset merges
                val localIdByPresetSyncId = dao.getAllPresetsForSync().associate { it.syncId to it.id }

                // 2. Merge incoming secondary tags
                resp.secondaryTags.forEach { dto ->
                    val existing = dao.getSecondaryTagBySyncId(dto.syncId)
                    if (existing == null || dto.updatedAt > existing.updatedAt) {
                        dao.upsertSecondaryTag(
                            SecondaryTagEntity(
                                id = existing?.id ?: 0L,
                                syncId = dto.syncId,
                                name = dto.name,
                                shortCode = dto.shortCode,
                                colorArgb = dto.colorArgb,
                                updatedAt = dto.updatedAt,
                                deleted = dto.deleted,
                            ),
                        )
                    }
                }

                // 3. Merge incoming assignments
                resp.assignments.forEach { dto ->
                    val existing = dao.getAssignmentForDate(dto.dateEpochDay)
                    if (existing == null || dto.updatedAt > existing.updatedAt) {
                        val mappedPresetId = dto.presetSyncId?.let { localIdByPresetSyncId[it] }
                        dao.upsertAssignment(
                            ShiftAssignmentEntity(
                                dateEpochDay = dto.dateEpochDay,
                                presetId = mappedPresetId,
                                presetSyncId = dto.presetSyncId,
                                customName = dto.customName,
                                customShortCode = dto.customShortCode,
                                customColorArgb = dto.customColorArgb,
                                customStartMinute = dto.customStartMinute,
                                customEndMinute = dto.customEndMinute,
                                customIsAllDay = dto.customIsAllDay,
                                customIsOvernight = dto.customIsOvernight,
                                secondaryTagName = dto.secondaryTagName,
                                secondaryTagCode = dto.secondaryTagCode,
                                secondaryTagColorArgb = dto.secondaryTagColorArgb,
                                notes = dto.notes,
                                providerEventId = existing?.providerEventId,
                                reminderEnabled = dto.reminderEnabled,
                                reminderMinutesBefore = dto.reminderMinutesBefore,
                                updatedAt = dto.updatedAt,
                                deleted = dto.deleted,
                            ),
                        )
                    }
                }

                // 4. Merge incoming events
                resp.events.forEach { dto ->
                    val existing = dao.getEventBySyncId(dto.syncId)
                    if (existing == null || dto.updatedAt > existing.updatedAt) {
                        dao.upsertEvent(
                            LocalEventEntity(
                                id = existing?.id ?: 0L,
                                syncId = dto.syncId,
                                title = dto.title,
                                description = dto.description,
                                location = dto.location,
                                startMillis = dto.startMillis,
                                endMillis = dto.endMillis,
                                isAllDay = dto.isAllDay,
                                colorArgb = dto.colorArgb,
                                reminderMinutes = dto.reminderMinutes,
                                recurrenceRule = dto.recurrenceRule,
                                recurrenceUntilMillis = dto.recurrenceUntilMillis,
                                updatedAt = dto.updatedAt,
                                deleted = dto.deleted,
                            ),
                        )
                    }
                }

                val syncStamp = maxOf(resp.serverTime, System.currentTimeMillis())
                preferencesRepository.setNasLastSyncAt(syncStamp)
                preferencesRepository.setNasLastRoute(route)
                val status = NasSyncStatus(
                    state = NasConnectionState.SYNCED,
                    lastSyncAt = syncStamp,
                    pendingChanges = 0,
                    message = "Synced with ${resp.serverName} ($route)",
                    activeRoute = route,
                )
                _nasSyncStatus.value = status
                onScheduleMutated()
                status
            },
            onFailure = { err ->
                val state = if (err is NasAuthException) NasConnectionState.AUTH_ERROR else NasConnectionState.OFFLINE
                val pending = dao.countModifiedSince(prefs.nasLastSyncAt)
                val status = NasSyncStatus(
                    state = state,
                    lastSyncAt = prefs.nasLastSyncAt,
                    pendingChanges = pending,
                    message = if (state == NasConnectionState.AUTH_ERROR) {
                        err.message ?: "Authentication failed — sign in again"
                    } else {
                        "Offline · saved locally"
                    },
                    activeRoute = prefs.nasLastRoute,
                )
                _nasSyncStatus.value = status
                status
            },
        )
    }

    // -------------------------------------------------------------------------
    // Settings helpers
    // -------------------------------------------------------------------------

    suspend fun setWeekStartDay(day: DayOfWeek) = preferencesRepository.setWeekStartDay(day)
    suspend fun setUseDynamicColor(enabled: Boolean) = preferencesRepository.setUseDynamicColor(enabled)
    suspend fun setThemeMode(mode: ThemeMode) = preferencesRepository.setThemeMode(mode)
    suspend fun setOnboardingDismissed(dismissed: Boolean) = preferencesRepository.setOnboardingDismissed(dismissed)
    suspend fun setNasAutoSync(enabled: Boolean) = preferencesRepository.setNasAutoSync(enabled)
    suspend fun setGoogleCalendarSyncEnabled(enabled: Boolean) {
        preferencesRepository.setGoogleCalendarSyncEnabled(enabled)
        googleRefreshTick.value = System.currentTimeMillis()
        onScheduleMutated()
    }
    suspend fun setSyncShiftsToGoogleCalendar(enabled: Boolean) {
        preferencesRepository.setSyncShiftsToGoogleCalendar(enabled)
    }
    suspend fun setVisibleCalendarIds(ids: Set<Long>) {
        preferencesRepository.setVisibleCalendarIds(ids)
        googleRefreshTick.value = System.currentTimeMillis()
        onScheduleMutated()
    }
    suspend fun setTargetSyncCalendarId(calendarId: Long?) {
        preferencesRepository.setTargetSyncCalendarId(calendarId)
    }
}
