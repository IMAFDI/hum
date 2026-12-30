import SwiftUI

/// Any page of tracks: a playlist, liked songs, an artist, a mix or a genre.
struct TracksPage: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    @Environment(\.dismiss) private var dismiss
    let source: TrackSource
    @Environment(Recommender.self) private var recommender
    @State private var loaded: [Track] = []
    @State private var tint = Color.surface
    @State private var isLoading = false
    @State private var error: String?
    @State private var isRemixing = false
    @State private var isRenaming = false
    @State private var isDeleting = false
    @State private var name = ""

    private var isRemote: Bool { switch source { case .mix, .search, .daily, .fresh, .top, .online: true; default: false } }
    private var isSuggested: Bool { source == .daily || source == .fresh }
    private var reasons: [String: String] { Dictionary(recommender.ready(source).map { ($0.id, $0.reason) }) { a, _ in a } }
    private var tracks: [Track] { isSuggested ? recommender.ready(source).map(\.track) : isRemote ? library.visible(loaded) : library.tracks(in: source) }
    private var title: String { library.title(of: source) }
    private var online: OnlinePlaylist? { if case .online(let list) = source { list } else { nil } }
    private var playlist: Playlist? {
        if case .playlist(let id) = source { library.playlists.first { $0.id == id } } else { nil }
    }

    var body: some View {
        let reasons = reasons
        List {
            header.listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(EdgeInsets())
            ForEach(Array(tracks.enumerated()), id: \.element.id) { index, track in
                TrackRow(track: track, removal: removal(of: track), reason: reasons[track.id]) { player.play(tracks, at: index, source: title) }
            }
            .onMove(perform: playlist == nil ? nil : move)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(alignment: .top) {
            LinearGradient(colors: [tint, .ground], startPoint: .top, endPoint: .bottom).frame(height: 460).ignoresSafeArea()
        }
        .background(.ground)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if playlist != nil { ToolbarItem(placement: .topBarTrailing) { options } }
            if source == .daily, !tracks.isEmpty {
                ToolbarItem(placement: .topBarTrailing) { Button("New Daily Mix", systemImage: "arrow.clockwise") { remix() }.disabled(isRemixing) }
            }
        }
        .sensoryFeedback(.success, trigger: isRemixing) { old, now in old && !now }
        .task(id: tracks.first?.id) { player.prepare(tracks.prefix(2)); tint = await Tint.of(cover) }
        .task { if isRemote { await load() } }
        .alert("Rename Playlist", isPresented: $isRenaming) {
            TextField("Name", text: $name)
            Button("Cancel", role: .cancel) {}
            Button("Save") { if !name.isEmpty { edit { $0.name = name } } }
        }
        .confirmationDialog("Delete “\(title)”?", isPresented: $isDeleting, titleVisibility: .visible) {
            Button("Delete Playlist", role: .destructive) {
                let id = playlist?.id
                dismiss()
                library.playlists.removeAll { $0.id == id }
            }
        }
    }

    private var isFound: Bool { switch source { case .search, .top: true; default: false } }
    private var cover: Track? { if case .mix(_, let seed) = source { seed } else if case .online(let list) = source { list.cover } else { tracks.first } }

    private var header: some View {
        VStack(spacing: 4) {
            Group {
                if isFound, let first = tracks.first { ArtworkFill(track: first, large: true).clipShape(.rect(cornerRadius: 22)) } else { SourceCover(source: source, radius: 22) }
            }
            .frame(width: 206, height: 206).shadow(color: .black.opacity(0.45), radius: 24, y: 14).padding(.bottom, 14)
            Text(title).font(.title.bold()).lineLimit(2).minimumScaleFactor(0.8).multilineTextAlignment(.center).accessibilityAddTraits(.isHeader)
            if !tracks.isEmpty { Text(summary + (online.map { $0.by.isEmpty ? "" : ", by \($0.by)" } ?? "")).font(.subheadline).foregroundStyle(.white.opacity(0.75)) }
            if let error {
                Text(error).font(.subheadline).multilineTextAlignment(.center).padding(.top, 8)
                Button("Try Again") { Task { await load() } }
            } else if isLoading {
                ProgressView().padding(20)
            } else if tracks.isEmpty {
                Text(isSuggested ? "Nothing to suggest yet. Play or like a few songs first." : "Nothing here yet. Use ••• on any track to add it.").font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center).padding(.top, 12)
            } else {
                HStack(spacing: 10) {
                    Button { player.play(tracks, source: title) } label: { Label("Play", systemImage: "play.fill").frame(maxWidth: .infinity, minHeight: 50) }
                        .background(.white, in: .capsule).foregroundStyle(.black)
                    Button {
                        if !player.queue.isShuffled { player.toggleShuffle() }
                        player.play(tracks, at: .random(in: tracks.indices), source: title)
                    } label: { Label("Shuffle", systemImage: "shuffle").frame(maxWidth: .infinity, minHeight: 50) }
                        .background(.white.opacity(0.17), in: .capsule).foregroundStyle(.white)
                }
                .buttonStyle(.plain).fontWeight(.semibold).frame(maxWidth: 460).padding(.top, 14).padding(.bottom, online == nil ? 14 : 4)
                if let online {
                    let isSaved = library.isSaved(online)
                    Button { library.save(online, tracks: loaded) } label: { Label(isSaved ? "In your library" : "Save to library", systemImage: isSaved ? "checkmark" : "plus").frame(maxWidth: .infinity, minHeight: 50) }
                        .background(.accent.opacity(0.18), in: .capsule).foregroundStyle(.accent).buttonStyle(.plain).fontWeight(.semibold).frame(maxWidth: 460).padding(.bottom, 14)
                        .disabled(isSaved).sensoryFeedback(.success, trigger: isSaved)
                }
            }
        }
        .frame(maxWidth: .infinity).padding(.horizontal, 20)
    }

    private var summary: String {
        if tracks.contains(where: { $0.duration == 0 }) { return "\(tracks.count) tracks" }
        let minutes = Int(tracks.map(\.duration).reduce(0, +) / 60)
        let time = minutes >= 60 ? "\(minutes / 60) hr \(minutes % 60) min" : "\(minutes) min"
        return (tracks.count == 1 ? "1 track" : "\(tracks.count) tracks") + ", " + time
    }

    private var options: some View {
        Menu("Playlist options", systemImage: "ellipsis") {
            if let id = playlist?.youtubeID {
                Button("Refresh from YouTube", systemImage: "arrow.clockwise") { refresh(id) }
            }
            Button("Rename", systemImage: "pencil") { name = title; isRenaming = true }
            Button("Delete Playlist", systemImage: "trash", role: .destructive) { isDeleting = true }
        }
    }

    private func remix() {
        isRemixing = true
        Task {
            do { try await recommender.refreshDaily(); error = nil } catch { self.error = error.localizedDescription }
            isRemixing = false
        }
    }

    private func refresh(_ id: String) {
        isLoading = true
        Task {
            do { try await library.importPlaylist(id); error = nil } catch { self.error = error.localizedDescription }
            isLoading = false
        }
    }

    private func load() async {
        guard loaded.isEmpty else { return }
        if let id = playlist?.youtubeID { return refresh(id) }
        (isLoading, error) = (true, nil)
        do {
            if isSuggested { try await recommender.suggestions(for: source) } else { loaded = try await Catalog.shared.tracks(for: source) }
        } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        isLoading = false
    }

    private func edit(_ change: (inout Playlist) -> Void) {
        guard let i = library.playlists.firstIndex(where: { $0.id == playlist?.id }) else { return }
        change(&library.playlists[i])
    }

    private func move(_ from: IndexSet, _ to: Int) { edit { $0.tracks.move(fromOffsets: from, toOffset: to) } }

    private func removal(of track: Track) -> (label: String, action: () -> Void)? {
        switch source {
        case .liked: ("Remove from Liked", { library.toggleLike(track) })
        case .playlist: ("Remove from Playlist", { edit { $0.tracks.removeAll { $0.id == track.id } } })
        default: nil
        }
    }
}
