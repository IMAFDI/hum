import SwiftUI

struct LibraryView: View {
    private enum Listing: Hashable { case playlists, artists, fromYouTube }

    @Environment(Library.self) private var library
    @State private var isNaming = false
    @State private var isLinking = false
    @State private var text = ""
    @State private var isImporting = false
    @State private var isMoving = false
    @State private var importError: String?

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                NavigationLink(value: Listing.playlists) { row("Playlists", "music.note.list", library.playlists.count) }
                NavigationLink(value: Listing.artists) { row("Artists", "music.mic", library.artists.count) }
                NavigationLink(value: TrackSource.songs) { row("Songs", "music.note", library.songs.count) }
                NavigationLink(value: TrackSource.podcasts) { row("Podcasts", "mic", library.podcasts.count) }
                NavigationLink(value: TrackSource.history) { row("Recently Played", "clock", library.history.count) }
                NavigationLink(value: Listing.fromYouTube) { row("From YouTube", "link", library.playlists.filter { $0.youtubeID != nil }.count) }
                Button { isMoving = true } label: { row("Move from Spotify", "square.and.arrow.down", nil) }
                if isImporting { ProgressView("Adding playlist…").padding(.top, 24) }
                recentlyAdded.padding(.top, 26)
            }
            .buttonStyle(.plain)
            .padding(.horizontal, 20).padding(.bottom, 20)
        }
        .navigationTitle("Library")
        .navigationDestination(for: Listing.self) { listing($0) }
        .toolbar {
            Button("Add YouTube playlist", systemImage: "link") { text = ""; isLinking = true }
            Button("New playlist", systemImage: "plus") { text = ""; isNaming = true }
        }
        .sheet(isPresented: $isMoving) { MoveView() }
        .alert("New Playlist", isPresented: $isNaming) {
            TextField("Name", text: $text)
            Button("Cancel", role: .cancel) {}
            Button("Create") { library.createPlaylist(named: text) }
        }
        .alert("Add YouTube Playlist", isPresented: $isLinking) {
            TextField("Playlist link", text: $text).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("Cancel", role: .cancel) {}
            Button("Add") { addPlaylist() }
        } message: { Text("Paste a link to a public or unlisted playlist.") }
        .alert("Playlist not added", isPresented: Binding { importError != nil } set: { if !$0 { importError = nil } }) {} message: { Text(importError ?? "") }
    }

    private func addPlaylist() {
        guard let id = YouTubeLink(text)?.playlist else { importError = YouTubeAPI.PlaylistError.notALink.localizedDescription; return }
        isImporting = true
        Task {
            do { try await library.importPlaylist(id) } catch { importError = error.localizedDescription }
            isImporting = false
        }
    }

    private func row(_ title: String, _ icon: String, _ count: Int?) -> some View {
        HStack(spacing: 14) {
            Image(systemName: icon).font(.title3).foregroundStyle(.accent).frame(width: 28)
            HStack {
                Text(title).font(.title3)
                Spacer()
                if let count { Text("\(count)").font(.subheadline).foregroundStyle(.secondary) }
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .frame(minHeight: 51)
            .overlay(alignment: .bottom) { Rectangle().fill(.white.opacity(0.12)).frame(height: 0.5) }
        }
        .contentShape(.rect)
    }

    @ViewBuilder private var recentlyAdded: some View {
        let items = library.recentlyAdded
        VStack(spacing: 14) {
            SectionTitle("Recently added")
            if items.isEmpty {
                ContentUnavailableView("Nothing saved yet", systemImage: "heart", description: Text("Like a song, or add a YouTube playlist with the link button above."))
            }
            grid {
                ForEach(items.prefix(20)) { item in
                    switch item {
                    case .playlist(let list): PlaylistCard(list: list)
                    case .track(let track): SongCard(track: track)
                    }
                }
            }
        }
    }

    private func grid(@ViewBuilder _ content: () -> some View) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 14, alignment: .top)], spacing: 18, content: content)
    }

    @ViewBuilder private func listing(_ kind: Listing) -> some View {
        switch kind {
        case .playlists, .fromYouTube:
            let lists = library.playlists.filter { kind == .playlists || $0.youtubeID != nil }
            ScrollView {
                grid {
                    if kind == .playlists {
                        NavigationLink(value: TrackSource.liked) { CardLabel(title: "Liked Songs", note: "\(library.liked.count) tracks") { SourceCover(source: .liked) } }
                    }
                    ForEach(lists) { PlaylistCard(list: $0) }
                }
                .buttonStyle(.plain).padding(20)
            }
            .overlay {
                if kind == .fromYouTube, lists.isEmpty {
                    ContentUnavailableView("No YouTube playlists yet", systemImage: "link", description: Text("Go back and tap the link button to add one."))
                }
            }
            .background(.ground)
            .navigationTitle(kind == .playlists ? "Playlists" : "From YouTube")
        case .artists:
            List(library.artists, id: \.name) { artist in
                NavigationLink(value: TrackSource.artist(artist.name)) {
                    HStack(spacing: 14) {
                        ArtworkFill(track: artist.tracks.first).frame(width: 52, height: 52).clipShape(.circle)
                        VStack(alignment: .leading) {
                            Text(artist.name).fontWeight(.semibold).lineLimit(1)
                            Text(artist.tracks.count == 1 ? "1 song" : "\(artist.tracks.count) songs").font(.footnote).foregroundStyle(.secondary)
                        }
                    }
                }
                .listRowBackground(Color.clear)
            }
            .listStyle(.plain)
            .overlay {
                if library.artists.isEmpty { ContentUnavailableView("No artists yet", systemImage: "music.mic", description: Text("Artists from songs you save appear here.")) }
            }
            .background(.ground)
            .navigationTitle("Artists")
        }
    }
}

private struct CardLabel<Cover: View>: View {
    let title: String
    let note: String
    @ViewBuilder let cover: Cover

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Color.clear.aspectRatio(1, contentMode: .fit).overlay { cover }.padding(.bottom, 6)
            Text(title).font(.subheadline.weight(.semibold)).lineLimit(1)
            Text(note).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
        }
        .contentShape(.rect)
    }
}

private struct PlaylistCard: View {
    @Environment(Library.self) private var library
    let list: Playlist

    var body: some View {
        NavigationLink(value: TrackSource.playlist(list.id)) {
            CardLabel(title: list.name, note: list.tracks.count == 1 ? "Playlist, 1 track" : "Playlist, \(list.tracks.count) tracks") { SourceCover(source: .playlist(list.id)) }
        }
        .contextMenu { Button("Delete Playlist", systemImage: "trash", role: .destructive) { library.playlists.removeAll { $0.id == list.id } } }
    }
}

private struct SongCard: View {
    @Environment(Player.self) private var player
    let track: Track

    var body: some View {
        Button { player.play([track], source: "Library") } label: {
            CardLabel(title: track.name, note: track.by) { Artwork(track: track, radius: 14, large: true) }
        }
        .contextMenu { TrackMenu(track: track) }
    }
}
