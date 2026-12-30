import AVFoundation
import Combine
import MediaPlayer
import Observation
import UIKit

@MainActor @Observable
final class Player {
    private(set) var queue = PlayQueue()
    private(set) var isPlaying = false
    private(set) var isLoading = false
    private(set) var position = 0.0
    private(set) var errorMessage: String?

    /// The previous song, while it keeps playing until the new one is ready.
    private(set) var outgoing: Track?
    private(set) var source: String?
    private(set) var sleepsAt: Date?
    var sleep = SleepTimer.off {
        didSet { if case .minutes(let m) = sleep { sleepsAt = .now + Double(m) * 60 } else { sleepsAt = nil } }
    }
    var speed: Float = 1 {
        didSet {
            player.defaultRate = speed
            if player.rate != 0 { player.rate = speed }
            publish()
        }
    }
    enum SleepTimer: Hashable { case off, minutes(Int), endOfTrack }

    var current: Track? { queue.current }
    var duration: Double { current?.duration ?? 0 }
    var repeatMode: PlayQueue.Repeat {
        get { queue.repeatMode }
        set { queue.repeatMode = newValue; prepareNext() }
    }

    @ObservationIgnored private let player = AVPlayer()
    @ObservationIgnored private let library: Library
    /// Chooses what follows when the queue ends.
    @ObservationIgnored var continuation: ((Track, [Track]) async -> [Track])?
    /// The song the audio player holds. Differs from `current` while a new one loads.
    @ObservationIgnored private var sounding: Track?
    @ObservationIgnored private var loader: PlaylistLoader?
    @ObservationIgnored private var loadTask: Task<Void, Never>?
    @ObservationIgnored private var subscriptions: Set<AnyCancellable> = []
    @ObservationIgnored private var itemSubscription: AnyCancellable?
    @ObservationIgnored private var consecutiveFailures = 0
    @ObservationIgnored private var startedAt = 0.0
    @ObservationIgnored private var isSeeking = false
    @ObservationIgnored private var artwork: (id: String, image: MPMediaItemArtwork)?

    init(library: Library) {
        self.library = library
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
        observePlayer()
        registerRemoteCommands()
    }

    // MARK: Controls

    func play(_ tracks: [Track], at index: Int = 0, from start: Double = 0, source: String? = nil) {
        guard tracks.indices.contains(index) else { return }
        queue.start(tracks, at: index)
        self.source = source
        consecutiveFailures = 0
        load(from: start)
    }

    func toggle() { isPlaying ? pause() : resume() }

    func pause() { isPlaying = false; player.pause(); rememberPosition(); publish() }

    func resume() {
        guard current != nil else { return }
        guard player.currentItem != nil || isLoading else { return load(from: position) }
        isPlaying = true
        try? AVAudioSession.sharedInstance().setActive(true)
        player.play()
        publish()
    }

    func next() { noteSkip(); consecutiveFailures = 0; advance(automatically: false) }

    /// Moving on in the first seconds says something about taste. Doing it while the song still loads doesn't.
    private func noteSkip() {
        if !isLoading, let track = current, let heard, heard > 1, heard < 20 { library.skipped(track) }
    }

    /// Gets songs ready in the background so they start at once when tapped.
    func prepare(_ tracks: some Sequence<Track>) {
        // Of songs without a video only the first is looked up. That changes the list, which then prepares it.
        if let first = tracks.first(where: { _ in true }), first.needsMatch {
            Task { _ = try? await Gate.$isOptional.withValue(true) { try await matched(first) } }
        }
        let ids = tracks.filter { !$0.needsMatch }.map(\.id)
        Task { await AudioStream.shared.prepare(ids) }
    }

    /// "Not for me": also leaves the queue, and stops if it's playing.
    func drop(where isUnwanted: (Track) -> Bool) {
        queue.removeUpcoming(IndexSet(queue.upcoming.indices.filter { isUnwanted(queue.upcoming[$0].track) }))
        if let current, isUnwanted(current) { advance(automatically: false) } else { prepareNext() }
    }

    func previous() {
        if position > 3 || queue.index == 0 { return seek(to: 0) }
        queue.goBack()
        load()
    }

    func seek(to seconds: Double) {
        position = min(max(0, seconds), duration)
        startedAt = position
        guard player.currentItem != nil, !isLoading else { return } // load() starts from `position`
        isSeeking = true
        player.seek(to: CMTime(seconds: position, preferredTimescale: 600)) { [weak self] finished in
            Task { @MainActor in
                guard finished, let self else { return }
                self.isSeeking = false
                self.publish()
            }
        }
    }

    func jump(to entry: PlayQueue.Entry) { noteSkip(); queue.jump(to: entry.id); load() }
    func toggleShuffle() { queue.toggleShuffle(); prepareNext() }
    func clearUpcoming() { queue.clearUpcoming() }
    func removeUpcoming(_ offsets: IndexSet) { queue.removeUpcoming(offsets); prepareNext() }
    func moveUpcoming(_ offsets: IndexSet, to index: Int) { queue.moveUpcoming(offsets, to: index); prepareNext() }

    func playNext(_ track: Track) {
        guard current != nil else { return play([track]) }
        queue.playNext(track)
        prepareNext()
    }

    func addToQueue(_ track: Track) {
        guard current != nil else { return play([track]) }
        queue.append([track])
        prepareNext()
    }

    // MARK: Loading

    private func load(from start: Double = 0) {
        guard let track = current else { return }
        loadTask?.cancel()
        itemSubscription = nil
        if let sounding, sounding != track, isPlaying, player.timeControlStatus == .playing {
            outgoing = sounding
        } else {
            stopSound()
        }
        (isPlaying, isLoading, isSeeking, position, errorMessage) = (true, true, false, start, nil)
        startedAt = start
        heard = 0
        try? AVAudioSession.sharedInstance().setActive(true)
        publish()

        // With no audio playing, iOS would suspend a backgrounded app before the next track is ready.
        let assertion = BackgroundAssertion()
        loadTask = Task {
            defer { assertion.end() }
            do {
                let track = try await matched(track)
                try Task.checkCancellation()
                let source = try await AudioStream.shared.source(for: track.id)
                try Task.checkCancellation()
                let (item, loader) = PlaylistLoader.item(for: source)
                self.loader = loader
                (sounding, outgoing) = (track, nil)
                observe(item)
                player.replaceCurrentItem(with: item)
                if position > 0 { await player.seek(to: CMTime(seconds: position, preferredTimescale: 600)) }
                try Task.checkCancellation()
                if isPlaying { player.play() }
                // Hold the assertion until sound is actually coming out.
                while isPlaying, player.timeControlStatus != .playing, item.status != .failed {
                    try await Task.sleep(for: .milliseconds(100))
                }
                library.played(track)
                await extendQueueIfNeeded()
                prepareNext()
            } catch is CancellationError {
            } catch {
                if !Task.isCancelled { failed(error) }
            }
        }
    }

    private func stopSound() {
        player.replaceCurrentItem(with: nil)
        (sounding, outgoing) = (nil, nil)
    }

    /// Songs from Spotify get their video the first time they're needed.
    private func matched(_ track: Track) async throws -> Track {
        guard track.needsMatch else { return track }
        let found = try await Matcher.find(track)
        library.match(track, with: found)
        queue.replace(track.id, with: found)
        return found
    }

    /// The song being corrected with "Wrong Song?".
    var fixing: Track?
    /// The song whose name is being edited.
    var renaming: Track?

    func rename(_ track: Track, to name: Names.Name?) {
        library.rename(track, to: name)
        publish() // the lock screen shows it too
    }

    func correct(_ track: Track, to video: Track) {
        guard let wanted = library.wanted(for: track) else { return }
        let found = Matcher.named(video, like: wanted), isPlaying = current?.id == track.id
        library.match(wanted, with: found)
        queue.replace(track.id, with: found)
        if isPlaying, found.id != track.id { load() } else { prepareNext() }
    }

    private func observe(_ item: AVPlayerItem) {
        itemSubscription = item.publisher(for: \.status).receive(on: DispatchQueue.main).sink { [weak self, weak item] status in
            MainActor.assumeIsolated {
                guard let self, let item, self.player.currentItem === item else { return }
                if status == .readyToPlay { self.isLoading = false; self.publish() }
                if status == .failed { self.failed(item.error ?? AudioStream.StreamError.noAudio) }
            }
        }
    }

    private func failed(_ error: Error) {
        guard let track = current else { return }
        loadTask?.cancel()
        consecutiveFailures += 1
        Diary.note("Playing \(track.id) failed (\(consecutiveFailures)): \(error)")
        let resumeAt = position
        Task {
            await AudioStream.shared.forget(track.id)
            guard current == track else { return }
            // Trying one song after another would only make YouTube's block last longer.
            if await Gate.shared.isPaused { consecutiveFailures = 5 }
            // Searching again for a song that isn't there gives the same answer.
            if error is Matcher.Failure { consecutiveFailures = max(consecutiveFailures, 2) }
            switch consecutiveFailures {
            case 1: load(from: resumeAt) // Usually an expired or throttled URL. A fresh one fixes it.
            case 2...4 where !queue.upcoming.isEmpty && (error as? URLError)?.code != .notConnectedToInternet:
                advance(automatically: false)
            default:
                stopSound()
                (isPlaying, isLoading) = (false, false)
                errorMessage = "Couldn't play “\(track.name)”. \(error.localizedDescription)"
                publish()
            }
        }
    }

    private func advance(automatically: Bool) {
        if automatically, sleep == .endOfTrack {
            sleep = .off
            pause()
            return seek(to: 0)
        }
        if queue.advance(automatically: automatically) { load() } else { pause(); seek(to: 0) }
    }

    /// Endless playback: when the last track starts, continue with YouTube's mix for it.
    private func extendQueueIfNeeded() async {
        guard queue.following == nil, let track = current, let more = await continuation?(track, queue.entries.map(\.track)),
              current == track, queue.following == nil else { return }
        queue.append(more)
    }

    private func prepareNext() {
        guard let next = queue.following, !isLoading else { return }
        Task {
            // The next song has to be ready in time, so this one is looked up early.
            if let next = try? await matched(next) { _ = try? await AudioStream.shared.source(for: next.id) }
        }
    }

    // MARK: System integration

    private func observePlayer() {
        player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 4), queue: .main) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self, !self.isSeeking, !self.isLoading, time.seconds.isFinite else { return }
                let step = time.seconds - self.position
                self.position = time.seconds
                self.countListening(step)
                if time.seconds > self.startedAt + 5 { self.consecutiveFailures = 0 }
                if abs(time.seconds - self.rememberedAt) > 5 { self.rememberPosition() }
                if let end = self.sleepsAt, end <= .now { self.sleep = .off; self.pause() }
            }
        }
        let center = NotificationCenter.default
        center.publisher(for: AVPlayerItem.didPlayToEndTimeNotification).receive(on: DispatchQueue.main).sink { [weak self] note in
            MainActor.assumeIsolated {
                // While the next song loads, the old one may reach its end.
                guard let self, note.object as? AVPlayerItem === self.player.currentItem else { return }
                if self.isLoading { self.outgoing = nil; return }
                if let track = self.current { self.library.finished(track) }
                self.advance(automatically: true)
            }
        }.store(in: &subscriptions)
        center.publisher(for: AVPlayerItem.failedToPlayToEndTimeNotification).receive(on: DispatchQueue.main).sink { [weak self] note in
            MainActor.assumeIsolated {
                guard let self, !self.isLoading, note.object as? AVPlayerItem === self.player.currentItem else { return }
                self.failed(note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error ?? AudioStream.StreamError.noAudio)
            }
        }.store(in: &subscriptions)
        // Phone calls, Siri, other apps.
        center.publisher(for: AVAudioSession.interruptionNotification).receive(on: DispatchQueue.main).sink { [weak self] note in
            MainActor.assumeIsolated {
                guard let self, let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
                if AVAudioSession.InterruptionType(rawValue: raw) == .began {
                    self.wasPlayingBeforeInterruption = self.isPlaying
                    self.pause()
                } else if self.wasPlayingBeforeInterruption,
                          let options = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt,
                          AVAudioSession.InterruptionOptions(rawValue: options).contains(.shouldResume) {
                    self.resume()
                }
            }
        }.store(in: &subscriptions)
        // Headphones unplugged or Bluetooth gone: don't blast the speaker.
        center.publisher(for: AVAudioSession.routeChangeNotification).receive(on: DispatchQueue.main).sink { [weak self] note in
            MainActor.assumeIsolated {
                guard let raw = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
                      AVAudioSession.RouteChangeReason(rawValue: raw) == .oldDeviceUnavailable else { return }
                self?.pause()
            }
        }.store(in: &subscriptions)
    }
    @ObservationIgnored private var wasPlayingBeforeInterruption = false

    // MARK: Resuming after a restart

    @ObservationIgnored private var rememberedAt = 0.0
    /// Seconds of the current track heard so far, or nil once it has been counted as a play.
    @ObservationIgnored private var heard: Double? = 0

    private func countListening(_ step: Double) {
        guard let total = heard, let track = current, step > 0, step < 2 else { return } // bigger steps are seeks
        heard = total + step
        if total + step >= min(30, track.duration / 2) { heard = nil; library.counted(track) }
    }

    private func rememberPosition() {
        guard let track = current else { return }
        rememberedAt = position
        UserDefaults.standard.set(["id": track.id, "position": position], forKey: "resume")
    }

    /// Where `track` was left, or 0 if something else played since or it was nearly over.
    func savedPosition(of track: Track) -> Double {
        guard let saved = UserDefaults.standard.dictionary(forKey: "resume"), saved["id"] as? String == track.id,
              let position = saved["position"] as? Double, position < track.duration - 10 else { return 0 }
        return position
    }

    private func registerRemoteCommands() {
        let commands = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ action: @escaping @MainActor (Player, MPRemoteCommandEvent) -> Void) {
            command.addTarget { [weak self] event in
                MainActor.assumeIsolated {
                    guard let self, self.current != nil else { return .noActionableNowPlayingItem }
                    action(self, event)
                    return .success
                }
            }
        }
        on(commands.playCommand) { p, _ in p.resume() }
        on(commands.pauseCommand) { p, _ in p.pause() }
        on(commands.togglePlayPauseCommand) { p, _ in p.toggle() }
        on(commands.nextTrackCommand) { p, _ in p.next() }
        on(commands.previousTrackCommand) { p, _ in p.previous() }
        on(commands.changePlaybackPositionCommand) { p, event in
            if let event = event as? MPChangePlaybackPositionCommandEvent { p.seek(to: event.positionTime) }
        }
    }

    /// Updates the lock screen and Control Center.
    private func publish() {
        guard let track = current else { return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.name,
            MPMediaItemPropertyArtist: track.by,
            MPMediaItemPropertyPlaybackDuration: track.duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: position,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying && !isLoading ? Double(speed) : 0.0,
        ]
        if artwork?.id == track.id { info[MPMediaItemPropertyArtwork] = artwork?.image } else { loadArtwork(for: track) }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func loadArtwork(for track: Track) {
        Task {
            guard let (data, _) = try? await URLSession.shared.data(from: track.thumbnail),
                  let image = UIImage(data: data), current == track, artwork?.id != track.id else { return }
            artwork = (track.id, Self.mediaArtwork(image))
            publish()
        }
    }

    // The system calls this closure off the main thread, so it must not inherit main-actor isolation.
    nonisolated private static func mediaArtwork(_ image: UIImage) -> MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: image.size) { _ in image }
    }
}

@MainActor
private final class BackgroundAssertion {
    private var id = UIBackgroundTaskIdentifier.invalid
    init() { id = UIApplication.shared.beginBackgroundTask { [weak self] in MainActor.assumeIsolated { self?.end() } } }
    func end() {
        guard id != .invalid else { return }
        UIApplication.shared.endBackgroundTask(id)
        id = .invalid
    }
}
