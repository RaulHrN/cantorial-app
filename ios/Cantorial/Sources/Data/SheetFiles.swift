import Foundation
import UniformTypeIdentifiers

/// Reads chord sheet files picked in the Files app or opened with Cantorial.
enum SheetFiles {
    struct File {
        let text: String
        let name: String
    }

    /// Plain text and the ChordPro extensions.
    static var types: [UTType] {
        var out: [UTType] = [.plainText, .utf8PlainText, .text]
        for ext in ["cho", "chopro", "chordpro", "pro", "crd"] {
            if let t = UTType(filenameExtension: ext) { out.append(t) }
        }
        return out
    }

    /// Largest file read, far above any chord sheet.
    private static let maxBytes = 1 << 20

    static func read(_ url: URL) -> File? {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        guard let data = try? handle.read(upToCount: maxBytes) else { return nil }
        return File(text: decode(data), name: url.lastPathComponent)
    }

    /// UTF-8 when the bytes are valid UTF-8, otherwise Windows-1252 (old Brazilian .txt files).
    static func decode(_ data: Data) -> String {
        String(data: data, encoding: .utf8) ?? String(data: data, encoding: .windowsCP1252) ?? String(decoding: data, as: UTF8.self)
    }
}
