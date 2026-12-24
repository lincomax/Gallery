package org.fossify.gallery.helpers

import java.io.InputStream
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** English words and how common they are. */
class OcrDictionary(input: InputStream) {
    /** Rarity is higher for words that are used less, about 3 for "the", 10 for "motor" and 19 for the rarest ones. */
    class Entry(val word: String, val rarity: Float, val canSuggest: Boolean) {
        val lowercase = word.lowercase()
        val letters = getLetters(lowercase)
    }

    private val entries = HashMap<String, Entry>(200000)
    private val mixedCase = HashSet<String>()
    private val suggestions = HashMap<Int, ArrayList<Entry>>()

    init {
        var rarity = 0f
        input.bufferedReader().forEachLine { line ->
            when {
                line.isEmpty() || line[0] == '#' -> Unit
                line[0].isDigit() -> rarity = 3 + (222 - line.toInt()) * 0.0727f
                else -> {
                    val word = line.removePrefix("-")
                    // an unusual name shouldn't turn into a similar one that is better known, only days, months and the like are common enough
                    val maxRarity = if (word[0].isUpperCase()) MAX_NAME_RARITY else MAX_SUGGESTION_RARITY
                    val entry = Entry(word, rarity, word === line && word.length >= MIN_LENGTH && rarity < maxRarity)
                    entries[entry.lowercase] = entry
                    if (word.drop(1).any { it.isUpperCase() }) {
                        mixedCase.add(word)
                    }

                    if (entry.canSuggest) {
                        suggestions.getOrPut(word.length) { ArrayList() }.add(entry)
                    }
                }
            }
        }
    }

    fun find(word: String) = entries[word.lowercase()]

    /** Whether the word is normally written with capitals inside, like JavaScript or MHz. */
    fun isMixedCase(word: String) = word in mixedCase

    fun isName(word: String) = find(word)?.word?.first()?.isUpperCase() == true

    /** Words with this many letters, the most common ones first. */
    fun getSuggestions(length: Int): List<Entry> = suggestions[length].orEmpty()

    companion object {
        const val MIN_LENGTH = 4
        private const val MAX_SUGGESTION_RARITY = 16.3f
        private const val MAX_NAME_RARITY = 10.8f

        /** The letters a word has, as one bit for each. */
        fun getLetters(word: String) = word.fold(0) { letters, char -> letters or (1 shl (char.lowercaseChar() - 'a' and 31)) }
    }
}

/**
 * Fixes common mistakes in text read from a photo: capitals in the middle of a word (COunter), digits in words and letters in numbers (b0dy, o8),
 * words split by a gap (Communicat ion) and words that are a letter or two off (Doun). Whatever it isn't sure about stays as it was read,
 * since a word that was changed into a wrong one is harder to notice than a misread one.
 */
class OcrCorrector(private val dictionary: OcrDictionary, wordsToKeep: Collection<String>) {
    private class Match(val word: String, val cost: Float)

    private val wordsToKeep = wordsToKeep.map { it.lowercase() }.toSet()
    private var pageWords = emptyMap<OcrDictionary.Entry, Float>()

    fun correct(rows: List<List<OcrWord>>): List<List<OcrWord>> {
        // capitals and digits first, so the words are as clean as possible when they are looked up
        val cleaned = rows.map { row -> row.map { it.withText(fixTokens(it.text) { token -> fixDigits(fixCapitals(token)) }) } }

        // the words of a page tend to repeat, so a misread one is likely another word of the same page
        val words = cleaned.flatMap { getWords(it) }
        val known = words.filter { isKnown(it) }
        pageWords = known.mapNotNull { dictionary.find(it) }.filter { it.canSuggest }.groupingBy { it }.eachCount()
            .mapValues { -ln(0.25f * it.value / max(known.size, 60)) }

        return cleaned.map { row -> if (isEnglish(row, words, known)) fixRow(joinSplitWords(row)) else row }
    }

    private fun fixRow(row: List<OcrWord>): List<OcrWord> {
        // a capital in the middle of a normal sentence is most likely a name, so that can only be another one like Tuesday
        val isSentence = row.count { it.text[0].isLowerCase() } * 2 > row.size
        return row.mapIndexed { index, word ->
            val isName = isSentence && index > 0 && word.text[0].isUpperCase()
            word.withText(fixTokens(word.text) { fixSpelling(it, isName) })
        }
    }

    // names, codes and other languages are full of unknown words, a wrong guess is likely there
    private fun isEnglish(row: List<OcrWord>, pageWords: List<String>, knownPageWords: List<String>): Boolean {
        val words = getWords(row)
        return knownPageWords.size * 2 > pageWords.size && (words.size < 4 || words.count { isKnown(it) } * 2 >= words.size)
    }

    private fun getWords(row: List<OcrWord>) = row.filter { !isCode(it.text) }
        .flatMap { word -> TOKEN.findAll(word.text).map { it.value } }
        .filter { word -> word.length > 2 && word.all { it.isLetter() } }

    // web and email addresses, file names and the like, or letters that English doesn't have
    private fun isCode(text: String) = CODE.containsMatchIn(text) || text.any { it.isLetter() && it.code > 127 }

    private fun fixTokens(text: String, fix: (String) -> String): String {
        if (isCode(text) || text.lowercase() in wordsToKeep) {
            return text
        }
        return TOKEN.replace(text) { if (it.value.lowercase() in wordsToKeep) it.value else fix(it.value) }
    }

    private fun isKnown(word: String) = word.lowercase() in wordsToKeep || dictionary.find(word) != null || word.length > 4 && dictionary.find(word.removeSuffix("s")) != null

    // some letters look the same as capital and small letter, so they get mixed up in the middle of a word
    private fun fixCapitals(token: String): String {
        if (token.length < 4 || !token.all { it.isLetter() } || dictionary.isMixedCase(token)) {
            return token
        }

        val inner = token.drop(1)
        val capitals = inner.filter { it.isUpperCase() }
        val small = token.filter { it.isLowerCase() }
        if (capitals.isEmpty() || small.isEmpty()) {
            return token
        }

        if (capitals.all { it in SAME_SHAPE } && !isCapitalOnPurpose(token)) {
            val fixed = token[0] + inner.lowercase()
            val isDoubleCapital = token.length > 4 && token[1] == 'O' && token.drop(2).all { it.isLowerCase() }
            if (isDoubleCapital || isKnown(fixed)) {
                return fixed
            }
        }

        // the other way around, but not in McDONALD or the plural of an abbreviation like PDFs
        val isUppercase = small.all { it.uppercaseChar() in SAME_SHAPE } && small.length < token.length / 2f && !token.startsWith("Mc")
        val isCommon = (dictionary.find(token)?.rarity ?: Float.MAX_VALUE) < MAX_FIX_RARITY
        return if (isUppercase && isCommon && !(small == "s" && token.endsWith("s"))) token.uppercase() else token
    }

    // like in iCloud, macOS, LaCroix and MotorSpeed
    private fun isCapitalOnPurpose(token: String): Boolean {
        val isBrand = token[0].isLowerCase() && token[1].isUpperCase() && token[1] != 'O' || token.takeLast(2).all { it.isUpperCase() }
        val isName = NAME_START.containsMatchIn(token) && (dictionary.find(token)?.rarity ?: Float.MAX_VALUE) > COMMON_RARITY
        val second = token.indexOfLast { it.isUpperCase() }
        val isTwoWords = second >= 3 && token.length - second >= 3 && isKnown(token.take(second)) && isKnown(token.drop(second))
        return isBrand || isName || isTwoWords
    }

    private fun fixDigits(token: String): String {
        val digits = token.count { it.isDigit() }
        val letters = token.length - digits
        return when {
            digits == 0 || letters == 0 -> token
            NUMBER.matches(token) -> fixNumber(token)
            letters > digits && letters > 2 && digits < 5 -> fixDigitsInWord(token)
            else -> token
        }
    }

    // O8 is a number, but O2, I95, 90o and 10l can be meant like that
    private fun fixNumber(token: String): String {
        if (token == "O2" || token == "O3") {
            return token
        }
        return token.replace(LEADING_O) { "0".repeat(it.value.length) }.replace(INNER_O) { "0".repeat(it.value.length) }.replace(INNER_L, "1")
    }

    private fun fixDigitsInWord(token: String): String {
        var options = listOf("")
        for (char in token.lowercase()) {
            val letters = if (char.isDigit()) DIGIT_LETTERS[char - '0'] else char.toString()
            options = options.flatMap { start -> letters.map { start + it } }
        }

        val best = options.mapNotNull { dictionary.find(it) }.minByOrNull { it.rarity } ?: return token
        // Tray5 and 5pin are fine even if trays and spin are words too, but a 0 is never in front of a word
        val withoutDigits = dictionary.find(token.trim { it.isDigit() })
        val isOnPurpose = withoutDigits != null && withoutDigits.rarity < best.rarity + 6 && token[0] != '0' && token.last() != '0'
        return if (best.rarity < MAX_FIX_RARITY && !isOnPurpose) matchCase(best.word, token) else token
    }

    private fun fixSpelling(token: String, isName: Boolean): String {
        val word = token.removeSuffix("'s").removeSuffix("’s")
        val fixed = (if (isFixable(word)) findWord(word) else null)?.word ?: return token
        return if (isName && !dictionary.isName(fixed)) token else fixed + token.drop(word.length)
    }

    private fun isFixable(word: String) = word.length >= OcrDictionary.MIN_LENGTH && word.all { it.isLetter() } && word.drop(1).none { it.isUpperCase() } && !isKnown(word)

    // the word that was most likely misread, if there is one that stands out
    private fun findWord(read: String): Match? {
        val unknownCost = getUnknownCost(read)
        val isCapitalized = read[0].isUpperCase()
        val letters = OcrDictionary.getLetters(read)
        var best: OcrDictionary.Entry? = null
        var bestCost = Float.MAX_VALUE
        var secondCost = Float.MAX_VALUE

        fun check(entry: OcrDictionary.Entry, rarity: Float) {
            // most words have too many other letters, so those don't need a closer look
            val differentLetters = max((entry.letters and letters.inv()).countOneBits(), (letters and entry.letters.inv()).countOneBits())
            val maxCost = min(unknownCost, secondCost) - rarity
            if (entry === best || differentLetters * PAIR_COST / 2 > maxCost) {
                return
            }

            val cost = rarity + getMisreadCost(entry.lowercase, isCapitalized, read, maxCost)
            if (cost < bestCost) {
                secondCost = bestCost
                bestCost = cost
                best = entry
            } else if (cost < secondCost) {
                secondCost = cost
            }
        }

        val lengths = read.length - 2..read.length + 2
        pageWords.forEach { (entry, rarity) -> if (entry.word.length in lengths) check(entry, min(rarity, entry.rarity)) }
        for (length in lengths) {
            for (entry in dictionary.getSuggestions(length)) {
                if (entry.rarity > min(unknownCost, secondCost)) break
                check(entry, entry.rarity)
            }
        }

        val isCertain = bestCost + CERTAINTY < min(unknownCost, secondCost)
        return best?.takeIf { isCertain }?.let { Match(matchCase(it.word, read), bestCost) }
    }

    // how unlikely it is that a word that isn't in the dictionary was read right, names are often not in there
    private fun getUnknownCost(word: String) = (if (word[0].isUpperCase()) 3.5f else 5.5f) + word.length * 2f

    private fun joinSplitWords(row: List<OcrWord>): List<OcrWord> {
        val result = ArrayList<OcrWord>()
        var index = 0
        while (index < row.size) {
            // most pieces first, or Communi cat ion ends up as Communicate ion
            var count = min(MAX_PIECES, row.size - index)
            var joined: OcrWord? = null
            while (count > 1 && joined == null) {
                joined = joinWords(row.subList(index, index + count))
                if (joined == null) count--
            }
            result.add(joined ?: row[index])
            index += count
        }
        return result
    }

    private fun joinWords(pieces: List<OcrWord>): OcrWord? {
        val start = FIRST_PART.matchEntire(pieces.first().text)?.groupValues ?: return null
        val end = SECOND_PART.matchEntire(pieces.last().text)?.groupValues ?: return null
        val parts = listOf(start[2]) + pieces.subList(1, pieces.lastIndex).map { it.text } + end[1]
        val isKept = parts.any { it.lowercase() in wordsToKeep }
        if (isKept || !pieces.zipWithNext().all { isClose(it.first, it.second) } || parts.all { dictionary.find(it) != null }) {
            return null
        }

        val whole = parts.joinToString("")
        if (whole.length <= OcrDictionary.MIN_LENGTH) {
            return null
        }

        val match = dictionary.find(whole)?.let { Match(whole, it.rarity) } ?: (if (isFixable(whole)) findWord(whole) else null) ?: return null
        val apart = parts.sumOf { part -> (dictionary.find(part)?.rarity ?: min(getUnknownCost(part), findWord(part)?.cost ?: Float.MAX_VALUE)).toDouble() }
        val isLikelier = match.cost + GAP_COST * (parts.size - 1) + CERTAINTY < apart
        return if (isLikelier) pieces.reduce { first, second -> first.joinedWith(second, start[1] + match.word + end[2]) } else null
    }

    private fun isClose(first: OcrWord, second: OcrWord): Boolean {
        val letterWidth = min((first.right - first.left) / first.text.length, (second.right - second.left) / second.text.length)
        return second.left - first.right < letterWidth * 1.5f && abs(first.centerY - second.centerY) < min(first.height, second.height) / 2
    }

    private fun matchCase(word: String, read: String): String {
        val letters = read.filter { it.isLetter() }
        return when {
            letters.length > 1 && letters.count { it.isUpperCase() } > letters.length / 2 -> word.uppercase()
            // a digit is as tall as a capital, a 1 can also be a small l
            letters[0].isUpperCase() && read[0].isLetter() || read[0].isDigit() && word[0] != 'l' -> word.replaceFirstChar { it.uppercaseChar() }
            else -> word
        }
    }

    /** How unlikely it is that [word] gets read as [read], stops looking at [maxCost]. */
    private fun getMisreadCost(word: String, isCapitalized: Boolean, read: String, maxCost: Float): Float {
        var beforePrevious = FloatArray(read.length + 1)
        var previous = FloatArray(read.length + 1) { it * EXTRA_COST }
        var current = FloatArray(read.length + 1)
        for (i in 1..word.length) {
            val letter = if (i == 1 && isCapitalized) word[0].uppercaseChar() else word[i - 1]
            val missingCost = if (i > 1 && word[i - 1] == word[i - 2]) DOUBLE_COST else if (word[i - 1] in "rilt") THIN_COST else MISSING_COST
            current[0] = previous[0] + missingCost
            var lowest = current[0]
            for (j in 1..read.length) {
                var cost = previous[j - 1] + getSwapCost(letter, read[j - 1])
                cost = min(cost, previous[j] + missingCost)
                cost = min(cost, current[j - 1] + if (j > 1 && read[j - 1] == read[j - 2]) DOUBLE_COST else EXTRA_COST)
                if (j > 1 && isPair(letter, read[j - 2], read[j - 1])) cost = min(cost, previous[j - 2] + PAIR_COST)
                if (i > 1 && isPair(read[j - 1], word[i - 2], letter)) cost = min(cost, beforePrevious[j - 1] + PAIR_COST)
                current[j] = cost
                lowest = min(lowest, cost)
            }

            if (lowest > maxCost + PAIR_COST) {
                return Float.MAX_VALUE
            }

            val reused = beforePrevious
            beforePrevious = previous
            previous = current
            current = reused
        }
        return previous[read.length]
    }

    // two letters that look like one when they touch
    private fun isPair(single: Char, first: Char, second: Char) = when (single) {
        'm' -> first == 'r' && second == 'n' || first == 'n' && second == 'n'
        'w' -> first == 'v' && second == 'v'
        'd' -> first == 'c' && second == 'l'
        'h' -> first == 'l' && second == 'i'
        'n' -> first == 'r' && second == 'i'
        else -> false
    }

    private fun getSwapCost(letter: Char, read: Char) = if (letter == read) 0f else if (letter.code < 128 && read.code < 128) SWAP_COSTS[letter.code * 128 + read.code] else SWAP_COST

    companion object {
        private val TOKEN = Regex("[A-Za-z0-9]+(?:['’][A-Za-z]+)?")
        private val CODE = Regex("""[@\\=#]|://|^www\.|^/|[A-Za-z0-9]_[A-Za-z0-9]|[a-z0-9]\.[a-z]{2}""")
        private val NUMBER = Regex("[0-9OolI]+")
        private val LEADING_O = Regex("^[oO]+(?=\\d)")
        private val INNER_O = Regex("(?<=\\d)(?:[oO]+(?=\\d)|O+$)")
        private val INNER_L = Regex("(?<=\\d)[lI](?=\\d)|^l(?=\\d)")
        private val FIRST_PART = Regex("([^A-Za-z0-9]*)([A-Za-z]{2,})")
        private val SECOND_PART = Regex("([a-z]{2,})([^A-Za-z0-9]*)")

        private val NAME_START = Regex("^(?:Mc|Mac|La|Le|De|Di|Da|Du|Van|St)[A-Z]")

        private const val SAME_SHAPE = "COSUVWXZ"
        private val DIGIT_LETTERS = listOf("o", "li", "z", "3", "a", "s", "bg", "t", "b", "gy")

        private const val SWAP_COST = 9f
        private const val EXTRA_COST = 8.5f
        private const val DOUBLE_COST = 4.5f
        private const val PAIR_COST = 4.5f
        private const val THIN_COST = 5.5f
        private const val MISSING_COST = 6.5f
        private const val GAP_COST = 4f
        private const val MAX_PIECES = 3
        private const val CERTAINTY = 2.3f
        private const val MAX_FIX_RARITY = 16.3f
        private const val COMMON_RARITY = 11f

        // the first letter gets read as the second one, from the mistakes OCR made on labels and printouts
        private const val OFTEN_MISREAD = "mn oe ft li ce ae il lt it wu wv eo ao TI TJ"
        private const val SOMETIMES_MISREAD =
            "co nm oa se na rt ua sa ns nr rv yv vy uv vu un nu hb bh ec dt kt tf hn gq qg gy rn DO OD PF FP EF FE BR RB BE EB CG GC HN NH MN NM IL LI IT UV VU VY YV KX"

        private val SWAP_COSTS = FloatArray(128 * 128) { SWAP_COST }.apply {
            SOMETIMES_MISREAD.split(" ").forEach { this[it[0].code * 128 + it[1].code] = 4.7f }
            OFTEN_MISREAD.split(" ").forEach { this[it[0].code * 128 + it[1].code] = 3.5f }
        }
    }
}
