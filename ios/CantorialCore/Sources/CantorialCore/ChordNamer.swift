import Foundation

/// A chord worked out from its notes, written the way Brazilian chord sheets do: "C", "Am7",
/// "D/F#", "G7M", "A4", "E7(#9)", "Bm7(b5)", "Dº". Mirrors ChordNamer of the Android app.
public struct ChordReading {
    /// Pitch class of the root (0 = C).
    public let root: Int
    public let quality: String
    /// Pitch class of the bass when it is not the root, otherwise -1.
    public let bass: Int
    /// Pitch classes of the notes, from the bass up.
    public let tones: [Int]
    /// Function of each of `tones` in the chord: "1", "b3", "5", "9".
    public let functions: [String]
    /// What was left out: "3ª", "5ª" or both.
    public let missing: [String]
    /// Lower is simpler, and more likely to be the name people use.
    public let cost: Float
    let minor: Bool

    /// The chord symbol, in letters like every chord sheet.
    public var symbol: String {
        spell(root, .letters) + quality + (bass >= 0 ? "/" + spell(bass, .letters) : "")
    }

    /// Name of a note of this chord, with the sharp or flat its place in the chord asks for.
    public func spell(_ pc: Int, _ naming: Naming) -> String {
        NoteNames.pitchClass(pc, naming, flats: flat(pc))
    }

    private static let natural = [0, 2, 4, 5, 7, 9, 11]
    private static let letters: [Character] = ["C", "D", "E", "F", "G", "A", "B"]

    private func flat(_ pc: Int) -> Bool {
        let rootFlat = Key(root, minor).prefersFlats
        guard pc != root, let i = tones.firstIndex(of: pc),
              let degree = Int(functions[i].drop { $0 == "b" || $0 == "#" }),
              let first = NoteNames.pitchClass(root, .letters, flats: rootFlat).first,
              let start = ChordReading.letters.firstIndex(of: first)
        else { return rootFlat }
        // The letter comes from the function (a third is two letters up), the accidental follows.
        switch floorMod(pc - ChordReading.natural[floorMod(start + degree - 1, 7)], 12) {
        case 1: return false
        case 11: return true
        default: return rootFlat // would need a double accidental
        }
    }
}

/// Names chords from their notes: every note is tried as the root and the simplest name wins.
public enum ChordNamer {
    private static let functionNames = ["1", "b9", "9", "b3", "3", "11", "b5", "5", "b13", "13", "b7", "7"]

    /// Possible names for the notes `midis`, the most usual first. Empty when they do not make a
    /// chord: fewer than two different notes, or two notes that are neither a third nor a fifth apart.
    public static func name(_ midis: [Int]) -> [ChordReading] {
        var tones: [Int] = []
        for m in midis.sorted() where !tones.contains(Pitch.pitchClass(m)) { tones.append(Pitch.pitchClass(m)) }
        if tones.count < 2 { return [] }
        let bass = tones[0]
        if tones.count == 2 {
            let gap = floorMod(tones[1] - tones[0], 12)
            if !(3...5).contains(min(gap, 12 - gap)) { return [] }
        }
        var out = tones.map { read($0, tones, bass) }
        // A chord over a bass that is not one of its notes: "F/G", "C/Bb".
        let upper = Array(tones.dropFirst())
        if upper.count >= 3 {
            for root in upper {
                let r = read(root, upper, root)
                if !r.missing.isEmpty { continue }
                let triad = r.quality.isEmpty || r.quality == "m"
                out.append(ChordReading(
                    root: root, quality: r.quality, bass: bass, tones: tones,
                    functions: [functionNames[floorMod(bass - root, 12)]] + r.functions, missing: [],
                    cost: r.cost + (triad ? 1.2 : 2), minor: r.minor
                ))
            }
        }
        // Stable order, as in Kotlin: equal costs keep the order they were tried in.
        let sorted = out.enumerated().sorted { ($0.element.cost, $0.offset) < ($1.element.cost, $1.offset) }.map(\.element)
        var seen = Set<String>()
        return sorted.filter { seen.insert($0.symbol).inserted }
    }

    private static func read(_ root: Int, _ tones: [Int], _ bass: Int) -> ChordReading {
        var functions = functionNames
        var has = [Bool](repeating: false, count: 12)
        for t in tones { has[floorMod(t - root, 12)] = true }
        let count = has.filter { $0 }.count
        var missing: [String] = []
        var tensions: [String] = []
        var cost: Float = 0
        func tension(_ interval: Int, _ name: String, _ c: Float) {
            functions[interval] = name
            tensions.append(name)
            cost += c
        }

        let major = has[4]
        let minor = has[3] && !major
        let sus4 = !major && !minor && has[5]
        let sus2 = !major && !minor && !sus4 && has[2]
        let seventh = has[10] || has[11]
        let flatFifth = has[6] && !has[7] && (minor || (major && !has[11]))
        let sharpFifth = has[8] && !has[7] && !flatFifth && major
        let fifth = has[7] || flatFifth || sharpFifth
        let dim7 = minor && flatFifth && has[9] && !seventh
        let halfDim = minor && flatFifth && has[10]
        if !major && !minor && !sus4 && !sus2 {
            missing.append("3ª")
            if count > 2 { cost += 2.5 }
        }
        if !fifth {
            missing.append("5ª")
            cost += 1
        }

        var q = minor && !dim7 ? "m" : ""
        if dim7 {
            q += "º"
            functions[9] = "bb7"
            cost += 0.3
        } else if has[10] {
            q += "7"
            cost += 0.2
        } else if has[11] {
            q += "7M"
            cost += minor ? 1 : 0.3
        } else if has[9] {
            q += "6"
            functions[9] = "6"
            cost += minor ? 0.7 : 0.5
        }
        if flatFifth && !dim7 {
            tensions.append("b5")
            cost += halfDim ? 0.6 : (minor ? 0.8 : 1.8)
        }
        if sharpFifth {
            tensions.append("#5")
            functions[8] = "#5"
            cost += 0.6
        }
        // Without a third or a seventh: the plain "4", "9" and "5" of the chord sheets.
        let plain = q.isEmpty && tensions.isEmpty
        if sus4 {
            functions[5] = "4"
            if plain { q += "4" } else { tensions.append("4") }
            cost += 0.9
        }
        if sus2 && !has[7] && count == 2 { cost += 5 }
        if has[2] {
            functions[2] = "9"
            if plain && !sus4 { q += "9" } else { tensions.append("9") }
            cost += sus2 ? 1.1 : 0.8
        }
        if has[7] && count == 2 { q += "5" }

        let altered: Float = minor ? 2.5 : 1.6
        if has[1] { tension(1, "b9", altered) }
        if has[3] && major { tension(3, "#9", 1.6) }
        if has[5] && !sus4 { tension(5, "11", minor ? 0.8 : 1.4) }
        if has[6] && !flatFifth { tension(6, "#11", altered) }
        if has[8] && !sharpFifth { tension(8, "b13", altered) }
        if has[9] && seventh { tension(9, "13", 1) }
        if has[10] && has[11] { tension(11, "7", 3) }

        if !tensions.isEmpty {
            q += "("
            for (i, t) in tensions.enumerated() {
                if i > 0 { q += t.first!.isNumber ? "/" : "," }
                q += t
            }
            q += ")"
        }
        let bassInterval = floorMod(bass - root, 12)
        switch bassInterval {
        case 0: break
        case 3, 4, 7: cost += 1
        case 6: cost += flatFifth ? 1 : 2
        case 8: cost += sharpFifth ? 1 : 2
        case 10, 11: cost += 1.3
        default: cost += 2
        }
        return ChordReading(
            root: root, quality: q, bass: bassInterval == 0 ? -1 : bass, tones: tones,
            functions: tones.map { functions[floorMod($0 - root, 12)] }, missing: missing, cost: cost, minor: minor || dim7
        )
    }
}

/// A guitar in standard tuning. Strings are indexed from the lowest: 0 = the 6th string (E).
public enum Guitar {
    public static let strings = 6
    public static let frets = 15
    public static let muted = -1
    public static let tuning = [40, 45, 50, 55, 59, 64]

    /// MIDI note of a string pressed at `fret` (0 = open).
    public static func note(_ string: Int, _ fret: Int) -> Int { tuning[string] + fret }

    /// The notes that sound, low string first, for the frets of the six strings.
    public static func notes(_ shape: [Int]) -> [Int] {
        shape.indices.filter { shape[$0] >= 0 }.map { note($0, shape[$0]) }
    }

    public static func name(_ shape: [Int]) -> [ChordReading] { ChordNamer.name(notes(shape)) }

    /// The shape as chord dictionaries write it: "x32010", with dashes when a fret has two digits.
    public static func text(_ shape: [Int]) -> String {
        shape.map { $0 < 0 ? "x" : String($0) }.joined(separator: shape.contains { $0 > 9 } ? "-" : "")
    }
}
