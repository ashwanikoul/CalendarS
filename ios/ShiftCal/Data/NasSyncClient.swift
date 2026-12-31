import Foundation

public struct LocalNasEvent: Identifiable, Codable, Hashable, Sendable {
    public var id: String // syncId UUID
    public var title: String
    public var notes: String
    public var location: String
    public var startDate: Date
    public var endDate: Date
    public var isAllDay: Bool
    public var colorHex: UInt32
    public var reminderMinutes: Int?
    public var recurrenceRule: String?
    public var recurrenceUntilMillis: Int64?
    public var updatedAt: Int64
    public var deleted: Bool

    public init(
        id: String = UUID().uuidString,
        title: String,
        notes: String = "",
        location: String = "",
        startDate: Date,
        endDate: Date,
        isAllDay: Bool = false,
        colorHex: UInt32 = 0xFF3B82F6,
        reminderMinutes: Int? = nil,
        recurrenceRule: String? = nil,
        recurrenceUntilMillis: Int64? = nil,
        updatedAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        deleted: Bool = false
    ) {
        self.id = id
        self.title = title
        self.notes = notes
        self.location = location
        self.startDate = startDate
        self.endDate = endDate
        self.isAllDay = isAllDay
        self.colorHex = colorHex
        self.reminderMinutes = reminderMinutes
        self.recurrenceRule = recurrenceRule
        self.recurrenceUntilMillis = recurrenceUntilMillis
        self.updatedAt = updatedAt
        self.deleted = deleted
    }
}

public enum NasConnectionState: String, Sendable {
    case notConfigured
    case syncing
    case synced
    case offline
    case authError
}

public struct NasSyncStatus: Sendable {
    public var state: NasConnectionState = .notConfigured
    public var lastSyncAt: Int64 = 0
    public var pendingChanges: Int = 0
    public var message: String = "Offline only"
    public var activeRoute: String = ""
}

public struct NasConfig: Codable, Sendable {
    public var serverUrl: String = ""
    public var tailscaleUrl: String = ""
    public var lastRoute: String = ""
    public var syncToken: String = ""
    public var serverName: String = ""
    public var autoSync: Bool = true
    public var lastSyncAt: Int64 = 0

    public init(
        serverUrl: String = "",
        tailscaleUrl: String = "",
        lastRoute: String = "",
        syncToken: String = "",
        serverName: String = "",
        autoSync: Bool = true,
        lastSyncAt: Int64 = 0
    ) {
        self.serverUrl = serverUrl
        self.tailscaleUrl = tailscaleUrl
        self.lastRoute = lastRoute
        self.syncToken = syncToken
        self.serverName = serverName
        self.autoSync = autoSync
        self.lastSyncAt = lastSyncAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverUrl = try c.decodeIfPresent(String.self, forKey: .serverUrl) ?? ""
        tailscaleUrl = try c.decodeIfPresent(String.self, forKey: .tailscaleUrl) ?? ""
        lastRoute = try c.decodeIfPresent(String.self, forKey: .lastRoute) ?? ""
        syncToken = try c.decodeIfPresent(String.self, forKey: .syncToken) ?? ""
        serverName = try c.decodeIfPresent(String.self, forKey: .serverName) ?? ""
        autoSync = try c.decodeIfPresent(Bool.self, forKey: .autoSync) ?? true
        lastSyncAt = try c.decodeIfPresent(Int64.self, forKey: .lastSyncAt) ?? 0
    }

    public var isConfigured: Bool {
        let hasUrl = !serverUrl.trimmingCharacters(in: .whitespaces).isEmpty ||
            !tailscaleUrl.trimmingCharacters(in: .whitespaces).isEmpty
        return hasUrl && !syncToken.trimmingCharacters(in: .whitespaces).isEmpty
    }

    public var activeWebUiUrl: String {
        if lastRoute == "Tailscale" && !tailscaleUrl.trimmingCharacters(in: .whitespaces).isEmpty {
            return tailscaleUrl
        }
        if !serverUrl.trimmingCharacters(in: .whitespaces).isEmpty {
            return serverUrl
        }
        return tailscaleUrl
    }
}

struct NasPairRequest: Encodable {
    let passphrase: String
}

struct NasPairResponse: Decodable {
    let ok: Bool?
    let token: String?
    let serverName: String?
    let error: String?
}

struct NasPresetDto: Codable {
    let syncId: String
    let name: String
    let shortCode: String
    let colorArgb: Int64
    let startMinute: Int
    let endMinute: Int
    let isAllDay: Bool
    let isOvernight: Bool
    let reminderEnabled: Bool
    let reminderMinutesBefore: Int
    let sortOrder: Int
    let updatedAt: Int64
    let deleted: Bool
}

struct NasSecondaryTagDto: Codable {
    let syncId: String
    let name: String
    let shortCode: String
    let colorArgb: Int64
    let updatedAt: Int64
    let deleted: Bool
}

struct NasAssignmentDto: Codable {
    let dateEpochDay: Int64
    let presetSyncId: String?
    let customName: String?
    let customShortCode: String?
    let customColorArgb: Int64?
    let customStartMinute: Int?
    let customEndMinute: Int?
    let customIsAllDay: Bool
    let customIsOvernight: Bool
    let secondaryTagName: String?
    let secondaryTagCode: String?
    let secondaryTagColorArgb: Int64?
    let notes: String
    let reminderEnabled: Bool?
    let reminderMinutesBefore: Int?
    let updatedAt: Int64
    let deleted: Bool
}

struct NasEventDto: Codable {
    let syncId: String
    let title: String
    let description: String
    let location: String
    let startMillis: Int64
    let endMillis: Int64
    let isAllDay: Bool
    let colorArgb: Int64
    let reminderMinutes: Int?
    let recurrenceRule: String?
    let recurrenceUntilMillis: Int64?
    let updatedAt: Int64
    let deleted: Bool
}

struct NasSyncRequest: Encodable {
    let deviceId: String
    let lastSyncAt: Int64
    let presets: [NasPresetDto]
    let secondaryTags: [NasSecondaryTagDto]
    let assignments: [NasAssignmentDto]
    let events: [NasEventDto]
}

struct NasSyncResponse: Decodable {
    let serverTime: Int64?
    let serverName: String?
    let presets: [NasPresetDto]?
    let secondaryTags: [NasSecondaryTagDto]?
    let assignments: [NasAssignmentDto]?
    let events: [NasEventDto]?
    let error: String?
}

enum NasSyncError: LocalizedError {
    case invalidUrl
    case unauthorized(String)
    case offline(String)

    var errorDescription: String? {
        switch self {
        case .invalidUrl: return "Invalid NAS server URL"
        case let .unauthorized(msg): return msg
        case let .offline(msg): return msg
        }
    }
}

final class NasSyncClient {
    private let session: URLSession

    init() {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 5
        cfg.timeoutIntervalForResource = 10
        self.session = URLSession(configuration: cfg)
    }

    func normalizeUrl(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard !trimmed.isEmpty else { return "" }
        if trimmed.lowercased().hasPrefix("http://") || trimmed.lowercased().hasPrefix("https://") {
            return trimmed
        }
        return "http://\(trimmed)"
    }

    func pairWithFallback(
        lanUrl rawLan: String,
        tailscaleUrl rawTs: String,
        passphrase: String
    ) async throws -> (lanUrl: String, tailscaleUrl: String, route: String, token: String, serverName: String) {
        let lan = normalizeUrl(rawLan)
        let ts = normalizeUrl(rawTs)
        var candidates: [(String, String)] = []
        if !lan.isEmpty { candidates.append(("LAN", lan)) }
        if !ts.isEmpty && ts.lowercased() != lan.lowercased() { candidates.append(("Tailscale", ts)) }
        guard !candidates.isEmpty else { throw NasSyncError.invalidUrl }

        var lastError: Error = NasSyncError.offline("Could not reach NAS")
        for (route, base) in candidates {
            do {
                let res = try await pair(rawUrl: base, passphrase: passphrase)
                return (lan, ts, route, res.token, res.serverName)
            } catch let err as NasSyncError {
                if case .unauthorized = err { throw err }
                lastError = err
            } catch {
                lastError = error
            }
        }
        throw lastError
    }

    func syncWithFallback(
        lanUrl rawLan: String,
        tailscaleUrl rawTs: String,
        token: String,
        payload: NasSyncRequest
    ) async throws -> (route: String, response: NasSyncResponse) {
        let lan = normalizeUrl(rawLan)
        let ts = normalizeUrl(rawTs)
        var candidates: [(String, String)] = []
        if !lan.isEmpty { candidates.append(("LAN", lan)) }
        if !ts.isEmpty && ts.lowercased() != lan.lowercased() { candidates.append(("Tailscale", ts)) }
        guard !candidates.isEmpty else { throw NasSyncError.invalidUrl }

        var lastError: Error = NasSyncError.offline("NAS unreachable (offline mode)")
        for (route, base) in candidates {
            do {
                let resp = try await sync(rawUrl: base, token: token, payload: payload)
                return (route, resp)
            } catch let err as NasSyncError {
                if case .unauthorized = err { throw err }
                lastError = err
            } catch {
                lastError = error
            }
        }
        throw lastError
    }

    func pair(rawUrl: String, passphrase: String) async throws -> (url: String, token: String, serverName: String) {
        let base = normalizeUrl(rawUrl)
        guard let url = URL(string: "\(base)/api/auth/pair") else { throw NasSyncError.invalidUrl }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONEncoder().encode(NasPairRequest(passphrase: passphrase.trimmingCharacters(in: .whitespaces)))

        let (data, response): (Data, URLResponse)
        do {
            (data, response) = try await session.data(for: req)
        } catch {
            throw NasSyncError.offline("Could not reach NAS at \(base)")
        }
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        let decoded = try? JSONDecoder().decode(NasPairResponse.self, from: data)
        if code == 401 {
            throw NasSyncError.unauthorized(decoded?.error ?? "Incorrect passphrase")
        }
        guard (200...299).contains(code), let token = decoded?.token, !token.isEmpty else {
            throw NasSyncError.offline(decoded?.error ?? "NAS error (HTTP \(code))")
        }
        return (base, token, decoded?.serverName ?? "CalendarS NAS")
    }

    func sync(rawUrl: String, token: String, payload: NasSyncRequest) async throws -> NasSyncResponse {
        let base = normalizeUrl(rawUrl)
        guard let url = URL(string: "\(base)/api/sync") else { throw NasSyncError.invalidUrl }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.httpBody = try JSONEncoder().encode(payload)

        let (data, response): (Data, URLResponse)
        do {
            (data, response) = try await session.data(for: req)
        } catch {
            throw NasSyncError.offline("NAS unreachable (offline mode)")
        }
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        let decoded = try? JSONDecoder().decode(NasSyncResponse.self, from: data)
        if code == 401 {
            throw NasSyncError.unauthorized(decoded?.error ?? "Sync token rejected — re-pair in Settings")
        }
        guard (200...299).contains(code), let okBody = decoded else {
            throw NasSyncError.offline(decoded?.error ?? "NAS error (HTTP \(code))")
        }
        return okBody
    }
}
