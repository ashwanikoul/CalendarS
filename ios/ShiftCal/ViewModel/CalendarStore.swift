import Foundation
import ShiftCalCore
import SwiftUI
import WidgetKit

@MainActor
final class CalendarStore: ObservableObject {
    @Published var displayedMonth: YearMonthKey = .current
    @Published var selectedDay: CalendarDay = .today
    @Published var viewMode: CalendarViewMode = .month

    @Published private(set) var presets: [ShiftPreset] = []
    @Published private(set) var secondaryTags: [SecondaryTag] = []
    @Published private(set) var preferences: AppPreferences = AppPreferences()
    @Published private(set) var schedules: [CalendarDay: DaySchedule] = [:]
    @Published private(set) var nasConfig: NasConfig = NasConfig()
    @Published private(set) var nasSyncStatus: NasSyncStatus = NasSyncStatus()

    @Published var isPaintMode: Bool = false
    @Published var activeBrush: PaintBrush?
    @Published private(set) var undoStack: [PaintUndoEntry] = []
    @Published var toastMessage: String?

    private let localStore: LocalStore
    private let nasClient = NasSyncClient()
    private var assignmentsByKey: [String: ShiftAssignment] = [:]
    private var eventsById: [String: LocalNasEvent] = [:]
    private var presetUpdatedAt: [String: Int64] = [:]
    private var deletedPresetIds: [String: Int64] = [:]
    private var tagUpdatedAt: [String: Int64] = [:]
    private var deletedTagIds: [String: Int64] = [:]
    private var assignmentUpdatedAt: [String: Int64] = [:]
    private var deletedAssignmentDays: [String: Int64] = [:]
    private var autoSyncTask: Task<Void, Never>?

    init(localStore: LocalStore = LocalStore()) {
        self.localStore = localStore
        let snapshot = localStore.load()
        self.presets = snapshot.presets.sorted { $0.sortOrder < $1.sortOrder }
        self.assignmentsByKey = snapshot.assignments
        self.secondaryTags = snapshot.secondaryTags
        self.preferences = snapshot.preferences
        self.nasConfig = snapshot.nasConfig
        self.eventsById = Dictionary(uniqueKeysWithValues: snapshot.events.map { ($0.id, $0) })
        self.presetUpdatedAt = snapshot.presetUpdatedAt
        self.deletedPresetIds = snapshot.deletedPresetIds
        self.tagUpdatedAt = snapshot.tagUpdatedAt
        self.deletedTagIds = snapshot.deletedTagIds
        self.assignmentUpdatedAt = snapshot.assignmentUpdatedAt
        self.deletedAssignmentDays = snapshot.deletedAssignmentDays

        rebuildSchedules()
        refreshSyncStatus()
        if nasConfig.isConfigured && nasConfig.autoSync {
            Task { await syncWithNas(silent: true) }
        }
    }

    private func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    var monthGridDays: [CalendarDay] {
        ShiftTimeUtils.monthGridDays(yearMonth: displayedMonth, weekStartDay: preferences.weekStartDay)
    }

    var weekDays: [CalendarDay] {
        ShiftTimeUtils.weekDays(anchor: selectedDay, weekStartDay: preferences.weekStartDay)
    }

    var selectedDaySchedule: DaySchedule {
        schedules[selectedDay] ?? DaySchedule(day: selectedDay)
    }

    var resolvedActiveBrush: PaintBrush? {
        if case let .preset(p) = activeBrush {
            if let latest = presets.first(where: { $0.id == p.id }) {
                return .preset(latest)
            }
            return presets.first.map { .preset($0) }
        }
        return activeBrush ?? presets.first.map { .preset($0) }
    }

    // MARK: - Navigation

    func setViewMode(_ mode: CalendarViewMode) {
        viewMode = mode
        if mode != .month { isPaintMode = false }
        if mode == .month { displayedMonth = YearMonthKey(day: selectedDay) }
        rebuildSchedules()
    }

    func previousPeriod() {
        switch viewMode {
        case .month:
            displayedMonth = displayedMonth.addingMonths(-1)
        case .week:
            selectedDay = selectedDay.addingDays(-7)
            displayedMonth = YearMonthKey(day: selectedDay)
        case .day:
            selectedDay = selectedDay.addingDays(-1)
            displayedMonth = YearMonthKey(day: selectedDay)
        }
        rebuildSchedules()
    }

    func nextPeriod() {
        switch viewMode {
        case .month:
            displayedMonth = displayedMonth.addingMonths(1)
        case .week:
            selectedDay = selectedDay.addingDays(7)
            displayedMonth = YearMonthKey(day: selectedDay)
        case .day:
            selectedDay = selectedDay.addingDays(1)
            displayedMonth = YearMonthKey(day: selectedDay)
        }
        rebuildSchedules()
    }

    func setDisplayedMonth(_ month: YearMonthKey) {
        guard displayedMonth != month else { return }
        displayedMonth = month
        rebuildSchedules()
    }

    func setSelectedDayFromPager(_ day: CalendarDay) {
        let month = YearMonthKey(day: day)
        guard selectedDay != day || displayedMonth != month else { return }
        selectedDay = day
        displayedMonth = month
        rebuildSchedules()
    }

    func jumpToToday() {
        selectedDay = .today
        displayedMonth = .current
        rebuildSchedules()
    }

    // MARK: - NAS Sync (LAN + Tailscale Failover)

    func updateNasUrls(lanUrl: String, tailscaleUrl: String) {
        nasConfig.serverUrl = nasClient.normalizeUrl(lanUrl)
        nasConfig.tailscaleUrl = nasClient.normalizeUrl(tailscaleUrl)
        persistOnly()
    }

    func pairWithNas(lanUrl: String, tailscaleUrl: String, passphrase: String) {
        nasSyncStatus.state = .syncing
        nasSyncStatus.message = "Connecting to NAS…"
        Task {
            do {
                let paired = try await nasClient.pairWithFallback(
                    lanUrl: lanUrl,
                    tailscaleUrl: tailscaleUrl,
                    passphrase: passphrase
                )
                nasConfig.serverUrl = paired.lanUrl
                nasConfig.tailscaleUrl = paired.tailscaleUrl
                nasConfig.lastRoute = paired.route
                nasConfig.syncToken = paired.token
                nasConfig.serverName = paired.serverName
                nasConfig.lastSyncAt = 0
                persistOnly()
                await syncWithNas(forceFull: true, silent: false)
            } catch let err as NasSyncError {
                if case .unauthorized = err {
                    nasSyncStatus.state = .authError
                } else {
                    nasSyncStatus.state = .offline
                }
                nasSyncStatus.message = err.localizedDescription
                showToast(err.localizedDescription)
            } catch {
                nasSyncStatus.state = .offline
                nasSyncStatus.message = error.localizedDescription
                showToast(error.localizedDescription)
            }
        }
    }

    func disconnectNas() {
        nasConfig.syncToken = ""
        nasConfig.serverName = ""
        nasConfig.lastSyncAt = 0
        nasConfig.lastRoute = ""
        persistOnly()
        nasSyncStatus = NasSyncStatus(state: .notConfigured, lastSyncAt: 0, pendingChanges: 0, message: "Offline only")
        showToast("Signed out of NAS")
    }

    func setNasAutoSync(_ enabled: Bool) {
        nasConfig.autoSync = enabled
        persistOnly()
        if enabled && nasConfig.isConfigured {
            Task { await syncWithNas(silent: true) }
        }
    }

    func syncWithNas(forceFull: Bool = false, silent: Bool = false) async {
        guard nasConfig.isConfigured else {
            nasSyncStatus = NasSyncStatus(state: .notConfigured, lastSyncAt: 0, pendingChanges: 0, message: "Offline only")
            return
        }
        let lastSync = forceFull ? 0 : nasConfig.lastSyncAt
        nasSyncStatus.state = .syncing
        nasSyncStatus.message = "Syncing with \(nasConfig.serverName.isEmpty ? "NAS" : nasConfig.serverName)…"

        var pushPresets: [NasPresetDto] = []
        for p in presets {
            let sid = p.id.uuidString
            let ts = presetUpdatedAt[sid] ?? nowMs()
            if forceFull || lastSync == 0 || ts > lastSync {
                pushPresets.append(NasPresetDto(
                    syncId: sid, name: p.name, shortCode: p.shortCode, colorArgb: Int64(p.colorHex),
                    startMinute: p.startMinute, endMinute: p.endMinute, isAllDay: p.isAllDay,
                    isOvernight: p.isOvernight, reminderEnabled: p.reminderEnabled,
                    reminderMinutesBefore: p.reminderMinutesBefore, sortOrder: p.sortOrder,
                    updatedAt: ts, deleted: false
                ))
            }
        }
        for (sid, ts) in deletedPresetIds where forceFull || lastSync == 0 || ts > lastSync {
            pushPresets.append(NasPresetDto(
                syncId: sid, name: "", shortCode: "", colorArgb: 0xFF3B82F6,
                startMinute: 540, endMinute: 1020, isAllDay: false, isOvernight: false,
                reminderEnabled: false, reminderMinutesBefore: 60, sortOrder: 0,
                updatedAt: ts, deleted: true
            ))
        }

        var pushTags: [NasSecondaryTagDto] = []
        for t in secondaryTags {
            let sid = t.id.uuidString
            let ts = tagUpdatedAt[sid] ?? nowMs()
            if forceFull || lastSync == 0 || ts > lastSync {
                pushTags.append(NasSecondaryTagDto(
                    syncId: sid, name: t.name, shortCode: t.shortCode,
                    colorArgb: Int64(t.colorHex), updatedAt: ts, deleted: false
                ))
            }
        }
        for (sid, ts) in deletedTagIds where forceFull || lastSync == 0 || ts > lastSync {
            pushTags.append(NasSecondaryTagDto(syncId: sid, name: "", shortCode: "", colorArgb: 0xFFEC4899, updatedAt: ts, deleted: true))
        }

        var pushAssignments: [NasAssignmentDto] = []
        for (key, a) in assignmentsByKey {
            let ts = assignmentUpdatedAt[key] ?? nowMs()
            if forceFull || lastSync == 0 || ts > lastSync {
                pushAssignments.append(NasAssignmentDto(
                    dateEpochDay: epochDay(for: a.day),
                    presetSyncId: a.presetId?.uuidString,
                    customName: a.customName,
                    customShortCode: a.customShortCode,
                    customColorArgb: a.customColorHex.map { Int64($0) },
                    customStartMinute: a.customStartMinute,
                    customEndMinute: a.customEndMinute,
                    customIsAllDay: a.customIsAllDay,
                    customIsOvernight: a.customIsOvernight,
                    secondaryTagName: a.secondaryTagName,
                    secondaryTagCode: a.secondaryTagCode,
                    secondaryTagColorArgb: a.secondaryTagColorHex.map { Int64($0) },
                    notes: a.notes,
                    reminderEnabled: a.reminderEnabled,
                    reminderMinutesBefore: a.reminderMinutesBefore,
                    updatedAt: ts,
                    deleted: false
                ))
            }
        }
        for (key, ts) in deletedAssignmentDays where forceFull || lastSync == 0 || ts > lastSync {
            if let day = parseDayKey(key) {
                pushAssignments.append(NasAssignmentDto(
                    dateEpochDay: epochDay(for: day),
                    presetSyncId: nil, customName: nil, customShortCode: nil,
                    customColorArgb: nil, customStartMinute: nil, customEndMinute: nil,
                    customIsAllDay: false, customIsOvernight: false,
                    secondaryTagName: nil, secondaryTagCode: nil, secondaryTagColorArgb: nil,
                    notes: "", reminderEnabled: nil, reminderMinutesBefore: nil,
                    updatedAt: ts, deleted: true
                ))
            }
        }

        let pushEvents: [NasEventDto] = eventsById.values
            .filter { forceFull || lastSync == 0 || $0.updatedAt > lastSync || (!$0.deleted && $0.recurrenceRule != nil) }
            .map {
                NasEventDto(
                    syncId: $0.id,
                    title: $0.title,
                    description: $0.notes,
                    location: $0.location,
                    startMillis: Int64($0.startDate.timeIntervalSince1970 * 1000),
                    endMillis: Int64($0.endDate.timeIntervalSince1970 * 1000),
                    isAllDay: $0.isAllDay,
                    colorArgb: Int64($0.colorHex),
                    reminderMinutes: $0.reminderMinutes,
                    recurrenceRule: $0.recurrenceRule,
                    recurrenceUntilMillis: $0.recurrenceUntilMillis,
                    updatedAt: $0.updatedAt,
                    deleted: $0.deleted
                )
            }

        do {
            let outcome = try await nasClient.syncWithFallback(
                lanUrl: nasConfig.serverUrl,
                tailscaleUrl: nasConfig.tailscaleUrl,
                token: nasConfig.syncToken,
                payload: NasSyncRequest(
                    deviceId: "ios",
                    lastSyncAt: lastSync,
                    presets: pushPresets,
                    secondaryTags: pushTags,
                    assignments: pushAssignments,
                    events: pushEvents
                )
            )
            let resp = outcome.response
            let route = outcome.route
            applyServerResponse(resp)
            nasConfig.lastSyncAt = max(resp.serverTime ?? nowMs(), nowMs())
            nasConfig.lastRoute = route
            if let name = resp.serverName, !name.isEmpty { nasConfig.serverName = name }
            persistOnly()
            rebuildSchedules()
            WidgetCenter.shared.reloadAllTimelines()
            scheduleRemindersAsync()
            nasSyncStatus = NasSyncStatus(
                state: .synced,
                lastSyncAt: nasConfig.lastSyncAt,
                pendingChanges: 0,
                message: "Synced with \(nasConfig.serverName) (\(route))",
                activeRoute: route
            )
            if !silent { showToast("Synced with \(nasConfig.serverName) (\(route))") }
        } catch let err as NasSyncError {
            if case .unauthorized = err {
                nasSyncStatus = NasSyncStatus(state: .authError, lastSyncAt: nasConfig.lastSyncAt, pendingChanges: countPendingChanges(), message: err.localizedDescription)
                if !silent { showToast(err.localizedDescription) }
            } else {
                nasSyncStatus = NasSyncStatus(state: .offline, lastSyncAt: nasConfig.lastSyncAt, pendingChanges: countPendingChanges(), message: "Offline · saved locally")
                if !silent { showToast("NAS unreachable — saved locally") }
            }
        } catch {
            nasSyncStatus = NasSyncStatus(state: .offline, lastSyncAt: nasConfig.lastSyncAt, pendingChanges: countPendingChanges(), message: "Offline · saved locally")
        }
    }

    private func applyServerResponse(_ resp: NasSyncResponse) {
        for dto in resp.presets ?? [] {
            let localTs = max(presetUpdatedAt[dto.syncId] ?? 0, deletedPresetIds[dto.syncId] ?? 0)
            guard dto.updatedAt > localTs else { continue }
            let uuid = UUID(uuidString: dto.syncId) ?? UUID()
            if dto.deleted {
                presets.removeAll { $0.id.uuidString == dto.syncId }
                deletedPresetIds[dto.syncId] = dto.updatedAt
            } else {
                let p = ShiftPreset(
                    id: uuid, name: dto.name, shortCode: dto.shortCode,
                    colorHex: UInt32(truncatingIfNeeded: dto.colorArgb),
                    startMinute: dto.startMinute, endMinute: dto.endMinute,
                    isAllDay: dto.isAllDay, isOvernight: dto.isOvernight,
                    reminderEnabled: dto.reminderEnabled, reminderMinutesBefore: dto.reminderMinutesBefore,
                    syncToCalendar: true, matchKeywords: [], sortOrder: dto.sortOrder
                )
                if let idx = presets.firstIndex(where: { $0.id.uuidString == dto.syncId }) {
                    presets[idx] = p
                } else {
                    presets.append(p)
                }
                presetUpdatedAt[dto.syncId] = dto.updatedAt
                deletedPresetIds.removeValue(forKey: dto.syncId)
            }
        }
        presets.sort { $0.sortOrder < $1.sortOrder }

        for dto in resp.secondaryTags ?? [] {
            let localTs = max(tagUpdatedAt[dto.syncId] ?? 0, deletedTagIds[dto.syncId] ?? 0)
            guard dto.updatedAt > localTs else { continue }
            let uuid = UUID(uuidString: dto.syncId) ?? UUID()
            if dto.deleted {
                secondaryTags.removeAll { $0.id.uuidString == dto.syncId }
                deletedTagIds[dto.syncId] = dto.updatedAt
            } else {
                let tag = SecondaryTag(id: uuid, name: dto.name, shortCode: dto.shortCode, colorHex: UInt32(truncatingIfNeeded: dto.colorArgb))
                if let idx = secondaryTags.firstIndex(where: { $0.id.uuidString == dto.syncId }) {
                    secondaryTags[idx] = tag
                } else {
                    secondaryTags.append(tag)
                }
                tagUpdatedAt[dto.syncId] = dto.updatedAt
                deletedTagIds.removeValue(forKey: dto.syncId)
            }
        }

        for dto in resp.assignments ?? [] {
            let day = dayFromEpochDay(dto.dateEpochDay)
            let localTs = max(assignmentUpdatedAt[day.key] ?? 0, deletedAssignmentDays[day.key] ?? 0)
            guard dto.updatedAt > localTs else { continue }
            if dto.deleted {
                assignmentsByKey.removeValue(forKey: day.key)
                deletedAssignmentDays[day.key] = dto.updatedAt
            } else {
                let presetUuid = dto.presetSyncId.flatMap { UUID(uuidString: $0) }
                assignmentsByKey[day.key] = ShiftAssignment(
                    day: day,
                    presetId: presetUuid,
                    customName: dto.customName,
                    customShortCode: dto.customShortCode,
                    customColorHex: dto.customColorArgb.map { UInt32(truncatingIfNeeded: $0) },
                    customStartMinute: dto.customStartMinute,
                    customEndMinute: dto.customEndMinute,
                    customIsAllDay: dto.customIsAllDay,
                    customIsOvernight: dto.customIsOvernight,
                    secondaryTagName: dto.secondaryTagName,
                    secondaryTagCode: dto.secondaryTagCode,
                    secondaryTagColorHex: dto.secondaryTagColorArgb.map { UInt32(truncatingIfNeeded: $0) },
                    notes: dto.notes,
                    eventKitIdentifier: nil,
                    reminderEnabled: dto.reminderEnabled,
                    reminderMinutesBefore: dto.reminderMinutesBefore
                )
                assignmentUpdatedAt[day.key] = dto.updatedAt
                deletedAssignmentDays.removeValue(forKey: day.key)
            }
        }

        for dto in resp.events ?? [] {
            let existing = eventsById[dto.syncId]
            if existing == nil || dto.updatedAt > (existing?.updatedAt ?? 0) {
                eventsById[dto.syncId] = LocalNasEvent(
                    id: dto.syncId,
                    title: dto.title,
                    notes: dto.description,
                    location: dto.location,
                    startDate: Date(timeIntervalSince1970: Double(dto.startMillis) / 1000.0),
                    endDate: Date(timeIntervalSince1970: Double(dto.endMillis) / 1000.0),
                    isAllDay: dto.isAllDay,
                    colorHex: UInt32(truncatingIfNeeded: dto.colorArgb),
                    reminderMinutes: dto.reminderMinutes,
                    recurrenceRule: dto.recurrenceRule,
                    recurrenceUntilMillis: dto.recurrenceUntilMillis,
                    updatedAt: dto.updatedAt,
                    deleted: dto.deleted
                )
            }
        }
    }

    // MARK: - Paint Mode & Shifts

    func togglePaintMode() {
        isPaintMode.toggle()
        if isPaintMode {
            viewMode = .month
            if activeBrush == nil, let first = presets.first {
                activeBrush = .preset(first)
            }
        } else {
            undoStack.removeAll()
        }
    }

    func applyActiveBrush(to day: CalendarDay) {
        guard let brush = resolvedActiveBrush else {
            showToast("Create a shift preset first to start painting")
            return
        }
        let undo: PaintUndoEntry
        switch brush {
        case let .preset(preset):
            undo = assignPreset(preset, to: day)
        case let .secondaryTag(name, code, color):
            undo = assignSecondaryTag(name: name, shortCode: code, colorHex: color, to: day)
        case .clearShift:
            undo = clearShift(on: day)
        case .clearTag:
            undo = clearSecondaryTag(on: day)
        }
        undoStack = Array((undoStack + [undo]).suffix(30))
    }

    func undoLastPaint() {
        guard let entry = undoStack.popLast() else { return }
        let ts = nowMs()
        if let prev = entry.previousAssignment {
            assignmentsByKey[entry.day.key] = prev
            assignmentUpdatedAt[entry.day.key] = ts
            deletedAssignmentDays.removeValue(forKey: entry.day.key)
        } else {
            assignmentsByKey.removeValue(forKey: entry.day.key)
            deletedAssignmentDays[entry.day.key] = ts
        }
        persistAndRefresh()
    }

    @discardableResult
    func assignPreset(_ preset: ShiftPreset, to day: CalendarDay) -> PaintUndoEntry {
        let previous = assignmentsByKey[day.key]
        assignmentsByKey[day.key] = ShiftAssignment(
            day: day,
            presetId: preset.id,
            secondaryTagName: previous?.secondaryTagName,
            secondaryTagCode: previous?.secondaryTagCode,
            secondaryTagColorHex: previous?.secondaryTagColorHex,
            notes: previous?.notes ?? "",
            eventKitIdentifier: nil,
            reminderEnabled: preset.reminderEnabled,
            reminderMinutesBefore: preset.reminderMinutesBefore
        )
        assignmentUpdatedAt[day.key] = nowMs()
        deletedAssignmentDays.removeValue(forKey: day.key)
        persistAndRefresh()
        return PaintUndoEntry(day: day, previousAssignment: previous)
    }

    func assignCustomShift(
        to day: CalendarDay,
        name: String,
        shortCode: String,
        colorHex: UInt32,
        startMinute: Int,
        endMinute: Int,
        isAllDay: Bool,
        isOvernight: Bool,
        notes: String,
        reminderEnabled: Bool,
        reminderMinutesBefore: Int
    ) {
        let previous = assignmentsByKey[day.key]
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        let code = shortCode.trimmingCharacters(in: .whitespaces).prefix(4).uppercased()
        let finalCode = code.isEmpty ? String(trimmed.prefix(3)).uppercased() : code

        assignmentsByKey[day.key] = ShiftAssignment(
            day: day,
            presetId: nil,
            customName: trimmed,
            customShortCode: finalCode,
            customColorHex: colorHex,
            customStartMinute: startMinute,
            customEndMinute: endMinute,
            customIsAllDay: isAllDay,
            customIsOvernight: isOvernight,
            secondaryTagName: previous?.secondaryTagName,
            secondaryTagCode: previous?.secondaryTagCode,
            secondaryTagColorHex: previous?.secondaryTagColorHex,
            notes: notes,
            eventKitIdentifier: nil,
            reminderEnabled: reminderEnabled,
            reminderMinutesBefore: reminderMinutesBefore
        )
        assignmentUpdatedAt[day.key] = nowMs()
        deletedAssignmentDays.removeValue(forKey: day.key)
        persistAndRefresh()
        showToast("Saved custom shift")
    }

    @discardableResult
    func assignSecondaryTag(name: String, shortCode: String, colorHex: UInt32, to day: CalendarDay) -> PaintUndoEntry {
        let previous = assignmentsByKey[day.key]
        var updated = previous ?? ShiftAssignment(day: day)
        updated.secondaryTagName = name.trimmingCharacters(in: .whitespaces)
        updated.secondaryTagCode = String(shortCode.trimmingCharacters(in: .whitespaces).prefix(3)).uppercased()
        updated.secondaryTagColorHex = colorHex
        assignmentsByKey[day.key] = updated
        assignmentUpdatedAt[day.key] = nowMs()
        deletedAssignmentDays.removeValue(forKey: day.key)
        persistAndRefresh()
        return PaintUndoEntry(day: day, previousAssignment: previous)
    }

    @discardableResult
    func clearSecondaryTag(on day: CalendarDay) -> PaintUndoEntry {
        guard var previous = assignmentsByKey[day.key] else {
            return PaintUndoEntry(day: day, previousAssignment: nil)
        }
        let snapshot = previous
        previous.secondaryTagName = nil
        previous.secondaryTagCode = nil
        previous.secondaryTagColorHex = nil
        if !previous.hasPrimaryShift && previous.notes.isEmpty {
            assignmentsByKey.removeValue(forKey: day.key)
            deletedAssignmentDays[day.key] = nowMs()
        } else {
            assignmentsByKey[day.key] = previous
            assignmentUpdatedAt[day.key] = nowMs()
        }
        persistAndRefresh()
        return PaintUndoEntry(day: day, previousAssignment: snapshot)
    }

    @discardableResult
    func clearShift(on day: CalendarDay) -> PaintUndoEntry {
        let previous = assignmentsByKey[day.key]
        if var existing = previous, existing.hasSecondaryTag {
            existing.presetId = nil
            existing.customName = nil
            existing.customShortCode = nil
            existing.customColorHex = nil
            existing.customStartMinute = nil
            existing.customEndMinute = nil
            existing.customIsAllDay = false
            existing.customIsOvernight = false
            existing.eventKitIdentifier = nil
            existing.reminderEnabled = nil
            existing.reminderMinutesBefore = nil
            assignmentsByKey[day.key] = existing
            assignmentUpdatedAt[day.key] = nowMs()
        } else {
            assignmentsByKey.removeValue(forKey: day.key)
            deletedAssignmentDays[day.key] = nowMs()
        }
        persistAndRefresh()
        return PaintUndoEntry(day: day, previousAssignment: previous)
    }

    // MARK: - Presets & Tags CRUD

    func savePreset(_ preset: ShiftPreset) {
        if let idx = presets.firstIndex(where: { $0.id == preset.id }) {
            presets[idx] = preset
        } else {
            var newPreset = preset
            newPreset.sortOrder = presets.count
            presets.append(newPreset)
        }
        let sid = preset.id.uuidString
        presetUpdatedAt[sid] = nowMs()
        deletedPresetIds.removeValue(forKey: sid)
        if isPaintMode { activeBrush = .preset(preset) }
        persistAndRefresh()
        showToast("Saved shift preset \"\(preset.name)\"")
    }

    func deletePreset(_ id: UUID) {
        let ts = nowMs()
        presets.removeAll { $0.id == id }
        deletedPresetIds[id.uuidString] = ts
        for (key, var assignment) in assignmentsByKey where assignment.presetId == id {
            assignment.presetId = nil
            assignmentsByKey[key] = assignment
            assignmentUpdatedAt[key] = ts
        }
        if case let .preset(p) = activeBrush, p.id == id { activeBrush = nil }
        persistAndRefresh()
    }

    func saveSecondaryTag(_ tag: SecondaryTag) {
        if let idx = secondaryTags.firstIndex(where: { $0.id == tag.id }) {
            secondaryTags[idx] = tag
        } else {
            secondaryTags.append(tag)
        }
        let sid = tag.id.uuidString
        tagUpdatedAt[sid] = nowMs()
        deletedTagIds.removeValue(forKey: sid)
        persistAndRefresh()
    }

    func deleteSecondaryTag(_ id: UUID) {
        secondaryTags.removeAll { $0.id == id }
        deletedTagIds[id.uuidString] = nowMs()
        persistAndRefresh()
    }

    // MARK: - Local / NAS Events CRUD

    var recurringEvents: [LocalNasEvent] {
        eventsById.values
            .filter { !$0.deleted && $0.recurrenceRule != nil }
            .sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
    }

    func eventRecurrenceRule(for id: String) -> String? {
        eventsById[id]?.recurrenceRule
    }

    func eventRecurrenceUntilMillis(for id: String) -> Int64? {
        eventsById[id]?.recurrenceUntilMillis
    }

    func saveLocalEvent(
        existingId: String?,
        title: String,
        notes: String,
        location: String,
        startDate: Date,
        endDate: Date,
        isAllDay: Bool,
        colorHex: UInt32,
        reminderMinutes: Int?,
        recurrenceRule: String? = nil,
        recurrenceUntilMillis: Int64? = nil
    ) {
        let sid = existingId ?? UUID().uuidString
        let existing = existingId.flatMap { eventsById[$0] }
        var finalStart = startDate
        var finalEnd = endDate
        if let ex = existing, ex.recurrenceRule != nil, recurrenceRule != nil {
            let origDay = CalendarDay(date: ex.startDate)
            if isAllDay {
                finalStart = origDay.toDate()
                finalEnd = origDay.addingDays(1).toDate()
            } else {
                let cal = Calendar.current
                let comps = cal.dateComponents([.hour, .minute], from: startDate)
                let duration = max(900, endDate.timeIntervalSince(startDate))
                if let anchored = cal.date(bySettingHour: comps.hour ?? 9, minute: comps.minute ?? 0, second: 0, of: origDay.toDate()) {
                    finalStart = anchored
                    finalEnd = anchored.addingTimeInterval(duration)
                }
            }
        }
        eventsById[sid] = LocalNasEvent(
            id: sid,
            title: title,
            notes: notes,
            location: location,
            startDate: finalStart,
            endDate: finalEnd,
            isAllDay: isAllDay,
            colorHex: colorHex,
            reminderMinutes: reminderMinutes,
            recurrenceRule: recurrenceRule,
            recurrenceUntilMillis: recurrenceRule == nil ? nil : recurrenceUntilMillis,
            updatedAt: nowMs(),
            deleted: false
        )
        persistAndRefresh()
        showToast(existingId == nil ? "Event saved" : "Event updated")
    }

    func deleteLocalEvent(id: String) {
        guard var ev = eventsById[id] else { return }
        ev.deleted = true
        ev.updatedAt = nowMs()
        eventsById[id] = ev
        persistAndRefresh()
        showToast("Event deleted")
    }

    // MARK: - Preferences

    func setWeekStartDay(_ day: WeekStartDay) {
        preferences.weekStartDay = day
        persistAndRefresh()
    }

    func setThemeMode(_ mode: ThemeMode) {
        preferences.themeMode = mode
        persistAndRefresh()
    }

    func dismissOnboarding() {
        preferences.onboardingDismissed = true
        persistAndRefresh()
    }

    // MARK: - Helpers

    private func persistOnly() {
        localStore.save(
            ShiftCalSnapshot(
                presets: presets,
                assignments: assignmentsByKey,
                secondaryTags: secondaryTags,
                preferences: preferences,
                events: Array(eventsById.values),
                nasConfig: nasConfig,
                presetUpdatedAt: presetUpdatedAt,
                deletedPresetIds: deletedPresetIds,
                tagUpdatedAt: tagUpdatedAt,
                deletedTagIds: deletedTagIds,
                assignmentUpdatedAt: assignmentUpdatedAt,
                deletedAssignmentDays: deletedAssignmentDays
            )
        )
    }

    private func persistAndRefresh() {
        persistOnly()
        rebuildSchedules()
        refreshSyncStatus()
        WidgetCenter.shared.reloadAllTimelines()
        scheduleRemindersAsync()
        scheduleDebouncedAutoSync()
    }

    private func scheduleDebouncedAutoSync() {
        guard nasConfig.isConfigured && nasConfig.autoSync else { return }
        autoSyncTask?.cancel()
        autoSyncTask = Task {
            try? await Task.sleep(nanoseconds: 1_200_000_000)
            guard !Task.isCancelled else { return }
            await syncWithNas(silent: true)
        }
    }

    private func countPendingChanges() -> Int {
        guard nasConfig.isConfigured else { return 0 }
        let since = nasConfig.lastSyncAt
        let p = presetUpdatedAt.values.filter { $0 > since }.count + deletedPresetIds.values.filter { $0 > since }.count
        let t = tagUpdatedAt.values.filter { $0 > since }.count + deletedTagIds.values.filter { $0 > since }.count
        let a = assignmentUpdatedAt.values.filter { $0 > since }.count + deletedAssignmentDays.values.filter { $0 > since }.count
        let e = eventsById.values.filter { $0.updatedAt > since }.count
        return p + t + a + e
    }

    private func refreshSyncStatus() {
        if !nasConfig.isConfigured {
            nasSyncStatus = NasSyncStatus(state: .notConfigured, lastSyncAt: 0, pendingChanges: 0, message: "Offline only")
        } else {
            nasSyncStatus.lastSyncAt = nasConfig.lastSyncAt
            nasSyncStatus.pendingChanges = countPendingChanges()
            if nasSyncStatus.state == .notConfigured {
                nasSyncStatus.state = .offline
            }
        }
    }

    private func bufferedDays() -> [CalendarDay] {
        switch viewMode {
        case .month:
            let startGrid = ShiftTimeUtils.monthGridDays(yearMonth: displayedMonth.addingMonths(-2), weekStartDay: preferences.weekStartDay)
            let endGrid = ShiftTimeUtils.monthGridDays(yearMonth: displayedMonth.addingMonths(2), weekStartDay: preferences.weekStartDay)
            guard let first = startGrid.first, let last = endGrid.last else { return monthGridDays }
            return dayRange(from: first, to: last)
        case .week:
            let week = weekDays
            guard let first = week.first, let last = week.last else { return week }
            return dayRange(from: first.addingDays(-14), to: last.addingDays(14))
        case .day:
            return dayRange(from: selectedDay.addingDays(-5), to: selectedDay.addingDays(5))
        }
    }

    private func dayRange(from start: CalendarDay, to end: CalendarDay) -> [CalendarDay] {
        var result: [CalendarDay] = []
        var cursor = start
        var safety = 0
        while cursor <= end && safety < 240 {
            result.append(cursor)
            cursor = cursor.addingDays(1)
            safety += 1
        }
        return result
    }

    private func expandedCalendarEvents(for days: [CalendarDay]) -> [CalendarEventItem] {
        let cal = Calendar.current
        let calName = nasConfig.serverName.isEmpty ? "CalendarS NAS" : nasConfig.serverName
        var output: [CalendarEventItem] = []

        for ev in eventsById.values where !ev.deleted {
            guard let rule = ev.recurrenceRule, ["DAILY", "WEEKLY", "MONTHLY", "YEARLY"].contains(rule) else {
                output.append(
                    CalendarEventItem(
                        id: ev.id, calendarId: "nas", calendarName: calName, sourceTitle: "Local / NAS",
                        title: ev.title, notes: ev.notes, location: ev.location,
                        startDate: ev.startDate, endDate: ev.endDate, isAllDay: ev.isAllDay,
                        colorHex: ev.colorHex, reminderMinutes: ev.reminderMinutes
                    )
                )
                continue
            }

            let startDay = CalendarDay(date: ev.startDate)
            let startEpoch = epochDay(for: startDay)
            let untilEpoch = ev.recurrenceUntilMillis.map { Int64(floor(Double($0) / 86_400_000.0)) }
            let timeComps = cal.dateComponents([.hour, .minute], from: ev.startDate)
            let duration = max(900, ev.endDate.timeIntervalSince(ev.startDate))

            for day in days {
                let ed = epochDay(for: day)
                if ed < startEpoch { continue }
                if let u = untilEpoch, ed > u { continue }

                let matches: Bool
                switch rule {
                case "DAILY":
                    matches = true
                case "WEEKLY":
                    matches = (ed - startEpoch) % 7 == 0
                case "MONTHLY":
                    let maxDay = YearMonthKey(day: day).daysInMonth()
                    matches = day.day == min(startDay.day, maxDay)
                case "YEARLY":
                    let maxDay = YearMonthKey(day: day).daysInMonth()
                    matches = day.month == startDay.month && day.day == min(startDay.day, maxDay)
                default:
                    matches = false
                }
                guard matches else { continue }

                let occStart: Date
                let occEnd: Date
                if ev.isAllDay {
                    occStart = day.toDate()
                    occEnd = day.addingDays(1).toDate()
                } else {
                    occStart = cal.date(bySettingHour: timeComps.hour ?? 9, minute: timeComps.minute ?? 0, second: 0, of: day.toDate()) ?? day.toDate()
                    occEnd = occStart.addingTimeInterval(duration)
                }

                output.append(
                    CalendarEventItem(
                        id: ev.id, calendarId: "nas", calendarName: "\(calName) · ↻ \(rule.capitalized)", sourceTitle: "Local / NAS",
                        title: "↻ \(ev.title)", notes: ev.notes, location: ev.location,
                        startDate: occStart, endDate: occEnd, isAllDay: ev.isAllDay,
                        colorHex: ev.colorHex, reminderMinutes: ev.reminderMinutes
                    )
                )
            }
        }
        return output
    }

    private func rebuildSchedules() {
        let days = bufferedDays()
        schedules = ShiftScheduleMerger.buildSchedules(
            days: days,
            presets: presets,
            assignments: Array(assignmentsByKey.values),
            calendarEvents: expandedCalendarEvents(for: days),
            autoMatchEnabled: false
        )
    }

    private func scheduleRemindersAsync() {
        let today = CalendarDay.today
        let upcomingDays = (0..<14).map { today.addingDays($0) }
        let upcomingSchedules = ShiftScheduleMerger.buildSchedules(
            days: upcomingDays,
            presets: presets,
            assignments: Array(assignmentsByKey.values),
            calendarEvents: expandedCalendarEvents(for: upcomingDays),
            autoMatchEnabled: false
        )
        Task {
            await ReminderScheduler.rescheduleUpcoming(schedules: upcomingSchedules)
        }
    }

    private func epochDay(for day: CalendarDay) -> Int64 {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0)!
        var comps = DateComponents()
        comps.year = day.year
        comps.month = day.month
        comps.day = day.day
        let d = cal.date(from: comps) ?? Date()
        return Int64(floor(d.timeIntervalSince1970 / 86400.0))
    }

    private func dayFromEpochDay(_ epochDay: Int64) -> CalendarDay {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0)!
        let d = Date(timeIntervalSince1970: Double(epochDay) * 86400.0)
        return CalendarDay(date: d, calendar: cal)
    }

    private func parseDayKey(_ key: String) -> CalendarDay? {
        let parts = key.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        return CalendarDay(year: parts[0], month: parts[1], day: parts[2])
    }

    private func showToast(_ msg: String) {
        toastMessage = msg
        Task {
            try? await Task.sleep(nanoseconds: 2_400_000_000)
            if toastMessage == msg { toastMessage = nil }
        }
    }
}
