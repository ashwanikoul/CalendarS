import ShiftCalCore
import SwiftUI

struct SettingsView: View {
    @ObservedObject var store: CalendarStore
    let onAddPreset: () -> Void
    let onEditPreset: (ShiftPreset) -> Void
    let onAddRecurringEvent: () -> Void
    let onAddTag: () -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var lanUrlInput: String = ""
    @State private var tailscaleUrlInput: String = ""
    @State private var passphraseInput: String = ""

    var body: some View {
        NavigationStack {
            Form {
                // 1. Self-Hosted NAS Sync
                Section {
                    HStack(spacing: 10) {
                        Image(systemName: statusIcon)
                            .foregroundStyle(statusColor)
                            .font(.title3)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(statusTitle)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(statusColor)
                            Text(statusSubtitle)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .padding(.vertical, 2)

                    TextField("LAN Server URL (e.g. http://192.168.4.22:8787)", text: $lanUrlInput)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    TextField("Tailscale Server URL (e.g. http://ugreenology:8787)", text: $tailscaleUrlInput)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()

                    if store.nasConfig.isConfigured && store.nasSyncStatus.state != .authError {
                        Toggle(
                            "Automatic Background Sync",
                            isOn: Binding(
                                get: { store.nasConfig.autoSync },
                                set: { store.setNasAutoSync($0) }
                            )
                        )

                        HStack(spacing: 10) {
                            Button {
                                store.updateNasUrls(lanUrl: lanUrlInput, tailscaleUrl: tailscaleUrlInput)
                                Task { await store.syncWithNas(forceFull: true, silent: false) }
                            } label: {
                                Label("Sync Now", systemImage: "arrow.triangle.2.circlepath")
                            }
                            .buttonStyle(.borderedProminent)
                            .disabled(store.nasSyncStatus.state == .syncing)

                            Button(role: .destructive) {
                                store.disconnectNas()
                            } label: {
                                Text("Sign Out")
                            }
                            .buttonStyle(.bordered)
                        }

                        let rawWeb = store.nasConfig.activeWebUiUrl.isEmpty
                            ? (lanUrlInput.isEmpty ? tailscaleUrlInput : lanUrlInput)
                            : store.nasConfig.activeWebUiUrl
                        if !rawWeb.trimmingCharacters(in: .whitespaces).isEmpty {
                            Button {
                                store.updateNasUrls(lanUrl: lanUrlInput, tailscaleUrl: tailscaleUrlInput)
                                let norm = rawWeb.lowercased().hasPrefix("http") ? rawWeb : "http://\(rawWeb)"
                                if let url = URL(string: norm) { openURL(url) }
                            } label: {
                                Label("Open CalendarS Web UI in Browser", systemImage: "safari")
                            }
                        }
                    } else {
                        SecureField("Passphrase", text: $passphraseInput)
                        Button {
                            store.pairWithNas(
                                lanUrl: lanUrlInput,
                                tailscaleUrl: tailscaleUrlInput,
                                passphrase: passphraseInput
                            )
                            passphraseInput = ""
                        } label: {
                            Label("Connect & Sync", systemImage: "externaldrive.connected.to.line.below")
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(
                            (lanUrlInput.trimmingCharacters(in: .whitespaces).isEmpty &&
                             tailscaleUrlInput.trimmingCharacters(in: .whitespaces).isEmpty) ||
                            passphraseInput.trimmingCharacters(in: .whitespaces).isEmpty ||
                            store.nasSyncStatus.state == .syncing
                        )
                    }
                } header: {
                    Text("Self-Hosted CalendarS NAS Sync")
                } footer: {
                    Text("Tries LAN first for instant local sync and automatically falls back to Tailscale when away from home.")
                }

                // 2. Shift Presets
                Section {
                    if store.presets.isEmpty {
                        Text("No shift presets yet. Tap Add Shift Preset to create your own (e.g. Early, Late, Night, Day Off).")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(store.presets) { preset in
                            HStack(spacing: 12) {
                                Text(preset.shortCode)
                                    .font(.caption.weight(.bold))
                                    .foregroundStyle(ShiftPalette.readableOnColor(hex: preset.colorHex))
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 4)
                                    .background(RoundedRectangle(cornerRadius: 7).fill(Color(argb: preset.colorHex)))

                                VStack(alignment: .leading, spacing: 2) {
                                    Text(preset.name).font(.subheadline.weight(.semibold))
                                    Text(presetSubtitle(preset))
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                Button {
                                    onEditPreset(preset)
                                } label: {
                                    Image(systemName: "pencil").foregroundStyle(.secondary)
                                }
                                .buttonStyle(.plain)
                            }
                            .swipeActions(edge: .trailing) {
                                Button(role: .destructive) {
                                    store.deletePreset(preset.id)
                                } label: {
                                    Label("Delete", systemImage: "trash")
                                }
                            }
                        }
                    }
                    Button(action: onAddPreset) {
                        Label("Add Shift Preset", systemImage: "plus.circle.fill")
                    }
                } header: {
                    Text("Shift Presets")
                }

                // 2b. Recurring Events
                Section {
                    if store.recurringEvents.isEmpty {
                        Text("No recurring events yet. Add Daily, Weekly, Monthly, or Yearly events to auto-fill all matching dates.")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(store.recurringEvents) { ev in
                            HStack(spacing: 10) {
                                Circle()
                                    .fill(Color(argb: ev.colorHex))
                                    .frame(width: 12, height: 12)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(ev.title).font(.subheadline.weight(.semibold))
                                    Text("↻ \((ev.recurrenceRule ?? "").capitalized)")
                                        .font(.caption)
                                        .foregroundStyle(Color.accentColor)
                                }
                                Spacer()
                                Button(role: .destructive) {
                                    store.deleteLocalEvent(id: ev.id)
                                } label: {
                                    Image(systemName: "trash").foregroundStyle(.secondary)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    Button(action: onAddRecurringEvent) {
                        Label("Add Recurring Event", systemImage: "repeat.circle.fill")
                    }
                } header: {
                    Text("Recurring Events")
                }

                // 3. Secondary Tags
                Section {
                    if store.secondaryTags.isEmpty {
                        Text("Optional extra labels you can layer on top of any shift (e.g. On-Call, Overtime).")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(store.secondaryTags) { tag in
                            HStack(spacing: 10) {
                                RoundedRectangle(cornerRadius: 3)
                                    .fill(Color(argb: tag.colorHex))
                                    .frame(width: 14, height: 14)
                                Text("\(tag.shortCode) · \(tag.name)")
                                Spacer()
                                Button(role: .destructive) {
                                    store.deleteSecondaryTag(tag.id)
                                } label: {
                                    Image(systemName: "trash").foregroundStyle(.secondary)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    Button(action: onAddTag) {
                        Label("Add Secondary Tag", systemImage: "tag.fill")
                    }
                } header: {
                    Text("Secondary Tags")
                }

                // 4. Display Preferences
                Section("Display") {
                    Picker(
                        "Theme",
                        selection: Binding(
                            get: { store.preferences.themeMode },
                            set: { store.setThemeMode($0) }
                        )
                    ) {
                        ForEach(ThemeMode.allCases, id: \.self) { mode in
                            Text(mode.displayTitle).tag(mode)
                        }
                    }
                    .pickerStyle(.segmented)

                    Picker(
                        "Week Starts On",
                        selection: Binding(
                            get: { store.preferences.weekStartDay },
                            set: { store.setWeekStartDay($0) }
                        )
                    ) {
                        Text("Monday").tag(WeekStartDay.monday)
                        Text("Sunday").tag(WeekStartDay.sunday)
                    }
                    .pickerStyle(.segmented)
                }
            }
            .navigationTitle("NAS & Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .onAppear {
                lanUrlInput = store.nasConfig.serverUrl
                tailscaleUrlInput = store.nasConfig.tailscaleUrl
            }
        }
    }

    private var statusIcon: String {
        switch store.nasSyncStatus.state {
        case .synced: return "checkmark.icloud.fill"
        case .syncing: return "arrow.triangle.2.circlepath.circle.fill"
        case .offline: return "icloud.slash"
        case .authError: return "exclamationmark.triangle.fill"
        case .notConfigured: return "externaldrive"
        }
    }

    private var statusColor: Color {
        switch store.nasSyncStatus.state {
        case .synced, .syncing: return .accentColor
        case .authError: return .red
        case .offline, .notConfigured: return .secondary
        }
    }

    private var statusTitle: String {
        switch store.nasSyncStatus.state {
        case .synced:
            return store.nasConfig.serverName.isEmpty ? "Synced with NAS" : "Synced · \(store.nasConfig.serverName)"
        case .syncing:
            return "Syncing with NAS…"
        case .offline:
            return store.nasSyncStatus.pendingChanges > 0
                ? "Offline · \(store.nasSyncStatus.pendingChanges) pending"
                : "Offline · saved locally"
        case .authError:
            return store.nasSyncStatus.message
        case .notConfigured:
            return "Offline only (no NAS connected)"
        }
    }

    private var statusSubtitle: String {
        if store.nasConfig.isConfigured {
            if store.nasConfig.lastSyncAt > 0 {
                let d = Date(timeIntervalSince1970: Double(store.nasConfig.lastSyncAt) / 1000.0)
                let fmt = DateFormatter()
                fmt.dateFormat = "d MMM, HH:mm"
                return "Last synced \(fmt.string(from: d)) · \(store.nasConfig.serverUrl)"
            }
            return store.nasConfig.serverUrl
        }
        return "Pair with your CalendarS Docker container to sync."
    }

    private func presetSubtitle(_ preset: ShiftPreset) -> String {
        var parts = [preset.formattedTimeRange]
        if preset.reminderEnabled { parts.append("Alert \(preset.reminderMinutesBefore)m") }
        return parts.joined(separator: " · ")
    }
}
