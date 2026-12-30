import SwiftUI

struct SearchResults: View {
    enum Filter: String, CaseIterable { case all = "All", songs = "Songs", artists = "Artists", playlists = "Playlists" }

    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    let session: SearchSession
    @State private var filter = Filter.all
    @State private var open: Set<String> = []

    private var groups: [SongGroup] {
        let model = library.model
        return session.groups.filter { !model.isHidden($0.main) }
    }

    var body: some View {
        let groups = groups
        List {
            ScrollView(.horizontal) {
                HStack(spacing: 8) { ForEach(Filter.allCases, id: \.self) { item in Chip(title: item.rawValue, isOn: filter == item) { filter = item } } }
            }
            .scrollIndicators(.hidden).contentMargins(.horizontal, 20).plainRow()
            switch filter {
            case .all:
                if let artist = session.artist { ArtistCard(name: artist).padding(.horizontal, 20).plainRow() }
                if !groups.isEmpty { title("Songs", .songs) }
                ForEach(groups.prefix(4)) { row($0) }
                if !session.playlists.isEmpty {
                    title("Playlists", .playlists)
                    PlaylistShelf(playlists: Array(session.playlists.prefix(8))).plainRow()
                    if groups.count > 4 { title("More songs") }
                }
                ForEach(groups.dropFirst(4)) { row($0) }
                ending
            case .songs:
                ForEach(groups) { row($0) }
                ending
            case .artists:
                ForEach(session.artists, id: \.self) { name in
                    link(Page.artist(name)) { ArtistPhoto(name: name).frame(width: 64, height: 64) } text: { Text(name).font(.headline) }
                }
                if session.artists.isEmpty { nothing("No artists found") }
            case .playlists:
                ForEach(session.playlists) { list in
                    link(TrackSource.online(list)) { StackedCover(track: list.cover, radius: 12).frame(width: 72, height: 72) } text: {
                        Text(list.name).fontWeight(.semibold).lineLimit(1)
                        Text(list.note).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
                if session.playlists.isEmpty { nothing("No playlists found") }
            }
        }
        .listStyle(.plain).environment(\.defaultMinListRowHeight, 0)
        .onChange(of: session.term) { (filter, open) = (.all, []) }
    }

    @ViewBuilder private func row(_ group: SongGroup) -> some View {
        TrackRow(track: group.main) { player.play([group.main], source: "Search") }
        if !group.others.isEmpty {
            let isOpen = open.contains(group.id)
            Button { withAnimation(.snappy) { if isOpen { open.remove(group.id) } else { open.insert(group.id) } } } label: {
                HStack(spacing: 5) {
                    Text(isOpen ? "Hide versions" : group.others.count == 1 ? "1 other version" : "\(group.others.count) other versions")
                    Image(systemName: "chevron.down").font(.caption.bold()).rotationEffect(.degrees(isOpen ? 180 : 0))
                }
                .font(.footnote.weight(.semibold)).foregroundStyle(.accent).frame(maxWidth: .infinity, minHeight: 32, alignment: .leading).contentShape(.rect)
            }
            .buttonStyle(.plain).padding(.leading, 84).plainRow()
            if isOpen {
                ForEach(group.others) { track in
                    Button { player.play([track], source: "Search") } label: {
                        HStack(spacing: 10) {
                            Byline(track: track).font(.subheadline)
                            Spacer(minLength: 0)
                            Text(track.duration.clock).font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
                            Image(systemName: "play.fill").font(.caption).foregroundStyle(.secondary).frame(width: 36)
                        }
                        .frame(minHeight: 44).contentShape(.rect)
                    }
                    .buttonStyle(.plain).contextMenu { TrackMenu(track: track) }.padding(.leading, 84).padding(.trailing, 10).plainRow()
                    .accessibilityLabel("Play \(track.name), \([track.tag, track.by].compactMap(\.self).joined(separator: ", "))")
                }
            }
        }
    }

    /// Coming into view, it loads the next page.
    @ViewBuilder private var ending: some View {
        if session.hasMore {
            HStack(spacing: 10) { ProgressView(); Text("Loading more songs").font(.footnote).foregroundStyle(.secondary) }
                .frame(maxWidth: .infinity, minHeight: 60).plainRow()
                .task(id: session.pages) { await Task { await session.more() }.value } // goes on if the row scrolls away
        }
    }

    private func title(_ text: String, _ more: Filter? = nil) -> some View {
        HStack {
            SectionTitle(text)
            if let more { Button("See all") { filter = more }.font(.subheadline.weight(.semibold)).buttonStyle(.borderless) }
        }
        .padding(.horizontal, 20).padding(.top, 14).plainRow()
    }

    private func link(_ value: some Hashable, @ViewBuilder picture: () -> some View, @ViewBuilder text: () -> some View) -> some View {
        NavigationLink(value: value) { HStack(spacing: 14) { picture(); VStack(alignment: .leading, spacing: 2) { text() } } }
            .listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(EdgeInsets(top: 7, leading: 20, bottom: 7, trailing: 20))
    }

    private func nothing(_ text: String) -> some View { Text(text).foregroundStyle(.secondary).frame(maxWidth: .infinity, minHeight: 120).plainRow() }
}

private extension View {
    func plainRow() -> some View {
        listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
    }
}

/// The artist a search is about. Opens their page.
private struct ArtistCard: View {
    @Environment(Player.self) private var player
    let name: String
    @State private var isStarting = false

    var body: some View {
        HStack(spacing: 14) {
            ShelfLink(value: Page.artist(name)) {
                HStack(spacing: 14) {
                    ArtistPhoto(name: name).frame(width: 76, height: 76)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(name).font(.title2.bold()).lineLimit(2).minimumScaleFactor(0.8)
                        Text("Artist").font(.subheadline).foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(.rect)
            }
            Button {
                isStarting = true
                Task {
                    defer { isStarting = false }
                    if let top = try? await Catalog.shared.artist(name).top { player.play(top, source: name) }
                }
            } label: {
                Group { if isStarting { ProgressView().tint(.black) } else { Image(systemName: "play.fill") } }.foregroundStyle(.black).frame(width: 48, height: 48).background(.white, in: .circle)
            }
            .buttonStyle(.plain).accessibilityLabel("Play \(name)")
        }
        .padding(13)
        .background(LinearGradient(colors: [.accent.opacity(0.32), .accent.opacity(0.1)], startPoint: .leading, endPoint: .trailing), in: .rect(cornerRadius: 24))
    }
}

/// A playlist's picture, with the edges of more pictures behind it.
struct StackedCover: View {
    let track: Track?
    var radius: CGFloat = 16

    var body: some View {
        GeometryReader { space in
            let step = max(3, space.size.width / 28)
            ZStack(alignment: .top) {
                RoundedRectangle(cornerRadius: radius).fill(.white.opacity(0.16)).padding(.horizontal, step * 4).frame(height: 40)
                RoundedRectangle(cornerRadius: radius).fill(.white.opacity(0.3)).padding(.horizontal, step * 2).frame(height: 40).padding(.top, step)
                ArtworkFill(track: track, large: space.size.width > 100).clipShape(.rect(cornerRadius: radius)).padding(.top, step * 2)
            }
        }
        .accessibilityHidden(true)
    }
}

struct PlaylistShelf: View {
    let playlists: [OnlinePlaylist]

    var body: some View {
        ScrollView(.horizontal) {
            HStack(alignment: .top, spacing: 14) {
                ForEach(playlists) { list in
                    ShelfLink(value: TrackSource.online(list)) {
                        VStack(alignment: .leading, spacing: 2) {
                            StackedCover(track: list.cover).frame(width: 145, height: 145).padding(.bottom, 6)
                            Text(list.name).font(.footnote.weight(.semibold)).lineLimit(1)
                            Text(list.note).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                        }
                        .frame(width: 145).contentShape(.rect)
                    }
                }
            }
        }
        .scrollIndicators(.hidden).contentMargins(.horizontal, 20)
    }
}

/// Inside a List, several plain links in one row would all fire at once. A button opens only its own.
struct ShelfLink<Value: Hashable, Label: View>: View {
    @Environment(\.openPage) private var openPage
    let value: Value
    @ViewBuilder let label: () -> Label
    var body: some View { Button { openPage(value) } label: { label() }.buttonStyle(.plain) }
}

extension EnvironmentValues { @Entry var openPage: (any Hashable) -> Void = { _ in } }
