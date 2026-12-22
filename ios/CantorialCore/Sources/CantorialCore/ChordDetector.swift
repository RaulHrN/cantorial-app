import Foundation

/// Recognises the chord sounding in a block of audio, whatever the instrument (guitar, piano).
/// Mirrors ChordDetector of the Android app.
///
/// The spectrum is explained as a sum of notes, each with its series of harmonics (non-negative
/// least squares), so the overtones of a low string are not taken for notes. The strength of the
/// twelve pitch classes is then compared with every chord of the vocabulary, and the lowest note
/// that is really there gives the inversion ("D/F#").
///
/// Not thread-safe: use one instance per thread.
public final class ChordDetector {
    /// A chord the detector knows. `profile` has unit length.
    public struct Known {
        public let root: Int
        public let quality: String
        let profile: [Float]
        let penalty: Float

        var minor: Bool { quality.hasPrefix("m") || quality == "º" }
    }

    /// Lowest note looked for: C2.
    public static let low = 36
    public static let noteCount = 56
    private static let perSemitone = 3
    private static let bandCount = 70 * perSemitone
    private static let reach = 12 * perSemitone
    private static let harmonics = 12
    private static let inharmonicity: Float = 0.0001
    private static let passes = 30

    // Found by measuring chords mixed from recordings of steel and nylon guitars and a piano.
    private static let decay: Float = 0.5
    private static let compression: Float = 0.48
    private static let floorShare: Float = 0.15
    private static let whitening: Float = 0.3
    private static let bassLevel: Float = 0.27
    private static let rootBonus: Float = 0.06
    private static let cut: Float = 0.05
    private static let evenness: Float = 0.65

    /// Every chord it can answer: quality, intervals from the root and how much better it must fit
    /// than a plain triad, in the twelve keys.
    public static let vocabulary: [Known] = {
        let qualities: [(String, [Int], Float)] = [
            ("", [0, 4, 7], 0),
            ("m", [0, 3, 7], 0),
            ("5", [0, 7], 0.02),
            ("7", [0, 4, 7, 10], 0.03),
            ("m7", [0, 3, 7, 10], 0.03),
            ("7M", [0, 4, 7, 11], 0.03),
            ("4", [0, 5, 7], 0.02),
            ("9", [0, 2, 7], 0.025),
            ("9", [0, 2, 4, 7], 0.04),
            ("m(9)", [0, 2, 3, 7], 0.045),
            ("6", [0, 4, 7, 9], 0.035),
            ("m6", [0, 3, 7, 9], 0.04),
            ("7(4)", [0, 5, 7, 10], 0.04),
            ("m7(b5)", [0, 3, 6, 10], 0.035),
            ("º", [0, 3, 6, 9], 0.035),
            ("m(b5)", [0, 3, 6], 0.03),
            ("(#5)", [0, 4, 8], 0.03),
            ("7(9)", [0, 2, 4, 7, 10], 0.07),
            ("m7(9)", [0, 2, 3, 7, 10], 0.07),
            ("7M(9)", [0, 2, 4, 7, 11], 0.07),
        ]
        return qualities.flatMap { quality, intervals, penalty in
            (0..<12).map { root in
                var profile = [Float](repeating: 0, count: 12)
                for i in intervals { profile[(root + i) % 12] = 1 / Float(intervals.count).squareRoot() }
                return Known(root: root, quality: quality, profile: profile, penalty: penalty)
            }
        }
    }()

    public let windowSize: Int
    /// Index in `vocabulary` of the last chord found, or -1.
    public private(set) var chord = -1
    /// Pitch class of the bass when it is not the root, otherwise -1.
    public private(set) var bass = -1
    /// How well the chord explains the sound, 0...1.
    public private(set) var confidence: Float = 0

    private var chroma = [Float](repeating: 0, count: 12)
    private var notes = [Float](repeating: 0, count: noteCount)
    private let fft: FFT
    private let hann: [Float]
    private var re: [Float]
    private var im: [Float]
    private var magnitude: [Float]
    private var bands = [Float](repeating: 0, count: bandCount)
    private var smooth = [Float](repeating: 0, count: bandCount)
    private var target = [Float](repeating: 0, count: noteCount)

    // Sparse map from FFT bins to bands of a third of a semitone.
    private var bandFrom: [Int] = []
    private var bandWeights: [[Float]] = []
    private var dictionary: [[Float]] = []
    private var gram: [[Float]] = []

    public init(sampleRate: Float, windowSize: Int = 8192) {
        self.windowSize = windowSize
        fft = FFT(size: windowSize)
        hann = (0..<windowSize).map { Float(0.5 - 0.5 * cos(2 * Double.pi * Double($0) / Double(windowSize))) }
        re = [Float](repeating: 0, count: windowSize)
        im = [Float](repeating: 0, count: windowSize)
        magnitude = [Float](repeating: 0, count: windowSize / 2)
        let binHz = sampleRate / Float(windowSize)
        for b in 0..<ChordDetector.bandCount {
            let centre = ChordDetector.bandHz(Float(b)) / binHz
            let reach = max(1, ChordDetector.bandHz(Float(b + 1)) / binHz - centre)
            let from = max(1, Int(centre - reach))
            let to = min(windowSize / 2 - 1, Int(centre + reach) + 1)
            bandFrom.append(from)
            bandWeights.append((from...to).map { max(0, 1 - abs(Float($0) - centre) / reach) })
        }
        for n in 0..<ChordDetector.noteCount { dictionary.append(noteShape(ChordDetector.low + n, binHz)) }
        gram = dictionary.map { a in dictionary.map { b in dot(a, b) } }
    }

    private static func bandHz(_ b: Float) -> Float {
        Pitch.midiToHz(Float(low - 1) + b / Float(perSemitone))
    }

    /// What a single note looks like in the bands: its harmonics, each fading a little more.
    private func noteShape(_ midi: Int, _ binHz: Float) -> [Float] {
        var spectrum = [Float](repeating: 0, count: windowSize / 2)
        let f0 = Pitch.midiToHz(Float(midi))
        for h in 1...ChordDetector.harmonics {
            let hf = Float(h)
            let at = f0 * hf * (1 + ChordDetector.inharmonicity * hf * hf).squareRoot() / binHz
            let amp = pow(ChordDetector.decay, hf - 1)
            let first = max(1, Int(at) - 2)
            let last = min(spectrum.count - 1, Int(at) + 3)
            if first > last { continue }
            for k in first...last { spectrum[k] += amp * ChordDetector.hannLobe(Float(k) - at) }
        }
        var shape = [Float](repeating: 0, count: ChordDetector.bandCount)
        toBands(spectrum, &shape)
        let norm = 1 / dot(shape, shape).squareRoot()
        return shape.map { $0 * norm }
    }

    private static func hannLobe(_ x: Float) -> Float {
        let a = abs(x)
        if a < 1e-4 { return 1 }
        if abs(a - 1) < 1e-4 { return 0.5 }
        if a >= 2 { return 0 }
        let p = Double.pi * Double(a)
        return Float(sin(p) / p / (1 - Double(a * a)))
    }

    private func toBands(_ spectrum: [Float], _ out: inout [Float]) {
        for b in 0..<ChordDetector.bandCount {
            let from = bandFrom[b]
            var s: Float = 0
            for (i, w) in bandWeights[b].enumerated() { s += w * spectrum[from + i] }
            out[b] = pow(s, ChordDetector.compression)
        }
    }

    private func dot(_ a: [Float], _ b: [Float]) -> Float {
        var s: Float = 0
        for i in a.indices { s += a[i] * b[i] }
        return s
    }

    /// Analyses `block` (`windowSize` samples, oldest first), with the A of the tuning at `a4` Hz.
    /// True when a chord was found; it is then in `chord`, `bass` and `confidence`.
    @discardableResult
    public func detect(_ block: [Float], a4: Float = 440) -> Bool {
        chord = -1
        bass = -1
        confidence = 0
        for i in 0..<windowSize {
            re[i] = block[i] * hann[i]
            im[i] = 0
        }
        fft.forward(&re, &im)
        for k in magnitude.indices { magnitude[k] = (re[k] * re[k] + im[k] * im[k]).squareRoot() }
        // Another tuning reference reads the spectrum a little higher or lower.
        let stretch = a4 / 440
        if stretch != 1 {
            for k in magnitude.indices { re[k] = magnitude[k] }
            let last = Float(magnitude.count - 1)
            for k in magnitude.indices {
                let at = min(last - 1, Float(k) * stretch)
                let i = Int(at)
                magnitude[k] = re[i] + (re[i + 1] - re[i]) * (at - Float(i))
            }
        }
        toBands(magnitude, &bands)
        whiten()
        solve()

        for i in 0..<12 { chroma[i] = 0 }
        for n in 0..<ChordDetector.noteCount {
            // Low notes are the bass and high ones are often leftover harmonics: both count less.
            let m = ChordDetector.low + n
            let weight: Float = m < 45 ? 0.7 : (m > 76 ? max(0.1, 1 - Float(m - 76) / 14) : 1)
            chroma[m % 12] += notes[n] * weight
        }
        let top = chroma.max() ?? 0
        if top <= 0 { return false }
        // Doubled notes add up; evening them out keeps the third and the seventh in the picture.
        for i in 0..<12 { chroma[i] = pow(max(0, chroma[i] / top - ChordDetector.cut), ChordDetector.evenness) }
        match()
        return chord >= 0
    }

    /// Evens out the timbre: every region of the spectrum is measured against its surroundings.
    private func whiten() {
        let count = ChordDetector.bandCount
        var sum: Float = 0
        var from = 0
        var to = 0
        var peak: Float = 0
        for b in 0..<count {
            while to < min(count, b + ChordDetector.reach + 1) { sum += bands[to]; to += 1 }
            while from < b - ChordDetector.reach { sum -= bands[from]; from += 1 }
            smooth[b] = sum / Float(to - from)
            peak = max(peak, smooth[b])
        }
        if peak <= 0 { return }
        for b in 0..<count {
            let floor = smooth[b]
            bands[b] = max(0, bands[b] - floor * ChordDetector.floorShare) / pow(floor + peak * 0.05, ChordDetector.whitening)
        }
    }

    /// Non-negative least squares by coordinate descent: how much of each note is in the sound.
    private func solve() {
        let count = ChordDetector.noteCount
        for n in 0..<count {
            target[n] = dot(dictionary[n], bands)
            notes[n] = 0
        }
        for _ in 0..<ChordDetector.passes {
            for n in 0..<count {
                var r = target[n]
                gram[n].withUnsafeBufferPointer { row in
                    for k in 0..<count { r -= row[k] * notes[k] }
                    notes[n] = max(0, notes[n] + r / row[n])
                }
            }
        }
    }

    private func match() {
        let norm = 1 / dot(chroma, chroma).squareRoot()
        // The lowest note with real weight. Chords usually stand on their root, which also tells
        // apart chords made of the same notes (Am7 and C6).
        let loudest = notes.max() ?? 0
        let lowIndex = notes.firstIndex { $0 >= loudest * ChordDetector.bassLevel } ?? 0
        let lowest = (ChordDetector.low + lowIndex) % 12
        var best: Float = 0
        for (i, c) in ChordDetector.vocabulary.enumerated() {
            var s: Float = c.root == lowest ? ChordDetector.rootBonus : 0
            for pc in 0..<12 { s += c.profile[pc] * chroma[pc] * norm }
            s -= c.penalty
            if s > best {
                best = s
                chord = i
            }
        }
        if chord < 0 { return }
        confidence = min(1, best)
        let c = ChordDetector.vocabulary[chord]
        if lowest != c.root && c.profile[lowest] > 0 { bass = lowest }
    }
}

/// Steadies the detector's block-by-block answers into the chord a person would say is sounding,
/// and keeps the sequence of chords played. Mirrors ChordFollower of the Android app.
public final class ChordFollower {
    /// A chord heard: index in `ChordDetector.vocabulary` and bass note (-1 = the root).
    public struct Heard: Hashable {
        public let chord: Int
        public let bass: Int

        private static let degrees = ["1", "b2", "2", "b3", "3", "4", "b5", "5", "#5", "6", "b7", "7"]
        private var known: ChordDetector.Known { ChordDetector.vocabulary[chord] }

        /// Pitch classes from the bass up.
        public var tones: [Int] {
            let from = bass >= 0 ? bass : known.root
            return (0..<12).map { (from + $0) % 12 }.filter { known.profile[$0] > 0 }
        }

        /// The same chord as the fretboard would name it, for the symbol and the spelling of its notes.
        private var reading: ChordReading {
            let tones = self.tones
            return ChordReading(
                root: known.root, quality: known.quality, bass: bass, tones: tones,
                functions: tones.map { Heard.degrees[floorMod($0 - known.root, 12)] }, missing: [], cost: 0, minor: known.minor
            )
        }

        public var symbol: String { reading.symbol }

        public func spell(_ pc: Int, _ naming: Naming) -> String { reading.spell(pc, naming) }
    }

    private static let window = 5
    private static let majority = 3
    private static let holdMs = 700.0
    private static let settleMs = 700.0
    private static let logMs = 250.0
    private static let minConfidence: Float = 0.85

    /// The chord sounding now, or the last one heard.
    public private(set) var current: Heard?
    /// False once the sound has died away.
    public private(set) var sounding = false
    public private(set) var history: [Heard] = []

    private let historySize: Int
    private var votes: [Heard?] = []
    private var since = 0.0
    private var logged = false
    private var lastHeard = 0.0
    private var lastAttack = 0.0
    private var quietest: Float = 0

    public init(historySize: Int = 8) { self.historySize = historySize }

    public func clear() { history.removeAll() }

    /// Takes one answer of `detector` for a block of level `db`; blocks below `gateDb` are silence.
    public func update(_ detector: ChordDetector, db: Float, gateDb: Float, nowMs: Double) {
        let ok = db > gateDb && detector.chord >= 0 && detector.confidence >= ChordFollower.minConfidence
        update(ok ? Heard(chord: detector.chord, bass: detector.bass) : nil, db: db, nowMs: nowMs)
    }

    func update(_ heard: Heard?, db: Float, nowMs: Double) {
        // An attack: clearly louder than a moment ago.
        if db > quietest + 4 {
            lastAttack = nowMs
            quietest = db
        } else {
            quietest = min(db, quietest + 0.5)
        }
        votes.append(heard)
        if votes.count > ChordFollower.window { votes.removeFirst() }
        if heard != nil { lastHeard = nowMs }
        if nowMs - lastHeard > ChordFollower.holdMs { sounding = false }

        // More than half of the votes, so there is at most one leader.
        let next = votes.compactMap { $0 }.first { v in votes.filter { $0 == v }.count >= ChordFollower.majority }
        if let next, next != current || !sounding {
            // A chord that fades loses notes one by one; that is not a new chord.
            let fading = sounding && nowMs - lastAttack > ChordFollower.settleMs
                && Set(next.tones).isSubset(of: Set(current?.tones ?? []))
            if !fading {
                current = next
                sounding = true
                since = nowMs
                logged = false
            }
        }
        if sounding, !logged, let current, nowMs - since >= ChordFollower.logMs {
            logged = true
            history.append(current)
            if history.count > historySize { history.removeFirst() }
        }
    }
}
