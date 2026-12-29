import SwiftUI
import UniformTypeIdentifiers

/// "Move from Spotify": get the file, choose what to bring, see what Hum found.
struct MoveView: View {
    private enum Step: Hashable { case pick, found }

    @Environment(Library.self) private var library
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var path: [Step] = []
    @State private var archive: SpotifyArchive?
    @State private var isChoosing = false
    @State private var isReading = false
    @State private var error: String?
    @State private var lists: Set<Int> = []
    @State private var wantsLiked = true
    @State private var wantsHistory = true
    @State private var leftOut: Set<String> = []

    var body: some View {
        NavigationStack(path: $path) {
            start
                .navigationDestination(for: Step.self) { step in
                    if let archive { if step == .pick { pick(archive) } else { found(archive) } }
                }
                .toolbar { ToolbarItem(placement: .topBarLeading) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.zip, .json], allowsMultipleSelection: true) { result in
            switch result {
            case .success(let files): read(files)
            case .failure(let failure): error = failure.localizedDescription
            }
        }
        .alert("Hum couldn't use this file", isPresented: Binding { error != nil } set: { if !$0 { error = nil } }) {} message: { Text(error ?? "") }
        .interactiveDismissDisabled(archive != nil)
    }

    private func read(_ files: [URL]) {
        isReading = true
        Task {
            defer { isReading = false }
            do {
                let read = try await Task.detached(priority: .userInitiated) { try SpotifyArchive(files: files) }.value
                (archive, lists, leftOut) = (read, Set(read.playlists.indices), [])
                (wantsLiked, wantsHistory) = (!read.liked.isEmpty, read.hasHistory)
                path = [.pick]
            } catch { self.error = error.localizedDescription }
        }
    }

    // MARK: 1. Get the file

    private var start: some View {
        MovePage(title: "Move from Spotify", note: "Bring your playlists, liked songs and taste.") {
            picture.padding(.vertical, 8)
            VStack(alignment: .leading, spacing: 17) {
                step(1, "Ask Spotify for your data", "Choose account data. Add streaming history if you want Hum to know you better.") {
                    Button { openURL(URL(string: "https://www.spotify.com/account/privacy/")!) } label: {
                        Label("Open the Spotify page", systemImage: "arrow.up.right.square").font(.subheadline.weight(.semibold)).frame(minHeight: 44).contentShape(.rect)
                    }
                    .foregroundStyle(.accent)
                }
                step(2, "Wait until it's ready", "This can take days. Spotify says how long.") {}
                step(3, "Choose the ZIP file here", "You don't need to open it first. If you got two, choose both.") {}
            }
            Label { Text("Hum reads only your music, never your address or payment details. The file stays on your phone.") } icon: { Image(systemName: "lock.fill").foregroundStyle(.accent) }
                .font(.footnote).padding(15).frame(maxWidth: .infinity, alignment: .leading).background(.white.opacity(0.07), in: .rect(cornerRadius: 20))
        } button: {
            Button { isChoosing = true } label: { MoveButton(title: isReading ? "Reading your file…" : "Choose ZIP file", isBusy: isReading) }.disabled(isReading)
        }
    }

    private var picture: some View {
        HStack(spacing: 18) {
            ZStack {
                ForEach(Array([Color.indigo, .pink, .orange].enumerated()), id: \.offset) { i, color in
                    RoundedRectangle(cornerRadius: 16).fill(color.gradient).frame(width: 84, height: 84)
                        .overlay { Image(systemName: ["moon.stars.fill", "heart.fill", "music.note"][i]).font(.title).foregroundStyle(.white.opacity(0.9)) }
                        .shadow(color: .black.opacity(0.4), radius: 10, y: 6).rotationEffect(.degrees([-11, -3, 7][i])).offset(x: CGFloat(i - 1) * 42)
                }
            }
            .frame(width: 180, height: 110)
            Image(systemName: "chevron.right").font(.title2.bold()).foregroundStyle(.secondary)
            HumMark().stroke(.white, style: StrokeStyle(lineWidth: 9, lineCap: .round, lineJoin: .round)).frame(width: 78, height: 78)
                .frame(width: 98, height: 98).background(.accent, in: .rect(cornerRadius: 25))
        }
        .frame(maxWidth: .infinity).accessibilityHidden(true)
    }

    private func step(_ number: Int, _ title: String, _ note: String, @ViewBuilder _ extra: () -> some View) -> some View {
        HStack(alignment: .top, spacing: 14) {
            Text("\(number)").font(.headline).frame(width: 32, height: 32).background(.white.opacity(0.11), in: .circle)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.headline)
                Text(note).font(.subheadline).foregroundStyle(.secondary)
                extra()
            }
            .padding(.top, 4)
        }
    }

    // MARK: 2. Choose

    private func pick(_ archive: SpotifyArchive) -> some View {
        let songs = Set(archive.playlists.indices.filter(lists.contains).flatMap { archive.playlists[$0].songs } + (wantsLiked ? archive.liked : [])).count
        let every = lists.count == archive.playlists.count
        return MovePage(title: "What comes along?", note: "You can bring the rest later.") {
            if !archive.liked.isEmpty { option("Liked songs", count(archive.liked.count), "heart.fill", .accent, $wantsLiked) }
            if archive.hasHistory, let years = archive.years {
                option("Listening history", (years.count == 1 ? "\(years.lowerBound.formatted(.number.grouping(.never)))" : "\(years.lowerBound.formatted(.number.grouping(.never))) to \(years.upperBound.formatted(.number.grouping(.never)))") + ". Only teaches Hum your taste.", "clock.fill", .blue, $wantsHistory)
            }
            if !archive.playlists.isEmpty {
                HStack {
                    SectionTitle("Playlists")
                    Button(every ? "Clear All" : "Select All") { lists = every ? [] : Set(archive.playlists.indices) }.font(.subheadline.weight(.semibold)).foregroundStyle(.accent)
                }
                .padding(.top, 8)
                LazyVStack(spacing: 4) {
                    ForEach(archive.playlists.indices, id: \.self) { i in
                        let isOn = lists.contains(i)
                        Button { if isOn { lists.remove(i) } else { lists.insert(i) } } label: {
                            row(archive.playlists[i].name, count(archive.playlists[i].songs.count), isOn) {
                                Image(systemName: "music.note.list").foregroundStyle(.white.opacity(0.9)).frame(width: 52, height: 52)
                                    .background([Color.orange, .indigo, .teal, .pink, .purple, .green][i % 6].gradient, in: .rect(cornerRadius: 11))
                            }
                        }
                        .accessibilityAddTraits(isOn ? .isSelected : [])
                    }
                }
            }
        } button: {
            let canMove = songs > 0 || wantsHistory
            Button { if wantsHistory { path.append(.found) } else { finish(archive) } } label: {
                MoveButton(title: songs > 0 ? "Move \(count(songs))" : wantsHistory ? "Move listening history" : "Pick something to move", isEnabled: canMove)
            }
            .disabled(!canMove)
        }
        .sensoryFeedback(.selection, trigger: lists)
    }

    private func count(_ songs: Int) -> String { songs == 1 ? "1 song" : "\(songs.formatted()) songs" }

    private func option(_ title: String, _ note: String, _ icon: String, _ color: Color, _ isOn: Binding<Bool>) -> some View {
        Button { isOn.wrappedValue.toggle() } label: {
            row(title, note, isOn.wrappedValue) { Image(systemName: icon).font(.title3).foregroundStyle(.white).frame(width: 56, height: 56).background(color, in: .rect(cornerRadius: 14)) }
                .padding(.leading, 11).padding(.trailing, 5).padding(.vertical, 5).background(.white.opacity(0.07), in: .rect(cornerRadius: 22))
        }
        .accessibilityAddTraits(isOn.wrappedValue ? .isSelected : [])
    }

    private func row(_ title: String, _ note: String, _ isOn: Bool, @ViewBuilder _ picture: () -> some View) -> some View {
        HStack(spacing: 13) {
            picture()
            VStack(alignment: .leading, spacing: 1) {
                Text(title).fontWeight(.semibold).lineLimit(1)
                Text(note).font(.footnote).foregroundStyle(.secondary)
            }
            .multilineTextAlignment(.leading)
            Spacer(minLength: 0)
            Check(isOn: isOn)
        }
        .padding(.vertical, 6).padding(.trailing, 8).contentShape(.rect)
    }

    // MARK: 3. What Hum found

    private func found(_ archive: SpotifyArchive) -> some View {
        MovePage(title: "Here's what Hum found", note: archive.years.map { "From your listening, " + ($0.count == 1 ? "" : "\($0.lowerBound.formatted(.number.grouping(.never))) to ") + "\($0.upperBound.formatted(.number.grouping(.never)))." } ?? "") {
            VStack(alignment: .leading, spacing: 3) {
                SectionTitle("Your top artists")
                Text("Moved on from someone? Tap to leave them out.").font(.subheadline).foregroundStyle(.secondary)
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 12, alignment: .top)], spacing: 16) {
                ForEach(archive.artists.prefix(9)) { artist in
                    let isOn = !leftOut.contains(artist.name)
                    Button { if isOn { leftOut.insert(artist.name) } else { leftOut.remove(artist.name) } } label: {
                        VStack(spacing: 2) {
                            ArtistPhoto(name: artist.name).frame(width: 100, height: 100).opacity(isOn ? 1 : 0.28).padding(.bottom, 6)
                            Text(artist.name).font(.subheadline.weight(.semibold)).strikethrough(!isOn).multilineTextAlignment(.center).lineLimit(2)
                            Text(isOn ? (artist.plays == 1 ? "1 play" : "\(artist.plays.formatted()) plays") : "Left out").font(.caption).foregroundStyle(.secondary)
                        }
                        .frame(maxWidth: .infinity).contentShape(.rect)
                    }
                    .accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            SectionTitle("Your most played").padding(.top, 8)
            ForEach(archive.top) { top in
                HStack {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(top.song.title).fontWeight(.semibold)
                        Text(top.song.artist).font(.footnote).foregroundStyle(.secondary)
                    }
                    .lineLimit(1)
                    Spacer()
                    Text(top.plays == 1 ? "1 play" : "\(top.plays.formatted()) plays").font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
                }
                .padding(.vertical, 3)
            }
            Text("This is a starting point. What you play in Hum slowly takes over.").font(.footnote).foregroundStyle(.secondary)
        } button: {
            Button { finish(archive) } label: { MoveButton(title: "Start listening") }
        }
        .sensoryFeedback(.selection, trigger: leftOut)
    }

    private func finish(_ archive: SpotifyArchive) {
        library.move(archive, playlists: lists, liked: wantsLiked, history: wantsHistory, leavingOut: leftOut)
        dismiss()
    }
}

private struct Check: View {
    let isOn: Bool
    var body: some View {
        Image(systemName: isOn ? "checkmark.circle.fill" : "circle").font(.title2).symbolRenderingMode(.palette)
            .foregroundStyle(isOn ? AnyShapeStyle(.black) : AnyShapeStyle(.secondary), .accent).accessibilityHidden(true)
    }
}

private struct MoveButton: View {
    let title: String
    var isEnabled = true
    var isBusy = false

    var body: some View {
        HStack(spacing: 10) {
            if isBusy { ProgressView().tint(.black) }
            Text(title).font(.headline)
        }
        .frame(maxWidth: 500, minHeight: 56)
        .background(isEnabled ? AnyShapeStyle(.white) : AnyShapeStyle(Color(white: 0.21)), in: .capsule).foregroundStyle(isEnabled ? .black : Color(white: 0.8))
    }
}

private struct MovePage<Content: View, Footer: View>: View {
    let title: String, note: String
    @ViewBuilder let content: Content
    @ViewBuilder let button: Footer

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 5) {
                    Text(title).font(.largeTitle.bold()).minimumScaleFactor(0.8).lineLimit(2).accessibilityAddTraits(.isHeader)
                    Text(note).foregroundStyle(.secondary)
                }
                content
            }
            .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20).padding(.bottom, 20)
        }
        .buttonStyle(.plain)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            button.buttonStyle(.plain).frame(maxWidth: .infinity).padding(.horizontal, 20).padding(.top, 26).padding(.bottom, 8)
                .background { LinearGradient(stops: [.init(color: .ground.opacity(0), location: 0), .init(color: .ground, location: 0.35)], startPoint: .top, endPoint: .bottom).ignoresSafeArea() }
        }
        .background(Color.ground)
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Lets the listener choose another video for a song that came from Spotify.
struct WrongSongView: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    @Environment(\.dismiss) private var dismiss
    let track: Track
    @State private var songs: [Track] = []
    @State private var choice: Track.ID?
    @State private var query = ""
    @State private var submitted: String?
    @State private var isLoading = true
    @State private var error: String?

    var body: some View {
        let wanted = library.wanted(for: track) ?? track
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text("Wrong song?").font(.title.bold()).accessibilityAddTraits(.isHeader)
                Text("On Spotify it was \(wanted.name) by \(wanted.by)\(wanted.duration > 0 ? ", " + wanted.duration.clock : ""). Pick the right one and Hum remembers it.")
                    .font(.subheadline).foregroundStyle(.secondary).padding(.bottom, 6)
                ForEach(songs.prefix(5)) { song in
                    let isOn = song.id == choice
                    Button { choice = song.id } label: {
                        HStack(spacing: 12) {
                            ArtworkFill(track: song).frame(width: 92, height: 52).clipShape(.rect(cornerRadius: 11))
                            VStack(alignment: .leading, spacing: 1) {
                                Text(song.name).fontWeight(.semibold)
                                Text("\(song.by), \(song.duration.clock)").font(.footnote).foregroundStyle(.secondary)
                                if let note = note(song, wanted) { Text(note).font(.footnote.weight(.semibold)).foregroundStyle(note == "Same length" ? AnyShapeStyle(.accent) : AnyShapeStyle(.secondary)) }
                            }
                            .lineLimit(1)
                            Spacer(minLength: 0)
                            Check(isOn: isOn)
                        }
                        .padding(10).background(isOn ? AnyShapeStyle(.accent.opacity(0.16)) : AnyShapeStyle(.white.opacity(0.06)), in: .rect(cornerRadius: 20)).contentShape(.rect)
                    }
                    .buttonStyle(.plain).accessibilityAddTraits(isOn ? .isSelected : [])
                }
                if isLoading { ProgressView().frame(maxWidth: .infinity).padding(30) }
                if let error { Text(error).foregroundStyle(.secondary) } else if !isLoading, songs.isEmpty { Text("Nothing found. Try other words.").foregroundStyle(.secondary) }
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass")
                    TextField("Search for another", text: $query).autocorrectionDisabled().submitLabel(.search).onSubmit { submitted = query }
                }
                .padding(.horizontal, 16).frame(minHeight: 48).background(.white.opacity(0.11), in: .capsule).padding(.top, 6)
            }
            .padding(20)
        }
        .safeAreaInset(edge: .bottom) {
            Button {
                if let song = songs.first(where: { $0.id == choice }) { player.correct(track, to: song) }
                dismiss()
            } label: { MoveButton(title: "Use this one", isEnabled: choice != nil) }
                .buttonStyle(.plain).disabled(choice == nil).frame(maxWidth: .infinity).padding(.horizontal, 20).padding(.bottom, 8)
        }
        .presentationDragIndicator(.visible)
        .task(id: submitted) {
            (isLoading, error) = (true, nil)
            do {
                let found = try await Matcher.candidates(for: wanted, query: submitted)
                guard !Task.isCancelled else { return }
                songs = found
                choice = found.contains { $0.id == track.id } ? track.id : found.first?.id
            } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
            isLoading = false
        }
    }

    private func note(_ song: Track, _ wanted: Track) -> String? {
        if let tag = song.tag { return "\(tag) version" }
        if wanted.duration > 0, abs(song.duration - wanted.duration) <= 3 { return "Same length" }
        return Taste.key(song.by).contains(Taste.key(wanted.leadArtist)) || Taste.key(song.title).contains(Taste.key(wanted.leadArtist)) ? nil : "Different artist"
    }
}
