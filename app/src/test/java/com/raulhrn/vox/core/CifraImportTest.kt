package com.raulhrn.vox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CifraImportTest {
    @Test
    fun degreesFollowTheKey() {
        val g = Key(7, false)
        assertEquals("4", Degrees.of("C", g))
        assertEquals("5/7", Degrees.of("D/F#", g))
        assertEquals("1", Degrees.of("G7M", g))
        assertEquals("6", Degrees.of("Em7", g))
        assertEquals("b7", Degrees.of("F", g))
        assertEquals("b3", Degrees.of("Bb", g))
        assertEquals("#4", Degrees.of("C#m7(b5)", g))
        assertNull(Degrees.of("palavra", g))
        // Minor key: counted from its tonic over the major scale, as in Brazilian harmony books.
        val em = Key(4, true)
        assertEquals("b3", Degrees.of("G", em))
        assertEquals("5", Degrees.of("B7", em))
        assertEquals("b6", Degrees.of("C", em))
    }

    @Test
    fun degreeLinesSitUnderTheirChords() {
        val g = Key(7, false)
        assertEquals("1              5/7", Degrees.lineFor("G              D/F#", g))
        assertEquals("       1  4  5", Degrees.lineFor("Intro: G  C  D", g))
        assertEquals("5/7  1", Degrees.lineFor("D/F# G", g))
        // A degree longer than its chord pushes the next one right: they never touch.
        assertEquals("7/b3 b2", Degrees.lineFor("C/E D", Key(1, false)))
        assertNull(Degrees.lineFor("Quando olhei a terra ardendo", g))
        assertEquals(listOf("G=1", "D/F#=5/7", "Em=6", "C=4"), Degrees.summary("G  D/F#\nletra\nEm C G\nletra", g))
    }

    @Test
    fun degreesStayWhenTheSheetIsTransposed() {
        val sheet = "G      C      D/F#\nletra da música"
        val up = Chords.transpose(sheet, 2)
        val key = Chords.keyOf(sheet, 2)!!
        assertEquals("A", Chords.keyName(key))
        assertEquals(listOf("A=1", "D=4", "E/G#=5/7"), Degrees.summary(up, key))
    }

    @Test
    fun keyComesFromTheTomLineOrTheHarmonicField() {
        assertEquals("D", Chords.keyName(Chords.keyOf("Tom: D\nG  A  D\nletra")!!))
        // Starts on the IV but everything else says G.
        assertEquals("G", Chords.keyName(Chords.keyOf("C  G  D  G\nletra\nEm  C  D  G")!!))
        assertEquals("Am", Chords.keyName(Chords.keyOf("Am  F  C  G\nletra\nAm  E7  Am")!!))
        assertEquals("E", Chords.keyName(Chords.keyOf("E  B  C#m  A\nletra")!!))
    }

    @Test
    fun readsPlainTextWithMetadata() {
        val raw = """
            Título: Asa Branca
            Artista: Luiz Gonzaga
            Capotraste na 2ª casa
            Tom: G

            G              D/F#
            1              5/7
            Quando olhei a terra ardendo
            Em               C
            Qual fogueira de São João
        """.trimIndent()
        val d = CifraImport.parse(raw).single()
        assertEquals("Asa Branca", d.title)
        assertEquals("Luiz Gonzaga", d.artist)
        assertEquals(2, d.capo)
        assertEquals(
            "Tom: G\n\nG              D/F#\nQuando olhei a terra ardendo\nEm               C\nQual fogueira de São João",
            d.text,
        )
        assertTrue(d.ready)
    }

    @Test
    fun capoIsReadInSeveralWays() {
        for ((line, fret) in listOf("Capo: 3" to 3, "Capotraste: 1ª casa" to 1, "capo na 4" to 4, "Capo 5th fret" to 5, "CAPOTRASTE NA 7ª CASA" to 7)) {
            assertEquals(line, fret, CifraImport.parse("Artista: X\n$line\nletra da música").single().capo)
        }
        assertEquals(0, CifraImport.parse("Artista: X\nCapotraste: sem\nletra").single().capo)
    }

    @Test
    fun readsChordPro() {
        val raw = """
            {title: Parabéns pra você}
            {artist: Tradicional}
            {capo: 2}
            {key: C}
            {start_of_chorus}
            [C]Parabéns pra vo[G]cê
            Nesta [G7]data que[C]rida
            {end_of_chorus}
            [F] [C] [G7] [C]
        """.trimIndent()
        val d = CifraImport.parse(raw).single()
        assertEquals("Parabéns pra você", d.title)
        assertEquals("Tradicional", d.artist)
        assertEquals(2, d.capo)
        assertEquals(
            listOf(
                "Tom: C",
                "",
                "Refrão:",
                "C              G",
                "Parabéns pra você",
                "      G7      C",
                "Nesta data querida",
                "F C G7 C",
            ),
            d.text.split('\n'),
        )
        // The chords now sit above the lyrics, so the sheet transposes and shows degrees normally.
        assertEquals("D              A", Chords.transpose(d.text, 2).split('\n')[3])
    }

    @Test
    fun chordProChordsThatCollideMoveRight() {
        assertEquals(listOf("Am G", "a"), CifraImport.expandInline("[Am][G]a"))
        assertEquals(listOf("C   F"), CifraImport.expandInline("[C]    [F]"))
        assertEquals(listOf("Só letra"), CifraImport.expandInline("Só letra"))
    }

    @Test
    fun manySongsInOneChordProFile() {
        val raw = "{t: Um}\n{artist: A}\n[C]letra um\n{new_song}\n{t: Dois}\n{artist: B}\n[G]letra dois"
        val drafts = CifraImport.parse(raw)
        assertEquals(listOf("Um", "Dois"), drafts.map { it.title })
        assertEquals(listOf("A", "B"), drafts.map { it.artist })
    }

    @Test
    fun fileNameFillsTitleAndArtist() {
        val d = CifraImport.parse("G  C\nletra", "Luiz Gonzaga - Asa Branca.txt").single()
        assertEquals("Asa Branca", d.title)
        assertEquals("Luiz Gonzaga", d.artist)
        val only = CifraImport.parse("letra", "Asa_Branca.cho").single()
        assertEquals("Asa Branca", only.title)
        assertEquals("", only.artist)
    }

    @Test
    fun onlyArtistAndMusicAreRequired() {
        // Lyrics without chords, title or capo: fine.
        assertTrue(CifraImport.parse("Artista: Fulano\nUma letra sem acordes").single().ready)
        // No artist.
        assertEquals(listOf("Falta o artista"), CifraImport.parse("G  C\nletra").single().problems)
        // Chords but no lyrics: an arrangement, also fine.
        assertTrue(CifraImport.parse("Artista: X\nIntro: G  C  D\nRefrão:\nG | C | D").single().ready)
        // Neither lyrics nor chords.
        val empty = CifraImport.parse("Artista: X\nRefrão:\n(2x)").single()
        assertEquals(listOf("Falta a letra ou os acordes"), empty.problems)
        assertFalse(CifraImport.hasLyrics("E|---0---2---3---|\nB|---1---1---1---|"))
        assertTrue(CifraImport.hasLyrics("[C]Parabéns pra vo[G]cê"))
        assertTrue(CifraImport.parse("   \n\n").isEmpty())
    }

    @Test
    fun normalisesLineEndingsTabsAndOddSpaces() {
        assertEquals("C       G\nletra\n", CifraImport.normalize("\uFEFFC\tG  \r\nletra\r"))
        assertEquals("a b", CifraImport.normalize("a\u00A0b"))
    }

    /** The templates in modelos/ that users copy must keep importing cleanly. */
    @Test
    fun templatesImport() {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null && !java.io.File(dir, "modelos").isDirectory) dir = dir.parentFile
        val root = java.io.File(dir ?: return, "modelos")
        for (name in listOf("modelo-cifra.txt", "modelo-cifra.cho")) {
            val d = CifraImport.parse(java.io.File(root, name).readText(), name).single()
            assertEquals(name, "Asa Branca", d.title)
            assertEquals(name, "Luiz Gonzaga", d.artist)
            assertEquals(name, 2, d.capo)
            assertTrue(name, d.ready)
            assertEquals(name, "G", Chords.keyName(Chords.keyOf(d.text)!!))
            assertEquals(name, listOf("G=1", "D/F#=5/7", "Em=6", "C=4", "D7=5"), Degrees.summary(d.text, Chords.keyOf(d.text)!!))
        }
    }
}
