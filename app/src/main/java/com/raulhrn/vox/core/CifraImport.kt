package com.raulhrn.vox.core

/**
 * Turns imported text into chord sheets: plain text copied from chord sites or .txt files
 * (chords above the lyrics, optional "Título:", "Artista:", "Capotraste:" and "Tom:" lines) and
 * ChordPro files (.cho, .chopro, .pro, .crd: {title}, {artist}, {capo}, {key} and chords in
 * brackets inside the lyrics, which become chord lines above the lyrics).
 *
 * Only the artist and the music itself are required: lyrics, chords or both. A sheet may be just
 * an arrangement (sections, chords, BPM) without lyrics. Title and capo are optional.
 */
object CifraImport {
    /** A sheet read from a file or pasted text, still to be checked and saved. */
    data class Draft(
        val title: String,
        val artist: String,
        val capo: Int,
        val text: String,
    ) {
        /** What is missing before the sheet can be saved; empty when it is ready. */
        val problems: List<String>
            get() = buildList {
                if (artist.isBlank()) add("Falta o artista")
                if (!hasMusic(text)) add("Falta a letra ou os acordes")
            }

        val ready: Boolean get() = problems.isEmpty()
    }

    // Android's regex engine (ICU) refuses a "}" or "]" that is not escaped, which Java accepts:
    // that made the whole object fail to load and the app close. RegexPortabilityTest guards it.
    private val DIRECTIVE = Regex("^\\s*\\{\\s*([A-Za-z_]+)\\s*(?:[:\\s]\\s*(.*?))?\\s*\\}\\s*$")
    private val INLINE = Regex("\\[([^\\[\\]]*)\\]")
    private val TITLE = Regex("^\\s*(?:t[ií]tulo|m[uú]sica|title|nome)\\s*[:\\-–]\\s*(.+?)\\s*$", RegexOption.IGNORE_CASE)
    private val ARTIST = Regex(
        "^\\s*(?:artista|int[eé]rprete|cantor|cantora|banda|grupo|artist|by)\\s*[:\\-–]\\s*(.+?)\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val CAPO = Regex(
        "^\\s*(?:capo|capotraste)\\b[^0-9\\n]{0,24}?(\\d{1,2})\\s*(?:ª|a|º|o|th|st|nd|rd)?\\s*(?:casa|traste|fret)?\\s*\\)?\\.?\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val NO_CAPO = Regex("^\\s*(?:capo|capotraste)\\s*[:\\-]?\\s*(?:sem|nenhum|não|nao|no|none|-)\\s*\\.?\\s*$", RegexOption.IGNORE_CASE)
    private val DEGREE = Regex("^[b#♭♯]?[1-7](?:/[b#♭♯]?[1-7])?$")
    private val TAB = Regex("^\\s*[EADGBe]\\s*[|:]?[-0-9|hpbr/\\\\~x ]{6,}$")
    private val LETTER = Regex("\\p{L}")
    private val BPM = Regex("\\bbpm\\b", RegexOption.IGNORE_CASE)

    /** Reads every sheet of [raw]; [fileName] fills in title and artist when the text has none. */
    fun parse(raw: String, fileName: String? = null): List<Draft> {
        val text = normalize(raw)
        val songs = splitSongs(text)
        return songs.mapNotNull { song ->
            if (song.isBlank()) return@mapNotNull null
            val draft = if (isChordPro(song)) fromChordPro(song) else fromPlain(song)
            withFileName(draft, fileName)
        }
    }

    /** Line endings, tabs, odd spaces and the byte order mark made uniform. */
    fun normalize(raw: String): String {
        val s = raw.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
            .replace(' ', ' ').replace(' ', ' ').replace(' ', ' ')
        return s.split('\n').joinToString("\n") { expandTabs(it).trimEnd() }
    }

    private fun expandTabs(line: String): String {
        if ('\t' !in line) return line
        val out = StringBuilder()
        for (ch in line) {
            if (ch == '\t') {
                do out.append(' ') while (out.length % 8 != 0)
            } else {
                out.append(ch)
            }
        }
        return out.toString()
    }

    private fun splitSongs(text: String): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        for (line in text.split('\n')) {
            val d = DIRECTIVE.matchEntire(line)
            if (d != null && d.groupValues[1].lowercase() in setOf("new_song", "ns")) {
                out.add(current.toString())
                current.clear()
                continue
            }
            current.append(line).append('\n')
        }
        out.add(current.toString())
        return out
    }

    private fun isChordPro(text: String): Boolean {
        var directives = 0
        var inline = 0
        for (line in text.split('\n')) {
            if (DIRECTIVE.matches(line)) directives++
            if (Chords.chordSpans(line).isEmpty() && Chords.inlineSpans(line).isNotEmpty() && hasLetters(line.replace(INLINE, ""))) inline++
        }
        return directives > 0 || inline >= 2
    }

    private fun hasLetters(s: String) = LETTER.containsMatchIn(s)

    // ChordPro

    private fun fromChordPro(text: String): Draft {
        var title = ""
        var artist = ""
        var subtitle = ""
        var capo = 0
        var key = ""
        var tempo = ""
        val lines = ArrayList<String>()
        var inTab = false
        for (line in text.split('\n')) {
            val d = DIRECTIVE.matchEntire(line)
            if (d != null) {
                val name = d.groupValues[1].lowercase()
                val value = d.groupValues[2].trim()
                when (name) {
                    "title", "t" -> title = value
                    "artist" -> artist = value
                    "subtitle", "st", "su" -> subtitle = value
                    "capo" -> capo = value.filter { it.isDigit() }.take(2).toIntOrNull() ?: 0
                    "key" -> key = value
                    "tempo" -> if (value.isNotEmpty()) tempo = value
                    "comment", "c", "ci", "comment_italic", "cb", "comment_box", "highlight" -> if (value.isNotEmpty()) lines.add(value)
                    "start_of_chorus", "soc" -> lines.add(if (value.isNotEmpty()) "$value:" else "Refrão:")
                    "start_of_verse", "sov" -> if (value.isNotEmpty()) lines.add("$value:")
                    "start_of_bridge", "sob" -> lines.add(if (value.isNotEmpty()) "$value:" else "Ponte:")
                    "start_of_tab", "sot" -> inTab = true
                    "end_of_tab", "eot" -> inTab = false
                    "chorus" -> lines.add("(Refrão)")
                }
                continue
            }
            if (inTab || line.trimStart().startsWith("#")) {
                if (inTab) lines.add(line)
                continue
            }
            lines.addAll(expandInline(line))
        }
        if (artist.isEmpty()) artist = subtitle
        val body = ArrayList<String>()
        if (key.isNotEmpty() && Chords.isChord(key) && lines.none { it.trimStart().lowercase().startsWith("tom:") }) {
            body.add("Tom: $key")
            body.add("")
        }
        if (tempo.isNotEmpty() && lines.none { BPM.containsMatchIn(it) }) {
            body.add(if (tempo.any { it.isLetter() }) tempo else "$tempo BPM")
            body.add("")
        }
        body.addAll(lines)
        return Draft(title, artist, capo.coerceIn(0, 12), tidy(body))
    }

    /**
     * A ChordPro line with chords in brackets becomes a chord line above the lyrics, each chord
     * over the syllable it was written before. A line of chords only stays one line.
     */
    fun expandInline(line: String): List<String> {
        val matches = INLINE.findAll(line).filter { Chords.isChord(it.groupValues[1].trim()) }.toList()
        if (matches.isEmpty()) return listOf(line)
        // Bar lines but no words between the chords ("[D] | [Bm] | [A]"): an arrangement line, kept as it is.
        val rest = line.replace(INLINE, "")
        if (rest.isNotBlank() && !hasLetters(rest)) return listOf(line.replace(INLINE) { it.groupValues[1].trim() }.trimEnd())
        val chords = StringBuilder()
        val lyric = StringBuilder()
        var pos = 0
        for (m in matches) {
            lyric.append(line, pos, m.range.first)
            var col = lyric.length
            if (chords.isNotEmpty() && col <= chords.length) col = chords.length + 1
            while (chords.length < col) chords.append(' ')
            chords.append(m.groupValues[1].trim())
            pos = m.range.last + 1
        }
        lyric.append(line, pos, line.length)
        val words = lyric.toString().trimEnd()
        return if (words.isBlank()) listOf(chords.toString()) else listOf(chords.toString(), words)
    }

    // Plain text

    private fun fromPlain(text: String): Draft {
        var title = ""
        var artist = ""
        var capo = 0
        val lines = ArrayList<String>()
        var head = true
        for (line in text.split('\n')) {
            val t = line.trim()
            if (head && title.isEmpty()) {
                val m = TITLE.matchEntire(t)
                if (m != null) {
                    title = m.groupValues[1]
                    continue
                }
            }
            if (head && artist.isEmpty()) {
                val m = ARTIST.matchEntire(t)
                if (m != null) {
                    artist = m.groupValues[1]
                    continue
                }
            }
            if (t.length <= 48) {
                val c = CAPO.matchEntire(t)
                if (c != null) {
                    capo = c.groupValues[1].toInt()
                    continue
                }
                if (NO_CAPO.matches(t)) continue
            }
            // Degree lines are worked out by the app, so ones that come with the text go.
            if (isDegreeLine(t)) continue
            if (head && hasLetters(t) && !TITLE.matches(t) && !ARTIST.matches(t)) head = Chords.chordSpans(line).isNotEmpty() || t.endsWith(":")
            lines.add(line)
        }
        return Draft(title, artist, capo.coerceIn(0, 12), tidy(lines))
    }

    private fun isDegreeLine(t: String): Boolean {
        if (t.isEmpty()) return false
        val tokens = t.split(Regex("\\s+"))
        return tokens.all { DEGREE.matches(it) || it == "|" } && tokens.any { DEGREE.matches(it) }
    }

    /** No blank lines at the ends and at most one blank line in a row. */
    private fun tidy(lines: List<String>): String {
        val out = ArrayList<String>()
        for (l in lines) {
            if (l.isBlank()) {
                if (out.isNotEmpty() && out.last().isNotEmpty()) out.add("")
            } else {
                out.add(l.trimEnd())
            }
        }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.lastIndex)
        return out.joinToString("\n")
    }

    /** "Artista - Música.txt" or "Música.txt" fill in what the text did not say. */
    private fun withFileName(d: Draft, fileName: String?): Draft {
        if (fileName.isNullOrBlank()) return d
        val base = fileName.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').trim()
        if (base.isEmpty()) return d
        val parts = base.split(Regex("\\s+[-–]\\s+"), limit = 2)
        val fileArtist = if (parts.size == 2) parts[0].trim() else ""
        val fileTitle = if (parts.size == 2) parts[1].trim() else base
        return d.copy(
            title = d.title.ifBlank { fileTitle },
            artist = d.artist.ifBlank { fileArtist },
        )
    }

    /** Whether there is anything to play or sing: lyrics or at least one chord. */
    fun hasMusic(text: String): Boolean = hasLyrics(text) || Chords.chords(text).isNotEmpty()

    /**
     * Whether the text has any lyrics: a line with words that is not a chord line, a section
     * label ("Refrão:"), a tablature line or a key line.
     */
    fun hasLyrics(text: String): Boolean {
        for (line in text.split('\n')) {
            val t = line.trim()
            if (t.isEmpty() || !hasLetters(t)) continue
            if (Chords.chordSpans(line).isNotEmpty()) continue
            if (TAB.matches(line)) continue
            if (t.endsWith(":") && t.split(' ').size <= 3) continue
            if (t.startsWith("(") && t.endsWith(")") && t.split(' ').size <= 3) continue
            val words = line.replace(INLINE, " ")
            if (hasLetters(words)) return true
        }
        return false
    }
}
