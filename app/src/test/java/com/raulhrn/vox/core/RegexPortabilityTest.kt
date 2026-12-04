package com.raulhrn.vox.core

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android compiles regular expressions with ICU, which refuses a "]" or "}" that is not escaped
 * outside a character class. The JVM accepts both, so the unit tests passed while the app closed
 * as soon as CifraImport loaded (adding or importing a chord sheet). Every pattern of the chord
 * code is checked here for those characters.
 */
class RegexPortabilityTest {
    /** Positions of "]" and "}" that ICU would refuse in [pattern]. */
    private fun unportable(pattern: String): List<Int> {
        val bad = ArrayList<Int>()
        var inClass = false
        var quantifier = false
        var i = 0
        while (i < pattern.length) {
            val ch = pattern[i]
            when {
                ch == '\\' -> {
                    i++
                    // "\p{L}": the braces belong to the escape.
                    if (pattern.getOrNull(i) in setOf('p', 'P') && pattern.getOrNull(i + 1) == '{') i = pattern.indexOf('}', i)
                }
                inClass -> if (ch == ']') inClass = false
                ch == '[' -> {
                    inClass = true
                    // "[]" and "[^]" start with a literal bracket.
                    if (pattern.getOrNull(i + 1) == '^') i++
                    if (pattern.getOrNull(i + 1) == ']') i++
                }
                ch == '{' -> quantifier = Regex("^\\{\\d+(,\\d*)?\\}").containsMatchIn(pattern.substring(i))
                ch == '}' -> if (quantifier) quantifier = false else bad.add(i)
                ch == ']' -> bad.add(i)
            }
            i++
        }
        return bad
    }

    private fun patternsOf(owner: Any): List<String> =
        owner.javaClass.declaredFields.filter { it.type == Regex::class.java }.map {
            it.isAccessible = true
            (it.get(owner) as Regex).pattern
        }

    @Test
    fun checkerSeesTheProblem() {
        assertTrue(unportable("\\[([^\\[\\]]*)]").isNotEmpty())
        assertTrue(unportable("^\\{(.*)}$").isNotEmpty())
        assertTrue(unportable("\\[([^\\[\\]]*)\\]").isEmpty())
        assertTrue(unportable("[0-9]{1,2}x{3}").isEmpty())
        assertTrue(unportable("\\p{L}").isEmpty())
    }

    @Test
    fun chordPatternsCompileOnAndroid() {
        val patterns = patternsOf(CifraImport) + patternsOf(Chords)
        assertTrue(patterns.size >= 10)
        for (p in patterns) assertTrue("Escape ] or } in: $p", unportable(p).isEmpty())
    }
}
