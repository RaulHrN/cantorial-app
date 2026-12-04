import Foundation

/// Turns imported text into chord sheets: plain text copied from chord sites or .txt files
/// (chords above the lyrics, optional "Título:", "Artista:", "Capotraste:" and "Tom:" lines) and
/// ChordPro files (.cho, .chopro, .pro, .crd: {title}, {artist}, {capo}, {key} and chords in
/// brackets inside the lyrics, which become chord lines above the lyrics).
///
/// Only the lyrics and the artist are required; title, chords and capo are optional.
/// Mirrors CifraImport of the Android app.
public enum CifraImport {
    /// A sheet read from a file or pasted text, still to be checked and saved.
    public struct Draft: Equatable, Identifiable {
        public let id = UUID()
        public var title: String
        public var artist: String
        public var capo: Int
        public var text: String

        public init(title: String, artist: String, capo: Int, text: String) {
            self.title = title
            self.artist = artist
            self.capo = capo
            self.text = text
        }

        /// What is missing before the sheet can be saved; empty when it is ready.
        public var problems: [String] {
            var out: [String] = []
            if artist.trimmingCharacters(in: .whitespaces).isEmpty { out.append("Falta o artista") }
            if !CifraImport.hasLyrics(text) { out.append("Falta a letra") }
            return out
        }

        public var ready: Bool { problems.isEmpty }

        public static func == (a: Draft, b: Draft) -> Bool {
            a.title == b.title && a.artist == b.artist && a.capo == b.capo && a.text == b.text
        }
    }

    private static func regex(_ pattern: String, _ caseless: Bool = false) -> NSRegularExpression {
        // The patterns are constants: a bad one is a programming error.
        try! NSRegularExpression(pattern: pattern, options: caseless ? [.caseInsensitive] : [])
    }

    private static let directive = regex("^\\s*\\{\\s*([A-Za-z_]+)\\s*(?:[:\\s]\\s*(.*?))?\\s*\\}\\s*$")
    private static let inline = regex("\\[([^\\[\\]]*)\\]")
    private static let titleLine = regex("^\\s*(?:t[ií]tulo|m[uú]sica|title|nome)\\s*[:\\-–]\\s*(.+?)\\s*$", true)
    private static let artistLine = regex("^\\s*(?:artista|int[eé]rprete|cantor|cantora|banda|grupo|artist|by)\\s*[:\\-–]\\s*(.+?)\\s*$", true)
    private static let capoLine = regex(
        "^\\s*(?:capo|capotraste)\\b[^0-9\\n]{0,24}?(\\d{1,2})\\s*(?:ª|a|º|o|th|st|nd|rd)?\\s*(?:casa|traste|fret)?\\s*\\)?\\.?\\s*$", true
    )
    private static let noCapo = regex("^\\s*(?:capo|capotraste)\\s*[:\\-]?\\s*(?:sem|nenhum|não|nao|no|none|-)\\s*\\.?\\s*$", true)
    private static let degreeToken = regex("^[b#♭♯]?[1-7](?:/[b#♭♯]?[1-7])?$")
    private static let tabLine = regex("^\\s*[EADGBe]\\s*[|:]?[-0-9|hpbr/\\\\~x ]{6,}$")

    /// Capture groups of a whole-string match, or nil.
    private static func match(_ re: NSRegularExpression, _ s: String) -> [String]? {
        let ns = s as NSString
        guard let m = re.firstMatch(in: s, range: NSRange(location: 0, length: ns.length)),
              m.range.location == 0, m.range.length == ns.length
        else { return nil }
        return (0..<m.numberOfRanges).map { i in
            let r = m.range(at: i)
            return r.location == NSNotFound ? "" : ns.substring(with: r)
        }
    }

    private static func hasLetters(_ s: String) -> Bool { s.contains { $0.isLetter } }

    /// Reads every sheet of `raw`; `fileName` fills in title and artist when the text has none.
    public static func parse(_ raw: String, fileName: String? = nil) -> [Draft] {
        let songs = splitSongs(normalize(raw))
        return songs.compactMap { song in
            if song.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return nil }
            let draft = isChordPro(song) ? fromChordPro(song) : fromPlain(song)
            return withFileName(draft, fileName)
        }
    }

    /// Line endings, tabs, odd spaces and the byte order mark made uniform.
    public static func normalize(_ raw: String) -> String {
        var s = raw
        if s.hasPrefix("\u{FEFF}") { s.removeFirst() }
        s = s.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\r", with: "\n")
        s = s.replacingOccurrences(of: "\u{00A0}", with: " ").replacingOccurrences(of: "\u{2007}", with: " ").replacingOccurrences(of: "\u{202F}", with: " ")
        return s.components(separatedBy: "\n").map { trimEnd(expandTabs($0)) }.joined(separator: "\n")
    }

    private static func trimEnd(_ s: String) -> String {
        var out = s
        while let last = out.last, last == " " || last == "\t" { out.removeLast() }
        return out
    }

    private static func expandTabs(_ line: String) -> String {
        if !line.contains("\t") { return line }
        var out = ""
        var count = 0
        for ch in line {
            if ch == "\t" {
                repeat {
                    out += " "
                    count += 1
                } while count % 8 != 0
            } else {
                out.append(ch)
                count += 1
            }
        }
        return out
    }

    private static func splitSongs(_ text: String) -> [String] {
        var out: [String] = []
        var current = ""
        for line in text.components(separatedBy: "\n") {
            if let d = match(directive, line), ["new_song", "ns"].contains(d[1].lowercased()) {
                out.append(current)
                current = ""
                continue
            }
            current += line + "\n"
        }
        out.append(current)
        return out
    }

    private static func withoutInline(_ line: String) -> String {
        let ns = line as NSString
        return inline.stringByReplacingMatches(in: line, range: NSRange(location: 0, length: ns.length), withTemplate: " ")
    }

    private static func isChordPro(_ text: String) -> Bool {
        var directives = 0
        var inlines = 0
        for line in text.components(separatedBy: "\n") {
            if match(directive, line) != nil { directives += 1 }
            if Chords.chordSpans(line).isEmpty && !Chords.inlineSpans(line).isEmpty && hasLetters(withoutInline(line)) { inlines += 1 }
        }
        return directives > 0 || inlines >= 2
    }

    // ChordPro

    private static func fromChordPro(_ text: String) -> Draft {
        var title = ""
        var artist = ""
        var subtitle = ""
        var capo = 0
        var key = ""
        var lines: [String] = []
        var inTab = false
        for line in text.components(separatedBy: "\n") {
            if let d = match(directive, line) {
                let value = d[2].trimmingCharacters(in: .whitespaces)
                switch d[1].lowercased() {
                case "title", "t": title = value
                case "artist": artist = value
                case "subtitle", "st", "su": subtitle = value
                case "capo": capo = Int(String(value.filter { $0.isASCII && $0.isNumber }.prefix(2))) ?? 0
                case "key": key = value
                case "comment", "c", "ci", "comment_italic", "cb", "comment_box", "highlight": if !value.isEmpty { lines.append(value) }
                case "start_of_chorus", "soc": lines.append(value.isEmpty ? "Refrão:" : value + ":")
                case "start_of_verse", "sov": if !value.isEmpty { lines.append(value + ":") }
                case "start_of_bridge", "sob": lines.append(value.isEmpty ? "Ponte:" : value + ":")
                case "start_of_tab", "sot": inTab = true
                case "end_of_tab", "eot": inTab = false
                case "chorus": lines.append("(Refrão)")
                default: break
                }
                continue
            }
            if inTab {
                lines.append(line)
                continue
            }
            if line.trimmingCharacters(in: .whitespaces).hasPrefix("#") { continue }
            lines += expandInline(line)
        }
        if artist.isEmpty { artist = subtitle }
        var body: [String] = []
        let hasTom = lines.contains { $0.trimmingCharacters(in: .whitespaces).lowercased().hasPrefix("tom:") }
        if !key.isEmpty && Chords.isChord(key) && !hasTom {
            body.append("Tom: " + key)
            body.append("")
        }
        body += lines
        return Draft(title: title, artist: artist, capo: min(max(capo, 0), 12), text: tidy(body))
    }

    /// A ChordPro line with chords in brackets becomes a chord line above the lyrics, each chord
    /// over the syllable it was written before. A line of chords only stays one line.
    public static func expandInline(_ line: String) -> [String] {
        let s = Array(line)
        var chords: [Character] = []
        var lyric: [Character] = []
        var found = false
        var i = 0
        while i < s.count {
            if s[i] == "[" {
                var j = i + 1
                while j < s.count, s[j] != "]", s[j] != "[" { j += 1 }
                if j < s.count, s[j] == "]" {
                    let name = String(s[(i + 1)..<j]).trimmingCharacters(in: .whitespaces)
                    if Chords.isChord(name) {
                        found = true
                        var col = lyric.count
                        if !chords.isEmpty && col <= chords.count { col = chords.count + 1 }
                        while chords.count < col { chords.append(" ") }
                        chords += Array(name)
                        i = j + 1
                        continue
                    }
                }
            }
            lyric.append(s[i])
            i += 1
        }
        if !found { return [line] }
        let words = trimEnd(String(lyric))
        return words.trimmingCharacters(in: .whitespaces).isEmpty ? [String(chords)] : [String(chords), words]
    }

    // Plain text

    private static func fromPlain(_ text: String) -> Draft {
        var title = ""
        var artist = ""
        var capo = 0
        var lines: [String] = []
        var head = true
        for line in text.components(separatedBy: "\n") {
            let t = line.trimmingCharacters(in: .whitespaces)
            if head && title.isEmpty, let m = match(titleLine, t) {
                title = m[1]
                continue
            }
            if head && artist.isEmpty, let m = match(artistLine, t) {
                artist = m[1]
                continue
            }
            if t.count <= 48 {
                if let m = match(capoLine, t) {
                    capo = Int(m[1]) ?? 0
                    continue
                }
                if match(noCapo, t) != nil { continue }
            }
            // Degree lines are worked out by the app, so ones that come with the text go.
            if isDegreeLine(t) { continue }
            if head && hasLetters(t) && match(titleLine, t) == nil && match(artistLine, t) == nil {
                head = !Chords.chordSpans(line).isEmpty || t.hasSuffix(":")
            }
            lines.append(line)
        }
        return Draft(title: title, artist: artist, capo: min(max(capo, 0), 12), text: tidy(lines))
    }

    private static func isDegreeLine(_ t: String) -> Bool {
        if t.isEmpty { return false }
        let tokens = t.split(whereSeparator: { $0 == " " }).map(String.init)
        return tokens.allSatisfy { match(degreeToken, $0) != nil || $0 == "|" } && tokens.contains { match(degreeToken, $0) != nil }
    }

    /// No blank lines at the ends and at most one blank line in a row.
    private static func tidy(_ lines: [String]) -> String {
        var out: [String] = []
        for l in lines {
            if l.trimmingCharacters(in: .whitespaces).isEmpty {
                if let last = out.last, !last.isEmpty { out.append("") }
            } else {
                out.append(trimEnd(l))
            }
        }
        while let last = out.last, last.isEmpty { out.removeLast() }
        return out.joined(separator: "\n")
    }

    /// "Artista - Música.txt" or "Música.txt" fill in what the text did not say.
    private static func withFileName(_ d: Draft, _ fileName: String?) -> Draft {
        guard let fileName, !fileName.trimmingCharacters(in: .whitespaces).isEmpty else { return d }
        var base = (fileName as NSString).lastPathComponent
        base = (base as NSString).deletingPathExtension.replacingOccurrences(of: "_", with: " ").trimmingCharacters(in: .whitespaces)
        if base.isEmpty { return d }
        var fileArtist = ""
        var fileTitle = base
        if let r = base.range(of: "\\s+[-–]\\s+", options: .regularExpression) {
            fileArtist = String(base[..<r.lowerBound]).trimmingCharacters(in: .whitespaces)
            fileTitle = String(base[r.upperBound...]).trimmingCharacters(in: .whitespaces)
        }
        var out = d
        if out.title.trimmingCharacters(in: .whitespaces).isEmpty { out.title = fileTitle }
        if out.artist.trimmingCharacters(in: .whitespaces).isEmpty { out.artist = fileArtist }
        return out
    }

    /// Whether the text has any lyrics: a line with words that is not a chord line, a section
    /// label ("Refrão:"), a tablature line or a key line.
    public static func hasLyrics(_ text: String) -> Bool {
        for line in text.components(separatedBy: "\n") {
            let t = line.trimmingCharacters(in: .whitespaces)
            if t.isEmpty || !hasLetters(t) { continue }
            if !Chords.chordSpans(line).isEmpty { continue }
            if match(tabLine, line) != nil { continue }
            let words = t.split(separator: " ").count
            if t.hasSuffix(":") && words <= 3 { continue }
            if t.hasPrefix("(") && t.hasSuffix(")") && words <= 3 { continue }
            if hasLetters(withoutInline(line)) { return true }
        }
        return false
    }
}
