import AVFoundation
import Network
import YouTubeKit

/// Segment index of a fragmented MP4, read from its `sidx` box.
struct SegmentIndex: Equatable {
    struct Segment: Equatable { let offset: Int, length: Int, duration: Double }
    enum ParseError: Error, Equatable { case needsMoreData(Int), notFragmented }

    let initLength: Int
    let segments: [Segment]

    /// `data` is the beginning of the file. Throws `.needsMoreData` with the byte count required to finish.
    init(parsing data: Data) throws {
        let bytes = [UInt8](data)
        func uint(_ at: Int, _ count: Int) -> Int { bytes[at..<at + count].reduce(0) { $0 << 8 | Int($1) } }

        var box = 0
        while true {
            guard box + 8 <= bytes.count else { throw ParseError.needsMoreData(box + 8) }
            let size = uint(box, 4), type = bytes[(box + 4)..<(box + 8)]
            guard size >= 8, !type.elementsEqual("moof".utf8), !type.elementsEqual("mdat".utf8) else {
                throw ParseError.notFragmented
            }
            if type.elementsEqual("sidx".utf8) {
                guard box + size <= bytes.count else { throw ParseError.needsMoreData(box + size) }
                // version/flags(4) reference_ID(4) timescale(4) earliest_time first_offset reserved(2) count(2)
                let wide = size >= 32 && bytes[box + 8] != 0
                let field = wide ? 8 : 4
                let table = box + 20 + 2 * field + 4
                guard table <= box + size else { throw ParseError.notFragmented }
                let timescale = Double(uint(box + 16, 4)), count = uint(table - 2, 2)
                guard timescale > 0, count > 0, table + count * 12 <= box + size, bytes[box + 20 + field] < 0x80 else {
                    throw ParseError.notFragmented
                }
                var offset = box + size + uint(box + 20 + field, field)
                initLength = box
                segments = (0..<count).map { i in
                    let entry = table + i * 12
                    let length = uint(entry, 4) & 0x7fff_ffff
                    defer { offset += length }
                    return Segment(offset: offset, length: length, duration: Double(uint(entry + 4, 4)) / timescale)
                }
                return
            }
            box += size
        }
    }

    func playlist(for url: URL) -> String {
        let target = Int((segments.map(\.duration).max() ?? 1).rounded(.up))
        var lines = [
            "#EXTM3U", "#EXT-X-VERSION:7", "#EXT-X-TARGETDURATION:\(target)", "#EXT-X-PLAYLIST-TYPE:VOD",
            "#EXT-X-MAP:URI=\"\(url.absoluteString)\",BYTERANGE=\"\(initLength)@0\"",
        ]
        for s in segments {
            lines += ["#EXTINF:\(s.duration),", "#EXT-X-BYTERANGE:\(s.length)@\(s.offset)", url.absoluteString]
        }
        return (lines + ["#EXT-X-ENDLIST"]).joined(separator: "\n")
    }
}

/// Resolves a video ID to something AVPlayer can play as audio.
///
/// Playing YouTube's m4a directly makes AVPlayer report double the duration and stall on long videos,
/// so the audio is presented as an HLS playlist that points at byte ranges of the same file.
actor AudioStream {
    static let shared = AudioStream()

    enum Source: Sendable { case playlist(String), direct(URL) }
    enum StreamError: LocalizedError {
        case noAudio
        var errorDescription: String? { "No playable audio for this video." }
    }

    private var tasks: [String: (task: Task<Source, Error>, created: Date)] = [:]

    /// Cached, so calling this early for the next track makes the skip instant.
    func source(for id: String) async throws -> Source {
        // YouTube's URLs live about 6 hours.
        if let hit = tasks[id], hit.created.timeIntervalSinceNow > -4 * 3600 {
            return try await hit.task.value
        }
        let task = Task { try await Self.resolve(id) }
        tasks[id] = (task, .now)
        do { return try await task.value } catch {
            tasks[id] = nil
            throw error
        }
    }

    func forget(_ id: String) { tasks[id] = nil }

    // MARK: Preparing songs before they're tapped

    private var waiting: [String] = [], preparing = 0
    private static let network: NWPathMonitor = { let m = NWPathMonitor(); m.start(queue: .global(qos: .utility)); return m }()

    /// Gets songs ready that are likely to be played next. Only a few at a time: too many requests make YouTube slow down.
    func prepare(_ ids: [String]) {
        guard !Self.network.currentPath.isConstrained else { return } // Low Data Mode
        let new = ids.filter { id in tasks[id].map { $0.created.timeIntervalSinceNow < -4 * 3600 } ?? true }
        waiting = Array((new + waiting.filter { !new.contains($0) }).prefix(4))
        startWaiting()
    }

    private func startWaiting() {
        while preparing < 2, !waiting.isEmpty {
            let id = waiting.removeFirst()
            preparing += 1
            Task {
                if await !Gate.shared.isPaused {
                    await Gate.shared.pace()
                    _ = try? await source(for: id)
                }
                preparing -= 1
                startWaiting()
            }
        }
    }

    private static func resolve(_ id: String) async throws -> Source {
        let video = YouTube(videoID: id, methods: [.local])
        guard let stream = try await video.streams.filterAudioOnly()
            .filter({ $0.fileExtension == .m4a && $0.isNativelyPlayable }).highestAudioBitrateStream()
        else { throw StreamError.noAudio }
        // YouTube serves nothing until its pre-roll window has passed. This is most of the first-play delay.
        try await stream.waitUntilAvailable()

        var wanted = 64 * 1024
        for _ in 0..<4 {
            var request = URLRequest(url: stream.url)
            request.setValue("bytes=0-\(wanted - 1)", forHTTPHeaderField: "Range")
            let (data, response) = try await URLSession.shared.data(for: request)
            guard let code = (response as? HTTPURLResponse)?.statusCode, 200..<300 ~= code else {
                throw URLError(.badServerResponse)
            }
            do { return .playlist(try SegmentIndex(parsing: data).playlist(for: stream.url)) }
            catch SegmentIndex.ParseError.needsMoreData(let n) where n > wanted { wanted = n }
            catch { break }
        }
        return .direct(stream.url)
    }
}

/// Serves an in-memory playlist to AVPlayer. Keep a strong reference while the asset is in use.
final class PlaylistLoader: NSObject, AVAssetResourceLoaderDelegate {
    private let playlist: Data
    private init(_ playlist: String) { self.playlist = Data(playlist.utf8) }

    static func item(for source: AudioStream.Source) -> (item: AVPlayerItem, loader: PlaylistLoader?) {
        switch source {
        case .direct(let url): return (AVPlayerItem(url: url), nil)
        case .playlist(let text):
            let loader = PlaylistLoader(text)
            let asset = AVURLAsset(url: URL(string: "hum://track/audio.m3u8")!)
            asset.resourceLoader.setDelegate(loader, queue: .main)
            return (AVPlayerItem(asset: asset), loader)
        }
    }

    func resourceLoader(_ loader: AVAssetResourceLoader,
                        shouldWaitForLoadingOfRequestedResource request: AVAssetResourceLoadingRequest) -> Bool {
        request.contentInformationRequest?.contentType = "public.m3u-playlist"
        request.contentInformationRequest?.contentLength = Int64(playlist.count)
        request.contentInformationRequest?.isByteRangeAccessSupported = false
        request.dataRequest?.respond(with: playlist)
        request.finishLoading()
        return true
    }
}
