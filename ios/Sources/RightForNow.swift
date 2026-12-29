import SwiftUI

/// The coloured card on Home. What it offers depends on the time of day.
struct RightForNow: View {
    struct Pick {
        let chip: String, name: String, note: String, query: String
        var songsOnly = true
        /// Nil leaves the listener's own sleep timer alone.
        var sleep: Player.SleepTimer?
        var source: TrackSource { .search(name: name, query: query, songsOnly: songsOnly) }
    }

    enum Moment: CaseIterable {
        case morning, day, evening, night

        init(hour: Int) {
            self = switch hour { case 5..<11: .morning; case 11..<17: .day; case 17..<21: .evening; default: .night }
        }

        var background: Color {
            switch self {
            case .morning: Color(red: 0.957, green: 0.694, blue: 0.302)
            case .day: Color(red: 0.6, green: 0.84, blue: 0.76)
            case .evening: Color(red: 1, green: 0.56, blue: 0.42)
            case .night: Color(red: 0.145, green: 0.2, blue: 0.478)
            }
        }
        var ink: Color { self == .night ? .white : Color(red: 0.13, green: 0.07, blue: 0.02) }

        /// `artist` is who the listener plays most, `language` one they chose.
        func picks(artist: String?, language: String? = nil) -> [Pick] {
            let spoken = language.map { $0 + " " } ?? ""
            let mine = artist.map { $0 + " " } ?? ""
            return switch self {
            case .morning: [
                Pick(chip: "Commute", name: "Commute songs", note: artist.map { "Upbeat, starting with \($0)" } ?? "Upbeat songs to get going", query: artist == nil ? spoken + "upbeat hit songs" : mine + "upbeat hit songs"),
                Pick(chip: "Wake up", name: "Easy wake-up", note: "Soft songs to start slowly", query: spoken + "soft morning acoustic songs"),
                Pick(chip: "Podcast", name: "Podcast for the ride", note: "Full episodes", query: spoken + "podcast full episode", songsOnly: false)]
            case .day: [
                Pick(chip: "Focus", name: "Deep focus", note: "Music without words", query: "deep focus instrumental music", songsOnly: false),
                Pick(chip: "Lofi", name: "Lofi for work", note: "Slow beats in the background", query: spoken + "lofi songs"),
                Pick(chip: "Lift", name: "Afternoon lift", note: "Bright songs for a break", query: spoken + "feel good songs")]
            case .evening: [
                Pick(chip: "Ride home", name: "Ride home", note: artist.map { "Sing-alongs, starting with \($0)" } ?? "Songs to sing along to", query: artist == nil ? spoken + "best songs" : mine + "best songs"),
                Pick(chip: "Unwind", name: "Unwind", note: "Easy songs after work", query: spoken + "chill evening songs"),
                Pick(chip: "Workout", name: "Evening workout", note: "Fast and loud", query: spoken + "workout songs")]
            case .night: [
                Pick(chip: "Wind down", name: "Wind down", note: "Soft songs, stops after 30 min", query: spoken + "soft slow night songs", sleep: .minutes(30)),
                Pick(chip: "Rain", name: "Rain and lofi", note: "Gentle sounds, plays all night", query: "rain lofi sleep music", songsOnly: false, sleep: .off),
                Pick(chip: "Story", name: "Bedtime story", note: "Stops when the story ends", query: spoken + "bedtime story for sleep", songsOnly: false, sleep: .endOfTrack)]
            }
        }
    }

    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    let moment: Moment
    let artist: String?
    var language: String?
    @State private var choice = 0
    @State private var isStarting = false
    @State private var failed = false

    var body: some View {
        let picks = moment.picks(artist: artist, language: language), pick = picks[choice]
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                NavigationLink(value: pick.source) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Right for now").font(.footnote.weight(.semibold)).opacity(0.8)
                        Text(pick.name).font(.title2.bold())
                        Text(failed ? "Couldn't load. Tap play to try again" : pick.note).font(.subheadline).opacity(0.8)
                    }
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
                }
                Button { start(pick) } label: {
                    Group { if isStarting { ProgressView().tint(.black) } else { Image(systemName: "play.fill").font(.title3) } }
                        .foregroundStyle(.black).frame(width: 52, height: 52).background(.white, in: .circle)
                }
                .disabled(isStarting)
                .accessibilityLabel("Play \(pick.name)")
            }
            HStack(spacing: 8) {
                ForEach(picks.indices, id: \.self) { i in
                    let isOn = i == choice
                    Button(picks[i].chip) { choice = i; failed = false }
                        .font(.subheadline.weight(.semibold)).lineLimit(1).fixedSize()
                        .padding(.horizontal, 15).frame(minHeight: 44)
                        .background(isOn ? moment.ink : moment.ink.opacity(0.14), in: .capsule)
                        .foregroundStyle(isOn ? moment.background : moment.ink)
                        .accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
        }
        .buttonStyle(.plain)
        .foregroundStyle(moment.ink)
        .padding(.leading, 18).padding(.trailing, 16).padding(.vertical, 16)
        .background { sky }
        .clipShape(.rect(cornerRadius: 26))
        .onChange(of: moment) { choice = 0; failed = false }
        .sensoryFeedback(.selection, trigger: choice)
        // Loaded ahead, so play starts at once.
        .task(id: pick.source) {
            if let tracks = try? await Gate.$isOptional.withValue(true, operation: { try await Catalog.shared.tracks(for: pick.source) }) { player.prepare(library.visible(tracks).prefix(1)) }
        }
    }

    /// A sun that rises, climbs and sets, then a moon.
    private var sky: some View {
        moment.background.overlay(alignment: moment == .night || moment == .evening ? .bottomTrailing : .topTrailing) {
            switch moment {
            case .morning: Circle().fill(.white.opacity(0.42)).frame(width: 190).offset(x: 46, y: -58)
            case .day: Circle().fill(.white.opacity(0.42)).frame(width: 130).offset(x: -22, y: -62)
            case .evening: Circle().fill(Color(red: 1, green: 0.8, blue: 0.52)).frame(width: 170).offset(x: 20, y: 92)
            case .night:
                Circle().fill(Color(red: 0.965, green: 0.94, blue: 0.867)).frame(width: 42)
                    .overlay { Circle().fill(moment.background).frame(width: 42).offset(x: -11, y: -9) }
                    .padding(.trailing, 22).padding(.bottom, 17)
            }
        }
        .accessibilityHidden(true).allowsHitTesting(false)
    }

    private func start(_ pick: Pick) {
        isStarting = true
        Task {
            defer { isStarting = false }
            guard let tracks = (try? await Catalog.shared.tracks(for: pick.source)).map(library.visible), !tracks.isEmpty else { failed = true; return }
            failed = false
            player.play(tracks, source: pick.name)
            if let sleep = pick.sleep { player.sleep = sleep }
        }
    }
}
