import SwiftUI

/// Fills whatever space it is given with the video's picture.
struct ArtworkFill: View {
    let track: Track?
    var large = false

    var body: some View {
        Color.surface.overlay {
            if let track {
                Thumbnail(track: track, large: large)
            } else {
                Image(systemName: "music.note").foregroundStyle(.secondary)
            }
        }
        .clipped()
        // Clipping hides the cropped edges, but they would still take taps meant for neighbours.
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

private struct Thumbnail: View {
    let track: Track
    let large: Bool
    @State private var image: UIImage?

    var body: some View {
        Group {
            if let image { Image(uiImage: image).resizable().scaledToFill() }
            else if track.needsMatch { Image(systemName: "music.note").foregroundStyle(.secondary) }
            else { Color.clear }
        }
            .task(id: track.id) {
                image = nil
                if track.needsMatch { return }
                image = Pictures.cached(large ? track.artwork : track.thumbnail) ?? Pictures.cached(track.thumbnail)
                if large, let hd = await Pictures.load(track.artwork) { image = hd } else if let small = await Pictures.load(track.thumbnail) { image = small }
            }
    }
}

/// AsyncImage can't be used here: for a missing HD thumbnail YouTube sends a grey picture with status 404, and it would show that.
@MainActor
enum Pictures {
    private static let cache = NSCache<NSURL, UIImage>()

    static func cached(_ url: URL) -> UIImage? { cache.object(forKey: url as NSURL) }

    static func load(_ url: URL) async -> UIImage? {
        if let hit = cached(url) { return hit }
        guard let (data, response) = try? await URLSession.shared.data(from: url), (response as? HTTPURLResponse)?.statusCode == 200,
              let image = await UIImage(data: data)?.byPreparingForDisplay() else { return nil }
        cache.setObject(image, forKey: url as NSURL)
        return image
    }
}

struct Artwork: View {
    let track: Track?
    var radius: CGFloat = 10
    var large = false

    var body: some View {
        ArtworkFill(track: track, large: large).aspectRatio(1, contentMode: .fit).clipShape(.rect(cornerRadius: radius))
    }
}

/// Artist, with a small "Live" or "Remix" tag in front.
struct Byline: View {
    let track: Track
    var color = Color.secondary
    var body: some View {
        HStack(spacing: 6) {
            if let tag = track.tag {
                Text(tag).font(.caption2.weight(.semibold)).padding(.horizontal, 6).padding(.vertical, 1)
                    .background(.white.opacity(0.14), in: .rect(cornerRadius: 5)).foregroundStyle(.white.opacity(0.9)).fixedSize()
            }
            Text(track.by).foregroundStyle(color).lineLimit(1)
        }
    }
}

struct TrackRow: View {
    @Environment(Player.self) private var player
    let track: Track
    var removal: (label: String, action: () -> Void)?
    /// Why Hum suggests it.
    var reason: String?
    let play: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Button(action: play) {
                HStack(spacing: 12) {
                    Artwork(track: track).frame(width: 52)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(track.name).fontWeight(.semibold).lineLimit(1)
                            .foregroundStyle(player.current?.id == track.id ? Color.accent : .primary)
                        Byline(track: track).font(.footnote)
                        if let reason { Text(reason).font(.caption).foregroundStyle(.accent.opacity(0.9)).lineLimit(1) }
                    }
                    Spacer(minLength: 0)
                    if track.duration > 0 { Text(track.duration.clock).font(.footnote.monospacedDigit()).foregroundStyle(.secondary) }
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel([track.name, track.by, track.tag, reason].compactMap(\.self).joined(separator: ", "))
            Menu { TrackMenu(track: track, removal: removal) } label: {
                Image(systemName: "ellipsis").frame(width: 36, height: 44).contentShape(.rect)
            }
            .foregroundStyle(.secondary)
            .accessibilityLabel("More options for \(track.name)")
        }
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
        .listRowInsets(EdgeInsets(top: 6, leading: 20, bottom: 6, trailing: 10))
    }
}

/// The dialog behind "Edit Name".
struct EditsNames: ViewModifier {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    /// The player is a sheet of its own and shows this itself.
    var isActive = true
    @State private var name = ""
    @State private var artist = ""

    func body(content: Content) -> some View {
        content
            .onChange(of: player.renaming) { _, track in if let track { (name, artist) = (track.name, track.by) } }
            .alert("Edit name", isPresented: Binding { isActive && player.renaming != nil } set: { if !$0, isActive { player.renaming = nil } }, presenting: player.renaming) { track in
                TextField("Name", text: $name)
                TextField("Artist", text: $artist)
                Button("Save") {
                    let (name, artist) = (name.trimmingCharacters(in: .whitespaces), artist.trimmingCharacters(in: .whitespaces))
                    if !name.isEmpty { player.rename(track, to: .init(name: name, artist: artist.isEmpty ? track.by : artist)) }
                }
                if library.isRenamed(track) { Button("Use Hum's Name") { player.rename(track, to: nil) } }
                Button("Cancel", role: .cancel) {}
            } message: { Text("On YouTube: \($0.title)") }
    }
}

struct TrackMenu: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    let track: Track
    var removal: (label: String, action: () -> Void)?

    var body: some View {
        // The full YouTube title stays one tap away.
        Section(track.title) {
            Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") { player.playNext(track) }
            Button("Add to Queue", systemImage: "text.append") { player.addToQueue(track) }
            Button(library.isLiked(track) ? "Remove from Liked" : "Like", systemImage: library.isLiked(track) ? "heart.slash" : "heart") {
                library.toggleLike(track)
            }
            Menu("Add to Playlist", systemImage: "plus.square.on.square") {
                Button("New Playlist", systemImage: "plus") { library.createPlaylist(named: track.name, with: track) }
                ForEach(library.playlists) { list in Button(list.name) { library.add(track, to: list.id) } }
            }
            if !track.needsMatch { ShareLink(item: track.link) }
            if library.wanted(for: track) != nil { Button("Wrong Song?", systemImage: "arrow.triangle.2.circlepath") { player.fixing = track } }
            Button("Edit Name", systemImage: "pencil") { player.renaming = track }
            Button("Swap Name and Artist", systemImage: "arrow.left.arrow.right") { player.rename(track, to: .init(name: track.by, artist: track.name)) }
            Menu("Not for Me", systemImage: "nosign") {
                Button("Hide This Song") { library.taste.hiddenTracks.append(track); leave() }
                Button("Hide \(track.leadArtist)") { library.taste.hiddenArtists.append(track.leadArtist); leave() }
            }
            if let removal { Button(removal.label, systemImage: "trash", role: .destructive, action: removal.action) }
        }
    }

    private func leave() {
        let model = library.model
        player.drop(where: model.isHidden)
    }
}

/// The artist's own channel picture. Without one: a song of theirs, or their initial.
struct ArtistPhoto: View {
    let name: String
    var fallback: Track?
    @State private var photo: UIImage?

    var body: some View {
        Circle().fill(.surface)
            .overlay {
                if let photo { Image(uiImage: photo).resizable().scaledToFill() }
                else if let fallback { ArtworkFill(track: fallback) }
                else { Text(name.prefix(1)).font(.title.bold()).foregroundStyle(.secondary) }
            }
            .clipShape(.circle)
            .allowsHitTesting(false).accessibilityHidden(true)
            .task(id: name) { if let url = await Catalog.shared.photo(of: name) { photo = await Pictures.load(url) } }
    }
}

struct SleepMenu: View {
    @Environment(Player.self) private var player
    var body: some View {
        @Bindable var player = player
        Picker("Sleep timer", selection: $player.sleep) {
            Text("Off").tag(Player.SleepTimer.off)
            ForEach([5, 15, 30, 60], id: \.self) { Text("\($0) minutes").tag(Player.SleepTimer.minutes($0)) }
            Text("End of track").tag(Player.SleepTimer.endOfTrack)
        }
    }
}

struct MiniPlayer: View {
    @Environment(Player.self) private var player
    @Environment(\.tabViewBottomAccessoryPlacement) private var placement
    let open: () -> Void

    var body: some View {
        if let track = player.current {
            HStack(spacing: 4) {
                Button(action: open) {
                    HStack(spacing: 10) {
                        Artwork(track: track, radius: 7).frame(width: 34)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(track.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                            if placement != .inline {
                                Text(player.errorMessage ?? track.by).font(.caption).lineLimit(1)
                                    .foregroundStyle(player.errorMessage == nil ? Color.secondary : .accent)
                            }
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(.rect)
                }
                .accessibilityLabel("Now playing: \(track.name)")
                PlayButton(size: 20).frame(width: 40, height: 44)
                if placement != .inline {
                    Button("Next", systemImage: "forward.fill") { player.next() }.labelStyle(.iconOnly).frame(width: 40, height: 44)
                }
            }
            .buttonStyle(.plain)
            .padding(.horizontal, 12)
        }
    }
}

struct PlayButton: View {
    @Environment(Player.self) private var player
    let size: CGFloat
    var color = Color.primary

    var body: some View {
        Button { player.toggle() } label: {
            Group {
                if player.isLoading && player.isPlaying {
                    ProgressView().tint(color)
                } else {
                    Image(systemName: player.isPlaying ? "pause.fill" : "play.fill").font(.system(size: size)).foregroundStyle(color)
                        .contentTransition(.symbolEffect(.replace))
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .contentShape(.rect)
        }
        .accessibilityLabel(player.isPlaying ? "Pause" : "Play")
    }
}

struct Chip: View {
    let title: String
    let isOn: Bool
    let action: () -> Void

    var body: some View {
        Button(title, action: action)
            .font(.subheadline.weight(.semibold))
            .padding(.horizontal, 17).frame(minHeight: 40)
            .background(isOn ? Color.white : .white.opacity(0.1), in: .capsule)
            .foregroundStyle(isOn ? .black : .white)
            .buttonStyle(.plain)
            .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

struct SectionTitle: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text).font(.title3.bold()).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityAddTraits(.isHeader)
    }
}

extension Player {
    var progress: Double { duration > 0 ? min(1, position / duration) : 0 }
}

extension Double {
    /// 75 → "1:15", 3723 → "1:02:03"
    var clock: String {
        let s = Int(self)
        return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
    }
}

/// A dark colour that suits the artwork, for page backgrounds.
@MainActor
enum Tint {
    private static var cache: [String: Color] = [:]

    static func of(_ track: Track?) async -> Color {
        guard let track, !track.needsMatch else { return .surface }
        if let hit = cache[track.id] { return hit }
        guard let image = await Pictures.load(track.thumbnail)?.cgImage else { return .surface }
        var pixel = [UInt8](repeating: 0, count: 4)
        guard let context = CGContext(data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(),
                                      bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return .surface }
        context.interpolationQuality = .medium
        context.draw(image, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        var (h, s, b, a): (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
        UIColor(red: CGFloat(pixel[0]) / 255, green: CGFloat(pixel[1]) / 255, blue: CGFloat(pixel[2]) / 255, alpha: 1)
            .getHue(&h, saturation: &s, brightness: &b, alpha: &a)
        let color = Color(hue: h, saturation: min(1, s * 1.5), brightness: min(0.42, max(0.24, b)))
        cache[track.id] = color
        return color
    }
}
