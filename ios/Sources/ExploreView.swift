import SwiftUI

struct ExploreView: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    @State private var query = ""
    @State private var submitted = ""
    @State private var suggestions: [String] = []
    @State private var session = SearchSession()
    /// The video of a pasted link.
    @State private var results: [Track] = []
    @State private var isSearching = false
    @State private var error: String?
    @State private var importStatus: String?
    @AppStorage("recentSearches") private var recentStorage = ""

    private var recents: [String] { recentStorage.split(separator: "\n").map(String.init) }
    private var link: YouTubeLink? { YouTubeLink(query) }

    var body: some View {
        Group {
            if query.isEmpty { Discover(recents: Array(recents.prefix(6))) { search($0) } } else { found }
        }
        .navigationTitle("Explore")
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search, or paste a YouTube link")
        .autocorrectionDisabled()
        .textInputAutocapitalization(.never)
        .onSubmit(of: .search) { submitted = query }
        .onChange(of: query) { importStatus = nil; if YouTubeLink(query) != nil { submitted = query } }
        .task(id: query) {
            guard !query.isEmpty, query != submitted, link == nil else { return }
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled, let found = try? await YouTubeAPI.suggestions(for: query), !Task.isCancelled else { return }
            suggestions = found
        }
        .task(id: submitted) { await load() }
    }

    @ViewBuilder private var found: some View {
        if query == submitted, link == nil, !session.groups.isEmpty {
            SearchResults(session: session)
        } else {
            List {
                if let playlist = link?.playlist {
                    Button { addPlaylist(playlist) } label: {
                        Label(importStatus ?? "Add this playlist to your library", systemImage: "plus.square.on.square")
                    }
                    .listRowBackground(Color.clear)
                }
                if query != submitted {
                    ForEach(suggestions, id: \.self) { term in
                        Button { search(term) } label: { Label(term, systemImage: "magnifyingglass").foregroundStyle(.primary) }.listRowBackground(Color.clear)
                    }
                } else {
                    ForEach(results) { track in TrackRow(track: track) { player.play([track], source: "Search") } }
                }
            }
            .listStyle(.plain)
            .overlay {
                if isSearching || session.isLoading {
                    ProgressView()
                } else if query == submitted, results.isEmpty, link?.playlist == nil {
                    if let error = error ?? session.error {
                        ContentUnavailableView {
                            Label("Search failed", systemImage: "wifi.exclamationmark")
                        } description: { Text(error) } actions: { Button("Try Again") { Task { await load() } } }
                    } else {
                        ContentUnavailableView.search(text: query)
                    }
                }
            }
        }
    }

    private func search(_ term: String) { query = term; submitted = term }

    private func load() async {
        let term = submitted
        guard !term.isEmpty, term != session.term || session.error != nil else { return }
        (results, error) = ([], nil)
        guard let link = YouTubeLink(term) else {
            recentStorage = ([term] + recents.filter { $0 != term }).prefix(10).joined(separator: "\n")
            await Task { await session.start(term) }.value // goes on when another page opens
            player.prepare(session.groups.prefix(2).map(\.main))
            return
        }
        await session.start("")
        guard let id = link.video else { return }
        isSearching = true
        defer { if term == submitted { isSearching = false } }
        do {
            let track = try await YouTubeAPI.video(id)
            if term == submitted { results = track.map { [$0] } ?? [] }
        } catch { if term == submitted, !Task.isCancelled { self.error = error.localizedDescription } }
    }

    private func addPlaylist(_ id: String) {
        importStatus = "Adding playlist…"
        Task {
            do {
                let list = try await library.importPlaylist(id)
                importStatus = "Added “\(list.name)” with \(list.tracks.count) tracks"
            } catch { importStatus = error.localizedDescription }
        }
    }
}

private struct Discover: View {
    let recents: [String]
    let search: (String) -> Void

    private let genres: [(name: String, query: String, songsOnly: Bool, color: Color)] = [
        ("Bollywood", "bollywood hit songs", true, Color(red: 0.71, green: 0.19, blue: 0.36)), ("Lofi", "lofi songs", false, Color(red: 0.17, green: 0.35, blue: 0.66)),
        ("Podcasts", "podcast full episode", false, Color(red: 0.66, green: 0.36, blue: 0.08)), ("Indie", "indian indie songs", true, Color(red: 0.11, green: 0.48, blue: 0.39)),
        ("Punjabi", "punjabi hit songs", true, Color(red: 0.55, green: 0.25, blue: 0.62)), ("Workout", "workout songs", true, Color(red: 0.72, green: 0.24, blue: 0.16)),
    ]

    var body: some View {
        ScrollView {
            VStack(spacing: 26) {
                MoodMap()
                VStack(spacing: 12) {
                    SectionTitle("Browse")
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10)], spacing: 10) {
                        ForEach(genres, id: \.name) { genre in
                            NavigationLink(value: TrackSource.search(name: genre.name, query: genre.query, songsOnly: genre.songsOnly)) {
                                Text(genre.name).font(.headline).foregroundStyle(.white).padding(13)
                                    .frame(maxWidth: .infinity, minHeight: 88, alignment: .bottomLeading)
                                    .background(genre.color, in: .rect(cornerRadius: 18))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                if !recents.isEmpty {
                    VStack(spacing: 4) {
                        SectionTitle("Recent searches")
                        ForEach(recents, id: \.self) { term in
                            Button { search(term) } label: {
                                Label(term, systemImage: "clock").frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).contentShape(.rect)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(.horizontal, 20).padding(.vertical, 10)
        }
    }
}

/// Tap a spot: up is calm, down is energy, left is familiar, right is new.
private struct MoodMap: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    @AppStorage("mood") private var spot = 4
    @State private var minutes: Int?
    @State private var tracks: [Track] = []
    @State private var failed = false

    private static let moods: [(name: String, note: String, words: String)] = [
        ("Drift off", "Familiar and calm", "calm sleep"), ("Slow down", "Calm, a little new", "slow soothing"), ("Quiet finds", "Calm and new", "new soft indie"),
        ("Easy company", "Familiar and steady", "chill"), ("In the middle", "A bit of everything", "feel good"), ("Fresh air", "New and steady", "new indie pop"),
        ("Sing along", "Familiar and loud", "party"), ("Pick me up", "Lively, a little new", "upbeat dance"), ("Loud and new", "New and loud", "new high energy"),
    ]

    private var source: TrackSource {
        let mood = Self.moods[spot]
        // The left column leans on who you already listen to.
        let artist = spot % 3 == 0 ? library.history.first { !$0.isSpoken && $0.duration < TitleCleaner.longTrack }?.by : nil
        let year = spot % 3 == 2 ? " \(Calendar.current.component(.year, from: .now))" : ""
        return .search(name: mood.name, query: [artist ?? library.taste.language(), mood.words, "songs"].compactMap(\.self).joined(separator: " ") + year, songsOnly: true)
    }

    var body: some View {
        let mood = Self.moods[spot]
        VStack(alignment: .leading, spacing: 14) {
            map
            HStack {
                VStack(alignment: .leading, spacing: 1) {
                    Text(mood.name).font(.title2.bold())
                    Text(mood.note).font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                Button("Play \(mood.name)", systemImage: "play.fill", action: play)
                    .labelStyle(.iconOnly).font(.title3).foregroundStyle(.black).frame(width: 50, height: 50).background(.accent, in: .circle)
                    .buttonStyle(.plain)
            }
            Group {
                if failed {
                    Button("Couldn't load. Try again", systemImage: "arrow.clockwise") { Task { await load() } }.frame(maxWidth: .infinity, minHeight: 128)
                } else if tracks.isEmpty {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 128)
                } else {
                    VStack(spacing: 12) {
                        ForEach(Array(tracks.prefix(2).enumerated()), id: \.element.id) { index, track in
                            TrackRow(track: track) { player.play(tracks, at: index, source: mood.name); startTimer() }.padding(.trailing, -10)
                        }
                    }
                }
            }
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle("How long have you got?")
                ScrollView(.horizontal) {
                    HStack(spacing: 8) {
                        ForEach([5, 30, 60], id: \.self) { m in Chip(title: m == 60 ? "1 hour" : "\(m) min", isOn: minutes == m) { minutes = m } }
                        Chip(title: "All night", isOn: minutes == nil) { minutes = nil }
                    }
                }
                .scrollIndicators(.hidden).scrollClipDisabled()
                if let minutes {
                    Text("Press play above. Music stops by itself after \(minutes == 60 ? "1 hour" : "\(minutes) minutes").").font(.footnote).foregroundStyle(.secondary)
                }
            }
            .padding(.top, 10)
        }
        .task(id: spot) { await load() }
        .sensoryFeedback(.selection, trigger: spot)
    }

    private var map: some View {
        MeshGradient(width: 3, height: 3,
                     points: [[0, 0], [0.5, 0], [1, 0], [0, 0.5], [0.5, 0.5], [1, 0.5], [0, 1], [0.5, 1], [1, 1]],
                     colors: [Color(red: 0.15, green: 0.33, blue: 0.61), Color(red: 0.15, green: 0.29, blue: 0.47), Color(red: 0.08, green: 0.5, blue: 0.44),
                              Color(red: 0.5, green: 0.3, blue: 0.36), Color(red: 0.36, green: 0.23, blue: 0.41), Color(red: 0.42, green: 0.27, blue: 0.42),
                              Color(red: 1, green: 0.48, blue: 0.27), Color(red: 0.72, green: 0.26, blue: 0.35), Color(red: 0.95, green: 0.24, blue: 0.49)])
            .overlay {
                Grid(horizontalSpacing: 0, verticalSpacing: 0) {
                    ForEach(0..<3) { row in
                        GridRow {
                            ForEach(0..<3) { column in
                                let index = row * 3 + column
                                Button { withAnimation(.spring(duration: 0.35, bounce: 0.25)) { spot = index } } label: {
                                    ZStack {
                                        Color.clear
                                        Circle().fill(.white.opacity(0.5)).frame(width: 6)
                                    }
                                    .contentShape(.rect)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("\(Self.moods[index].name). \(Self.moods[index].note)")
                                .accessibilityAddTraits(spot == index ? .isSelected : [])
                            }
                        }
                    }
                }
                .padding(.vertical, 24).padding(.horizontal, 16)
                .overlay {
                    GeometryReader { geo in
                        Circle().fill(.white).frame(width: 44).padding(12).background(.white.opacity(0.22), in: .circle).shadow(color: .black.opacity(0.3), radius: 10, y: 5)
                            .position(x: 16 + (geo.size.width - 32) * (Double(spot % 3) + 0.5) / 3, y: 24 + (geo.size.height - 48) * (Double(spot / 3) + 0.5) / 3)
                    }
                    .allowsHitTesting(false)
                }
            }
            .overlay(alignment: .top) { edge("Calm").padding(.top, 9) }
            .overlay(alignment: .bottom) { edge("Energy").padding(.bottom, 9) }
            .overlay(alignment: .leading) { edge("Familiar").fixedSize().rotationEffect(.degrees(-90)).frame(width: 18).padding(.leading, 7) }
            .overlay(alignment: .trailing) { edge("New").fixedSize().rotationEffect(.degrees(90)).frame(width: 18).padding(.trailing, 7) }
            .frame(height: 256)
            .clipShape(.rect(cornerRadius: 28))
    }

    private func edge(_ text: String) -> some View {
        Text(text).font(.footnote.weight(.semibold)).foregroundStyle(.white).allowsHitTesting(false).accessibilityHidden(true)
    }

    private func load() async {
        (tracks, failed) = ([], false)
        do {
            let found = try await Catalog.shared.tracks(for: source)
            if !Task.isCancelled { tracks = library.visible(found); player.prepare(tracks.prefix(1)) }
        } catch { failed = !Task.isCancelled }
    }

    private func play() {
        guard !tracks.isEmpty else { return }
        player.play(tracks, source: Self.moods[spot].name)
        startTimer()
    }

    private func startTimer() { player.sleep = minutes.map { .minutes($0) } ?? .off }
}
