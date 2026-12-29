import SwiftUI

/// The line being sung, above the title in the player.
struct LyricCard: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    let lyrics: Lyrics
    let track: Track
    let open: () -> Void

    var body: some View {
        let follows = lyrics.hasTimes
        let index = follows ? lyrics.index(at: player.position + 0.2 - (library.lyricOffset(of: track) ?? 0)) : nil
        let next = lyrics.lines.dropFirst((index ?? -1) + 1).first { !$0.text.isEmpty }
        Button(action: open) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(index.map { lyrics.lines[$0].text } ?? (follows ? "♪" : "Read along")).font(.headline)
                    Text(next?.text ?? " ").font(.subheadline).foregroundStyle(.white.opacity(0.75))
                }
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
                Text("Lyrics").font(.footnote.weight(.semibold))
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold))
            }
            .padding(.leading, 16).padding(.trailing, 14).padding(.vertical, 11)
            .background(.black.opacity(0.35), in: .rect(cornerRadius: 20))
            .background(.ultraThinMaterial, in: .rect(cornerRadius: 20))
            .contentShape(.rect)
        }
        .accessibilityLabel("Open lyrics")
    }
}

struct LyricsView: View {
    @Environment(Player.self) private var player
    @Environment(Library.self) private var library
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let lyrics: Lyrics
    let track: Track
    let tint: Color
    @State private var follows = true
    @State private var followAgain: Task<Void, Never>?
    /// The listener said the lyrics are off, so the tools to line them up are shown.
    @State private var isAdjusting = false
    /// Waiting for a tap on the line being sung.
    @State private var isSyncing = false

    private var offset: Double? { library.lyricOffset(of: track) }
    private var index: Int? { lyrics.hasTimes ? lyrics.index(at: player.position + 0.2 - (offset ?? 0)) : nil }

    var body: some View {
        VStack(spacing: 0) {
            header.padding(.horizontal, 20).padding(.top, 8).padding(.bottom, 4)
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: lyrics.hasTimes ? 22 : 8) {
                        ForEach(lyrics.lines) { line in row(line).id(line.id) }
                        Text(lyrics.hasTimes ? "Lyrics from LRCLIB" : "These lyrics don't follow the song. From LRCLIB")
                            .font(.footnote).foregroundStyle(.white.opacity(0.6)).padding(.top, 20)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 24).padding(.top, 60).padding(.bottom, lyrics.hasTimes ? 260 : 60)
                }
                .scrollIndicators(.hidden)
                .mask(LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.09), .init(color: .black, location: 0.84), .init(color: .clear, location: 1)],
                                     startPoint: .top, endPoint: .bottom))
                .onAppear { if let index { proxy.scrollTo(index, anchor: .follow) } }
                .onChange(of: index) { if follows, !isSyncing { follow(proxy) } }
                .onScrollPhaseChange { _, phase in
                    // Reading ahead stops the following. It starts again a few seconds after the last touch.
                    if phase == .interacting { follows = false; followAgain?.cancel() }
                    if phase == .idle, !follows, !isSyncing {
                        followAgain = Task {
                            try? await Task.sleep(for: .seconds(3))
                            guard !Task.isCancelled else { return }
                            follows = true
                            follow(proxy)
                        }
                    }
                }
            }
            if lyrics.hasTimes { timing.padding(.horizontal, 24).padding(.bottom, 8) }
            controls.padding(.horizontal, 24).padding(.bottom, 12)
        }
        .frame(maxWidth: 640).frame(maxWidth: .infinity)
        .background { tint.overlay(.black.opacity(0.35)).ignoresSafeArea() }
        .foregroundStyle(.white)
        .buttonStyle(.plain)
        .onChange(of: track.id) { isAdjusting = false; isSyncing = false }
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false; followAgain?.cancel() }
    }

    private func follow(_ proxy: ScrollViewProxy) {
        guard let index else { return }
        withAnimation(reduceMotion ? nil : .smooth(duration: 0.45)) { proxy.scrollTo(index, anchor: .follow) }
    }

    @ViewBuilder private func row(_ line: Lyrics.Line) -> some View {
        if lyrics.hasTimes {
            Button { tap(line) } label: {
                Text(line.text).font(.title.bold()).multilineTextAlignment(.leading)
                    .foregroundStyle(.white.opacity(isSyncing || line.id == index ? 1 : 0.55))
                    .animation(.easeOut(duration: 0.25), value: index)
                    .frame(maxWidth: .infinity, minHeight: 34, alignment: .leading).contentShape(.rect)
            }
            .accessibilityLabel(line.text == "♪" ? "Music" : line.text)
            .accessibilityHint(isSyncing ? "Marks this line as being sung now" : "Plays from here")
            .accessibilityAddTraits(line.id == index ? .isSelected : [])
        } else {
            Text(line.text).font(.title3.weight(.semibold))
        }
    }

    private func tap(_ line: Lyrics.Line) {
        if isSyncing {
            // People tap a moment after they hear it.
            library.setLyricOffset(player.position - 0.3 - line.time, of: track)
            isSyncing = false
        } else {
            player.seek(to: line.time + (offset ?? 0))
        }
        follows = true
    }

    /// Lines up lyrics that were timed for another recording of the song.
    @ViewBuilder private var timing: some View {
        HStack(spacing: 8) {
            if isSyncing {
                Label("Tap the line you hear now", systemImage: "hand.tap.fill").frame(maxWidth: .infinity, alignment: .leading)
                if offset != nil { pill("Reset") { library.setLyricOffset(nil, of: track); isSyncing = false } }
                pill("Cancel") { isSyncing = false }
            } else if isAdjusting {
                pill("Earlier") { nudge(-0.5) }
                pill("Later") { nudge(0.5) }
                pill("Match") { isSyncing = true }
                Spacer(minLength: 0)
                pill("Done") { isAdjusting = false }
            } else {
                Spacer(minLength: 0)
                pill("Lyrics off?") { isAdjusting = true }
            }
        }
        .font(.footnote.weight(.semibold))
        .frame(minHeight: 40)
        .sensoryFeedback(.success, trigger: offset)
        .animation(.easeOut(duration: 0.2), value: isSyncing)
        .animation(.easeOut(duration: 0.2), value: isAdjusting)
    }

    /// "Earlier" shows the lines sooner.
    private func nudge(_ seconds: Double) { library.setLyricOffset((offset ?? 0) + seconds, of: track) }

    private func pill(_ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Text(title).lineLimit(1).fixedSize().padding(.horizontal, 13).frame(minHeight: 36).background(.white.opacity(0.14), in: .capsule).padding(.vertical, 4).contentShape(.rect) }
    }

    private var header: some View {
        HStack(spacing: 12) {
            Artwork(track: track).frame(width: 50)
            VStack(alignment: .leading, spacing: 2) {
                Text(track.name).font(.headline).accessibilityAddTraits(.isHeader)
                Text(track.by).font(.subheadline).foregroundStyle(.white.opacity(0.78))
            }
            .lineLimit(1)
            Spacer(minLength: 0)
            Button { dismiss() } label: { Image(systemName: "chevron.down").fontWeight(.semibold).frame(width: 44, height: 44) }
                .glassEffect(.regular.interactive(), in: .circle).accessibilityLabel("Close lyrics")
        }
    }

    private var controls: some View {
        VStack(spacing: 6) {
            Scrubber()
            HStack(spacing: 30) {
                Button { player.previous() } label: { Image(systemName: "backward.fill").font(.title).frame(width: 52, height: 52) }.accessibilityLabel("Previous")
                PlayButton(size: 30, color: .black).frame(width: 66, height: 66).background(.white, in: .circle)
                Button { player.next() } label: { Image(systemName: "forward.fill").font(.title).frame(width: 52, height: 52) }.accessibilityLabel("Next")
            }
        }
    }
}

private extension UnitPoint {
    static let follow = UnitPoint(x: 0, y: 0.3)
}
