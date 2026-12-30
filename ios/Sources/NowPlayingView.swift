import AVKit
import SwiftUI

struct NowPlayingView: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    @Environment(\.dismiss) private var dismiss
    @State private var showsQueue = false
    @State private var showsLyrics = false
    @State private var showsWaiting = false
    @State private var lyrics: Lyrics?
    @State private var tint = Color.surface

    var body: some View {
        if let track = player.current {
            VStack(spacing: 14) {
                topBar(track).padding(.horizontal, 14).padding(.top, 14)
                Spacer(minLength: 0)
                // The whole picture. YouTube's are wide, so filling a tall space would cut off the sides.
                ArtworkFill(track: track, large: true)
                    .aspectRatio(16 / 9, contentMode: .fit)
                    .clipShape(.rect(cornerRadius: 22))
                    .overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(.white.opacity(0.12)) }
                    .shadow(color: .black.opacity(0.45), radius: 26, y: 18)
                    .frame(maxWidth: 640).padding(.horizontal, 20)
                    .layoutPriority(-1)
                Spacer(minLength: 0)
                controls(track).padding(.horizontal, 24).padding(.bottom, 12).frame(maxWidth: 560)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { backdrop(track) }
            .foregroundStyle(.white)
            .buttonStyle(.plain)
            .animation(.easeInOut(duration: 0.4), value: track)
            .animation(.easeInOut(duration: 0.3), value: lyrics)
            .task(id: track.id) { tint = await Tint.of(track) }
            .task(id: [track.id, track.name, track.by]) {
                lyrics = nil
                let found = await LyricsStore.shared.lyrics(for: track)
                if Task.isCancelled { return }
                lyrics = found
                if found == nil { showsLyrics = false }
            }
            // Prepared songs start at once. Don't flash the message for them.
            .task(id: player.isLoading && player.isPlaying) {
                guard player.isLoading, player.isPlaying else { showsWaiting = false; return }
                try? await Task.sleep(for: .milliseconds(400))
                if !Task.isCancelled { showsWaiting = true }
            }
            .animation(.easeInOut(duration: 0.25), value: showsWaiting)
            .fullScreenCover(isPresented: $showsLyrics) {
                if let lyrics { LyricsView(lyrics: lyrics, track: track, tint: tint).id(track.id) } else { tint.overlay { ProgressView() }.ignoresSafeArea() }
            }
            .sheet(isPresented: $showsQueue) { QueueView() }
            .sheet(item: Bindable(player).fixing) { WrongSongView(track: $0) }
            .modifier(EditsNames())
            .presentationDragIndicator(.hidden)
        }
    }

    private func backdrop(_ track: Track) -> some View {
        ZStack(alignment: .top) {
            tint
            ArtworkFill(track: track).frame(height: 560).padding(-60).blur(radius: 60).saturation(1.4).opacity(0.75)
            LinearGradient(stops: [.init(color: .black.opacity(0.45), location: 0), .init(color: .clear, location: 0.2), .init(color: .clear, location: 0.32), .init(color: tint, location: 0.62)],
                           startPoint: .top, endPoint: .bottom)
        }
        .overlay(.black.opacity(0.12))
        .clipped().ignoresSafeArea()
    }

    private func topBar(_ track: Track) -> some View {
        HStack {
            Button { dismiss() } label: { Image(systemName: "chevron.down").frame(width: 44, height: 44) }
                .glassEffect(.regular.interactive(), in: .circle).accessibilityLabel("Close")
            Spacer()
            if let source = player.source {
                Text("Playing from \(source)").font(.footnote.weight(.semibold)).lineLimit(1).shadow(color: .black.opacity(0.6), radius: 4)
            }
            Spacer()
            Menu { TrackMenu(track: track) } label: { Image(systemName: "ellipsis").frame(width: 44, height: 44) }
                .glassEffect(.regular.interactive(), in: .circle).accessibilityLabel("More options")
        }
        .fontWeight(.semibold)
    }

    private func controls(_ track: Track) -> some View {
        VStack(spacing: 16) {
            if showsWaiting { ReadyCard(outgoing: player.outgoing).transition(.opacity) }
            else if let lyrics { LyricCard(lyrics: lyrics, track: track) { showsLyrics = true }.transition(.opacity) }
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 5) {
                    Text(track.name).font(.title.bold()).lineLimit(2).minimumScaleFactor(0.75)
                    Byline(track: track, color: .white.opacity(0.78)).font(.body)
                }
                Spacer(minLength: 0)
                Button { library.toggleLike(track) } label: {
                    Image(systemName: library.isLiked(track) ? "heart.fill" : "heart").font(.title3)
                        .foregroundStyle(library.isLiked(track) ? Color.accent : .white).symbolEffect(.bounce, value: library.isLiked(track))
                        .frame(width: 48, height: 48).background(.white.opacity(0.14), in: .circle)
                }
                .accessibilityLabel(library.isLiked(track) ? "Unlike" : "Like")
            }
            if let error = player.errorMessage { Text(error).font(.footnote).foregroundStyle(.accent) }
            Scrubber()
            HStack {
                toggle("Shuffle", "shuffle", isOn: player.queue.isShuffled) { player.toggleShuffle() }
                Spacer()
                Button { player.previous() } label: { Image(systemName: "backward.fill").font(.title).frame(width: 52, height: 52) }.accessibilityLabel("Previous")
                Spacer()
                PlayButton(size: 30, color: .black).frame(width: 66, height: 66).background(.white, in: .circle)
                Spacer()
                Button { player.next() } label: { Image(systemName: "forward.fill").font(.title).frame(width: 52, height: 52) }.accessibilityLabel("Next")
                Spacer()
                toggle("Repeat", player.repeatMode == .one ? "repeat.1" : "repeat", isOn: player.repeatMode != .off) {
                    switch player.repeatMode { case .off: player.repeatMode = .all; case .all: player.repeatMode = .one; case .one: player.repeatMode = .off }
                }
            }
            .padding(.horizontal, 12).frame(height: 84)
            .glassEffect(.regular, in: .capsule)
            HStack {
                tool("Speed") { Text(player.speed.formatted() + "x").font(.headline) } action: { showsQueue = true }
                tool(sleepLabel) { Image(systemName: player.sleep == .off ? "moon" : "moon.fill").font(.title3) } action: { showsQueue = true }
                VStack(spacing: 4) {
                    RoutePicker().frame(width: 30, height: 24)
                    Text("Speaker").font(.caption.weight(.semibold))
                }
                .frame(maxWidth: .infinity)
                tool("Up next") { Image(systemName: "list.bullet").font(.title3) } action: { showsQueue = true }
            }
        }
    }

    private var sleepLabel: String {
        switch player.sleep {
        case .off: "Sleep"
        case .endOfTrack: "End of track"
        case .minutes: "\(max(1, Int(((player.sleepsAt?.timeIntervalSinceNow ?? 0) / 60).rounded(.up)))) min left"
        }
    }

    private func toggle(_ label: String, _ icon: String, isOn: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: icon).font(.body.weight(.semibold)).foregroundStyle(isOn ? Color.accent : .white).frame(width: 44, height: 44) }
            .accessibilityLabel(label).accessibilityValue(isOn ? "On" : "Off")
    }

    private func tool(_ label: String, @ViewBuilder icon: () -> some View, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                icon().frame(height: 24)
                Text(label).font(.caption.weight(.semibold)).lineLimit(1)
            }
            .frame(maxWidth: .infinity, minHeight: 48).contentShape(.rect)
        }
    }
}

/// Shown while YouTube makes the first seconds wait.
private struct ReadyCard: View {
    let outgoing: Track?

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 1) {
                Text("Getting your song ready").font(.headline)
                Text(outgoing.map { "\($0.name) plays until then" } ?? "Just a few seconds").font(.subheadline).foregroundStyle(.white.opacity(0.75))
            }
            .lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            ProgressView().tint(.white)
        }
        .padding(.horizontal, 16).padding(.vertical, 11)
        .background(.black.opacity(0.35), in: .rect(cornerRadius: 20))
        .accessibilityElement(children: .combine)
    }
}

struct Scrubber: View {
    @Environment(Player.self) private var player
    @State private var dragged: Double?

    var body: some View {
        VStack(spacing: 0) {
            Slider(value: Binding { dragged ?? min(player.position, player.duration) } set: { dragged = $0 }, in: 0...max(player.duration, 1)) { editing in
                if !editing, let target = dragged { player.seek(to: target); dragged = nil }
            }
            .tint(.white)
            .accessibilityLabel("Position")
            .accessibilityValue(player.position.clock)
            HStack {
                Text((dragged ?? player.position).clock)
                Spacer()
                Text("-" + max(0, player.duration - (dragged ?? player.position)).clock)
            }
            .font(.footnote.monospacedDigit()).foregroundStyle(.white.opacity(0.75))
        }
    }
}

/// The system's AirPlay and Bluetooth picker.
private struct RoutePicker: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let view = AVRoutePickerView()
        view.tintColor = .white
        view.activeTintColor = UIColor(.accent)
        return view
    }
    func updateUIView(_ view: AVRoutePickerView, context: Context) {}
}

private struct QueueView: View {
    @Environment(Player.self) private var player

    var body: some View {
        @Bindable var player = player
        List {
            if let track = player.current {
                TrackRow(track: track) { player.toggle() }.padding(.top, 14)
            }
            VStack(alignment: .leading, spacing: 8) {
                Text("Speed").font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                Picker("Speed", selection: $player.speed) {
                    ForEach([0.75, 1, 1.25, 1.5, 2] as [Float], id: \.self) { Text($0.formatted() + "x").tag($0) }
                }
                .pickerStyle(.segmented).controlSize(.large)
                Text("Sleep timer").font(.subheadline.weight(.semibold)).foregroundStyle(.secondary).padding(.top, 8)
                Picker("Sleep timer", selection: $player.sleep) {
                    Text("Off").tag(Player.SleepTimer.off)
                    Text("15 min").tag(Player.SleepTimer.minutes(15))
                    Text("30 min").tag(Player.SleepTimer.minutes(30))
                    Text("End").tag(Player.SleepTimer.endOfTrack)
                }
                .pickerStyle(.segmented).controlSize(.large)
            }
            .plainRow()
            HStack {
                SectionTitle("Up next")
                if !player.queue.upcoming.isEmpty { Button("Clear") { player.clearUpcoming() }.buttonStyle(.borderless).fontWeight(.semibold) }
            }
            .plainRow().padding(.top, 8)
            ForEach(player.queue.upcoming) { entry in TrackRow(track: entry.track) { player.jump(to: entry) } }
                .onDelete { player.removeUpcoming($0) }
                .onMove { player.moveUpcoming($0, to: $1) }
            if player.queue.upcoming.isEmpty {
                Text("Similar songs play when this one ends.").font(.subheadline).foregroundStyle(.secondary).plainRow()
            } else {
                Text("Hold and drag to reorder. Swipe left to remove.").font(.footnote).foregroundStyle(.secondary).plainRow()
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .presentationDragIndicator(.visible)
        .presentationDetents([.fraction(0.92)])
    }
}

private extension View {
    func plainRow() -> some View {
        listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(EdgeInsets(top: 8, leading: 20, bottom: 8, trailing: 20))
    }
}
