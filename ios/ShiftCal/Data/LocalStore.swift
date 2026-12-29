import Foundation
import ShiftCalCore

public struct ShiftCalSnapshot: Codable, Sendable {
    public var presets: [ShiftPreset]
    public var assignments: [String: ShiftAssignment] // keyed by CalendarDay.key
    public var secondaryTags: [SecondaryTag]
    public var preferences: AppPreferences
    public var events: [LocalNasEvent]
    public var nasConfig: NasConfig
    public var presetUpdatedAt: [String: Int64]
    public var deletedPresetIds: [String: Int64]
    public var tagUpdatedAt: [String: Int64]
    public var deletedTagIds: [String: Int64]
    public var assignmentUpdatedAt: [String: Int64]
    public var deletedAssignmentDays: [String: Int64]

    public init(
        presets: [ShiftPreset] = [],
        assignments: [String: ShiftAssignment] = [:],
        secondaryTags: [SecondaryTag] = [],
        preferences: AppPreferences = AppPreferences(),
        events: [LocalNasEvent] = [],
        nasConfig: NasConfig = NasConfig(),
        presetUpdatedAt: [String: Int64] = [:],
        deletedPresetIds: [String: Int64] = [:],
        tagUpdatedAt: [String: Int64] = [:],
        deletedTagIds: [String: Int64] = [:],
        assignmentUpdatedAt: [String: Int64] = [:],
        deletedAssignmentDays: [String: Int64] = [:]
    ) {
        self.presets = presets
        self.assignments = assignments
        self.secondaryTags = secondaryTags
        self.preferences = preferences
        self.events = events
        self.nasConfig = nasConfig
        self.presetUpdatedAt = presetUpdatedAt
        self.deletedPresetIds = deletedPresetIds
        self.tagUpdatedAt = tagUpdatedAt
        self.deletedTagIds = deletedTagIds
        self.assignmentUpdatedAt = assignmentUpdatedAt
        self.deletedAssignmentDays = deletedAssignmentDays
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        presets = try c.decodeIfPresent([ShiftPreset].self, forKey: .presets) ?? []
        assignments = try c.decodeIfPresent([String: ShiftAssignment].self, forKey: .assignments) ?? [:]
        secondaryTags = try c.decodeIfPresent([SecondaryTag].self, forKey: .secondaryTags) ?? []
        preferences = try c.decodeIfPresent(AppPreferences.self, forKey: .preferences) ?? AppPreferences()
        events = try c.decodeIfPresent([LocalNasEvent].self, forKey: .events) ?? []
        nasConfig = try c.decodeIfPresent(NasConfig.self, forKey: .nasConfig) ?? NasConfig()
        presetUpdatedAt = try c.decodeIfPresent([String: Int64].self, forKey: .presetUpdatedAt) ?? [:]
        deletedPresetIds = try c.decodeIfPresent([String: Int64].self, forKey: .deletedPresetIds) ?? [:]
        tagUpdatedAt = try c.decodeIfPresent([String: Int64].self, forKey: .tagUpdatedAt) ?? [:]
        deletedTagIds = try c.decodeIfPresent([String: Int64].self, forKey: .deletedTagIds) ?? [:]
        assignmentUpdatedAt = try c.decodeIfPresent([String: Int64].self, forKey: .assignmentUpdatedAt) ?? [:]
        deletedAssignmentDays = try c.decodeIfPresent([String: Int64].self, forKey: .deletedAssignmentDays) ?? [:]
    }
}

public final class LocalStore {
    public static let appGroupId = "group.com.shiftcal.app"
    private static let fileName = "shiftcal_store.json"

    private let fileURL: URL
    private let encoder: JSONEncoder
    private let decoder: JSONDecoder

    public init() {
        let fm = FileManager.default
        let baseDir = fm.containerURL(forSecurityApplicationGroupIdentifier: Self.appGroupId)
            ?? fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        try? fm.createDirectory(at: baseDir, withIntermediateDirectories: true)
        self.fileURL = baseDir.appendingPathComponent(Self.fileName)

        let enc = JSONEncoder()
        enc.dateEncodingStrategy = .millisecondsSince1970
        self.encoder = enc

        let dec = JSONDecoder()
        dec.dateDecodingStrategy = .millisecondsSince1970
        self.decoder = dec
    }

    public func load() -> ShiftCalSnapshot {
        guard let data = try? Data(contentsOf: fileURL),
              let decoded = try? decoder.decode(ShiftCalSnapshot.self, from: data) else {
            return ShiftCalSnapshot()
        }
        return decoded
    }

    public func save(_ snapshot: ShiftCalSnapshot) {
        guard let data = try? encoder.encode(snapshot) else { return }
        try? data.write(to: fileURL, options: [.atomic])
    }
}
