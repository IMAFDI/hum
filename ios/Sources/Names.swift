import Foundation
import Observation
import os

/// Names that don't come from a video's own title: typed by the listener, or worked out by comparing a playlist's titles.
/// `Track.name` asks here first, so a new name shows everywhere at once.
final class Names: Observable, @unchecked Sendable {
    struct Name: Codable, Equatable { var name: String, artist: String }
    private struct State { var byHand: [String: Name] = [:], fromLists: [String: Name] = [:] }

    static let shared = Names()
    private let registrar = ObservationRegistrar()
    private let state = OSAllocatedUnfairLock(initialState: State())

    var byHand: [String: Name] {
        get { registrar.access(self, keyPath: \.byHand); return state.withLock { $0.byHand } }
        set { registrar.withMutation(of: self, keyPath: \.byHand) { state.withLock { $0.byHand = newValue } } }
    }
    var fromLists: [String: Name] {
        get { registrar.access(self, keyPath: \.fromLists); return state.withLock { $0.fromLists } }
        set { registrar.withMutation(of: self, keyPath: \.fromLists) { state.withLock { $0.fromLists = newValue } } }
    }

    subscript(id: String) -> Name? { byHand[id] ?? fromLists[id] }

    /// What comparing these lists changes about their names.
    static func compare(_ lists: [[Track]]) -> [String: Name] {
        var found: [String: Name] = [:]
        for tracks in lists {
            let tracks = tracks.filter { !$0.needsMatch }
            let items = tracks.map { (title: $0.title, channel: $0.artist, duration: $0.duration) }
            for (track, (alone, compared)) in zip(tracks, zip(items.map { TitleCleaner.clean(title: $0.title, channel: $0.channel, duration: $0.duration) }, TitleCleaner.clean(list: items)))
            where alone != compared { found[track.id] = Name(name: compared.name, artist: compared.artist) }
        }
        return found
    }
}
