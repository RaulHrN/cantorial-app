package com.raulhrn.vox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class ChordDetectorTest {
    private val rate = 22050
    private val detector = ChordDetector(rate.toFloat())
    private val random = Random(4)

    /** A plucked string (or a struck one, for the piano): harmonics that fade at their own pace. */
    private fun strike(out: FloatArray, at: Int, midi: Int, piano: Boolean, a4: Float = 440f) {
        val f0 = Pitch.midiToHz(midi.toFloat(), a4)
        for (h in 1..14) {
            val f = f0 * h * sqrt(1f + 0.0001f * h * h)
            if (f > rate * 0.45f) break
            val amp = if (piano) exp(-0.55 * (h - 1)) else abs(sin(PI * h * 0.18)) / h * 1.8
            val decay = (if (piano) 1.0 else 1.4) + 0.35 * h
            val phase = random.nextDouble() * 2 * PI
            for (i in at until out.size) {
                val t = (i - at).toDouble() / rate
                out[i] += (0.05 * amp * exp(-decay * t) * sin(2 * PI * f * t + phase)).toFloat()
            }
        }
    }

    private fun play(chords: List<List<Int>>, piano: Boolean, seconds: Double = 1.6, a4: Float = 440f): FloatArray {
        val each = (seconds * rate).toInt()
        val out = FloatArray(each * chords.size)
        for ((k, notes) in chords.withIndex()) {
            val one = FloatArray(each)
            for ((i, m) in notes.withIndex()) strike(one, if (piano) 0 else i * rate / 50, m, piano, a4)
            one.copyInto(out, k * each)
        }
        for (i in out.indices) out[i] += (0.001 * random.nextGaussian()).toFloat()
        return out
    }

    private fun guitar(shape: String) = Guitar.notes(shape.map { if (it == 'x') Guitar.MUTED else it - '0' })

    private fun follow(audio: FloatArray, a4: Float = 440f, follower: ChordFollower = ChordFollower(50)): ChordFollower {
        val block = FloatArray(detector.windowSize)
        var end = 2048
        while (end <= audio.size) {
            for (i in block.indices) block[i] = audio.getOrElse(end - block.size + i) { 0f }
            var power = 0f
            for (i in block.size - 1024 until block.size) power += block[i] * block[i]
            detector.detect(block, a4)
            follower.update(detector, 10 * log10(power / 1024 + 1e-12f), -50f, end * 1000L / rate)
            end += 2048
        }
        return follower
    }

    private fun heard(notes: List<Int>, piano: Boolean) = follow(play(listOf(notes), piano)).current?.symbol

    @Test
    fun recognisesGuitarChords() {
        val shapes = mapOf(
            "x32010" to "C", "320003" to "G", "xx0232" to "D", "x02220" to "A", "022100" to "E", "133211" to "F",
            "x02210" to "Am", "022000" to "Em", "xx0231" to "Dm", "x24432" to "Bm", "244222" to "F#m",
            "x02020" to "A7", "x02010" to "Am7", "x32000" to "C7M", "xx0233" to "D4", "200232" to "D/F#",
        )
        for ((shape, name) in shapes) assertEquals(shape, name, heard(guitar(shape), piano = false))
    }

    @Test
    fun recognisesPianoChordsInEveryKey() {
        val qualities = mapOf("" to listOf(0, 4, 7), "m" to listOf(0, 3, 7), "7" to listOf(0, 4, 7, 10), "m7" to listOf(0, 3, 7, 10), "7M" to listOf(0, 4, 7, 11))
        for (root in 0 until 12) {
            for ((quality, intervals) in qualities) {
                // Left hand on the root, right hand around middle C. A seventh above A5 may go unnoticed.
                val name = heard(listOf(36 + root) + intervals.map { 60 + (root + it) % 12 }, piano = true)!!
                val parsed = Chords.parse(name)!!
                assertEquals(name, root, parsed.root)
                assertEquals(name, quality, parsed.quality)
            }
        }
    }

    @Test
    fun followsAProgression() {
        val shapes = listOf("320003", "x02210", "x32010", "xx0232", "320003")
        assertEquals(listOf("G", "Am", "C", "D", "G"), follow(play(shapes.map(::guitar), piano = false)).history.map { it.symbol })
    }

    @Test
    fun followsTheTuningReference() {
        assertEquals("E", follow(play(listOf(guitar("022100")), piano = false, a4 = 432f), a4 = 432f).current?.symbol)
    }

    @Test
    fun silenceNoiseAndASingleNoteAreNotChords() {
        val noise = FloatArray(rate * 2) { (0.1 * random.nextGaussian()).toFloat() }
        assertNull(follow(noise).current)
        assertNull(follow(FloatArray(rate)).current)
        assertNull(follow(play(listOf(listOf(57)), piano = true)).current)
    }

    @Test
    fun theLastChordStaysOnScreenAfterTheSoundEnds() {
        val f = follow(play(listOf(guitar("x32010")), piano = false) + FloatArray(rate * 2))
        assertEquals("C", f.current?.symbol)
        assertFalse(f.sounding)
        assertEquals(1, f.history.size)
        f.clear()
        assertTrue(f.history.isEmpty())
    }
}
