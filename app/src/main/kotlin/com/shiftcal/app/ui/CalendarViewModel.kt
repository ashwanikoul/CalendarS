package com.shiftcal.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiftcal.app.data.repository.ScheduleRepository
import com.shiftcal.app.domain.model.AppPreferences
import com.shiftcal.app.domain.model.CalendarEvent
import com.shiftcal.app.domain.model.CalendarViewMode
import com.shiftcal.app.domain.model.DaySchedule
import com.shiftcal.app.domain.model.DeviceCalendar
import com.shiftcal.app.domain.model.EventRecurrence
import com.shiftcal.app.domain.model.NasConnectionState
import com.shiftcal.app.domain.model.NasSyncStatus
import com.shiftcal.app.domain.model.PaintBrush
import com.shiftcal.app.domain.model.PaintUndoEntry
import com.shiftcal.app.domain.model.SecondaryTag
import com.shiftcal.app.domain.model.ShiftPreset
import com.shiftcal.app.domain.model.ShiftTimeUtils
import com.shiftcal.app.domain.model.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

data class CalendarUiState(
    val displayedMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val viewMode: CalendarViewMode = CalendarViewMode.MONTH,
    val preferences: AppPreferences = AppPreferences(),
    val presets: List<ShiftPreset> = emptyList(),
    val secondaryTags: List<SecondaryTag> = emptyList(),
    val recurringEvents: List<CalendarEvent> = emptyList(),
    val schedules: Map<LocalDate, DaySchedule> = emptyMap(),
    val nasSyncStatus: NasSyncStatus = NasSyncStatus(),
    val deviceCalendars: List<DeviceCalendar> = emptyList(),
    val hasCalendarPermission: Boolean = false,
    val isPaintMode: Boolean = false,
    val activeBrush: PaintBrush? = null,
    val undoStack: List<PaintUndoEntry> = emptyList(),
    val isDaySheetOpen: Boolean = false,
    val snackbarMessage: String? = null,
) {
    val monthGridDates: List<LocalDate>
        get() = ShiftTimeUtils.monthGridDates(displayedMonth, preferences.weekStartDay)

    val weekDates: List<LocalDate>
        get() = ShiftTimeUtils.weekDates(selectedDate, preferences.weekStartDay)

    val selectedDaySchedule: DaySchedule
        get() = schedules[selectedDate] ?: DaySchedule(date = selectedDate)
}

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(
    private val repository: ScheduleRepository,
) : ViewModel() {

    private val displayedMonth = MutableStateFlow(YearMonth.now())
    private val selectedDate = MutableStateFlow(LocalDate.now())
    private val viewMode = MutableStateFlow(CalendarViewMode.MONTH)
    private val isPaintMode = MutableStateFlow(false)
    private val activeBrush = MutableStateFlow<PaintBrush?>(null)
    private val undoStack = MutableStateFlow<List<PaintUndoEntry>>(emptyList())
    private val isDaySheetOpen = MutableStateFlow(false)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val deviceCalendars = MutableStateFlow<List<DeviceCalendar>>(emptyList())
    private val hasCalendarPermission = MutableStateFlow(false)

    private var debouncedSyncJob: Job? = null

    private data class ScheduleWindowKey(
        val startDate: LocalDate,
        val endDate: LocalDate,
    )

    private val visibleWindowFlow = combine(
        displayedMonth,
        selectedDate,
        viewMode,
        repository.preferences,
    ) { month, selDate, mode, prefs ->
        when (mode) {
            CalendarViewMode.MONTH -> {
                val startGrid = ShiftTimeUtils.monthGridDates(month.minusMonths(2), prefs.weekStartDay)
                val endGrid = ShiftTimeUtils.monthGridDates(month.plusMonths(2), prefs.weekStartDay)
                ScheduleWindowKey(startGrid.first(), endGrid.last())
            }
            CalendarViewMode.WEEK -> {
                val week = ShiftTimeUtils.weekDates(selDate, prefs.weekStartDay)
                ScheduleWindowKey(week.first().minusWeeks(2), week.last().plusWeeks(2))
            }
            CalendarViewMode.DAY -> {
                ScheduleWindowKey(selDate.minusDays(5), selDate.plusDays(5))
            }
        }
    }.distinctUntilChanged()

    private val schedulesFlow = visibleWindowFlow.flatMapLatest { window ->
        val count = ChronoUnit.DAYS.between(window.startDate, window.endDate).toInt() + 1
        val dates = List(count.coerceAtLeast(1)) { idx -> window.startDate.plusDays(idx.toLong()) }
        repository.observeSchedulesForDates(dates)
    }

    private val coreDataFlow = combine(
        repository.preferences,
        repository.presets,
        repository.secondaryTags,
        schedulesFlow,
        repository.nasSyncStatus,
    ) { prefs, presets, tags, schedules, nasStatus ->
        CoreData(prefs, presets, tags, schedules, nasStatus)
    }

    private val navFlow = combine(
        displayedMonth,
        selectedDate,
        viewMode,
        isPaintMode,
        activeBrush,
    ) { month, date, mode, paint, brush ->
        NavState(month, date, mode, paint, brush)
    }

    private val googleCalFlow = combine(
        deviceCalendars,
        hasCalendarPermission,
    ) { cals, hasPerm -> cals to hasPerm }

    private val transientFlow = combine(
        undoStack,
        isDaySheetOpen,
        snackbarMessage,
        repository.recurringEvents,
        googleCalFlow,
    ) { undo, sheetOpen, snack, recurring, (cals, hasPerm) ->
        TransientState(undo, sheetOpen, snack, recurring, cals, hasPerm)
    }

    val uiState: StateFlow<CalendarUiState> = combine(
        navFlow,
        coreDataFlow,
        transientFlow,
    ) { nav, core, transient ->
        val resolvedBrush = when (val b = nav.brush) {
            is PaintBrush.PresetBrush -> {
                val latest = core.presets.firstOrNull { it.id == b.preset.id }
                latest?.let { PaintBrush.PresetBrush(it) } ?: core.presets.firstOrNull()?.let { PaintBrush.PresetBrush(it) }
            }
            null -> core.presets.firstOrNull()?.let { PaintBrush.PresetBrush(it) }
            else -> b
        }
        CalendarUiState(
            displayedMonth = nav.month,
            selectedDate = nav.date,
            viewMode = nav.mode,
            preferences = core.prefs,
            presets = core.presets,
            secondaryTags = core.tags,
            recurringEvents = transient.recurringEvents,
            schedules = core.schedules,
            nasSyncStatus = core.nasStatus,
            deviceCalendars = transient.deviceCalendars,
            hasCalendarPermission = transient.hasCalendarPermission,
            isPaintMode = nav.paint,
            activeBrush = resolvedBrush,
            undoStack = transient.undo,
            isDaySheetOpen = transient.sheetOpen,
            snackbarMessage = transient.snack,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CalendarUiState(),
    )

    init {
        viewModelScope.launch {
            repository.refreshPendingCount()
            refreshDeviceCalendars()
            // Silently attempt initial LAN -> Tailscale NAS sync on launch (stays offline quietly if away)
            repository.syncWithNas()
        }
    }

    fun refreshDeviceCalendars() {
        viewModelScope.launch {
            val hasPerm = repository.hasCalendarReadPermission()
            hasCalendarPermission.value = hasPerm
            deviceCalendars.value = if (hasPerm) repository.getDeviceCalendars() else emptyList()
        }
    }

    private fun scheduleDebouncedAutoSync() {
        debouncedSyncJob?.cancel()
        debouncedSyncJob = viewModelScope.launch {
            delay(1_200L)
            if (uiState.value.preferences.isNasConfigured && uiState.value.preferences.nasAutoSync) {
                repository.syncWithNas()
            }
        }
    }

    // -------------------------------------------------------------------------
    // NAS Sync actions
    // -------------------------------------------------------------------------

    fun onForegroundResume() {
        viewModelScope.launch {
            repository.refreshPendingCount()
            if (uiState.value.preferences.isNasConfigured && uiState.value.preferences.nasAutoSync) {
                repository.syncWithNas()
            }
        }
    }

    fun pairWithNas(lanUrl: String, tailscaleUrl: String, passphrase: String) {
        viewModelScope.launch {
            val result = repository.pairWithNas(lanUrl, tailscaleUrl, passphrase)
            snackbarMessage.value = result.fold(
                onSuccess = { it },
                onFailure = { it.message ?: "Could not connect to NAS" },
            )
        }
    }

    fun updateNasUrlsAndSync(lanUrl: String, tailscaleUrl: String) {
        viewModelScope.launch {
            repository.updateNasUrls(lanUrl, tailscaleUrl)
            val status = repository.syncWithNas(forceFull = true)
            snackbarMessage.value = when (status.state) {
                NasConnectionState.SYNCED -> status.message.ifBlank { "Synced with NAS" }
                NasConnectionState.OFFLINE -> "NAS unreachable — saved locally (${status.pendingChanges} pending)"
                NasConnectionState.AUTH_ERROR -> status.message
                NasConnectionState.NOT_CONFIGURED -> "Connect your NAS in Settings to sync"
                NasConnectionState.SYNCING -> null
            }
        }
    }

    fun updateNasUrls(lanUrl: String, tailscaleUrl: String) {
        viewModelScope.launch {
            repository.updateNasUrls(lanUrl, tailscaleUrl)
        }
    }

    fun syncNasNow() {
        viewModelScope.launch {
            val status = repository.syncWithNas(forceFull = true)
            snackbarMessage.value = when (status.state) {
                NasConnectionState.SYNCED -> status.message.ifBlank { "Synced with NAS" }
                NasConnectionState.OFFLINE -> "NAS unreachable — saved locally (${status.pendingChanges} pending)"
                NasConnectionState.AUTH_ERROR -> status.message
                NasConnectionState.NOT_CONFIGURED -> "Connect your NAS in Settings to sync"
                NasConnectionState.SYNCING -> null
            }
        }
    }

    fun disconnectNas() {
        viewModelScope.launch {
            repository.disconnectNas()
            snackbarMessage.value = "Disconnected from NAS (local offline mode)"
        }
    }

    fun setNasAutoSync(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNasAutoSync(enabled)
            if (enabled) repository.syncWithNas()
        }
    }

    // -------------------------------------------------------------------------
    // Navigation
    // -------------------------------------------------------------------------

    fun setViewMode(mode: CalendarViewMode) {
        viewMode.value = mode
        if (mode != CalendarViewMode.MONTH) {
            isPaintMode.value = false
        }
        if (mode == CalendarViewMode.MONTH) {
            displayedMonth.value = YearMonth.from(selectedDate.value)
        }
    }

    fun previousPeriod() {
        when (viewMode.value) {
            CalendarViewMode.MONTH -> displayedMonth.value = displayedMonth.value.minusMonths(1)
            CalendarViewMode.WEEK -> {
                selectedDate.value = selectedDate.value.minusWeeks(1)
                displayedMonth.value = YearMonth.from(selectedDate.value)
            }
            CalendarViewMode.DAY -> {
                selectedDate.value = selectedDate.value.minusDays(1)
                displayedMonth.value = YearMonth.from(selectedDate.value)
            }
        }
    }

    fun nextPeriod() {
        when (viewMode.value) {
            CalendarViewMode.MONTH -> displayedMonth.value = displayedMonth.value.plusMonths(1)
            CalendarViewMode.WEEK -> {
                selectedDate.value = selectedDate.value.plusWeeks(1)
                displayedMonth.value = YearMonth.from(selectedDate.value)
            }
            CalendarViewMode.DAY -> {
                selectedDate.value = selectedDate.value.plusDays(1)
                displayedMonth.value = YearMonth.from(selectedDate.value)
            }
        }
    }

    fun setDisplayedMonth(month: YearMonth) {
        if (displayedMonth.value != month) {
            displayedMonth.value = month
        }
    }

    fun setSelectedDateFromPager(date: LocalDate) {
        if (selectedDate.value != date) {
            selectedDate.value = date
        }
        val ym = YearMonth.from(date)
        if (displayedMonth.value != ym) {
            displayedMonth.value = ym
        }
    }

    fun jumpToToday() {
        val today = LocalDate.now()
        selectedDate.value = today
        displayedMonth.value = YearMonth.from(today)
    }

    fun selectDate(date: LocalDate, openSheet: Boolean = false) {
        selectedDate.value = date
        displayedMonth.value = YearMonth.from(date)
        if (openSheet) {
            isDaySheetOpen.value = true
        }
    }

    fun closeDaySheet() {
        isDaySheetOpen.value = false
    }

    // -------------------------------------------------------------------------
    // Paint Mode & Shifts
    // -------------------------------------------------------------------------

    fun togglePaintMode() {
        val next = !isPaintMode.value
        isPaintMode.value = next
        if (next) {
            viewMode.value = CalendarViewMode.MONTH
            isDaySheetOpen.value = false
            if (activeBrush.value == null) {
                uiState.value.presets.firstOrNull()?.let {
                    activeBrush.value = PaintBrush.PresetBrush(it)
                }
            }
        } else {
            undoStack.value = emptyList()
        }
    }

    fun selectBrush(brush: PaintBrush) {
        activeBrush.value = brush
    }

    fun onDateTappedInMonth(date: LocalDate) {
        if (isPaintMode.value) {
            selectedDate.value = date
            applyActiveBrushToDate(date)
        } else {
            val sameDateAlreadyOpen = isDaySheetOpen.value && selectedDate.value == date
            selectedDate.value = date
            isDaySheetOpen.value = !sameDateAlreadyOpen
        }
    }

    private fun applyActiveBrushToDate(date: LocalDate) {
        val brush = uiState.value.activeBrush
        if (brush == null) {
            snackbarMessage.value = "Create a shift preset first to start painting"
            return
        }
        viewModelScope.launch {
            val undoEntry = when (brush) {
                is PaintBrush.PresetBrush -> repository.assignPresetToDate(date, brush.preset)
                is PaintBrush.SecondaryTagBrush -> repository.assignSecondaryTagToDate(
                    date = date,
                    tagName = brush.name,
                    shortCode = brush.shortCode,
                    colorArgb = brush.colorArgb,
                )
                PaintBrush.ClearShiftBrush -> repository.clearShiftOnDate(date)
                PaintBrush.ClearTagBrush -> repository.clearSecondaryTagOnDate(date)
            }
            undoStack.value = (undoStack.value + undoEntry).takeLast(30)
            scheduleDebouncedAutoSync()
        }
    }

    fun undoLastPaint() {
        val currentStack = undoStack.value
        if (currentStack.isEmpty()) return
        val last = currentStack.last()
        undoStack.value = currentStack.dropLast(1)
        viewModelScope.launch {
            repository.restoreUndoEntry(last)
            scheduleDebouncedAutoSync()
        }
    }

    fun assignPresetToDate(date: LocalDate, preset: ShiftPreset) {
        viewModelScope.launch {
            repository.assignPresetToDate(date, preset)
            scheduleDebouncedAutoSync()
        }
    }

    fun assignCustomShiftToDate(
        date: LocalDate,
        name: String,
        shortCode: String,
        colorArgb: Long,
        startMinute: Int,
        endMinute: Int,
        isAllDay: Boolean,
        isOvernight: Boolean,
        notes: String,
        reminderEnabled: Boolean,
        reminderMinutesBefore: Int,
    ) {
        viewModelScope.launch {
            repository.assignCustomShiftToDate(
                date = date,
                name = name,
                shortCode = shortCode,
                colorArgb = colorArgb,
                startMinute = startMinute,
                endMinute = endMinute,
                isAllDay = isAllDay,
                isOvernight = isOvernight,
                notes = notes,
                reminderEnabled = reminderEnabled,
                reminderMinutesBefore = reminderMinutesBefore,
            )
            snackbarMessage.value = "Saved custom shift for ${date.dayOfMonth} ${date.month.name.take(3)}"
            scheduleDebouncedAutoSync()
        }
    }

    fun assignSecondaryTag(date: LocalDate, tagName: String, shortCode: String, colorArgb: Long) {
        viewModelScope.launch {
            repository.assignSecondaryTagToDate(date, tagName, shortCode, colorArgb)
            scheduleDebouncedAutoSync()
        }
    }

    fun clearSecondaryTag(date: LocalDate) {
        viewModelScope.launch {
            repository.clearSecondaryTagOnDate(date)
            scheduleDebouncedAutoSync()
        }
    }

    fun clearShift(date: LocalDate) {
        viewModelScope.launch {
            repository.clearShiftOnDate(date)
            scheduleDebouncedAutoSync()
        }
    }

    fun updateNotes(date: LocalDate, notes: String) {
        viewModelScope.launch {
            repository.updateNotesForDate(date, notes)
            scheduleDebouncedAutoSync()
        }
    }

    fun savePreset(preset: ShiftPreset) {
        viewModelScope.launch {
            val savedId = repository.savePreset(preset)
            if (isPaintMode.value) {
                val effective = if (preset.id == 0L) preset.copy(id = savedId) else preset
                activeBrush.value = PaintBrush.PresetBrush(effective)
            }
            snackbarMessage.value = "Saved shift preset \"${preset.name}\""
            scheduleDebouncedAutoSync()
        }
    }

    fun deletePreset(presetId: Long) {
        viewModelScope.launch {
            repository.deletePreset(presetId)
            val cur = activeBrush.value
            if (cur is PaintBrush.PresetBrush && cur.preset.id == presetId) {
                activeBrush.value = null
            }
            scheduleDebouncedAutoSync()
        }
    }

    fun saveSecondaryTag(tag: SecondaryTag) {
        viewModelScope.launch {
            repository.saveSecondaryTag(tag)
            scheduleDebouncedAutoSync()
        }
    }

    fun deleteSecondaryTag(tag: SecondaryTag) {
        viewModelScope.launch {
            repository.deleteSecondaryTag(tag)
            scheduleDebouncedAutoSync()
        }
    }

    // -------------------------------------------------------------------------
    // Local / NAS Events CRUD
    // -------------------------------------------------------------------------

    fun saveLocalEvent(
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
    ) {
        viewModelScope.launch {
            repository.saveLocalEvent(
                existingEventId = existingEventId,
                title = title,
                description = description,
                location = location,
                startMillis = startMillis,
                endMillis = endMillis,
                isAllDay = isAllDay,
                colorArgb = colorArgb,
                reminderMinutes = reminderMinutes,
                recurrenceRule = recurrenceRule,
                recurrenceUntilMillis = recurrenceUntilMillis,
            )
            snackbarMessage.value = when {
                existingEventId != null -> "Event updated"
                recurrenceRule != EventRecurrence.NONE -> "Recurring ${recurrenceRule.label.lowercase()} event saved"
                else -> "Event saved"
            }
            scheduleDebouncedAutoSync()
        }
    }

    fun deleteLocalEvent(eventId: Long) {
        viewModelScope.launch {
            repository.deleteLocalEvent(eventId)
            snackbarMessage.value = "Event deleted"
            scheduleDebouncedAutoSync()
        }
    }

    fun deleteEvent(event: CalendarEvent) {
        viewModelScope.launch {
            if (event.isGoogleCalendarEvent) {
                val ok = repository.deleteGoogleCalendarEvent(event.eventId)
                snackbarMessage.value = if (ok) "Deleted from Google Calendar" else "Could not delete Google Calendar event"
            } else {
                repository.deleteLocalEvent(event.eventId)
                snackbarMessage.value = "Event deleted"
                scheduleDebouncedAutoSync()
            }
        }
    }

    fun saveEvent(
        existingEvent: CalendarEvent?,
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
    ) {
        if (existingEvent != null && existingEvent.isGoogleCalendarEvent) {
            viewModelScope.launch {
                val savedId = repository.saveGoogleCalendarEvent(
                    existingEventId = existingEvent.eventId,
                    calendarId = existingEvent.calendarId,
                    title = title,
                    description = description,
                    location = location,
                    startMillis = startMillis,
                    endMillis = endMillis,
                    isAllDay = isAllDay,
                    reminderMinutes = reminderMinutes,
                )
                snackbarMessage.value = if (savedId != null) "Updated in Google Calendar" else "Could not update Google Calendar event"
            }
        } else {
            saveLocalEvent(
                existingEventId = existingEvent?.eventId,
                title = title,
                description = description,
                location = location,
                startMillis = startMillis,
                endMillis = endMillis,
                isAllDay = isAllDay,
                colorArgb = colorArgb,
                reminderMinutes = reminderMinutes,
                recurrenceRule = recurrenceRule,
                recurrenceUntilMillis = recurrenceUntilMillis,
            )
        }
    }

    // -------------------------------------------------------------------------
    // Google Calendar Sync (optional, uses default Google account on device)
    // -------------------------------------------------------------------------

    fun onGoogleCalendarSyncToggle(enabled: Boolean) {
        viewModelScope.launch {
            repository.setGoogleCalendarSyncEnabled(enabled)
            refreshDeviceCalendars()
            if (enabled) {
                val cals = repository.getDeviceCalendars()
                val def = repository.resolveDefaultGoogleCalendar(cals, uiState.value.preferences.targetSyncCalendarId)
                if (def != null) {
                    repository.setTargetSyncCalendarId(def.id)
                    snackbarMessage.value = "Google Calendar connected (${def.accountName.ifBlank { def.displayName }})"
                } else if (repository.hasCalendarReadPermission()) {
                    snackbarMessage.value = "No Google account calendar found on this device"
                }
            } else {
                snackbarMessage.value = "Google Calendar sync disabled"
            }
        }
    }

    fun onCalendarPermissionResult(granted: Boolean) {
        viewModelScope.launch {
            hasCalendarPermission.value = granted
            if (granted) {
                val cals = repository.getDeviceCalendars()
                deviceCalendars.value = cals
                repository.setGoogleCalendarSyncEnabled(true)
                val def = repository.resolveDefaultGoogleCalendar(cals, uiState.value.preferences.targetSyncCalendarId)
                if (def != null) {
                    repository.setTargetSyncCalendarId(def.id)
                    val msg = repository.syncGoogleCalendarNow()
                    snackbarMessage.value = msg
                } else {
                    snackbarMessage.value = "Calendar permission granted — no Google calendar found"
                }
            } else {
                repository.setGoogleCalendarSyncEnabled(false)
                snackbarMessage.value = "Calendar permission denied"
            }
        }
    }

    fun setSyncShiftsToGoogleCalendar(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSyncShiftsToGoogleCalendar(enabled)
        }
    }

    fun setTargetGoogleCalendar(calendarId: Long) {
        viewModelScope.launch {
            repository.setTargetSyncCalendarId(calendarId)
            repository.triggerGoogleCalendarRefresh()
        }
    }

    fun toggleVisibleGoogleCalendar(calendarId: Long) {
        viewModelScope.launch {
            val allCals = deviceCalendars.value
            val prefs = uiState.value.preferences
            val currentVisible = prefs.visibleCalendarIds ?: run {
                val def = repository.resolveDefaultGoogleCalendar(allCals, prefs.targetSyncCalendarId)
                if (def != null && def.accountName.isNotBlank()) {
                    allCals.filter { it.accountName.equals(def.accountName, ignoreCase = true) }.map { it.id }.toSet()
                } else {
                    allCals.map { it.id }.toSet()
                }
            }
            val next = if (calendarId in currentVisible) currentVisible - calendarId else currentVisible + calendarId
            repository.setVisibleCalendarIds(next)
        }
    }

    fun syncGoogleCalendarNow() {
        viewModelScope.launch {
            refreshDeviceCalendars()
            val msg = repository.syncGoogleCalendarNow()
            snackbarMessage.value = msg
        }
    }

    // -------------------------------------------------------------------------
    // Settings
    // -------------------------------------------------------------------------

    fun setWeekStartDay(day: DayOfWeek) {
        viewModelScope.launch { repository.setWeekStartDay(day) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { repository.setUseDynamicColor(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun dismissOnboarding() {
        viewModelScope.launch { repository.setOnboardingDismissed(true) }
    }

    fun clearSnackbar() {
        snackbarMessage.value = null
    }

    private data class CoreData(
        val prefs: AppPreferences,
        val presets: List<ShiftPreset>,
        val tags: List<SecondaryTag>,
        val schedules: Map<LocalDate, DaySchedule>,
        val nasStatus: NasSyncStatus,
    )

    private data class NavState(
        val month: YearMonth,
        val date: LocalDate,
        val mode: CalendarViewMode,
        val paint: Boolean,
        val brush: PaintBrush?,
    )

    private data class TransientState(
        val undo: List<PaintUndoEntry>,
        val sheetOpen: Boolean,
        val snack: String?,
        val recurringEvents: List<CalendarEvent>,
        val deviceCalendars: List<DeviceCalendar>,
        val hasCalendarPermission: Boolean,
    )

    class Factory(private val repository: ScheduleRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CalendarViewModel(repository) as T
        }
    }
}
