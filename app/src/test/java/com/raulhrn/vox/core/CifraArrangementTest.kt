package com.raulhrn.vox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Arrangement sheets (chord maps with sections and BPM, no lyrics), like the ones used by the
 * worship band: the real files in test/resources/cifras must import, show and transpose.
 */
class CifraArrangementTest {
    private val files: List<File> =
        File(javaClass.getResource("/cifras")!!.toURI()).listFiles()!!.filter { it.isFile }.sortedBy { it.name }

    @Test
    fun everyRealFileIsReadyToImport() {
        assertTrue(files.size >= 8)
        for (f in files) {
            val d = CifraImport.parse(f.readText(), f.name).single()
            assertTrue("${f.name}: ${d.problems}", d.ready)
            assertTrue(f.name, d.title.isNotBlank())
            assertTrue(f.name, Chords.chords(d.text).size > 10)
        }
    }

    @Test
    fun keysComeFromTheTomLine() {
        val keys = files.associate { f ->
            val d = CifraImport.parse(f.readText(), f.name).single()
            d.title to Chords.keyName(Chords.keyOf(d.text)!!)
        }
        assertEquals("D", keys["Só Tu És Santo"])
        assertEquals("E", keys["Somos Um"])
        assertEquals("Bbm", keys["Canção Eterna"])
        assertEquals("Bm", keys["Meia Noite"])
    }

    @Test
    fun barLinesKeepTheirChordsAndDegrees() {
        val line = "Bm7(11)/F# | A4/E | G6(9)/D"
        assertEquals(listOf("Bm7(11)/F#", "A4/E", "G6(9)/D"), Chords.chords(line))
        assertEquals("6/3          5/2    4/1", Degrees.lineFor(line, Key(2, false)))
        assertEquals("Em7 | D/F# | G | A (2x)", Chords.transpose("Em7 | D/F# | G | A (2x)", 12))
        assertEquals("F#m7 | E/G# | A | B (2x)", Chords.transpose("Em7 | D/F# | G | A (2x)", 2))
    }

    /** Every sheet, in every key, through everything the sheet screen works out. */
    @Test
    fun everyFileTransposesInEveryKey() {
        for (f in files) {
            val d = CifraImport.parse(f.readText(), f.name).single()
            for (shift in -12..12) {
                val text = Chords.transpose(d.text, shift)
                val key = Chords.keyOf(d.text, shift)!!
                for (line in text.lines()) Degrees.lineFor(line, key)
                assertTrue(Degrees.summary(text, key).isNotEmpty())
            }
        }
    }

    @Test
    fun arrangementWithoutAnyTextLine() {
        val d = CifraImport.parse("Artista: MORADA\nTom: D\n\nIntro:\nD9 | G6(9)\n\nRefrão 2x:\nBm7(11)/F# | A4/E | G6(9)/D").single()
        assertTrue(d.problems.toString(), d.ready)
        assertEquals(false, CifraImport.hasLyrics(d.text))
    }

    @Test
    fun chordProArrangementKeepsTempo() {
        val d = CifraImport.parse(
            "{title: Sublime}\n{artist: fhop music}\n{key: D}\n{tempo: 125}\n\n{comment: Intro}\n[D] | [Bm] | [A] | [G]\n",
        ).single()
        assertTrue(d.problems.toString(), d.ready)
        assertTrue(d.text, d.text.contains("125 BPM"))
        assertTrue(d.text, d.text.lines().contains("D | Bm | A | G"))
    }
}
