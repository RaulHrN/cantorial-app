import XCTest
@testable import CantorialCore

final class ChordDetectorTests: XCTestCase {
    private let rate = 22050
    private static let detector = ChordDetector(sampleRate: 22050)
    private var random = TestRandom(4)

    /// A plucked string (or a struck one, for the piano): harmonics that fade at their own pace.
    private func strike(_ out: inout [Float], _ at: Int, _ midi: Int, piano: Bool, a4: Float) {
        let f0 = Double(Pitch.midiToHz(Float(midi), a4: a4))
        for h in 1...14 {
            let hd = Double(h)
            let f = f0 * hd * (1 + 0.0001 * hd * hd).squareRoot()
            if f > Double(rate) * 0.45 { break }
            let amp = piano ? exp(-0.55 * (hd - 1)) : abs(sin(Double.pi * hd * 0.18)) / hd * 1.8
            let decay = (piano ? 1.0 : 1.4) + 0.35 * hd
            let phase = hd * 1.7 + Double(midi)
            for i in at..<out.count {
                let t = Double(i - at) / Double(rate)
                out[i] += Float(0.05 * amp * exp(-decay * t) * sin(2 * Double.pi * f * t + phase))
            }
        }
    }

    private func play(_ chords: [[Int]], piano: Bool, a4: Float = 440) -> [Float] {
        var out: [Float] = []
        for notes in chords {
            var one = [Float](repeating: 0, count: Int(1.6 * Double(rate)))
            for (i, m) in notes.enumerated() { strike(&one, piano ? 0 : i * rate / 50, m, piano: piano, a4: a4) }
            out += one
        }
        for i in out.indices { out[i] += Float(0.001 * random.nextGaussian()) }
        return out
    }

    private func guitar(_ shape: String) -> [Int] {
        Guitar.notes(shape.map { $0 == "x" ? Guitar.muted : Int(String($0))! })
    }

    private func follow(_ audio: [Float], a4: Float = 440) -> ChordFollower {
        let detector = ChordDetectorTests.detector
        let follower = ChordFollower(historySize: 50)
        let size = detector.windowSize
        let padded = [Float](repeating: 0, count: size) + audio
        var end = 2048
        while end <= audio.count {
            let block = Array(padded[end..<(end + size)])
            let power = block.suffix(1024).reduce(0) { $0 + $1 * $1 }
            detector.detect(block, a4: a4)
            follower.update(detector, db: 10 * log10(power / 1024 + 1e-12), gateDb: -50, nowMs: Double(end) * 1000 / Double(rate))
            end += 2048
        }
        return follower
    }

    func testRecognisesGuitarChords() {
        let shapes = [
            "x32010": "C", "320003": "G", "xx0232": "D", "x02220": "A", "022100": "E", "133211": "F",
            "x02210": "Am", "022000": "Em", "xx0231": "Dm", "x24432": "Bm", "244222": "F#m",
            "x02020": "A7", "x02010": "Am7", "x32000": "C7M", "xx0233": "D4", "200232": "D/F#",
        ]
        for (shape, name) in shapes {
            XCTAssertEqual(follow(play([guitar(shape)], piano: false)).current?.symbol, name, shape)
        }
    }

    func testRecognisesPianoChordsInEveryKey() {
        let qualities = ["": [0, 4, 7], "m": [0, 3, 7], "7": [0, 4, 7, 10], "m7": [0, 3, 7, 10], "7M": [0, 4, 7, 11]]
        for root in 0..<12 {
            for (quality, intervals) in qualities {
                // Left hand on the root, right hand around middle C. A seventh above A5 may go unnoticed.
                let heard = follow(play([[36 + root] + intervals.map { 60 + (root + $0) % 12 }], piano: true)).current
                let parsed = heard.flatMap { Chords.parse($0.symbol) }
                XCTAssertEqual(parsed?.root, root, "\(root) \(quality)")
                XCTAssertEqual(parsed?.quality, quality, "\(root) \(quality)")
            }
        }
    }

    func testFollowsAProgression() {
        let shapes = ["320003", "x02210", "x32010", "xx0232", "320003"]
        XCTAssertEqual(follow(play(shapes.map(guitar), piano: false)).history.map(\.symbol), ["G", "Am", "C", "D", "G"])
    }

    func testFollowsTheTuningReference() {
        XCTAssertEqual(follow(play([guitar("022100")], piano: false, a4: 432), a4: 432).current?.symbol, "E")
    }

    func testSilenceNoiseAndASingleNoteAreNotChords() {
        let noise = (0..<(rate * 2)).map { _ in Float(0.1 * random.nextGaussian()) }
        XCTAssertNil(follow(noise).current)
        XCTAssertNil(follow([Float](repeating: 0, count: rate)).current)
        XCTAssertNil(follow(play([[57]], piano: true)).current)
    }

    func testTheLastChordStaysAfterTheSoundEnds() {
        let f = follow(play([guitar("x32010")], piano: false) + [Float](repeating: 0, count: rate * 2))
        XCTAssertEqual(f.current?.symbol, "C")
        XCTAssertFalse(f.sounding)
        XCTAssertEqual(f.history.count, 1)
    }
}
