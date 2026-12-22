package com.raulhrn.vox.core

/**
 * A chord worked out from its notes, written the way Brazilian chord sheets do: "C", "Am7",
 * "D/F#", "G7M", "A4", "E7(#9)", "Bm7(b5)", "Dº".
 */
class ChordReading(
    /** Pitch class of the root (0 = C). */
    val root: Int,
    val quality: String,
    /** Pitch class of the bass when it is not the root, otherwise -1. */
    val bass: Int,
    /** Pitch classes of the notes, from the bass up. */
    val tones: List<Int>,
    /** Function of each of [tones] in the chord: "1", "b3", "5", "9". */
    val functions: List<String>,
    /** What was left out: "3ª", "5ª" or both. */
    val missing: List<String>,
    /** Lower is simpler, and more likely to be the name people use. */
    val cost: Float,
    internal val minor: Boolean,
) {
    /** The chord symbol, in letters like every chord sheet. */
    val symbol: String =
        spell(root, Naming.LETTERS) + quality + if (bass >= 0) "/" + spell(bass, Naming.LETTERS) else ""

    /** Name of a note of this chord, with the sharp or flat its place in the chord asks for. */
    fun spell(pc: Int, naming: Naming): String = NoteNames.pitchClass(pc, naming, flat(pc))

    private fun flat(pc: Int): Boolean {
        val rootFlat = Key(root, minor).prefersFlats
        val rootName = NoteNames.pitchClass(root, Naming.LETTERS, rootFlat)
        if (pc == root) return rootFlat
        // The letter comes from the function (a third is two letters up), the accidental follows.
        val i = tones.indexOf(pc)
        val steps = if (i >= 0) functions[i].trimStart('b', '#').toInt() - 1 else return rootFlat
        val letter = Math.floorMod("CDEFGAB".indexOf(rootName[0]) + steps, 7)
        return when (Math.floorMod(pc - NATURAL[letter], 12)) {
            1 -> false
            11 -> true
            else -> rootFlat // would need a double accidental
        }
    }

    private companion object {
        val NATURAL = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    }
}

/** Names chords from their notes: every note is tried as the root and the simplest name wins. */
object ChordNamer {
    /**
     * Possible names for the notes [midis], the most usual first. Empty when they do not make a
     * chord: fewer than two different notes, or two notes that are neither a third nor a fifth apart.
     */
    fun name(midis: Collection<Int>): List<ChordReading> {
        if (midis.isEmpty()) return emptyList()
        val sorted = midis.sorted()
        val bass = Pitch.pitchClass(sorted[0])
        val tones = sorted.map { Pitch.pitchClass(it) }.distinct()
        if (tones.size < 2) return emptyList()
        if (tones.size == 2) {
            val gap = Math.floorMod(tones[1] - tones[0], 12)
            if (minOf(gap, 12 - gap) !in 3..5) return emptyList()
        }
        val out = ArrayList<ChordReading>()
        for (root in tones) out.add(read(root, tones, bass))
        // A chord over a bass that is not one of its notes: "F/G", "C/Bb".
        val upper = tones.drop(1)
        if (upper.size >= 3) {
            for (root in upper) {
                val r = read(root, upper, root)
                if (r.missing.isNotEmpty()) continue
                val triad = r.quality.isEmpty() || r.quality == "m"
                val function = FUNCTIONS[Math.floorMod(bass - root, 12)]
                out.add(
                    ChordReading(
                        root, r.quality, bass, tones, listOf(function) + r.functions, emptyList(),
                        r.cost + if (triad) 1.2f else 2f, r.minor,
                    ),
                )
            }
        }
        return out.sortedBy { it.cost }.distinctBy { it.symbol }
    }

    private val FUNCTIONS = arrayOf("1", "b9", "9", "b3", "3", "11", "b5", "5", "b13", "13", "b7", "7")

    private fun read(root: Int, tones: List<Int>, bass: Int): ChordReading {
        val functions = FUNCTIONS.copyOf()
        val has = BooleanArray(12)
        for (t in tones) has[Math.floorMod(t - root, 12)] = true
        val missing = ArrayList<String>(2)
        val tensions = ArrayList<String>()
        var cost = 0f
        fun tension(interval: Int, name: String, c: Float) {
            functions[interval] = name
            tensions.add(name)
            cost += c
        }

        val major = has[4]
        val minor = has[3] && !major
        val sus4 = !major && !minor && has[5]
        val sus2 = !major && !minor && !sus4 && has[2]
        val seventh = has[10] || has[11]
        val flatFifth = has[6] && !has[7] && (minor || (major && !has[11]))
        val sharpFifth = has[8] && !has[7] && !flatFifth && major
        val fifth = has[7] || flatFifth || sharpFifth
        val dim7 = minor && flatFifth && has[9] && !seventh
        val halfDim = minor && flatFifth && has[10]
        if (!major && !minor && !sus4 && !sus2) {
            missing.add("3ª")
            if (has.count { it } > 2) cost += 2.5f
        }
        if (!fifth) {
            missing.add("5ª")
            cost += 1f
        }

        val q = StringBuilder()
        if (minor && !dim7) q.append('m')
        when {
            dim7 -> {
                q.append('º')
                functions[9] = "bb7"
                cost += 0.3f
            }
            has[10] -> {
                q.append('7')
                cost += 0.2f
            }
            has[11] -> {
                q.append("7M")
                cost += if (minor) 1f else 0.3f
            }
            has[9] -> {
                q.append('6')
                functions[9] = "6"
                cost += if (minor) 0.7f else 0.5f
            }
        }
        if (flatFifth && !dim7) {
            tensions.add("b5")
            cost += if (halfDim) 0.6f else if (minor) 0.8f else 1.8f
        }
        if (sharpFifth) {
            tensions.add("#5")
            functions[8] = "#5"
            cost += 0.6f
        }
        // Without a third or a seventh: the plain "4", "9" and "5" of the chord sheets.
        val plain = q.isEmpty() && tensions.isEmpty()
        if (sus4) {
            functions[5] = "4"
            if (plain) q.append('4') else tensions.add("4")
            cost += 0.9f
        }
        if (sus2 && !has[7] && has.count { it } == 2) cost += 5f
        if (has[2]) {
            functions[2] = "9"
            if (plain && !sus4) q.append('9') else tensions.add("9")
            cost += if (sus2) 1.1f else 0.8f
        }
        if (has[7] && has.count { it } == 2) q.append('5')

        val altered = if (minor) 2.5f else 1.6f
        if (has[1]) tension(1, "b9", altered)
        if (has[3] && major) tension(3, "#9", 1.6f)
        if (has[5] && !sus4) tension(5, "11", if (minor) 0.8f else 1.4f)
        if (has[6] && !flatFifth) tension(6, "#11", altered)
        if (has[8] && !sharpFifth) tension(8, "b13", altered)
        if (has[9] && seventh) tension(9, "13", 1f)
        if (has[10] && has[11]) tension(11, "7", 3f)

        if (tensions.isNotEmpty()) {
            q.append('(')
            for ((i, t) in tensions.withIndex()) {
                if (i > 0) q.append(if (t[0].isDigit()) '/' else ',')
                q.append(t)
            }
            q.append(')')
        }
        val bassInterval = Math.floorMod(bass - root, 12)
        cost += when (bassInterval) {
            0 -> 0f
            3, 4, 7 -> 1f
            6 -> if (flatFifth) 1f else 2f
            8 -> if (sharpFifth) 1f else 2f
            10, 11 -> 1.3f
            else -> 2f
        }
        return ChordReading(
            root, q.toString(), if (bassInterval == 0) -1 else bass, tones,
            tones.map { functions[Math.floorMod(it - root, 12)] }, missing, cost, minor || dim7,
        )
    }
}

/** A guitar in standard tuning. Strings are indexed from the lowest: 0 = the 6th string (E). */
object Guitar {
    const val STRINGS = 6
    const val FRETS = 15
    const val MUTED = -1
    val TUNING = intArrayOf(40, 45, 50, 55, 59, 64)

    /** MIDI note of a string pressed at [fret] (0 = open). */
    fun note(string: Int, fret: Int): Int = TUNING[string] + fret

    /** The notes that sound, low string first, for the [frets] of the six strings. */
    fun notes(frets: List<Int>): List<Int> =
        frets.indices.filter { frets[it] >= 0 }.map { note(it, frets[it]) }

    fun name(frets: List<Int>): List<ChordReading> = ChordNamer.name(notes(frets))

    /** The shape as chord dictionaries write it: "x32010", with dashes when a fret has two digits. */
    fun shape(frets: List<Int>): String =
        frets.joinToString(if (frets.any { it > 9 }) "-" else "") { if (it < 0) "x" else it.toString() }
}
