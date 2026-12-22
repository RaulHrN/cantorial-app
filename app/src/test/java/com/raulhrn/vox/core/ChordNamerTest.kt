package com.raulhrn.vox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChordNamerTest {
    private fun frets(shape: String) = shape.map { if (it == 'x') Guitar.MUTED else it - '0' }

    private fun best(shape: String) = Guitar.name(frets(shape)).first()

    @Test
    fun namesCommonGuitarShapes() {
        val shapes = mapOf(
            // Open position
            "x32010" to "C", "320003" to "G", "xx0232" to "D", "x02220" to "A", "022100" to "E",
            "x02210" to "Am", "022000" to "Em", "xx0231" to "Dm",
            // Barre
            "133211" to "F", "133111" to "Fm", "x24432" to "Bm", "244222" to "F#m", "x46654" to "C#m",
            "466544" to "Ab", "466444" to "G#m", "x68886" to "Eb", "x13331" to "Bb",
            // Sevenths and sixths
            "x02020" to "A7", "x21202" to "B7", "020000" to "Em7", "x02010" to "Am7", "x32000" to "C7M",
            "xx0222" to "D7M", "320000" to "G6", "x02212" to "Am6", "x2323x" to "Bm7(b5)", "xx0101" to "Dº",
            // Suspended and added notes, as Brazilian chord sheets write them
            "xx0233" to "D4", "x02230" to "A4", "xx0230" to "D9", "x32030" to "C9", "020200" to "E7(4)",
            "076780" to "E7(#9)", "x03211" to "F/A",
            // Inversions and foreign basses
            "200232" to "D/F#", "x20033" to "G/B", "332010" to "C/G", "032010" to "C/E", "x42220" to "A/C#",
            "3x2210" to "Am/G", "3x3211" to "F/G", "x1x010" to "C/Bb",
        )
        for ((shape, name) in shapes) assertEquals(shape, name, best(shape).symbol)
    }

    @Test
    fun everyNameCanBeReadBackByTheChordSheets() {
        for (mask in 1 until 4096) {
            for (r in ChordNamer.name((0 until 12).filter { mask shr it and 1 == 1 }.map { 60 + it })) {
                val parsed = Chords.parse(r.symbol)
                assertNotNull(r.symbol, parsed)
                assertEquals(r.symbol, r.root, parsed!!.root)
                assertEquals(r.symbol, r.bass, parsed.bass)
            }
        }
    }

    @Test
    fun theBassDecidesBetweenNamesOfTheSameNotes() {
        assertEquals("C6", ChordNamer.name(listOf(48, 64, 67, 69)).first().symbol)
        assertEquals("Am7", ChordNamer.name(listOf(45, 60, 64, 67)).first().symbol)
    }

    @Test
    fun spellsTheNotesByTheirPlaceInTheChord() {
        fun notes(shape: String) = best(shape).let { r -> r.tones.map { r.spell(it, Naming.LETTERS) } }
        assertEquals(listOf("F#", "A", "D"), notes("200232"))
        assertEquals(listOf("C", "G", "Eb"), notes("x35543"))
        assertEquals(listOf("C", "E", "Bb"), notes("x3231x"))
        assertEquals(listOf("1", "3", "b7"), best("x3231x").functions)
        assertEquals(listOf("5ª"), best("x3231x").missing)
    }

    @Test
    fun tooFewNotesAreNotAChord() {
        assertTrue(ChordNamer.name(emptyList()).isEmpty())
        assertTrue(ChordNamer.name(listOf(40, 52)).isEmpty())
        assertTrue(ChordNamer.name(listOf(40, 42)).isEmpty())
        assertEquals("E5", ChordNamer.name(listOf(40, 47, 52)).first().symbol)
    }

    @Test
    fun writesTheShape() {
        assertEquals("x32010", Guitar.shape(frets("x32010")))
        assertEquals("x-12-14-14-13-12", Guitar.shape(listOf(-1, 12, 14, 14, 13, 12)))
    }
}
