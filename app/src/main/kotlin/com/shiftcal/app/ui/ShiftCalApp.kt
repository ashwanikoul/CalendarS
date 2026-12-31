package com.shiftcal.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shiftcal.app.domain.model.CalendarEvent
import com.shiftcal.app.domain.model.CalendarViewMode
import com.shiftcal.app.domain.model.DaySchedule
import com.shiftcal.app.domain.model.EventRecurrence
import com.shiftcal.app.domain.model.ShiftPreset
import com.shiftcal.app.domain.model.ShiftTimeUtils
import com.shiftcal.app.ui.editor.CustomShiftDialog
import com.shiftcal.app.ui.editor.EventEditorDialog
import com.shiftcal.app.ui.editor.SecondaryTagDialog
import com.shiftcal.app.ui.editor.ShiftPresetEditorDialog
import com.shiftcal.app.ui.month.DayAgendaPanel
import com.shiftcal.app.ui.month.DayDetailSheet
import com.shiftcal.app.ui.month.MonthGridView
import com.shiftcal.app.ui.month.ShiftPaintBar
import com.shiftcal.app.ui.onboarding.BlankStartSetupBanner
import com.shiftcal.app.ui.settings.SettingsScreen
import com.shiftcal.app.ui.theme.JetBrainsMonoFontFamily
import com.shiftcal.app.ui.theme.LocalShiftCalDarkTheme
import com.shiftcal.app.ui.theme.ShiftCalTheme
import com.shiftcal.app.ui.timeline.DayTimelineView
import com.shiftcal.app.ui.timeline.WeekTimelineView
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.absoluteValue

private const val PAGER_PAGE_COUNT = 2400
private const val PAGER_BASE_PAGE = 1200
private const val DAY_PAGE_COUNT = 10000
private const val DAY_BASE_PAGE = 5000

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiftCalApp(
    viewModel: CalendarViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showSettings by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<ShiftPreset?>(null) }
    var showNewPresetDialog by remember { mutableStateOf(false) }
    var showCustomShiftDialog by remember { mutableStateOf(false) }
    var showNewTagDialog by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<CalendarEvent?>(null) }
    var showNewEventDialog by remember { mutableStateOf(false) }
    var defaultNewEventRecurrence by remember { mutableStateOf(EventRecurrence.NONE) }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    ShiftCalTheme(
        themeMode = state.preferences.themeMode,
        dynamicColor = state.preferences.useDynamicColor,
    ) {
        if (showSettings) {
            SettingsScreen(
                preferences = state.preferences,
                presets = state.presets,
                secondaryTags = state.secondaryTags,
                recurringEvents = state.recurringEvents,
                nasSyncStatus = state.nasSyncStatus,
                deviceCalendars = state.deviceCalendars,
                hasCalendarPermission = state.hasCalendarPermission,
                onBack = { showSettings = false },
                onAddPreset = { showNewPresetDialog = true },
                onEditPreset = { editingPreset = it },
                onDeletePreset = { viewModel.deletePreset(it) },
                onAddRecurringEvent = {
                    defaultNewEventRecurrence = EventRecurrence.WEEKLY
                    showNewEventDialog = true
                },
                onEditRecurringEvent = { editingEvent = it },
                onDeleteRecurringEvent = { viewModel.deleteLocalEvent(it) },
                onAddSecondaryTag = { showNewTagDialog = true },
                onDeleteSecondaryTag = { viewModel.deleteSecondaryTag(it) },
                onWeekStartDayChange = { viewModel.setWeekStartDay(it) },
                onPairWithNas = { lanUrl, tsUrl, pass -> viewModel.pairWithNas(lanUrl, tsUrl, pass) },
                onSyncNasNow = { lanUrl, tsUrl -> viewModel.updateNasUrlsAndSync(lanUrl, tsUrl) },
                onUpdateNasUrls = { lanUrl, tsUrl -> viewModel.updateNasUrls(lanUrl, tsUrl) },
                onDisconnectNas = { viewModel.disconnectNas() },
                onNasAutoSyncToggle = { viewModel.setNasAutoSync(it) },
                onGoogleCalendarToggle = { viewModel.onGoogleCalendarSyncToggle(it) },
                onCalendarPermissionResult = { viewModel.onCalendarPermissionResult(it) },
                onSyncShiftsToGoogleToggle = { viewModel.setSyncShiftsToGoogleCalendar(it) },
                onSelectTargetGoogleCalendar = { viewModel.setTargetGoogleCalendar(it) },
                onToggleVisibleGoogleCalendar = { viewModel.toggleVisibleGoogleCalendar(it) },
                onSyncGoogleCalendarNow = { viewModel.syncGoogleCalendarNow() },
                onThemeModeChange = { viewModel.setThemeMode(it) },
                onDynamicColorToggle = { viewModel.setUseDynamicColor(it) },
            )
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    val today = LocalDate.now()
                    val todayDayText = today.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))
                    val todayDateText = today.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
                    TopAppBar(
                        title = {
                            val headerBase = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 22.sp,
                                lineHeight = 26.sp,
                                letterSpacing = (-0.35).sp,
                            )
                            Row(
                                modifier = Modifier
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { viewModel.jumpToToday() },
                                    )
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = todayDayText,
                                    style = headerBase,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "·",
                                    style = headerBase,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                )
                                Text(
                                    text = todayDateText,
                                    style = headerBase,
                                    fontWeight = FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        actions = {
                            FilledIconToggleButton(
                                checked = state.isPaintMode,
                                onCheckedChange = { viewModel.togglePaintMode() },
                            ) {
                                Icon(Icons.Default.Brush, contentDescription = "Tap-to-paint shifts")
                            }
                            IconButton(onClick = { showSettings = true }) {
                                Icon(Icons.Default.Settings, contentDescription = "Settings")
                            }
                        },
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    val showLowerAgenda = state.viewMode == CalendarViewMode.MONTH &&
                        state.isDaySheetOpen &&
                        !state.isPaintMode

                    BackHandler(enabled = showLowerAgenda) {
                        viewModel.closeDaySheet()
                    }

                    // Blank-start setup banner when user hasn't created presets or paired NAS yet
                    if (!state.isPaintMode && !showLowerAgenda && !state.preferences.onboardingDismissed && (state.presets.isEmpty() || !state.preferences.isNasConfigured)) {
                        BlankStartSetupBanner(
                            hasPresets = state.presets.isNotEmpty(),
                            isNasConfigured = state.preferences.isNasConfigured,
                            onCreateFirstPreset = { showNewPresetDialog = true },
                            onConnectNas = { showSettings = true },
                            onDismiss = { viewModel.dismissOnboarding() },
                        )
                    }

                    // Live period title (updated directly by the active pager while dragging)
                    val baseMonth = remember { YearMonth.now() }
                    val baseToday = remember { LocalDate.now() }
                    var livePeriodTitle by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(state.viewMode) {
                        livePeriodTitle = null
                    }

                    val fallbackPeriodTitle = when (state.viewMode) {
                        CalendarViewMode.MONTH -> state.displayedMonth.format(
                            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()),
                        )
                        CalendarViewMode.WEEK -> {
                            val week = state.weekDates
                            val fmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
                            "${week.first().format(fmt)} – ${week.last().format(fmt)}"
                        }
                        CalendarViewMode.DAY -> state.selectedDate.format(
                            DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault()),
                        )
                    }
                    val periodTitleText = livePeriodTitle ?: fallbackPeriodTitle

                    // Active Calendar View with smooth finger-tracking paging
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        AnimatedContent(
                            targetState = state.viewMode,
                            transitionSpec = {
                                (fadeIn(tween(200)) + scaleIn(initialScale = 0.985f, animationSpec = tween(200)))
                                    .togetherWith(fadeOut(tween(150)))
                            },
                            label = "viewModeTransition",
                        ) { mode ->
                            when (mode) {
                                CalendarViewMode.MONTH -> {
                                    val targetMonthPage = (
                                        PAGER_BASE_PAGE + ChronoUnit.MONTHS.between(baseMonth, state.displayedMonth).toInt()
                                    ).coerceIn(0, PAGER_PAGE_COUNT - 1)
                                    val monthPagerState = rememberPagerState(
                                        initialPage = targetMonthPage,
                                        pageCount = { PAGER_PAGE_COUNT },
                                    )
                                    val latestDisplayedMonth by rememberUpdatedState(state.displayedMonth)

                                    LaunchedEffect(monthPagerState) {
                                        snapshotFlow { monthPagerState.currentPage }
                                            .distinctUntilChanged()
                                            .collect { page ->
                                                val m = baseMonth.plusMonths((page - PAGER_BASE_PAGE).toLong())
                                                livePeriodTitle = m.format(
                                                    DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()),
                                                )
                                            }
                                    }

                                    LaunchedEffect(monthPagerState) {
                                        snapshotFlow { monthPagerState.settledPage }
                                            .distinctUntilChanged()
                                            .collect { settled ->
                                                val settledMonth = baseMonth.plusMonths((settled - PAGER_BASE_PAGE).toLong())
                                                if (settledMonth != latestDisplayedMonth) {
                                                    viewModel.setDisplayedMonth(settledMonth)
                                                }
                                            }
                                    }

                                    LaunchedEffect(targetMonthPage) {
                                        if (monthPagerState.targetPage != targetMonthPage) {
                                            val dist = abs(monthPagerState.currentPage - targetMonthPage)
                                            if (dist <= 6) {
                                                monthPagerState.animateScrollToPage(
                                                    page = targetMonthPage,
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                                        stiffness = Spring.StiffnessMediumLow,
                                                    ),
                                                )
                                            } else {
                                                monthPagerState.scrollToPage(targetMonthPage)
                                            }
                                        }
                                    }

                                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                        val agendaTargetHeight = if (showLowerAgenda) (maxHeight * 0.38f).coerceIn(220.dp, 320.dp) else 0.dp
                                        val animatedAgendaHeight by animateDpAsState(
                                            targetValue = agendaTargetHeight,
                                            animationSpec = spring(
                                                dampingRatio = 0.86f,
                                                stiffness = 380f,
                                            ),
                                            label = "lowerAgendaHeight",
                                        )

                                        Column(modifier = Modifier.fillMaxSize()) {
                                            VerticalPager(
                                                state = monthPagerState,
                                                beyondViewportPageCount = 1,
                                                pageSpacing = 12.dp,
                                                flingBehavior = PagerDefaults.flingBehavior(
                                                    state = monthPagerState,
                                                    snapPositionalThreshold = 0.22f,
                                                    snapAnimationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                                        stiffness = Spring.StiffnessMediumLow,
                                                    ),
                                                ),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .weight(1f),
                                            ) { page ->
                                                val pageMonth = baseMonth.plusMonths((page - PAGER_BASE_PAGE).toLong())
                                                MonthGridView(
                                                    displayedMonth = pageMonth,
                                                    weekStartDay = state.preferences.weekStartDay,
                                                    selectedDate = state.selectedDate,
                                                    schedules = state.schedules,
                                                    isPaintMode = state.isPaintMode,
                                                    isCompact = showLowerAgenda,
                                                    onDateClick = { viewModel.onDateTappedInMonth(it) },
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .pagerCardTransition(monthPagerState, page),
                                                )
                                            }

                                            if (animatedAgendaHeight > 4.dp) {
                                                DayAgendaPanel(
                                                    schedule = state.selectedDaySchedule,
                                                    presets = state.presets,
                                                    secondaryTags = state.secondaryTags,
                                                    onClose = { viewModel.closeDaySheet() },
                                                    onAssignPreset = { preset ->
                                                        viewModel.assignPresetToDate(state.selectedDate, preset)
                                                    },
                                                    onOpenCustomShift = { showCustomShiftDialog = true },
                                                    onClearShift = { viewModel.clearShift(state.selectedDate) },
                                                    onAssignTag = { name, code, color ->
                                                        viewModel.assignSecondaryTag(state.selectedDate, name, code, color)
                                                    },
                                                    onClearTag = { viewModel.clearSecondaryTag(state.selectedDate) },
                                                    onAddEventClick = { showNewEventDialog = true },
                                                    onEditEventClick = { ev -> editingEvent = ev },
                                                    onDeleteEventClick = { ev -> viewModel.deleteEvent(ev) },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(animatedAgendaHeight),
                                                )
                                            }
                                        }
                                    }
                                }

                                CalendarViewMode.WEEK -> {
                                    key(state.preferences.weekStartDay) {
                                        val baseWeekStart = remember(state.preferences.weekStartDay) {
                                            ShiftTimeUtils.weekDates(baseToday, state.preferences.weekStartDay).first()
                                        }
                                        val selectedWeekStart = ShiftTimeUtils.weekDates(
                                            state.selectedDate,
                                            state.preferences.weekStartDay,
                                        ).first()
                                        val targetWeekPage = (
                                            PAGER_BASE_PAGE + ChronoUnit.WEEKS.between(baseWeekStart, selectedWeekStart).toInt()
                                        ).coerceIn(0, PAGER_PAGE_COUNT - 1)
                                        val weekPagerState = rememberPagerState(
                                            initialPage = targetWeekPage,
                                            pageCount = { PAGER_PAGE_COUNT },
                                        )
                                        val latestSelectedDate by rememberUpdatedState(state.selectedDate)
                                        var sharedWeekScrollPx by remember { mutableStateOf<Int?>(null) }

                                        LaunchedEffect(weekPagerState) {
                                            val fmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
                                            snapshotFlow { weekPagerState.currentPage }
                                                .distinctUntilChanged()
                                                .collect { page ->
                                                    val wStart = baseWeekStart.plusWeeks((page - PAGER_BASE_PAGE).toLong())
                                                    val wEnd = wStart.plusDays(6)
                                                    livePeriodTitle = "${wStart.format(fmt)} – ${wEnd.format(fmt)}"
                                                }
                                        }

                                        LaunchedEffect(weekPagerState) {
                                            snapshotFlow { weekPagerState.settledPage }
                                                .distinctUntilChanged()
                                                .collect { settled ->
                                                    val settledWeekStart = baseWeekStart.plusWeeks((settled - PAGER_BASE_PAGE).toLong())
                                                    val currentStart = ShiftTimeUtils.weekDates(
                                                        latestSelectedDate,
                                                        state.preferences.weekStartDay,
                                                    ).first()
                                                    if (settledWeekStart != currentStart) {
                                                        val dayOffset = ChronoUnit.DAYS.between(currentStart, latestSelectedDate)
                                                            .coerceIn(0, 6)
                                                        viewModel.setSelectedDateFromPager(settledWeekStart.plusDays(dayOffset))
                                                    }
                                                }
                                        }

                                        LaunchedEffect(targetWeekPage) {
                                            if (weekPagerState.targetPage != targetWeekPage) {
                                                val dist = abs(weekPagerState.currentPage - targetWeekPage)
                                                if (dist <= 6) {
                                                    weekPagerState.animateScrollToPage(
                                                        page = targetWeekPage,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                                            stiffness = Spring.StiffnessMediumLow,
                                                        ),
                                                    )
                                                } else {
                                                    weekPagerState.scrollToPage(targetWeekPage)
                                                }
                                            }
                                        }

                                        HorizontalPager(
                                            state = weekPagerState,
                                            beyondViewportPageCount = 1,
                                            pageSpacing = 12.dp,
                                            flingBehavior = PagerDefaults.flingBehavior(
                                                state = weekPagerState,
                                                snapPositionalThreshold = 0.22f,
                                                snapAnimationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMediumLow,
                                                ),
                                            ),
                                            modifier = Modifier.fillMaxSize(),
                                        ) { page ->
                                            val pageWeekStart = baseWeekStart.plusWeeks((page - PAGER_BASE_PAGE).toLong())
                                            val pageWeekDates = remember(pageWeekStart) {
                                                List(7) { idx -> pageWeekStart.plusDays(idx.toLong()) }
                                            }
                                            WeekTimelineView(
                                                weekDates = pageWeekDates,
                                                selectedDate = state.selectedDate,
                                                schedules = state.schedules,
                                                onDayHeaderClick = { date -> viewModel.selectDate(date, openSheet = true) },
                                                onEventClick = { ev -> editingEvent = ev },
                                                syncedScrollPx = sharedWeekScrollPx,
                                                isActivePage = (page == weekPagerState.currentPage),
                                                onScrollPxChanged = { sharedWeekScrollPx = it },
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .pagerCardTransition(weekPagerState, page),
                                            )
                                        }
                                    }
                                }

                                CalendarViewMode.DAY -> {
                                    val targetDayPage = (
                                        DAY_BASE_PAGE + ChronoUnit.DAYS.between(baseToday, state.selectedDate).toInt()
                                    ).coerceIn(0, DAY_PAGE_COUNT - 1)
                                    val dayPagerState = rememberPagerState(
                                        initialPage = targetDayPage,
                                        pageCount = { DAY_PAGE_COUNT },
                                    )
                                    val latestSelectedDate by rememberUpdatedState(state.selectedDate)
                                    var sharedDayScrollPx by remember { mutableStateOf<Int?>(null) }

                                    LaunchedEffect(dayPagerState) {
                                        val fmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault())
                                        snapshotFlow { dayPagerState.currentPage }
                                            .distinctUntilChanged()
                                            .collect { page ->
                                                val d = baseToday.plusDays((page - DAY_BASE_PAGE).toLong())
                                                livePeriodTitle = d.format(fmt)
                                            }
                                    }

                                    LaunchedEffect(dayPagerState) {
                                        snapshotFlow { dayPagerState.settledPage }
                                            .distinctUntilChanged()
                                            .collect { settled ->
                                                val settledDate = baseToday.plusDays((settled - DAY_BASE_PAGE).toLong())
                                                if (settledDate != latestSelectedDate) {
                                                    viewModel.setSelectedDateFromPager(settledDate)
                                                }
                                            }
                                    }

                                    LaunchedEffect(targetDayPage) {
                                        if (dayPagerState.targetPage != targetDayPage) {
                                            val dist = abs(dayPagerState.currentPage - targetDayPage)
                                            if (dist <= 6) {
                                                dayPagerState.animateScrollToPage(
                                                    page = targetDayPage,
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                                        stiffness = Spring.StiffnessMediumLow,
                                                    ),
                                                )
                                            } else {
                                                dayPagerState.scrollToPage(targetDayPage)
                                            }
                                        }
                                    }

                                    HorizontalPager(
                                        state = dayPagerState,
                                        beyondViewportPageCount = 1,
                                        pageSpacing = 12.dp,
                                        flingBehavior = PagerDefaults.flingBehavior(
                                            state = dayPagerState,
                                            snapPositionalThreshold = 0.22f,
                                            snapAnimationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow,
                                            ),
                                        ),
                                        modifier = Modifier.fillMaxSize(),
                                    ) { page ->
                                        val pageDate = baseToday.plusDays((page - DAY_BASE_PAGE).toLong())
                                        val pageSchedule = state.schedules[pageDate] ?: DaySchedule(date = pageDate)
                                        DayTimelineView(
                                            date = pageDate,
                                            schedule = pageSchedule,
                                            onEditShiftClick = { viewModel.selectDate(pageDate, openSheet = true) },
                                            onAddEventClick = {
                                                viewModel.setSelectedDateFromPager(pageDate)
                                                showNewEventDialog = true
                                            },
                                            onEventClick = { ev -> editingEvent = ev },
                                            syncedScrollPx = sharedDayScrollPx,
                                            isActivePage = (page == dayPagerState.currentPage),
                                            onScrollPxChanged = { sharedDayScrollPx = it },
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .pagerCardTransition(dayPagerState, page),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Liquid Glass Switcher (Month | Week | Day) + Period Navigation Bar (matches new sketch UI)
                    AnimatedVisibility(
                        visible = !showLowerAgenda,
                        enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Apple Liquid Glass Capsule View Mode Switcher moved to bottom above < Month >
                            val isDark = LocalShiftCalDarkTheme.current
                            val modes = CalendarViewMode.entries
                            val selectedIndex = modes.indexOf(state.viewMode).coerceAtLeast(0)
                            val trackBrush = if (isDark) {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.11f),
                                        Color.White.copy(alpha = 0.05f),
                                    ),
                                )
                            } else {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                                        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.62f),
                                    ),
                                )
                            }
                            val trackBorder = if (isDark) {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.24f),
                                        Color.White.copy(alpha = 0.06f),
                                    ),
                                )
                            } else {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.85f),
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    ),
                                )
                            }
                            val activePillBrush = if (isDark) {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.24f),
                                        Color.White.copy(alpha = 0.12f),
                                    ),
                                )
                            } else {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.96f),
                                        Color.White.copy(alpha = 0.76f),
                                    ),
                                )
                            }
                            val activePillBorder = if (isDark) {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.40f),
                                        Color.White.copy(alpha = 0.10f),
                                    ),
                                )
                            } else {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White,
                                        Color.Black.copy(alpha = 0.08f),
                                    ),
                                )
                            }

                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                                    .height(42.dp)
                                    .clip(CircleShape)
                                    .background(trackBrush)
                                    .border(width = 0.85.dp, brush = trackBorder, shape = CircleShape)
                                    .padding(4.dp),
                            ) {
                                val segmentWidth = maxWidth / modes.size
                                val pillOffset by animateDpAsState(
                                    targetValue = segmentWidth * selectedIndex,
                                    animationSpec = spring(
                                        dampingRatio = 0.82f,
                                        stiffness = 420f,
                                    ),
                                    label = "glassPillOffsetBottom",
                                )

                                Box(
                                    modifier = Modifier
                                        .offset(x = pillOffset)
                                        .width(segmentWidth)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(activePillBrush)
                                        .border(width = 0.85.dp, brush = activePillBorder, shape = CircleShape),
                                )

                                Row(modifier = Modifier.fillMaxSize()) {
                                    modes.forEach { mode ->
                                        val isSelected = state.viewMode == mode
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .clip(CircleShape)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                ) { viewModel.setViewMode(mode) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = when (mode) {
                                                    CalendarViewMode.MONTH -> "Month"
                                                    CalendarViewMode.WEEK -> "Week"
                                                    CalendarViewMode.DAY -> "Day"
                                                },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                                },
                                            )
                                        }
                                    }
                                }
                            }

                            // Bottom Month / Week / Day Navigation Bar
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(
                                            onClick = { viewModel.previousPeriod() },
                                            modifier = Modifier.size(38.dp),
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                                contentDescription = "Previous",
                                            )
                                        }
                                        AnimatedContent(
                                            targetState = periodTitleText,
                                            transitionSpec = {
                                                fadeIn(tween(160)).togetherWith(fadeOut(tween(120)))
                                            },
                                            label = "periodTitleTransition",
                                        ) { title ->
                                            Text(
                                                text = title,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontSize = 16.sp,
                                                    letterSpacing = (-0.25).sp,
                                                ),
                                                fontWeight = FontWeight.Normal,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                                maxLines = 1,
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.nextPeriod() },
                                            modifier = Modifier.size(38.dp),
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                contentDescription = "Next",
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Tap-to-paint bottom bar (shown in Month Paint Mode)
                    if (state.viewMode == CalendarViewMode.MONTH) {
                        ShiftPaintBar(
                            visible = state.isPaintMode,
                            presets = state.presets,
                            secondaryTags = state.secondaryTags,
                            activeBrush = state.activeBrush,
                            undoCount = state.undoStack.size,
                            onSelectBrush = { viewModel.selectBrush(it) },
                            onNewPresetClick = { showNewPresetDialog = true },
                            onNewTagClick = { showNewTagDialog = true },
                            onUndoClick = { viewModel.undoLastPaint() },
                            onDoneClick = { viewModel.togglePaintMode() },
                        )
                    }
                }
            }
        }

        // Expandable Day Detail Bottom Sheet (used in Week/Day views; Month uses inline Lower-Third DayAgendaPanel)
        if (state.isDaySheetOpen && !showSettings && state.viewMode != CalendarViewMode.MONTH) {
            DayDetailSheet(
                schedule = state.selectedDaySchedule,
                presets = state.presets,
                secondaryTags = state.secondaryTags,
                onDismiss = { viewModel.closeDaySheet() },
                onAssignPreset = { preset -> viewModel.assignPresetToDate(state.selectedDate, preset) },
                onOpenCustomShift = { showCustomShiftDialog = true },
                onClearShift = { viewModel.clearShift(state.selectedDate) },
                onAssignTag = { name, code, color ->
                    viewModel.assignSecondaryTag(state.selectedDate, name, code, color)
                },
                onClearTag = { viewModel.clearSecondaryTag(state.selectedDate) },
                onNewPresetClick = { showNewPresetDialog = true },
                onNewTagClick = { showNewTagDialog = true },
                onAddEventClick = { showNewEventDialog = true },
                onEditEventClick = { ev -> editingEvent = ev },
                onDeleteEventClick = { ev -> viewModel.deleteEvent(ev) },
            )
        }

        // Dialogs
        if (showNewPresetDialog || editingPreset != null) {
            ShiftPresetEditorDialog(
                initialPreset = editingPreset,
                onDismiss = {
                    showNewPresetDialog = false
                    editingPreset = null
                },
                onSave = { preset ->
                    viewModel.savePreset(preset)
                    showNewPresetDialog = false
                    editingPreset = null
                },
            )
        }

        if (showCustomShiftDialog) {
            CustomShiftDialog(
                date = state.selectedDate,
                onDismiss = { showCustomShiftDialog = false },
                onSave = { name, code, color, startMin, endMin, allDay, overnight, notes, _, remEnabled, remMins ->
                    viewModel.assignCustomShiftToDate(
                        date = state.selectedDate,
                        name = name,
                        shortCode = code,
                        colorArgb = color,
                        startMinute = startMin,
                        endMinute = endMin,
                        isAllDay = allDay,
                        isOvernight = overnight,
                        notes = notes,
                        reminderEnabled = remEnabled,
                        reminderMinutesBefore = remMins,
                    )
                    showCustomShiftDialog = false
                },
            )
        }

        if (showNewTagDialog) {
            SecondaryTagDialog(
                onDismiss = { showNewTagDialog = false },
                onSave = { tag ->
                    viewModel.saveSecondaryTag(tag)
                    showNewTagDialog = false
                },
            )
        }

        if (showNewEventDialog || editingEvent != null) {
            EventEditorDialog(
                date = state.selectedDate,
                existingEvent = editingEvent,
                defaultRecurrence = defaultNewEventRecurrence,
                onDismiss = {
                    showNewEventDialog = false
                    editingEvent = null
                    defaultNewEventRecurrence = EventRecurrence.NONE
                },
                onDelete = { _ ->
                    editingEvent?.let { viewModel.deleteEvent(it) }
                    showNewEventDialog = false
                    editingEvent = null
                    defaultNewEventRecurrence = EventRecurrence.NONE
                },
                onSave = { _, title, desc, loc, startMs, endMs, allDay, colorArgb, remMins, recurrence, untilMs ->
                    viewModel.saveEvent(
                        existingEvent = editingEvent,
                        title = title,
                        description = desc,
                        location = loc,
                        startMillis = startMs,
                        endMillis = endMs,
                        isAllDay = allDay,
                        colorArgb = colorArgb,
                        reminderMinutes = remMins,
                        recurrenceRule = recurrence,
                        recurrenceUntilMillis = untilMs,
                    )
                    showNewEventDialog = false
                    editingEvent = null
                    defaultNewEventRecurrence = EventRecurrence.NONE
                },
            )
        }
    }
}

private fun Modifier.pagerCardTransition(
    pagerState: PagerState,
    page: Int,
): Modifier = graphicsLayer {
    val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
        .absoluteValue
        .coerceIn(0f, 1f)
    val scale = lerp(0.965f, 1f, 1f - pageOffset)
    scaleX = scale
    scaleY = scale
    alpha = lerp(0.72f, 1f, 1f - pageOffset)
}
