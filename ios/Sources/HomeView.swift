import SwiftUI

struct HomeView: View {
    private enum Filter: String, CaseIterable { case forYou = "For you", music = "Music", podcasts = "Podcasts", focus = "Focus" }

    @Environment(Library.self) private var library
    @Environment(Player.self) private var player
    @Environment(Recommender.self) private var recommender
    @Environment(Updates.self) private var updates
    // Reading it makes the greeting and "Right for now" catch up when the app comes back.
    @Environment(\.scenePhase) private var scenePhase
    @State private var filter = Filter.forYou
    let showLibrary: () -> Void

    private var greeting: String {
        switch Calendar.current.component(.hour, from: .now) {
        case 5..<12: "Good morning"
        case 12..<17: "Good afternoon"
        default: "Good evening"
        }
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 28) {
                ScrollView(.horizontal) {
                    HStack(spacing: 8) {
                        ForEach(Filter.allCases, id: \.self) { item in Chip(title: item.rawValue, isOn: filter == item) { filter = item } }
                    }
                }
                .scrollIndicators(.hidden).contentMargins(.horizontal, 20)
                .padding(.bottom, -8)
                switch filter {
                case .forYou: forYou
                case .music: ForEach(MusicRows.rows(languages: library.taste.languages), id: \.self) { Shelf(source: $0, isMixed: true) }
                case .podcasts: shelves([("Popular podcasts", "podcast full episode", false), ("Hindi podcasts", "hindi podcast full episode", false),
                                         ("Business", "business podcast episode", false), ("Stories", "story podcast episode", false)])
                case .focus: shelves([("Lofi", "lofi study mix", false), ("Deep focus", "deep focus music", false),
                                      ("Rain and nature", "rain sounds for work", false), ("Piano", "calm piano music for work", false)])
                }
            }
            .padding(.vertical, 8)
        }
        .navigationTitle(greeting)
        .toolbar {
            NavigationLink(value: Page.taste) { Label("Your taste", systemImage: "slider.horizontal.3") }
            Menu("Sleep timer", systemImage: player.sleep == .off ? "moon" : "moon.fill") { SleepMenu() }
        }
    }

    @ViewBuilder private var forYou: some View {
        let _ = scenePhase
        if let release = updates.available { UpdateCard(release: release) { updates.dismiss() }.padding(.horizontal, 20) }
        let artists = library.topArtists, onRepeat = library.onRepeat
        VStack(spacing: 14) {
            if let track = player.current ?? library.history.first { ContinueCard(track: track).onAppear { player.prepare([track]) } }
            RightForNow(moment: .init(hour: Calendar.current.component(.hour, from: .now)), artist: artists.first?.name ?? library.taste.artists.first, language: library.taste.language())
        }
        .padding(.horizontal, 20)
        VStack(spacing: 12) {
            HStack {
                SectionTitle("Your playlists")
                Button("See all", action: showLibrary).font(.subheadline.weight(.semibold))
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 9)], spacing: 9) {
                playlistTile(.liked, count: library.liked.count, cover: library.liked.first)
                ForEach(library.playlists.prefix(5)) { list in playlistTile(.playlist(list.id), count: list.tracks.count, cover: list.tracks.first) }
                if library.playlists.count < 5, !library.history.isEmpty {
                    playlistTile(.history, count: library.history.count, cover: library.history.first)
                }
            }
        }
        .padding(.horizontal, 20)
        if !onRepeat.isEmpty { OnRepeat(top: onRepeat).padding(.horizontal, 20).onAppear { player.prepare(onRepeat.prefix(1).map(\.track)) } }
        if artists.count > 2 { ArtistsRow(artists: artists) }
        VStack(spacing: 12) {
            SectionTitle("Made for you").padding(.horizontal, 20)
            ScrollView(.horizontal) {
                HStack(alignment: .top, spacing: 14) { ForEach(mixes, id: \.self) { MixCard(source: $0) } }
            }
            .scrollIndicators(.hidden).contentMargins(.horizontal, 20)
        }
        .task(id: library.taste) {
            guard library.taste.isSetUp else { return }
            _ = try? await recommender.suggestions(for: .daily)
            player.prepare(recommender.ready(.daily).prefix(1).map(\.track))
            _ = try? await recommender.suggestions(for: .fresh)
        }
        if let last = library.history.first(where: hasMix) {
            Because(track: last).id(last.id)
        } else if library.history.isEmpty {
            shelves([("Trending songs", "trending songs official video", true)])
        }
        if library.taste.themes.contains("Podcasts") { shelves([("Popular podcasts", (library.taste.language().map { $0 + " " } ?? "") + "podcast full episode", false)]) }
    }

    /// YouTube has no mixes for spoken recordings.
    private func hasMix(_ track: Track) -> Bool { !track.isSpoken && track.duration < TitleCleaner.longTrack }

    private var mixes: [TrackSource] {
        var artists: Set<String> = []
        let favourites = Array(library.model.artists.prefix(12).map(\.name)), language = library.taste.languages.first
        let seeds = library.history.filter { hasMix($0) && artists.insert($0.by).inserted }
        return [.daily, .fresh]
            + seeds.prefix(3).map { .mix(name: "\($0.by) Mix", seed: $0) }
            + ["Slow Morning", "Fast Lane"].map { Recommender.mood($0, artists: favourites, language: language) }
    }

    private func playlistTile(_ source: TrackSource, count: Int, cover: Track?) -> some View {
        NavigationLink(value: source) {
            HStack(spacing: 10) {
                Group {
                    if source == .liked { Color.accent.overlay { Image(systemName: "heart.fill").foregroundStyle(.white) } } else { ArtworkFill(track: cover) }
                }
                .frame(width: 60, height: 60)
                VStack(alignment: .leading, spacing: 1) {
                    Text(library.title(of: source)).font(.footnote.weight(.semibold)).lineLimit(2)
                    Text(count == 1 ? "1 track" : "\(count) tracks").font(.caption).foregroundStyle(.secondary)
                }
                Spacer(minLength: 4)
            }
            .background(.white.opacity(0.08))
            .clipShape(.rect(cornerRadius: 14))
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }

    private func shelves(_ items: [(title: String, query: String, songsOnly: Bool)]) -> some View {
        ForEach(items, id: \.query) { Shelf(source: .search(name: $0.title, query: $0.query, songsOnly: $0.songsOnly)) }
    }
}

private struct UpdateCard: View {
    let release: Updates.Release
    let dismiss: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Hum \(release.version) is available").fontWeight(.semibold).lineLimit(1)
                Text("Update it the way you installed it").font(.footnote).foregroundStyle(.secondary)
            }
            Spacer(minLength: 0)
            Link("What's new", destination: release.page).font(.subheadline.weight(.semibold))
            Button("Not now", systemImage: "xmark", action: dismiss).labelStyle(.iconOnly).font(.footnote.weight(.semibold)).foregroundStyle(.secondary)
                .frame(width: 40, height: 44).contentShape(.rect)
        }
        .padding(.leading, 16).padding(.trailing, 4).padding(.vertical, 8)
        .background(.white.opacity(0.08), in: .rect(cornerRadius: 20))
    }
}

private struct ContinueCard: View {
    @Environment(Player.self) private var player
    let track: Track

    var body: some View {
        let isCurrent = player.current?.id == track.id
        let position = isCurrent ? player.position : player.savedPosition(of: track)
        Button {
            if isCurrent { player.toggle() } else { player.play([track], from: position) }
        } label: {
            ZStack(alignment: .bottomLeading) {
                ArtworkFill(track: track, large: true)
                LinearGradient(stops: [.init(color: .clear, location: 0.25), .init(color: .black.opacity(0.85), location: 1)], startPoint: .top, endPoint: .bottom)
                HStack(alignment: .bottom, spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(isCurrent && player.isPlaying ? "Playing now" : "Continue listening").font(.footnote.weight(.semibold)).foregroundStyle(.white.opacity(0.85))
                        Text(track.name).font(.title2.bold()).lineLimit(1)
                        Text("\(track.by), \(max(0, track.duration - position).clock) left").font(.subheadline).foregroundStyle(.white.opacity(0.85)).lineLimit(1)
                        ProgressView(value: min(position, track.duration), total: max(track.duration, 1)).tint(.white).padding(.top, 8)
                    }
                    Image(systemName: isCurrent && player.isPlaying ? "pause.fill" : "play.fill").font(.title3).foregroundStyle(.black)
                        .frame(width: 52, height: 52).background(.white, in: .circle)
                }
                .padding(18)
            }
            .frame(height: 200)
            .clipShape(.rect(cornerRadius: 26))
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .contextMenu { TrackMenu(track: track) }
        .accessibilityLabel("\(isCurrent && player.isPlaying ? "Pause" : "Continue listening to") \(track.name), \(track.by)")
    }
}

private struct OnRepeat: View {
    @Environment(Player.self) private var player
    let top: [(track: Track, plays: Int)]

    var body: some View {
        VStack(spacing: 12) {
            HStack {
                SectionTitle("On repeat")
                Text("This month").font(.subheadline).foregroundStyle(.secondary)
            }
            HStack(spacing: 16) {
                Button { play(0) } label: {
                    ZStack(alignment: .bottomLeading) {
                        ArtworkFill(track: top[0].track, large: true)
                        LinearGradient(stops: [.init(color: .clear, location: 0.35), .init(color: .black.opacity(0.85), location: 0.9)], startPoint: .top, endPoint: .bottom)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(top[0].track.name).font(.callout.bold()).lineLimit(2)
                            Text("Most played, \(top[0].plays) times").font(.footnote).foregroundStyle(.white.opacity(0.85)).lineLimit(1).minimumScaleFactor(0.8)
                        }
                        .padding(12)
                    }
                    .frame(width: 162, height: 190).clipShape(.rect(cornerRadius: 20)).contentShape(.rect)
                }
                .contextMenu { TrackMenu(track: top[0].track) }
                VStack(spacing: 14) {
                    ForEach(1..<4, id: \.self) { i in
                        Button { play(i) } label: {
                            HStack(spacing: 11) {
                                Artwork(track: top[i].track, radius: 11).frame(width: 54)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(top[i].track.name).font(.subheadline.weight(.semibold)).lineLimit(2)
                                    Text("\(top[i].plays) plays").font(.footnote).foregroundStyle(.secondary)
                                }
                                Spacer(minLength: 0)
                            }
                            .contentShape(.rect)
                        }
                        .contextMenu { TrackMenu(track: top[i].track) }
                    }
                }
            }
            .buttonStyle(.plain)
        }
    }

    private func play(_ index: Int) { player.play(top.map(\.track), at: index, source: "On repeat") }
}

private struct ArtistsRow: View {
    let artists: [(name: String, track: Track)]

    var body: some View {
        VStack(spacing: 12) {
            SectionTitle("Your artists").padding(.horizontal, 20)
            ScrollView(.horizontal) {
                HStack(alignment: .top, spacing: 14) {
                    ForEach(artists, id: \.name) { artist in
                        NavigationLink(value: Page.artist(artist.name)) {
                            VStack(spacing: 8) {
                                ArtistPhoto(name: artist.name, fallback: artist.track).frame(width: 92, height: 92)
                                Text(artist.name).font(.footnote.weight(.semibold)).lineLimit(1)
                            }
                            .frame(width: 92).contentShape(.rect)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .scrollIndicators(.hidden).contentMargins(.horizontal, 20)
        }
    }
}

private struct MixCard: View {
    @Environment(Library.self) private var library
    @Environment(Recommender.self) private var recommender
    let source: TrackSource

    var body: some View {
        NavigationLink(value: source) {
            VStack(alignment: .leading, spacing: 2) {
                SourceCover(source: source, radius: 18).frame(width: 152, height: 152).padding(.bottom, 7)
                Text(library.title(of: source)).font(.subheadline.weight(.semibold)).lineLimit(1)
                Text(subtitle).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
            }
            .frame(width: 152)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }

    private var subtitle: String {
        switch source {
        case .daily, .fresh:
            recommender.ready(source).isEmpty ? "Being made for you" : ListFormatter.localizedString(byJoining: recommender.ready(source).map(\.track.leadArtist).reduce(into: []) { if !$0.contains($1), $0.count < 3 { $0.append($1) } })
        case .mix(_, let seed): "Based on \(seed.name)"
        case .search(let name, let query, _) where Catalog.parts(query).count > 1:
            Catalog.parts(query).dropLast().map { $0.replacing(" " + (Recommender.moods[name] ?? ""), with: "") }.joined(separator: ", ") + " and more"
        case .search("Slow Morning", _, _): "Soft and acoustic"
        default: "High energy"
        }
    }
}

/// Picture for a page of tracks: its first song, or a coloured tile while nothing is known.
struct SourceCover: View {
    @Environment(Library.self) private var library
    @Environment(Recommender.self) private var recommender
    let source: TrackSource
    var radius: CGFloat = 14
    @State private var cover: Track?

    var body: some View {
        Group {
            switch source {
            case .liked: tile("heart.fill", .accent)
            case .songs: tile("music.note", .pink)
            case .podcasts where library.podcasts.isEmpty: tile("mic.fill", .indigo)
            case .search(let name, _, _): if let cover { ArtworkFill(track: cover, large: true) } else { tile(name == "Fast Lane" ? "bolt.fill" : name == "Slow Morning" ? "sun.horizon.fill" : "music.note.list",
                                               name == "Fast Lane" ? .orange : name == "Slow Morning" ? .teal : .purple) }
            case .daily, .fresh:
                if let first = recommender.ready(source).first?.track { ArtworkFill(track: first, large: true) } else { tile("sparkles", source == .daily ? .accent : .indigo) }
            case .mix(_, let seed): ArtworkFill(track: seed, large: true)
            case .online(let list): StackedCover(track: list.cover, radius: radius)
            default: ArtworkFill(track: library.tracks(in: source).first, large: true)
            }
        }
        .clipShape(.rect(cornerRadius: radius))
        .accessibilityHidden(true)
        .task(id: source) { cover = await Catalog.shared.cover(of: source) }
    }

    private func tile(_ icon: String, _ color: Color) -> some View {
        Rectangle().fill(color.gradient).overlay { Image(systemName: icon).font(.system(size: 44, weight: .semibold)).foregroundStyle(.white.opacity(0.92)) }
    }
}

private struct Because: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    let track: Track
    @State private var tracks: [Track] = []
    @State private var failed = false
    /// YouTube has nothing like this song. Trying again wouldn't help.
    @State private var hasNone = false
    @State private var attempt = 0

    var body: some View {
        if !hasNone { row }
    }

    private var row: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle("Because you played \(track.name)").padding(.horizontal, 20)
            if failed {
                Button("Couldn't load. Try again", systemImage: "arrow.clockwise") { failed = false; attempt += 1 }.padding(.horizontal, 20)
            } else if tracks.isEmpty {
                ForEach(0..<5, id: \.self) { _ in RoundedRectangle(cornerRadius: 10).fill(.surface).frame(height: 52) }
                    .padding(.horizontal, 20).accessibilityHidden(true)
            }
            ForEach(tracks) { item in
                TrackRow(track: item) { player.play([item], source: "Because you played \(track.name)") }.padding(.leading, 20).padding(.trailing, 10)
            }
        }
        .task(id: attempt) {
            guard tracks.isEmpty else { return }
            let mix = try? await Catalog.shared.tracks(for: .mix(name: "Daily Mix", seed: track))
            guard !Task.isCancelled else { return }
            tracks = Array((mix ?? []).filter { $0.id != track.id && !library.model.isHidden($0) }.prefix(5))
            failed = mix == nil
            hasNone = mix != nil && tracks.isEmpty
        }
    }
}

struct Shelf: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    let source: TrackSource
    /// In another order a few times a day.
    var isMixed = false
    @State private var tracks: [Track] = []
    @State private var failed = false
    @State private var attempt = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            NavigationLink(value: source) {
                HStack(spacing: 5) {
                    Text(library.title(of: source)).font(.title3.bold())
                    Image(systemName: "chevron.right").font(.subheadline.bold()).foregroundStyle(.secondary)
                }
            }
            .buttonStyle(.plain).padding(.horizontal, 20)
            if failed {
                Button("Couldn't load. Try again", systemImage: "arrow.clockwise") { attempt += 1 }.padding(.horizontal, 20)
            } else {
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 14) {
                        if tracks.isEmpty {
                            ForEach(0..<6, id: \.self) { _ in RoundedRectangle(cornerRadius: 14).fill(.surface).frame(width: 145, height: 145) }
                                .accessibilityHidden(true)
                        }
                        ForEach(Array(tracks.enumerated()), id: \.element.id) { index, track in
                            Button { player.play(tracks, at: index, source: library.title(of: source)) } label: {
                                VStack(alignment: .leading, spacing: 3) {
                                    Artwork(track: track, radius: 14).padding(.bottom, 5)
                                    Text(track.name).font(.footnote.weight(.semibold)).lineLimit(1)
                                    Byline(track: track).font(.caption)
                                }
                                .frame(width: 145, alignment: .leading)
                                .contentShape(.rect)
                            }
                            .buttonStyle(.plain)
                            .contextMenu { TrackMenu(track: track) }
                        }
                    }
                }
                .scrollIndicators(.hidden).contentMargins(.horizontal, 20)
                .frame(height: 194)
            }
        }
        .task(id: attempt) {
            guard tracks.isEmpty else { return }
            do {
                let found = library.visible(try await Catalog.shared.tracks(for: source))
                (tracks, failed) = (isMixed ? MusicRows.mixed(found) : found, false)
            } catch { failed = !Task.isCancelled }
        }
    }
}
