// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.event

import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.Constants
import java.text.Normalizer
import java.util.ArrayList

/**
 * Vietnamese Telex typing: "tieengs vieetj" gives "tiếng việt". Keeps the word being typed as it is shown and applies
 * each key to it ([Telex.type]), so going back into a typed word works the same way.
 */
class TelexCombiner : Combiner {
    private val word = TelexWord()

    override fun processEvent(previousEvents: ArrayList<Event>?, event: Event): Event {
        if (event.keyCode == KeyCode.SHIFT) return event
        if (event.keyCode == KeyCode.DELETE) {
            if (word.text.isEmpty()) return event
            word.delete()
            // the last letter: leave composing the way HangulCombiner does, or the delete eats the text before the word
            if (word.text.isEmpty()) return Event.createHardwareKeypressEvent(0x20, Constants.CODE_SPACE, 0, event, event.isKeyRepeat)
            return Event.createConsumedEvent(event)
        }
        if (event.isFunctionalKeyEvent || !Character.isLetter(event.codePoint)) {
            if (word.text.isEmpty()) return event
            val text = word.text
            reset()
            return Event.createSoftwareTextEvent(text, KeyCode.MULTIPLE_CODE_POINTS, event)
        }
        if (event.isAlreadyTyped || event.codePoint > 0xFFFF) word.add(String(Character.toChars(event.codePoint)))
        else word.type(event.codePoint.toChar())
        return Event.createConsumedEvent(event)
    }

    override val combiningStateFeedback: CharSequence get() = word.text

    override fun reset() = word.reset()
}

/** The word being typed: what it shows ([text]) and the keys that made it, for a word that turns out not to be Vietnamese. */
class TelexWord {
    var text = ""
        private set
    /** The keys typed, or null once they no longer tell the word (a delete, a word gone back into, a mark taken back). */
    private var keys: String? = ""
    /** The last key turned a bare w into ư ("nhw"), so a second w gives the plain w back. */
    private var bareW = false
    /** The word before the last key made it fall back to [keys]: deleting that key brings it back, accents and all. */
    private var beforeSlip: String? = null

    fun type(key: Char) {
        val before = text
        val typed = keys?.plus(key)
        beforeSlip = null
        if (bareW && key.lowercaseChar() == 'w') { text = before.dropLast(1) + key; bareW = false; keys = null; return }
        text = Telex.type(before, key)
        bareW = Telex.isBareW(before, text, key)
        keys = typed.takeIf { Telex.marks(text) >= Telex.marks(before) }
        // "mêt" + i: no such word in Vietnamese, so it is "meeti" again
        if (keys != null && Telex.marks(text) > 0 && !Telex.canBeVietnamese(text)) { text = typed!!; bareW = false; beforeSlip = before }
    }

    fun add(letters: String) { text += letters; keys = null; bareW = false; beforeSlip = null }

    fun delete() {
        beforeSlip?.let { text = it; keys = keys?.dropLast(1); beforeSlip = null; return }
        text = text.substring(0, text.length - Character.charCount(text.codePointBefore(text.length)))
        keys = if (text.isEmpty()) "" else null
        bareW = false
    }

    fun reset() { text = ""; keys = ""; bareW = false; beforeSlip = null }
}

object Telex {
    private val TONES = mapOf('s' to '́', 'f' to '̀', 'r' to '̉', 'x' to '̃', 'j' to '̣')
    private val SYLLABLE = Regex("(ngh|ng|nh|gh|gi|kh|ph|th|tr|ch|qu|[bcdđghklmnpqrstvxz])?([aăâeêioôơuưy]+)(ch|ng|nh|[cmnpt])?")
    private val ONSET = Regex("ngh|ng|nh|gh|gi|kh|ph|th|tr|ch|[bcdđghklmnprstvx]")
    private val STOPS = setOf("c", "ch", "p", "t")
    /** Vowel groups Vietnamese has, without marks: what may still be on its way to a real one. */
    private val PLAIN = ("a e i o u y ai ao au ay eo eu ia ie ieu iu oa oai oao oay oe oeo oi oo ua uay ue ui uo uoi uou " +
        "uu uy uya uye uyu ye yeu").split(" ").toSet()
    /** The ones with marks; a mark key that would give anything else is a plain letter. */
    private val MARKED = ("ă â ê ô ơ ư âu ây êu iê iêu yê yêu oă ôi ơi uâ uây uê uô uôi uơ uyê ưa ưi ưu ươ ưo uơi ươi ươu " +
        "ưoi ưou").split(" ").toSet()

    private class Syllable(val onset: String, val vowels: String, val coda: String)

    private fun toneOf(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).firstOrNull { it in TONES.values }
    private fun withoutTone(s: String) =
        Normalizer.normalize(Normalizer.normalize(s, Normalizer.Form.NFD).filter { it !in TONES.values }, Normalizer.Form.NFC)
    private fun plain(s: String) = s.map {
        when (it) { 'ă', 'â' -> 'a'; 'ê' -> 'e'; 'ô', 'ơ' -> 'o'; 'ư' -> 'u'; else -> it }
    }.joinToString("")

    /** [bare] (no tone, as typed) as a syllable, or null when it can't be a Vietnamese one. */
    private fun parse(bare: String): Syllable? {
        val m = SYLLABLE.matchEntire(bare.lowercase()) ?: return null
        if (plain(m.groupValues[2]) !in PLAIN) return null
        return Syllable(m.groupValues[1], m.groupValues[2], m.groupValues[3])
    }

    /** How many tones and marks [s] has (đ counts). */
    internal fun marks(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).count { it in '\u0300'..'\u036F' || it == 'đ' || it == 'Đ' }

    /** Could [word] be, or become, a Vietnamese word? Short forms without a vowel ("đc") and with a g ("nhưg") can. */
    internal fun canBeVietnamese(word: String): Boolean {
        val bare = withoutTone(word).lowercase()
        if (bare.none { it in "aăâeêioôơuưy" }) return true
        val s = parse(bare) ?: return parse(bare.removeSuffix("g"))?.coda == ""
        if (s.vowels != plain(s.vowels) && s.vowels !in MARKED) return false
        return s.coda !in STOPS || toneOf(word).let { it == null || it == TONES['s'] || it == TONES['j'] }
    }

    /** Puts [tone] on the right vowel of [bare] ("hoan" + grave = "hoàn", "hoa" + grave = "hòa"). */
    private fun place(bare: String, tone: Char?): String {
        val s = parse(bare) ?: return bare
        if (tone == null) return bare
        val marked = s.vowels.indexOfLast { it in "ăâêôơư" }
        val at = when {
            marked >= 0 -> if (s.vowels.startsWith("ưa") || s.vowels == "ưu" || s.vowels == "ưi") 0 else marked
            s.vowels.length == 1 -> 0
            s.coda.isNotEmpty() -> s.vowels.length - 1
            s.vowels.length == 3 -> 1
            else -> 0
        } + s.onset.length
        return bare.substring(0, at) + Normalizer.normalize(bare[at].toString() + tone, Normalizer.Form.NFC) + bare.substring(at + 1)
    }

    private fun sameCase(c: Char, like: Char) = if (like.isUpperCase()) c.uppercaseChar() else c

    /** [bare] with its vowel group replaced, letter for letter. */
    private fun withVowels(bare: String, s: Syllable, vowels: String) = bare.substring(0, s.onset.length) +
        vowels.mapIndexed { i, c -> sameCase(c, bare[s.onset.length + i]) }.joinToString("") +
        bare.substring(s.onset.length + vowels.length)

    internal fun isBareW(before: String, after: String, key: Char) =
        key.lowercaseChar() == 'w' && after.length == before.length + 1 && after.last().lowercaseChar() == 'ư'

    /** The word after [key] is typed at its end. */
    fun type(word: String, key: Char): String {
        val k = key.lowercaseChar()
        val tone = toneOf(word)
        val bare = withoutTone(word)
        val s = parse(bare)
        val literal = append(bare, key, tone, word)

        if (k == 'd') {
            val first = bare.firstOrNull() ?: return literal
            if (bare.length > 1 && s == null) return literal
            if (first.lowercaseChar() == 'd') return sameCase('đ', first) + word.substring(1)
            if (first.lowercaseChar() == 'đ') return sameCase('d', first) + word.substring(1) + key
            return literal
        }
        if (s == null) return if (k == 'w' && ONSET.matches(bare.lowercase())) word + sameCase('ư', key) else literal

        TONES[k]?.let { mark ->
            if (tone == mark) return bare + key
            if (s.coda in STOPS && k != 's' && k != 'j') return literal
            return place(bare, mark)
        }
        if (k == 'z') return if (tone != null) bare else literal

        if (k == 'a' || k == 'e' || k == 'o') {
            val hat = when (k) { 'a' -> 'â'; 'e' -> 'ê'; else -> 'ô' }
            // the same key again takes the mark back: "ôo" is a real "oo"
            if (hat in s.vowels) return place(withVowels(bare, s, s.vowels.replace(hat, k)), tone) + key
            val at = s.vowels.indexOfLast { plain(it.toString())[0] == k }
            if (at >= 0) {
                var v = s.vowels.replaceRange(at, at + 1, hat.toString())
                if (hat == 'ô') v = v.replace('ư', 'u')
                if (v in MARKED) return place(withVowels(bare, s, v), tone)
            }
            return literal
        }
        if (k == 'w') {
            val v = s.vowels
            val flat = v.replace('â', 'a').replace('ô', 'o')
            val horned = when {
                flat == "uo" && s.coda.isEmpty() && s.onset in setOf("th", "h", "kh") -> "uơ"
                flat.startsWith("uo") || flat.startsWith("ưo") || flat.startsWith("uơ") -> "ươ" + flat.drop(2)
                flat == "ua" || flat == "ui" || flat == "uu" -> "ư" + flat.drop(1)
                flat == "a" || flat == "oa" -> flat.replace('a', 'ă')
                flat == "o" || flat == "oi" -> flat.replace('o', 'ơ')
                flat == "u" -> "ư"
                else -> null
            }
            if (horned != null && horned != v) return place(withVowels(bare, s, horned), tone)
            if (v.any { it in "ăơư" })
                return place(withVowels(bare, s, v.map { when (it) { 'ă' -> 'a'; 'ơ' -> 'o'; 'ư' -> 'u'; else -> it } }.joinToString("")), tone) + key
        }
        return literal
    }

    /** A plain letter added; the tone moves if the syllable now wants it elsewhere ("hòa" + n = "hoàn"). */
    private fun append(bare: String, key: Char, tone: Char?, word: String): String {
        var next = bare + key
        var s = parse(next) ?: return word + key
        if (s.vowels.startsWith("uơ") && (s.coda.isNotEmpty() || s.vowels.length > 2)) {   // "thuơ" + n = "thươn"
            next = withVowels(next, s, "ư" + s.vowels.drop(1)); s = parse(next) ?: return word + key
        }
        return place(next, tone)
    }
}
