package com.raulhrn.vox.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Recognises the chord sounding in a block of audio, whatever the instrument (guitar, piano).
 *
 * The spectrum is explained as a sum of notes, each with its series of harmonics (non-negative
 * least squares), so the overtones of a low string are not taken for notes. The strength of the
 * twelve pitch classes is then compared with every chord of the vocabulary, and the lowest note
 * that is really there gives the inversion ("D/F#").
 *
 * Allocation-free after construction. Not thread-safe: use one instance per thread.
 */
class ChordDetector(private val sampleRate: Float, val windowSize: Int = 8192) {
    /** Index in [vocabulary] of the last chord found, or -1. */
    var chord = -1
        private set

    /** Pitch class of the bass when it is not the root, otherwise -1. */
    var bass = -1
        private set

    /** How well the chord explains the sound, 0..1. */
    var confidence = 0f
        private set

    /** Strength of each pitch class in the last block, 1 = the strongest. */
    val chroma = FloatArray(12)

    /** Strength of each note from [LOW] up. */
    val notes = FloatArray(NOTES)

    private val fft = Fft(windowSize)
    private val hann = FloatArray(windowSize) { (0.5 - 0.5 * cos(2.0 * PI * it / windowSize)).toFloat() }
    private val re = FloatArray(windowSize)
    private val im = FloatArray(windowSize)
    private val magnitude = FloatArray(windowSize / 2)
    private val bands = FloatArray(BANDS)
    private val smooth = FloatArray(BANDS)

    // Sparse map from FFT bins to bands of a third of a semitone.
    private val bandFrom = IntArray(BANDS)
    private val bandWeights: Array<FloatArray>

    private val dictionary: Array<FloatArray>
    private val gram: Array<FloatArray>
    private val target = FloatArray(NOTES)

    init {
        val binHz = sampleRate / windowSize
        bandWeights = Array(BANDS) { b ->
            val centre = bandHz(b.toFloat()) / binHz
            val reach = max(1f, bandHz(b + 1f) / binHz - centre)
            val from = max(1, (centre - reach).toInt())
            val to = min(windowSize / 2 - 1, (centre + reach).toInt() + 1)
            bandFrom[b] = from
            FloatArray(to - from + 1) { max(0f, 1f - abs(from + it - centre) / reach) }
        }
        dictionary = Array(NOTES) { n -> noteShape(LOW + n, binHz) }
        gram = Array(NOTES) { a -> FloatArray(NOTES) { b -> dot(dictionary[a], dictionary[b]) } }
    }

    private fun bandHz(b: Float): Float = Pitch.midiToHz(LOW - 1 + b / PER_SEMITONE)

    /** What a single note looks like in the bands: its harmonics, each fading a little more. */
    private fun noteShape(midi: Int, binHz: Float): FloatArray {
        val spectrum = FloatArray(windowSize / 2)
        val f0 = Pitch.midiToHz(midi.toFloat())
        for (h in 1..HARMONICS) {
            val at = f0 * h * sqrt(1f + INHARMONICITY * h * h) / binHz
            val amp = DECAY.pow(h - 1)
            for (k in max(1, at.toInt() - 2)..min(spectrum.size - 1, at.toInt() + 3)) {
                spectrum[k] += amp * hannLobe(k - at)
            }
        }
        val shape = FloatArray(BANDS)
        toBands(spectrum, shape)
        val norm = 1f / sqrt(dot(shape, shape))
        for (i in shape.indices) shape[i] *= norm
        return shape
    }

    private fun toBands(spectrum: FloatArray, out: FloatArray) {
        for (b in 0 until BANDS) {
            val w = bandWeights[b]
            val from = bandFrom[b]
            var s = 0f
            for (i in w.indices) s += w[i] * spectrum[from + i]
            out[b] = s.pow(COMPRESSION)
        }
    }

    /**
     * Analyses [block] ([windowSize] samples, oldest first), with the A of the tuning at [a4] Hz.
     * True when a chord was found; it is then in [chord], [bass] and [confidence].
     */
    fun detect(block: FloatArray, a4: Float = 440f): Boolean {
        chord = -1
        bass = -1
        confidence = 0f
        for (i in 0 until windowSize) {
            re[i] = block[i] * hann[i]
            im[i] = 0f
        }
        fft.forward(re, im)
        // Another tuning reference reads the spectrum a little higher or lower.
        val stretch = a4 / 440f
        val last = magnitude.size - 1
        for (k in magnitude.indices) magnitude[k] = sqrt(re[k] * re[k] + im[k] * im[k])
        if (stretch != 1f) {
            for (k in magnitude.indices) re[k] = magnitude[k]
            for (k in magnitude.indices) {
                val at = min(last - 1f, k * stretch)
                val i = at.toInt()
                magnitude[k] = re[i] + (re[i + 1] - re[i]) * (at - i)
            }
        }
        toBands(magnitude, bands)
        whiten()
        solve()

        chroma.fill(0f)
        for (n in 0 until NOTES) {
            // Low notes are the bass and high ones are often leftover harmonics: both count less.
            val m = LOW + n
            val weight = if (m < 45) 0.7f else if (m > 76) max(0.1f, 1f - (m - 76) / 14f) else 1f
            chroma[m % 12] += notes[n] * weight
        }
        var top = 0f
        for (v in chroma) top = max(top, v)
        if (top <= 0f) return false
        // Doubled notes add up; evening them out keeps the third and the seventh in the picture.
        for (i in 0 until 12) chroma[i] = max(0f, chroma[i] / top - CUT).pow(EVENNESS)
        match()
        return chord >= 0
    }

    /** Evens out the timbre: every region of the spectrum is measured against its surroundings. */
    private fun whiten() {
        var sum = 0f
        var from = 0
        var to = 0
        var peak = 0f
        for (b in 0 until BANDS) {
            while (to < min(BANDS, b + REACH + 1)) sum += bands[to++]
            while (from < b - REACH) sum -= bands[from++]
            smooth[b] = sum / (to - from)
            peak = max(peak, smooth[b])
        }
        if (peak <= 0f) return
        for (b in 0 until BANDS) {
            val floor = smooth[b]
            bands[b] = max(0f, bands[b] - floor * FLOOR) / (floor + peak * 0.05f).pow(WHITENING)
        }
    }

    /** Non-negative least squares by coordinate descent: how much of each note is in the sound. */
    private fun solve() {
        for (n in 0 until NOTES) {
            target[n] = dot(dictionary[n], bands)
            notes[n] = 0f
        }
        for (pass in 0 until PASSES) {
            for (n in 0 until NOTES) {
                val row = gram[n]
                var r = target[n]
                for (k in 0 until NOTES) r -= row[k] * notes[k]
                notes[n] = max(0f, notes[n] + r / row[n])
            }
        }
    }

    private fun match() {
        var energy = 0f
        for (v in chroma) energy += v * v
        val norm = 1f / sqrt(energy)
        // The lowest note with real weight. Chords usually stand on their root, which also tells
        // apart chords made of the same notes (Am7 and C6).
        var loudest = 0f
        for (v in notes) loudest = max(loudest, v)
        var low = 0
        while (notes[low] < loudest * BASS_LEVEL) low++
        val lowest = (LOW + low) % 12
        var best = 0f
        for ((i, c) in vocabulary.withIndex()) {
            var s = if (c.root == lowest) ROOT_BONUS else 0f
            for (pc in 0 until 12) s += c.profile[pc] * chroma[pc] * norm
            s -= c.penalty
            if (s > best) {
                best = s
                chord = i
            }
        }
        if (chord < 0) return
        confidence = min(1f, best)
        val c = vocabulary[chord]
        if (lowest != c.root && c.profile[lowest] > 0f) bass = lowest
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    /** A chord the detector knows. [profile] has unit length. */
    class Known(val root: Int, val quality: String, val profile: FloatArray, val penalty: Float)

    companion object {
        /** Lowest note looked for: C2. */
        const val LOW = 36
        const val NOTES = 56
        private const val PER_SEMITONE = 3
        private const val BANDS = 70 * PER_SEMITONE
        private const val REACH = 12 * PER_SEMITONE
        private const val HARMONICS = 12
        private const val INHARMONICITY = 0.0001f
        private const val PASSES = 30

        // Found by measuring chords mixed from recordings of steel and nylon guitars and a piano.
        private const val DECAY = 0.5f
        private const val COMPRESSION = 0.48f
        private const val FLOOR = 0.15f
        private const val WHITENING = 0.3f
        private const val BASS_LEVEL = 0.27f
        private const val ROOT_BONUS = 0.06f
        private const val CUT = 0.05f
        private const val EVENNESS = 0.65f

        private fun hannLobe(x: Float): Float {
            val a = abs(x)
            if (a < 1e-4f) return 1f
            if (abs(a - 1f) < 1e-4f) return 0.5f
            if (a >= 2f) return 0f
            val p = PI * a
            return (sin(p) / p / (1 - a * a)).toFloat()
        }

        /** Quality, intervals from the root and how much better it must fit than a plain triad. */
        private val QUALITIES = listOf(
            Triple("", intArrayOf(0, 4, 7), 0f),
            Triple("m", intArrayOf(0, 3, 7), 0f),
            Triple("5", intArrayOf(0, 7), 0.02f),
            Triple("7", intArrayOf(0, 4, 7, 10), 0.03f),
            Triple("m7", intArrayOf(0, 3, 7, 10), 0.03f),
            Triple("7M", intArrayOf(0, 4, 7, 11), 0.03f),
            Triple("4", intArrayOf(0, 5, 7), 0.02f),
            Triple("9", intArrayOf(0, 2, 7), 0.025f),
            Triple("9", intArrayOf(0, 2, 4, 7), 0.04f),
            Triple("m(9)", intArrayOf(0, 2, 3, 7), 0.045f),
            Triple("6", intArrayOf(0, 4, 7, 9), 0.035f),
            Triple("m6", intArrayOf(0, 3, 7, 9), 0.04f),
            Triple("7(4)", intArrayOf(0, 5, 7, 10), 0.04f),
            Triple("m7(b5)", intArrayOf(0, 3, 6, 10), 0.035f),
            Triple("º", intArrayOf(0, 3, 6, 9), 0.035f),
            Triple("m(b5)", intArrayOf(0, 3, 6), 0.03f),
            Triple("(#5)", intArrayOf(0, 4, 8), 0.03f),
            Triple("7(9)", intArrayOf(0, 2, 4, 7, 10), 0.07f),
            Triple("m7(9)", intArrayOf(0, 2, 3, 7, 10), 0.07f),
            Triple("7M(9)", intArrayOf(0, 2, 4, 7, 11), 0.07f),
        )

        val vocabulary: List<Known> = QUALITIES.flatMap { (q, intervals, penalty) ->
            (0 until 12).map { root ->
                val profile = FloatArray(12)
                for (i in intervals) profile[(root + i) % 12] = 1f / sqrt(intervals.size.toFloat())
                Known(root, q, profile, penalty)
            }
        }
    }
}

/**
 * Steadies the detector's block-by-block answers into the chord a person would say is sounding,
 * and keeps the sequence of chords played.
 */
class ChordFollower(private val historySize: Int = 8) {
    /** A chord heard: index in [ChordDetector.vocabulary] and bass note (-1 = the root). */
    data class Heard(val chord: Int, val bass: Int) {
        private val known get() = ChordDetector.vocabulary[chord]
        val root: Int get() = known.root

        /** Pitch classes from the bass up. */
        val tones: List<Int>
            get() {
                val from = if (bass >= 0) bass else root
                return (0 until 12).map { (from + it) % 12 }.filter { known.profile[it] > 0f }
            }

        /** The same chord as the fretboard would name it, for the symbol and the spelling of its notes. */
        private val reading by lazy {
            val intervals = tones.map { Math.floorMod(it - root, 12) }
            val minor = known.quality.startsWith("m") || known.quality == "º"
            ChordReading(root, known.quality, bass, tones, intervals.map { DEGREES[it] }, emptyList(), 0f, minor)
        }

        val symbol: String get() = reading.symbol

        fun spell(pc: Int, naming: Naming): String = reading.spell(pc, naming)
    }

    /** The chord sounding now, or the last one heard. */
    var current: Heard? = null
        private set

    /** False once the sound has died away. */
    var sounding = false
        private set

    /** Changes whenever [history] does. */
    var version = 0
        private set

    val history: List<Heard> get() = played.toList()

    private val played = ArrayDeque<Heard>()
    private val votes = ArrayDeque<Heard?>()
    private var since = 0L
    private var logged = false
    private var lastHeard = 0L
    private var lastAttack = 0L
    private var quietest = 0f

    fun clear() {
        played.clear()
        version++
    }

    /** Takes one answer of [detector] for a block of level [db]; blocks below [gateDb] are silence. */
    fun update(detector: ChordDetector, db: Float, gateDb: Float, nowMs: Long) {
        val heard = if (db > gateDb && detector.chord >= 0 && detector.confidence >= MIN_CONFIDENCE) {
            Heard(detector.chord, detector.bass)
        } else {
            null
        }
        update(heard, db, nowMs)
    }

    internal fun update(heard: Heard?, db: Float, nowMs: Long) {
        // An attack: clearly louder than a moment ago.
        if (db > quietest + 4f) {
            lastAttack = nowMs
            quietest = db
        } else {
            quietest = minOf(db, quietest + 0.5f)
        }
        votes.addLast(heard)
        if (votes.size > WINDOW) votes.removeFirst()
        if (heard != null) lastHeard = nowMs
        if (nowMs - lastHeard > HOLD_MS) sounding = false

        val leader = votes.filterNotNull().groupingBy { it }.eachCount().maxByOrNull { it.value }
        val now = current
        if (leader != null && leader.value >= MAJORITY) {
            val next = leader.key
            if (next != now || !sounding) {
                // A chord that fades loses notes one by one; that is not a new chord.
                val fading = sounding && now != null && nowMs - lastAttack > SETTLE_MS &&
                    now.tones.containsAll(next.tones)
                if (!fading) {
                    current = next
                    sounding = true
                    since = nowMs
                    logged = false
                }
            }
        }
        val c = current
        if (sounding && !logged && c != null && nowMs - since >= LOG_MS) {
            logged = true
            played.addLast(c)
            if (played.size > historySize) played.removeFirst()
            version++
        }
    }

    private companion object {
        const val WINDOW = 5
        const val MAJORITY = 3
        const val HOLD_MS = 700L
        const val SETTLE_MS = 700L
        const val LOG_MS = 250L
        const val MIN_CONFIDENCE = 0.85f

        /** Scale degree of each interval in the chords of the vocabulary. */
        val DEGREES = arrayOf("1", "b2", "2", "b3", "3", "4", "b5", "5", "#5", "6", "b7", "7")
    }
}
