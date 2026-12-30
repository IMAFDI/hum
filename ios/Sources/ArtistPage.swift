import SwiftUI

struct ArtistPage: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    let name: String
    @State private var info = ArtistInfo()
    @State private var photo: UIImage?
    @State private var isLoading = true
    @State private var error: String?

    private var isMine: Bool { library.taste.artists.contains { Taste.key($0) == Taste.key(name) } }

    var body: some View {
        let top = library.visible(info.top), similar = ArtistGuide.similar(to: name, excluding: [], count: 8)
        ScrollView {
            VStack(alignment: .leading, spacing: 26) {
                header(top)
                if isLoading { ProgressView().frame(maxWidth: .infinity).padding(40) }
                if let error {
                    VStack(spacing: 8) { Text(error).foregroundStyle(.secondary).multilineTextAlignment(.center); Button("Try Again") { Task { await load() } } }.frame(maxWidth: .infinity).padding(30)
                } else if !isLoading, top.isEmpty {
                    Text("No songs found for \(name).").foregroundStyle(.secondary).frame(maxWidth: .infinity).padding(30)
                }
                if !top.isEmpty {
                    VStack(spacing: 10) {
                        HStack { SectionTitle("Popular"); if top.count > 5 { NavigationLink("See all", value: TrackSource.top(name)).font(.subheadline.weight(.semibold)) } }.padding(.horizontal, 20)
                        ForEach(Array(top.prefix(5).enumerated()), id: \.element.id) { i, track in
                            HStack(spacing: 6) {
                                Text("\(i + 1)").font(.subheadline.weight(.semibold).monospacedDigit()).foregroundStyle(.secondary).frame(width: 22)
                                TrackRow(track: track) { player.play(top, at: i, source: name) }
                            }
                            .padding(.leading, 14).padding(.trailing, 10)
                        }
                    }
                }
                let newest = info.newest.filter { !library.model.isHidden($0.track) }.prefix(10)
                if !newest.isEmpty {
                    shelf("Newest") {
                        ForEach(newest, id: \.track.id) { item in
                            Button { player.play([item.track], source: name) } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Artwork(track: item.track, radius: 14).frame(width: 145).padding(.bottom, 6)
                                    Text(item.track.name).font(.footnote.weight(.semibold)).lineLimit(1)
                                    Text(item.age).font(.caption).foregroundStyle(.secondary)
                                }
                                .frame(width: 145).contentShape(.rect)
                            }
                            .buttonStyle(.plain).contextMenu { TrackMenu(track: item.track) }
                        }
                    }
                }
                if !info.playlists.isEmpty {
                    VStack(spacing: 12) { SectionTitle("Playlists").padding(.horizontal, 20); PlaylistShelf(playlists: Array(info.playlists.prefix(8))) }
                }
                if !similar.isEmpty {
                    shelf("Similar artists") {
                        ForEach(similar, id: \.self) { other in
                            NavigationLink(value: Page.artist(other)) {
                                VStack(spacing: 8) { ArtistPhoto(name: other).frame(width: 92, height: 92); Text(other).font(.footnote.weight(.semibold)).lineLimit(1) }.frame(width: 92).contentShape(.rect)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(.bottom, 90)
        }
        .ignoresSafeArea(edges: .top)
        .background(.ground)
        .navigationTitle(name).navigationBarTitleDisplayMode(.inline).toolbarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .principal) { Text("") } }
        .task { await load() }
        .task { if let url = await Catalog.shared.photo(of: name) { photo = await Pictures.load(url) } }
    }

    private func header(_ top: [Track]) -> some View {
        ZStack(alignment: .bottomLeading) {
            Color.surface.overlay { if let photo { Image(uiImage: photo).resizable().scaledToFill() } }.clipped()
                .overlay { LinearGradient(stops: [.init(color: .ground.opacity(0.35), location: 0), .init(color: .clear, location: 0.3), .init(color: .ground, location: 1)], startPoint: .top, endPoint: .bottom) }
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 16) {
                Text(name).font(.system(size: 42, weight: .heavy)).lineLimit(2).minimumScaleFactor(0.6).accessibilityAddTraits(.isHeader)
                HStack(spacing: 10) {
                    Button { player.play(top, source: name) } label: { Label("Play", systemImage: "play.fill").frame(maxWidth: .infinity, minHeight: 50) }.background(.white, in: .capsule).foregroundStyle(.black)
                    Button {
                        if !player.queue.isShuffled { player.toggleShuffle() }
                        player.play(top, at: .random(in: top.indices), source: name)
                    } label: { Label("Shuffle", systemImage: "shuffle").frame(maxWidth: .infinity, minHeight: 50) }.background(.white.opacity(0.17), in: .capsule)
                    Button {
                        if isMine { library.taste.artists.removeAll { Taste.key($0) == Taste.key(name) } } else { library.taste.artists.append(name) }
                    } label: { Image(systemName: isMine ? "heart.fill" : "heart").font(.title3).foregroundStyle(isMine ? Color.accent : .white).frame(width: 50, height: 50) }
                        .background(.white.opacity(0.17), in: .circle).accessibilityLabel(isMine ? "Remove from your artists" : "Add to your artists")
                }
                .fontWeight(.semibold).buttonStyle(.plain)
            }
            .padding(.horizontal, 20)
            .disabled(top.isEmpty)
        }
        .frame(height: 410)
    }

    private func shelf(_ title: String, @ViewBuilder _ content: () -> some View) -> some View {
        VStack(spacing: 12) {
            SectionTitle(title).padding(.horizontal, 20)
            ScrollView(.horizontal) { LazyHStack(alignment: .top, spacing: 14) { content() } }.scrollIndicators(.hidden).contentMargins(.horizontal, 20)
        }
    }

    private func load() async {
        (isLoading, error) = (true, nil)
        do { info = try await Catalog.shared.artist(name) } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        isLoading = false
    }
}
