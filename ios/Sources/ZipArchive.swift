import Compression
import Foundation

/// Reads files out of a ZIP. iOS has no public API for it.
/// ponytail: no ZIP64 (files over 4 GB) and no encryption. Spotify's exports need neither.
struct ZipArchive {
    struct Entry { let name: String; fileprivate let method, packed, size, offset: Int }
    enum Failure: LocalizedError {
        case notAZip, damaged(String)
        var errorDescription: String? {
            switch self {
            case .notAZip: "This isn't a ZIP file Hum can open."
            case .damaged(let name): "“\(name)” in this ZIP is damaged. Try downloading it again."
            }
        }
    }

    let entries: [Entry]
    private let data: Data
    private static let largest = 300 << 20

    init(_ data: Data) throws {
        self.data = data
        func number(_ at: Int, _ bytes: Int) throws -> Int {
            guard at >= 0, at + bytes <= data.count else { throw Failure.notAZip }
            return (0..<bytes).reduce(0) { $0 | Int(data[data.startIndex + at + $1]) << (8 * $1) }
        }
        // The list of files is found from the end, before an optional comment.
        guard data.count >= 22 else { throw Failure.notAZip }
        var end = data.count - 22
        while try number(end, 4) != 0x0605_4b50 {
            end -= 1
            guard end >= max(0, data.count - 22 - 65_535) else { throw Failure.notAZip }
        }
        var at = try number(end + 16, 4), entries: [Entry] = []
        for _ in 0..<(try number(end + 10, 2)) {
            guard try number(at, 4) == 0x0201_4b50 else { throw Failure.notAZip }
            let nameLength = try number(at + 28, 2), start = data.startIndex + at + 46
            guard at + 46 + nameLength <= data.count else { throw Failure.notAZip }
            entries.append(Entry(name: String(decoding: data[start..<start + nameLength], as: UTF8.self), method: try number(at + 10, 2),
                                 packed: try number(at + 20, 4), size: try number(at + 24, 4), offset: try number(at + 42, 4)))
            at += 46 + nameLength + (try number(at + 30, 2)) + (try number(at + 32, 2))
        }
        self.entries = entries
    }

    func contents(of entry: Entry) throws -> Data {
        let damaged = Failure.damaged((entry.name as NSString).lastPathComponent)
        func number(_ at: Int) throws -> Int {
            guard at >= 0, at + 2 <= data.count else { throw damaged }
            return Int(data[data.startIndex + at]) | Int(data[data.startIndex + at + 1]) << 8
        }
        let start = entry.offset + 30 + (try number(entry.offset + 26)) + (try number(entry.offset + 28))
        guard entry.size <= Self.largest, start + entry.packed <= data.count else { throw damaged }
        let packed = data[(data.startIndex + start)..<(data.startIndex + start + entry.packed)]
        if entry.method == 0 { return Data(packed) }
        guard entry.method == 8 else { throw damaged }
        if entry.size == 0 { return Data() }
        var result = Data(count: entry.size)
        let written = result.withUnsafeMutableBytes { to in
            packed.withUnsafeBytes { from in
                compression_decode_buffer(to.baseAddress!.assumingMemoryBound(to: UInt8.self), entry.size,
                                          from.baseAddress!.assumingMemoryBound(to: UInt8.self), entry.packed, nil, COMPRESSION_ZLIB)
            }
        }
        guard written == entry.size else { throw damaged }
        return result
    }
}
