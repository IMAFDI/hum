import Foundation

struct PlayQueue {
    struct Entry: Identifiable { let id = UUID(); fileprivate(set) var track: Track }
    enum Repeat { case off, all, one }

    private(set) var entries: [Entry] = []
    private(set) var index = 0
    private(set) var isShuffled = false
    var repeatMode = Repeat.off
    private var originalOrder: [UUID] = []

    var current: Track? { entries.indices.contains(index) ? entries[index].track : nil }
    var upcoming: [Entry] { Array(entries.dropFirst(index + 1)) }

    /// What plays when the current track ends.
    var following: Track? {
        if repeatMode == .one { return current }
        return upcoming.first?.track ?? (repeatMode == .all ? entries.first?.track : nil)
    }

    mutating func start(_ tracks: [Track], at start: Int) {
        entries = tracks.map { Entry(track: $0) }
        index = start
        originalOrder = entries.map(\.id)
        if isShuffled { isShuffled = false; toggleShuffle() }
    }

    /// Returns false when there is nothing left to play. Repeat One only applies when a track ends by itself.
    mutating func advance(automatically: Bool) -> Bool {
        if automatically, repeatMode == .one { return current != nil }
        if index + 1 < entries.count { index += 1; return true }
        guard repeatMode != .off, !entries.isEmpty else { return false }
        index = 0
        return true
    }

    mutating func goBack() { index = max(0, index - 1) }

    mutating func jump(to id: UUID) {
        if let i = entries.firstIndex(where: { $0.id == id }) { index = i }
    }

    mutating func playNext(_ track: Track) { insert([track], at: index + 1) }
    mutating func append(_ tracks: [Track]) { insert(tracks, at: entries.count) }

    private mutating func insert(_ tracks: [Track], at position: Int) {
        let new = tracks.map { Entry(track: $0) }
        entries.insert(contentsOf: new, at: min(position, entries.count))
        originalOrder += new.map(\.id)
    }

    /// The video for a song that had none yet, or a better one.
    mutating func replace(_ id: Track.ID, with track: Track) {
        for i in entries.indices where entries[i].track.id == id { entries[i].track = track }
    }

    mutating func clearUpcoming() { entries.removeSubrange(min(index + 1, entries.count)...) }

    mutating func removeUpcoming(_ offsets: IndexSet) {
        for i in offsets.sorted(by: >) { entries.remove(at: index + 1 + i) }
    }

    mutating func moveUpcoming(_ offsets: IndexSet, to destination: Int) {
        var rest = upcoming
        let moved = offsets.map { rest[$0] }
        let target = destination - offsets.count(in: 0..<destination)
        for i in offsets.sorted(by: >) { rest.remove(at: i) }
        rest.insert(contentsOf: moved, at: target)
        entries.replaceSubrange((index + 1)..., with: rest)
    }

    /// On: current track first, the rest random. Off: original order, still on the current track.
    mutating func toggleShuffle() {
        isShuffled.toggle()
        guard entries.indices.contains(index) else { return }
        let now = entries[index]
        if isShuffled {
            entries.remove(at: index)
            entries = [now] + entries.shuffled()
            index = 0
        } else {
            let rank = Dictionary(uniqueKeysWithValues: originalOrder.enumerated().map { ($1, $0) })
            entries.sort { rank[$0.id, default: .max] < rank[$1.id, default: .max] }
            index = entries.firstIndex { $0.id == now.id } ?? 0
        }
    }
}
