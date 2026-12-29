import Foundation

/// Every request to YouTube passes here, a few at a time. When YouTube says no, Hum stops asking for a while.
actor Gate {
    static let shared = Gate()
    /// Set around work nobody is waiting for: photos, suggestions, getting songs ready.
    @TaskLocal static var isOptional = false

    enum Refusal: LocalizedError {
        case limited
        var errorDescription: String? { "YouTube is limiting requests from this network right now. Try again later." }
    }

    private let limit: Int
    private var active = 0
    private var waiting: [(isOptional: Bool, resume: CheckedContinuation<Void, Never>)] = []
    /// Kept between launches: starting the app again must not start the requests again.
    private(set) var pausedUntil: Date { didSet { store?.set(pausedUntil, forKey: "youtubePausedUntil") } }
    private var refusals = 0
    private let store: UserDefaults?
    private var nextOptional = Date.distantPast

    init(limit: Int = 3, store: UserDefaults? = .standard) {
        (self.limit, self.store) = (limit, store)
        pausedUntil = store?.object(forKey: "youtubePausedUntil") as? Date ?? .distantPast
    }

    /// Spreads background work out instead of sending it in one burst.
    func pace() async {
        let start = max(nextOptional, .now)
        nextOptional = start + 0.4
        try? await Task.sleep(for: .seconds(start.timeIntervalSinceNow))
    }

    var isPaused: Bool { pausedUntil > .now }

    func run<T: Sendable>(_ work: @Sendable () async throws -> T) async throws -> T {
        let isOptional = Self.isOptional
        if isOptional {
            if isPaused { throw Refusal.limited }
            await pace()
        }
        if active < limit { active += 1 } else {
            await withCheckedContinuation { continuation in
                // What the listener is waiting for goes first.
                let place = isOptional ? waiting.count : waiting.firstIndex { $0.isOptional } ?? waiting.count
                waiting.insert((isOptional, continuation), at: place)
            }
        }
        defer { if waiting.isEmpty { active -= 1 } else { waiting.removeFirst().resume.resume() } }
        try Task.checkCancellation()
        // The pause may have started while this was waiting its turn.
        if isOptional, isPaused { throw Refusal.limited }
        return try await work()
    }

    /// Reads the answer's status. 403 and 429 start a pause: 10 minutes, then 20, up to 2 hours.
    func check(_ status: Int?, for endpoint: String = "") throws {
        switch status {
        case 200: refusals = 0; pausedUntil = .distantPast
        case 403, 429:
            if !isPaused { refusals += 1; pausedUntil = .now + min(7200, 600 * pow(2, Double(refusals - 1))) }
            Diary.note("YouTube refused \(endpoint) with \(status ?? 0)")
            throw Refusal.limited
        default: throw URLError(.badServerResponse)
        }
    }
}

/// The last problems, kept only on this phone, to find out afterwards what went wrong.
enum Diary {
    static func note(_ text: String) {
        let lines = (UserDefaults.standard.stringArray(forKey: "diary") ?? []) + ["\(Date.now.ISO8601Format()) \(text)"]
        UserDefaults.standard.set(Array(lines.suffix(40)), forKey: "diary")
    }
}
