import ShiftCalCore
import SwiftUI

struct ContentView: View {
    @ObservedObject var store: CalendarStore
    @Environment(\.colorScheme) private var colorScheme

    @State private var showDaySheet = false
    @State private var showSettings = false
    @State private var showNewPresetSheet = false
    @State private var editingPreset: ShiftPreset?
    @State private var showCustomShiftSheet = false
    @State private var showNewTagSheet = false
    @State private var showNewEventSheet = false
    @State private var defaultNewEventRule: String? = nil
    @State private var editingEvent: CalendarEventItem?
    @State private var monthPageOffset: Int? = 0
    @State private var weekPageOffset: Int? = 0
    @State private var dayPageOffset: Int? = 0
    @State private var baseMonthAnchor: YearMonthKey = .current
    @State private var baseDayAnchor: CalendarDay = .today
    @Namespace private var glassPillNamespace

    private var isDark: Bool { colorScheme == .dark }

    private func monthOffset(from base: YearMonthKey, to target: YearMonthKey) -> Int {
        (target.year - base.year) * 12 + (target.month - base.month)
    }

    private func daysBetween(_ start: CalendarDay, _ end: CalendarDay) -> Int {
        Calendar.current.dateComponents([.day], from: start.toDate(), to: end.toDate()).day ?? 0
    }

    private func weekStart(for day: CalendarDay) -> CalendarDay {
        ShiftTimeUtils.weekDays(anchor: day, weekStartDay: store.preferences.weekStartDay).first ?? day
    }

    private var todayDayLabel: String {
        let fmt = DateFormatter()
        fmt.dateFormat = "EEEE"
        return fmt.string(from: Date())
    }

    private var todayDateLabel: String {
        let fmt = DateFormatter()
        fmt.dateFormat = "d MMM yyyy"
        return fmt.string(from: Date())
    }

    private var periodTitle: String {
        let fmt = DateFormatter()
        switch store.viewMode {
        case .month:
            fmt.dateFormat = "MMMM yyyy"
            return fmt.string(from: CalendarDay(year: store.displayedMonth.year, month: store.displayedMonth.month, day: 1).toDate())
        case .week:
            let days = store.weekDays
            fmt.dateFormat = "MMM d"
            let first = days.first.map { fmt.string(from: $0.toDate()) } ?? ""
            let last = days.last.map { fmt.string(from: $0.toDate()) } ?? ""
            return "\(first) – \(last)"
        case .day:
            fmt.dateFormat = "EEE, MMM d, yyyy"
            return fmt.string(from: store.selectedDay.toDate())
        }
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            VStack(spacing: 0) {
                // Top Bar: Large Borderless Today Day & Date Header + Paint + Settings
                HStack(spacing: 8) {
                    Button { store.jumpToToday() } label: {
                        HStack(spacing: 5) {
                            Text(todayDayLabel)
                                .font(.custom("JetBrainsMono-SemiBold", size: 22))
                                .tracking(-0.35)
                                .foregroundStyle(ShiftPalette.brandPrimary(isDark: isDark))
                            Text("·")
                                .font(.custom("JetBrainsMono-Medium", size: 22))
                                .foregroundStyle(.secondary.opacity(0.6))
                            Text(todayDateLabel)
                                .font(.custom("JetBrainsMono-Regular", size: 22))
                                .tracking(-0.35)
                                .foregroundStyle(.primary)
                        }
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .padding(.vertical, 4)
                    }
                    .buttonStyle(.plain)

                    Spacer()

                    Button { store.togglePaintMode() } label: {
                        Image(systemName: "paintbrush.pointed.fill")
                            .font(.subheadline)
                            .foregroundStyle(store.isPaintMode ? (isDark ? Color(argb: 0xFF00344A) : .white) : .primary)
                            .frame(width: 34, height: 34)
                            .background(
                                Circle().fill(store.isPaintMode ? ShiftPalette.brandPrimary(isDark: isDark) : Color.secondary.opacity(0.14))
                            )
                    }

                    Button { showSettings = true } label: {
                        Image(systemName: "gearshape.fill")
                            .font(.body)
                    }
                    .frame(width: 34, height: 34)
                }
                .padding(.horizontal, 14)
                .padding(.top, 8)
                .padding(.bottom, 6)

                // Apple Liquid Glass Capsule View Mode Switcher (Month | Week | Day)
                HStack(spacing: 0) {
                    ForEach(CalendarViewMode.allCases, id: \.self) { mode in
                        let isSelected = store.viewMode == mode
                        Button {
                            withAnimation(.spring(response: 0.32, dampingFraction: 0.82)) {
                                store.setViewMode(mode)
                            }
                        } label: {
                            Text(mode.rawValue)
                                .font(.subheadline.weight(isSelected ? .semibold : .medium))
                                .foregroundStyle(isSelected ? .primary : .secondary)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 8)
                                .background {
                                    if isSelected {
                                        Capsule()
                                            .fill(
                                                LinearGradient(
                                                    colors: isDark
                                                        ? [Color.white.opacity(0.24), Color.white.opacity(0.12)]
                                                        : [Color.white.opacity(0.96), Color.white.opacity(0.76)],
                                                    startPoint: .top,
                                                    endPoint: .bottom
                                                )
                                            )
                                            .overlay(
                                                Capsule()
                                                    .strokeBorder(
                                                        LinearGradient(
                                                            colors: isDark
                                                                ? [Color.white.opacity(0.40), Color.white.opacity(0.10)]
                                                                : [Color.white, Color.black.opacity(0.08)],
                                                            startPoint: .top,
                                                            endPoint: .bottom
                                                        ),
                                                        lineWidth: 0.85
                                                    )
                                            )
                                            .matchedGeometryEffect(id: "glassModePill", in: glassPillNamespace)
                                    }
                                }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(4)
                .background(.ultraThinMaterial, in: Capsule())
                .overlay(
                    Capsule()
                        .strokeBorder(
                            LinearGradient(
                                colors: isDark
                                    ? [Color.white.opacity(0.24), Color.white.opacity(0.06)]
                                    : [Color.white.opacity(0.85), Color.secondary.opacity(0.25)],
                                startPoint: .top,
                                endPoint: .bottom
                            ),
                            lineWidth: 0.85
                        )
                )
                .padding(.horizontal, 14)
                .padding(.bottom, 6)

                // Blank-start setup banner (hidden while painting)
                if !store.isPaintMode && !store.preferences.onboardingDismissed && (store.presets.isEmpty || !store.nasConfig.isConfigured) {
                    BlankStartBanner(
                        hasPresets: !store.presets.isEmpty,
                        isNasConfigured: store.nasConfig.isConfigured,
                        isDark: isDark,
                        onCreateShift: { showNewPresetSheet = true },
                        onConnectNas: { showSettings = true },
                        onDismiss: { store.dismissOnboarding() }
                    )
                }

                // Main Content with smooth native finger-tracking paging
                switch store.viewMode {
                case .month:
                    let monthOffsets = Array(-60...60)
                    ScrollView(.vertical, showsIndicators: false) {
                        LazyVStack(spacing: 0) {
                            ForEach(monthOffsets, id: \.self) { offset in
                                let pageMonth = baseMonthAnchor.addingMonths(offset)
                                MonthGridView(
                                    displayedMonth: pageMonth,
                                    weekStartDay: store.preferences.weekStartDay,
                                    selectedDay: store.selectedDay,
                                    schedules: store.schedules,
                                    isPaintMode: store.isPaintMode,
                                    onDayTap: { day in
                                        store.selectedDay = day
                                        if store.isPaintMode {
                                            store.applyActiveBrush(to: day)
                                        } else {
                                            showDaySheet = true
                                        }
                                    }
                                )
                                .containerRelativeFrame([.horizontal, .vertical])
                                .id(offset)
                            }
                        }
                        .scrollTargetLayout()
                    }
                    .scrollTargetBehavior(.paging)
                    .scrollPosition(id: $monthPageOffset)
                    .onAppear {
                        monthPageOffset = monthOffset(from: baseMonthAnchor, to: store.displayedMonth)
                    }
                    .onChange(of: monthPageOffset) { _, newOffset in
                        guard let offset = newOffset else { return }
                        let newMonth = baseMonthAnchor.addingMonths(offset)
                        if newMonth != store.displayedMonth {
                            store.setDisplayedMonth(newMonth)
                        }
                    }
                    .onChange(of: store.displayedMonth) { _, newMonth in
                        let target = monthOffset(from: baseMonthAnchor, to: newMonth)
                        if monthPageOffset != target {
                            withAnimation(.snappy(duration: 0.32)) {
                                monthPageOffset = target
                            }
                        }
                    }

                case .week:
                    let weekOffsets = Array(-104...104)
                    let baseWeekStart = weekStart(for: baseDayAnchor)
                    ScrollView(.horizontal, showsIndicators: false) {
                        LazyHStack(spacing: 0) {
                            ForEach(weekOffsets, id: \.self) { offset in
                                let pageStart = baseWeekStart.addingDays(offset * 7)
                                let pageWeek = (0..<7).map { pageStart.addingDays($0) }
                                WeekTimelineView(
                                    weekDays: pageWeek,
                                    selectedDay: store.selectedDay,
                                    schedules: store.schedules,
                                    onDayHeaderTap: { day in
                                        store.selectedDay = day
                                        showDaySheet = true
                                    },
                                    onEventTap: { ev in editingEvent = ev }
                                )
                                .containerRelativeFrame([.horizontal, .vertical])
                                .id(offset)
                            }
                        }
                        .scrollTargetLayout()
                    }
                    .scrollTargetBehavior(.paging)
                    .scrollPosition(id: $weekPageOffset)
                    .onAppear {
                        let curStart = weekStart(for: store.selectedDay)
                        weekPageOffset = daysBetween(baseWeekStart, curStart) / 7
                    }
                    .onChange(of: weekPageOffset) { _, newOffset in
                        guard let offset = newOffset else { return }
                        let pageStart = baseWeekStart.addingDays(offset * 7)
                        let curStart = weekStart(for: store.selectedDay)
                        if pageStart != curStart {
                            let dayInWeek = max(0, min(6, daysBetween(curStart, store.selectedDay)))
                            store.setSelectedDayFromPager(pageStart.addingDays(dayInWeek))
                        }
                    }
                    .onChange(of: store.selectedDay) { _, newDay in
                        let target = daysBetween(baseWeekStart, weekStart(for: newDay)) / 7
                        if weekPageOffset != target {
                            withAnimation(.snappy(duration: 0.32)) {
                                weekPageOffset = target
                            }
                        }
                    }

                case .day:
                    let dayOffsets = Array(-365...365)
                    ScrollView(.horizontal, showsIndicators: false) {
                        LazyHStack(spacing: 0) {
                            ForEach(dayOffsets, id: \.self) { offset in
                                let pageDay = baseDayAnchor.addingDays(offset)
                                let pageSchedule = store.schedules[pageDay] ?? DaySchedule(day: pageDay)
                                DayTimelineView(
                                    day: pageDay,
                                    schedule: pageSchedule,
                                    onEditShift: {
                                        store.selectedDay = pageDay
                                        showDaySheet = true
                                    },
                                    onAddEvent: {
                                        store.selectedDay = pageDay
                                        showNewEventSheet = true
                                    },
                                    onEventTap: { ev in editingEvent = ev }
                                )
                                .containerRelativeFrame([.horizontal, .vertical])
                                .id(offset)
                            }
                        }
                        .scrollTargetLayout()
                    }
                    .scrollTargetBehavior(.paging)
                    .scrollPosition(id: $dayPageOffset)
                    .onAppear {
                        dayPageOffset = daysBetween(baseDayAnchor, store.selectedDay)
                    }
                    .onChange(of: dayPageOffset) { _, newOffset in
                        guard let offset = newOffset else { return }
                        let pageDay = baseDayAnchor.addingDays(offset)
                        if pageDay != store.selectedDay {
                            store.setSelectedDayFromPager(pageDay)
                        }
                    }
                    .onChange(of: store.selectedDay) { _, newDay in
                        let target = daysBetween(baseDayAnchor, newDay)
                        if dayPageOffset != target {
                            withAnimation(.snappy(duration: 0.32)) {
                                dayPageOffset = target
                            }
                        }
                    }
                }

                // Bottom Month / Week / Day Navigation Bar
                VStack(spacing: 0) {
                    Divider()
                    HStack {
                        Button { store.previousPeriod() } label: {
                            Image(systemName: "chevron.left")
                                .font(.body.weight(.semibold))
                                .frame(width: 38, height: 36)
                        }
                        Spacer()
                        Text(periodTitle)
                            .font(.custom("JetBrainsMono-Regular", size: 16))
                            .tracking(-0.25)
                            .foregroundStyle(.primary.opacity(0.9))
                            .lineLimit(1)
                        Spacer()
                        Button { store.nextPeriod() } label: {
                            Image(systemName: "chevron.right")
                                .font(.body.weight(.semibold))
                                .frame(width: 38, height: 36)
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 4)
                    .background(Color.secondary.opacity(isDark ? 0.12 : 0.06))
                }

                // Tap-to-paint bottom bar (Month Paint Mode)
                if store.viewMode == .month && store.isPaintMode {
                    ShiftPaintBar(
                        presets: store.presets,
                        secondaryTags: store.secondaryTags,
                        activeBrush: store.resolvedActiveBrush,
                        undoCount: store.undoStack.count,
                        onSelectBrush: { store.activeBrush = $0 },
                        onNewPreset: { showNewPresetSheet = true },
                        onNewTag: { showNewTagSheet = true },
                        onUndo: { store.undoLastPaint() },
                        onDone: { store.togglePaintMode() }
                    )
                    .transition(.move(edge: .bottom))
                }
            }
            .animation(.easeInOut(duration: 0.2), value: store.isPaintMode)

            // Toast notification banner
            if let toast = store.toastMessage {
                Text(toast)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 9)
                    .background(Capsule().fill(Color.black.opacity(0.84)))
                    .padding(.bottom, store.isPaintMode ? 112 : 20)
                    .transition(.opacity)
            }
        }
        // Day Detail Sheet
        .sheet(isPresented: $showDaySheet) {
            DayDetailSheet(
                schedule: store.selectedDaySchedule,
                presets: store.presets,
                secondaryTags: store.secondaryTags,
                onAssignPreset: { store.assignPreset($0, to: store.selectedDay) },
                onOpenCustomShift: {
                    showDaySheet = false
                    showCustomShiftSheet = true
                },
                onClearShift: {
                    store.clearShift(on: store.selectedDay)
                },
                onAssignTag: { name, code, hex in
                    store.assignSecondaryTag(name: name, shortCode: code, colorHex: hex, to: store.selectedDay)
                },
                onClearTag: { store.clearSecondaryTag(on: store.selectedDay) },
                onNewPreset: {
                    showDaySheet = false
                    showNewPresetSheet = true
                },
                onNewTag: {
                    showDaySheet = false
                    showNewTagSheet = true
                },
                onAddEvent: {
                    showDaySheet = false
                    showNewEventSheet = true
                },
                onEditEvent: { ev in
                    showDaySheet = false
                    editingEvent = ev
                },
                onDeleteEvent: { ev in
                    store.deleteLocalEvent(id: ev.id)
                }
            )
            .presentationDetents([.large, .medium])
            .presentationDragIndicator(.visible)
        }
        // Settings Sheet
        .sheet(isPresented: $showSettings) {
            SettingsView(
                store: store,
                onAddPreset: {
                    showSettings = false
                    showNewPresetSheet = true
                },
                onEditPreset: { preset in
                    showSettings = false
                    editingPreset = preset
                },
                onAddRecurringEvent: {
                    showSettings = false
                    defaultNewEventRule = "WEEKLY"
                    showNewEventSheet = true
                },
                onAddTag: {
                    showSettings = false
                    showNewTagSheet = true
                }
            )
        }
        // New Preset Sheet
        .sheet(isPresented: $showNewPresetSheet) {
            ShiftPresetEditorSheet { preset in
                store.savePreset(preset)
            }
        }
        // Edit Preset Sheet
        .sheet(item: $editingPreset) { preset in
            ShiftPresetEditorSheet(initialPreset: preset) { updated in
                store.savePreset(updated)
            }
        }
        // Custom Shift Sheet
        .sheet(isPresented: $showCustomShiftSheet) {
            CustomShiftSheet(day: store.selectedDay) { name, code, hex, sMin, eMin, allDay, overnight, notes, _, remOn, remMins in
                store.assignCustomShift(
                    to: store.selectedDay,
                    name: name,
                    shortCode: code,
                    colorHex: hex,
                    startMinute: sMin,
                    endMinute: eMin,
                    isAllDay: allDay,
                    isOvernight: overnight,
                    notes: notes,
                    reminderEnabled: remOn,
                    reminderMinutesBefore: remMins
                )
            }
        }
        // New Secondary Tag Sheet
        .sheet(isPresented: $showNewTagSheet) {
            SecondaryTagSheet { tag in
                store.saveSecondaryTag(tag)
            }
        }
        // New Local / NAS Event Sheet
        .sheet(isPresented: $showNewEventSheet, onDismiss: { defaultNewEventRule = nil }) {
            EventEditorSheet(
                day: store.selectedDay,
                existingEvent: nil,
                initialRecurrenceRule: defaultNewEventRule
            ) { id, title, notes, loc, start, end, allDay, colorHex, rem, rule, untilMs in
                store.saveLocalEvent(
                    existingId: id,
                    title: title,
                    notes: notes,
                    location: loc,
                    startDate: start,
                    endDate: end,
                    isAllDay: allDay,
                    colorHex: colorHex,
                    reminderMinutes: rem,
                    recurrenceRule: rule,
                    recurrenceUntilMillis: untilMs
                )
            }
        }
        // Edit Local / NAS Event Sheet
        .sheet(item: $editingEvent) { ev in
            EventEditorSheet(
                day: store.selectedDay,
                existingEvent: ev,
                initialRecurrenceRule: store.eventRecurrenceRule(for: ev.id),
                initialRecurrenceUntilMillis: store.eventRecurrenceUntilMillis(for: ev.id),
                onDelete: { id in store.deleteLocalEvent(id: id) }
            ) { id, title, notes, loc, start, end, allDay, colorHex, rem, rule, untilMs in
                store.saveLocalEvent(
                    existingId: id,
                    title: title,
                    notes: notes,
                    location: loc,
                    startDate: start,
                    endDate: end,
                    isAllDay: allDay,
                    colorHex: colorHex,
                    reminderMinutes: rem,
                    recurrenceRule: rule,
                    recurrenceUntilMillis: untilMs
                )
            }
        }
    }
}

private struct BlankStartBanner: View {
    let hasPresets: Bool
    let isNasConfigured: Bool
    let isDark: Bool
    let onCreateShift: () -> Void
    let onConnectNas: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("Welcome to CalendarS")
                    .font(.subheadline.weight(.bold))
                Spacer()
                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(.secondary)
                }
            }

            Text(hasPresets
                 ? "Connect your self-hosted CalendarS NAS server to sync shifts and events automatically over your local network."
                 : "Start clean — create your first shift preset (name, hours, pastel color), then tap the paintbrush to stamp dates. Everything saves locally and syncs privately to your NAS.")
                .font(.caption)
                .foregroundStyle(.secondary)

            HStack(spacing: 8) {
                if !hasPresets {
                    Button(action: onCreateShift) {
                        Label("Create Shift", systemImage: "plus")
                            .font(.caption.weight(.semibold))
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)
                }
                if !isNasConfigured {
                    Button(action: onConnectNas) {
                        Label("Connect NAS", systemImage: "externaldrive.connected.to.line.below")
                            .font(.caption.weight(.semibold))
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                }
            }
        }
        .padding(12)
        .background(
            RoundedRectangle(cornerRadius: 14)
                .fill(ShiftPalette.brandPrimary(isDark: isDark).opacity(isDark ? 0.22 : 0.14))
        )
        .padding(.horizontal, 10)
        .padding(.bottom, 6)
    }
}
