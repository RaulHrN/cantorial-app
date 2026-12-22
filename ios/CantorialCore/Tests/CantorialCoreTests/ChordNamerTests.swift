import XCTest
@testable import CantorialCore

final class ChordNamerTests: XCTestCase {
    private func frets(_ shape: String) -> [Int] { shape.map { $0 == "x" ? Guitar.muted : Int(String($0))! } }

    private func best(_ shape: String) -> ChordReading { Guitar.name(frets(shape))[0] }

    func testNamesCommonGuitarShapes() {
        let shapes = [
            "x32010": "C", "320003": "G", "xx0232": "D", "x02220": "A", "022100": "E",
            "x02210": "Am", "022000": "Em", "xx0231": "Dm",
            "133211": "F", "133111": "Fm", "x24432": "Bm", "244222": "F#m", "x46654": "C#m",
            "466544": "Ab", "466444": "G#m", "x68886": "Eb", "x13331": "Bb",
            "x02020": "A7", "x21202": "B7", "020000": "Em7", "x02010": "Am7", "x32000": "C7M",
            "xx0222": "D7M", "320000": "G6", "x02212": "Am6", "x2323x": "Bm7(b5)", "xx0101": "Dº",
            "xx0233": "D4", "x02230": "A4", "xx0230": "D9", "x32030": "C9", "020200": "E7(4)",
            "076780": "E7(#9)", "x03211": "F/A",
            "200232": "D/F#", "x20033": "G/B", "332010": "C/G", "032010": "C/E", "x42220": "A/C#",
            "3x2210": "Am/G", "3x3211": "F/G", "x1x010": "C/Bb",
        ]
        for (shape, name) in shapes { XCTAssertEqual(best(shape).symbol, name, shape) }
    }

    func testEveryNameCanBeReadBackByTheChordSheets() {
        for mask in 1..<4096 {
            for r in ChordNamer.name((0..<12).filter { mask >> $0 & 1 == 1 }.map { 60 + $0 }) {
                let parsed = Chords.parse(r.symbol)
                XCTAssertEqual(parsed?.root, r.root, r.symbol)
                XCTAssertEqual(parsed?.bass, r.bass, r.symbol)
            }
        }
    }

    func testTheBassDecidesBetweenNamesOfTheSameNotes() {
        XCTAssertEqual(ChordNamer.name([48, 64, 67, 69])[0].symbol, "C6")
        XCTAssertEqual(ChordNamer.name([45, 60, 64, 67])[0].symbol, "Am7")
    }

    func testSpellsTheNotesByTheirPlaceInTheChord() {
        func notes(_ shape: String) -> [String] {
            let r = best(shape)
            return r.tones.map { r.spell($0, .letters) }
        }
        XCTAssertEqual(notes("200232"), ["F#", "A", "D"])
        XCTAssertEqual(notes("x35543"), ["C", "G", "Eb"])
        XCTAssertEqual(notes("x3231x"), ["C", "E", "Bb"])
        XCTAssertEqual(best("x3231x").functions, ["1", "3", "b7"])
        XCTAssertEqual(best("x3231x").missing, ["5ª"])
    }

    func testTooFewNotesAreNotAChord() {
        XCTAssertTrue(ChordNamer.name([]).isEmpty)
        XCTAssertTrue(ChordNamer.name([40, 52]).isEmpty)
        XCTAssertTrue(ChordNamer.name([40, 42]).isEmpty)
        XCTAssertEqual(ChordNamer.name([40, 47, 52])[0].symbol, "E5")
    }

    func testWritesTheShape() {
        XCTAssertEqual(Guitar.text(frets("x32010")), "x32010")
        XCTAssertEqual(Guitar.text([-1, 12, 14, 14, 13, 12]), "x-12-14-14-13-12")
    }
}
