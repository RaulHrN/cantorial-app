import XCTest
import CantorialCore

/// Mirrors CifraImportTest of the Android app.
final class CifraImportTests: XCTestCase {
    func testDegreesFollowTheKey() {
        let g = Key(7, false)
        XCTAssertEqual(Degrees.of("C", g), "4")
        XCTAssertEqual(Degrees.of("D/F#", g), "5/7")
        XCTAssertEqual(Degrees.of("G7M", g), "1")
        XCTAssertEqual(Degrees.of("Em7", g), "6")
        XCTAssertEqual(Degrees.of("F", g), "b7")
        XCTAssertEqual(Degrees.of("Bb", g), "b3")
        XCTAssertEqual(Degrees.of("C#m7(b5)", g), "#4")
        XCTAssertNil(Degrees.of("palavra", g))
        let em = Key(4, true)
        XCTAssertEqual(Degrees.of("G", em), "b3")
        XCTAssertEqual(Degrees.of("B7", em), "5")
        XCTAssertEqual(Degrees.of("C", em), "b6")
    }

    func testDegreeLinesSitUnderTheirChords() {
        let g = Key(7, false)
        XCTAssertEqual(Degrees.lineFor("G              D/F#", g), "1              5/7")
        XCTAssertEqual(Degrees.lineFor("Intro: G  C  D", g), "       1  4  5")
        XCTAssertEqual(Degrees.lineFor("D/F# G", g), "5/7  1")
        XCTAssertEqual(Degrees.lineFor("C/E D", Key(1, false)), "7/b3 b2")
        XCTAssertNil(Degrees.lineFor("Quando olhei a terra ardendo", g))
        XCTAssertEqual(Degrees.summary("G  D/F#\nletra\nEm C G\nletra", g), ["G=1", "D/F#=5/7", "Em=6", "C=4"])
    }

    func testDegreesStayWhenTheSheetIsTransposed() {
        let sheet = "G      C      D/F#\nletra da música"
        let up = Chords.transpose(sheet, 2)
        let key = Chords.keyOf(sheet, 2)!
        XCTAssertEqual(Chords.keyName(key), "A")
        XCTAssertEqual(Degrees.summary(up, key), ["A=1", "D=4", "E/G#=5/7"])
    }

    func testKeyComesFromTheTomLineOrTheHarmonicField() {
        XCTAssertEqual(Chords.keyOf("Tom: D\nG  A  D\nletra").map(Chords.keyName), "D")
        XCTAssertEqual(Chords.keyOf("C  G  D  G\nletra\nEm  C  D  G").map(Chords.keyName), "G")
        XCTAssertEqual(Chords.keyOf("Am  F  C  G\nletra\nAm  E7  Am").map(Chords.keyName), "Am")
        XCTAssertEqual(Chords.keyOf("E  B  C#m  A\nletra").map(Chords.keyName), "E")
    }

    func testReadsPlainTextWithMetadata() {
        let raw = [
            "Título: Asa Branca",
            "Artista: Luiz Gonzaga",
            "Capotraste na 2ª casa",
            "Tom: G",
            "",
            "G              D/F#",
            "1              5/7",
            "Quando olhei a terra ardendo",
            "Em               C",
            "Qual fogueira de São João",
        ].joined(separator: "\n")
        let drafts = CifraImport.parse(raw)
        XCTAssertEqual(drafts.count, 1)
        let d = drafts[0]
        XCTAssertEqual(d.title, "Asa Branca")
        XCTAssertEqual(d.artist, "Luiz Gonzaga")
        XCTAssertEqual(d.capo, 2)
        XCTAssertEqual(d.text, "Tom: G\n\nG              D/F#\nQuando olhei a terra ardendo\nEm               C\nQual fogueira de São João")
        XCTAssertTrue(d.ready)
    }

    func testCapoIsReadInSeveralWays() {
        for (line, fret) in [("Capo: 3", 3), ("Capotraste: 1ª casa", 1), ("capo na 4", 4), ("Capo 5th fret", 5), ("CAPOTRASTE NA 7ª CASA", 7)] {
            XCTAssertEqual(CifraImport.parse("Artista: X\n\(line)\nletra da música").first?.capo, fret, line)
        }
        XCTAssertEqual(CifraImport.parse("Artista: X\nCapotraste: sem\nletra").first?.capo, 0)
    }

    func testReadsChordPro() {
        let raw = [
            "{title: Parabéns pra você}",
            "{artist: Tradicional}",
            "{capo: 2}",
            "{key: C}",
            "{start_of_chorus}",
            "[C]Parabéns pra vo[G]cê",
            "Nesta [G7]data que[C]rida",
            "{end_of_chorus}",
            "[F] [C] [G7] [C]",
        ].joined(separator: "\n")
        let d = CifraImport.parse(raw)[0]
        XCTAssertEqual(d.title, "Parabéns pra você")
        XCTAssertEqual(d.artist, "Tradicional")
        XCTAssertEqual(d.capo, 2)
        XCTAssertEqual(d.text.components(separatedBy: "\n"), [
            "Tom: C",
            "",
            "Refrão:",
            "C              G",
            "Parabéns pra você",
            "      G7      C",
            "Nesta data querida",
            "F C G7 C",
        ])
        XCTAssertEqual(Chords.transpose(d.text, 2).components(separatedBy: "\n")[3], "D              A")
    }

    func testChordProChordsThatCollideMoveRight() {
        XCTAssertEqual(CifraImport.expandInline("[Am][G]a"), ["Am G", "a"])
        XCTAssertEqual(CifraImport.expandInline("[C]    [F]"), ["C   F"])
        XCTAssertEqual(CifraImport.expandInline("Só letra"), ["Só letra"])
    }

    func testManySongsInOneChordProFile() {
        let drafts = CifraImport.parse("{t: Um}\n{artist: A}\n[C]letra um\n{new_song}\n{t: Dois}\n{artist: B}\n[G]letra dois")
        XCTAssertEqual(drafts.map(\.title), ["Um", "Dois"])
        XCTAssertEqual(drafts.map(\.artist), ["A", "B"])
    }

    func testFileNameFillsTitleAndArtist() {
        let d = CifraImport.parse("G  C\nletra", fileName: "Luiz Gonzaga - Asa Branca.txt")[0]
        XCTAssertEqual(d.title, "Asa Branca")
        XCTAssertEqual(d.artist, "Luiz Gonzaga")
        let only = CifraImport.parse("letra", fileName: "Asa_Branca.cho")[0]
        XCTAssertEqual(only.title, "Asa Branca")
        XCTAssertEqual(only.artist, "")
    }

    func testOnlyLyricsAndArtistAreRequired() {
        XCTAssertTrue(CifraImport.parse("Artista: Fulano\nUma letra sem acordes")[0].ready)
        XCTAssertEqual(CifraImport.parse("G  C\nletra")[0].problems, ["Falta o artista"])
        XCTAssertEqual(CifraImport.parse("Artista: X\nIntro: G  C  D\nRefrão:\nG  C  D")[0].problems, ["Falta a letra"])
        XCTAssertFalse(CifraImport.hasLyrics("E|---0---2---3---|\nB|---1---1---1---|"))
        XCTAssertTrue(CifraImport.hasLyrics("[C]Parabéns pra vo[G]cê"))
        XCTAssertTrue(CifraImport.parse("   \n\n").isEmpty)
    }

    func testNormalisesLineEndingsTabsAndOddSpaces() {
        XCTAssertEqual(CifraImport.normalize("\u{FEFF}C\tG  \r\nletra\r"), "C       G\nletra\n")
        XCTAssertEqual(CifraImport.normalize("a\u{00A0}b"), "a b")
    }

    func testOldSheetsWithoutCapoStillDecode() throws {
        let json = #"{"id":"x","title":"T","artist":"A","text":"G\nletra","transpose":2,"createdAt":0}"#
        let c = try JSONDecoder().decode(Cifra.self, from: Data(json.utf8))
        XCTAssertEqual(c.capo, 0)
        XCTAssertEqual(c.transpose, 2)
    }
}
