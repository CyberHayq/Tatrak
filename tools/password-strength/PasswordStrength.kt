package am.cyberhayq.chat.password

import java.io.InputStream
import java.text.Normalizer
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Estimates how many guesses an attacker needs for a password: the cheapest way to build it from
 * dictionary words, dates, keyboard walks, sequences, repeats and leftover characters. Costs are
 * log10 of a number of guesses, so the costs of the parts add up.
 *
 * Every simplification goes towards too few guesses: calling a weak password strong is the error
 * that hurts. The password is never logged; the working copies are wiped before returning.
 */
class PasswordStrength(open: (String) -> InputStream) {
    private val words = WordTable(19)
    private val letters = LetterModel()

    init {
        for (list in LISTS) {
            open(list).bufferedReader().useLines { lines ->
                lines.forEachIndexed { index, word ->
                    val folded = IntArray(word.length) { fold(word[it].code) }
                    val cost = log10(index + 1.0)
                    words.put(folded, cost)
                    letters.learn(folded)
                    if (folded[0] > 0x7f) {
                        val latin = transliterate(word)
                        words.put(latin, cost + TRANSLITERATED)
                        letters.learn(latin)
                    }
                }
            }
        }
        // Mobile phone numbers: without the known prefix 11 digits would count as 10^11.
        for (prefix in listOf("79", "89", "+79", "374", "+374", "tatrak")) {
            words.put(codePoints(prefix).map(::fold).toIntArray(), KNOWN)
        }
    }

    /**
     * log10 of the number of guesses. [context] holds words an attacker would try first, such as
     * the account address: whole and split into its parts.
     */
    fun guessesLog10(
        password: CharSequence,
        context: List<String> = emptyList(),
        year: Int = Calendar.getInstance().get(Calendar.YEAR),
    ): Double {
        val raw = codePoints(password)
        if (raw.isEmpty()) return 0.0
        val known = WordTable(10)
        context.flatMap { it.split(NOT_WORD) + it }.filter { it.length in 3..MAX_WORD }.take(100).forEach {
            known.put(codePoints(it).map(::fold).toIntArray(), KNOWN)
        }
        val text = IntArray(raw.size) { fold(raw[it]) }
        try {
            return Parse(raw, text, known, year).cheapest()
        } finally {
            raw.fill(0)
            text.fill(0)
        }
    }

    /** One password: [best] at i is the cost of the cheapest way to build the first i characters. */
    private inner class Parse(val raw: IntArray, val text: IntArray, val known: WordTable, val year: Int) {
        private val n = raw.size
        private val upper = BooleanArray(n) { Character.isUpperCase(raw[it]) }

        // tokens[from * (n + 1) + to] is the cheapest single part that covers from until to
        private val tokens = DoubleArray((n + 1) * (n + 1)) { Double.MAX_VALUE }

        fun cheapest(): Double {
            leftovers()
            wordsIn(text, upper, null, 0.0)
            unlistedWords(text, upper, 0.0)
            for (leet in LEET) {
                changedWords({ i -> leet[raw[i]] ?: text[i] }, { i -> raw[i] in leet }, upper, LEET_WORD)
            }
            for ((from, to) in WRONG_LAYOUTS) {
                val shift = BooleanArray(n) { from.shifted(raw[it]) }
                changedWords({ i -> from.typedAs(raw[i], to) }, { false }, shift, WRONG_LAYOUT)
            }
            sequences()
            WALKS.forEach(::walks)
            dates()
            copies()

            val best = DoubleArray(n + 1) { Double.MAX_VALUE }
            best[0] = 0.0
            for (to in 1..n) for (from in 0 until to) {
                val join = if (from == 0) 0.0 else JOIN
                best[to] = min(best[to], best[from] + tokens[from * (n + 1) + to] + join)
            }
            tokens.fill(0.0)
            return max(best[n], 0.0)
        }

        private fun offer(from: Int, to: Int, cost: Double) {
            val at = from * (n + 1) + to
            if (cost < tokens[at]) tokens[at] = cost
        }

        /** Characters nothing else explains. */
        private fun leftovers() {
            for (from in 0 until n) {
                var random = 0.0
                for (at in from until n) {
                    val kind = Kind.of(raw[at])
                    val repeatedSymbol = kind.symbol && (0 until at).any { raw[it] == raw[at] }
                    random += if (repeatedSymbol) SAME_SYMBOL else kind.cost
                    if (at > from && kind != Kind.of(raw[at - 1]) && !repeatedSymbol) random += CLASS_CHANGE
                    offer(from, at + 1, random)
                }
            }
        }

        /** Names and word forms the lists lack: they look like words, so a larger list has them. */
        private fun unlistedWords(chars: IntArray, shift: BooleanArray, extra: Double) {
            for (from in 0 until n) {
                var letterCosts = 0.0
                var cases = 0.0
                var typedLetter = false // digits alone are no Armenian word, though they share its keys
                for (at in from until min(n, from + MAX_UNLISTED)) {
                    letterCosts += letters.cost(chars, at, from) ?: break
                    if (shift[at] != (at > from && shift[at - 1])) cases += CASE_CHANGE
                    typedLetter = typedLetter || Character.isLetter(raw[at])
                    if (!typedLetter) continue
                    val wordLike = letterCosts <= WORD_LIKE * (at + 1 - from)
                    offer(from, at + 1, (if (wordLike) min(letterCosts, ANY_WORD) else letterCosts) + cases + extra)
                }
            }
        }

        private fun changedWords(
            char: (Int) -> Int,
            substituted: (Int) -> Boolean,
            shift: BooleanArray,
            extra: Double,
        ) {
            val changed = IntArray(n, char)
            wordsIn(changed, shift, BooleanArray(n, substituted), extra)
            unlistedWords(changed, shift, extra)
            changed.fill(0)
        }

        private fun wordsIn(chars: IntArray, shift: BooleanArray, substituted: BooleanArray?, extra: Double) {
            for (start in 0 until n) for (step in intArrayOf(1, -1)) {
                var hash = 0L
                var shifts = 0
                var changes = 0
                for (length in 1..MAX_WORD) {
                    val at = start + step * (length - 1)
                    if (at !in 0 until n || chars[at] == 0) break
                    hash = WordTable.next(hash, chars[at])
                    if (shift[at]) shifts++
                    if (substituted?.get(at) == true) changes++
                    if (length < 2) continue
                    val rank = min(words[hash], known[hash])
                    if (rank == Double.MAX_VALUE) continue
                    val from = min(start, at)
                    val case = when {
                        shifts == 0 -> 0.0
                        shifts == 1 && shift[from] -> LOG_2
                        else -> max(LOG_2, logChoose(length, shifts))
                    }
                    val reversed = if (step < 0) LOG_2 else 0.0
                    offer(from, from + length, rank + case + reversed + extra + changes * LOG_2)
                }
            }
        }

        /** abc, 9876, 2468, клмн */
        private fun sequences() {
            for (from in 0 until n - 2) {
                val step = text[from + 1] - text[from]
                if (step == 0 || abs(step) > 5) continue
                val kind = Kind.of(raw[from])
                val obvious = kind != Kind.of(raw[max(from, 1) - 1]) || from == 0
                val start = if (obvious) LOG_4 else kind.cost
                var to = from + 2
                while (to < n && text[to] - text[to - 1] == step && Kind.of(text[to]) == Kind.of(text[from])) {
                    to++
                    offer(from, to, start + log10((to - from) * 2.0) + log10(abs(step).toDouble()))
                }
            }
        }

        /** Neighbouring keys: qwerty, йцукен, zaq12wsx, 2580 */
        private fun walks(layout: Layout) {
            for (from in 0 until n - 2) {
                var previous = 0
                var turns = 0
                for (to in from + 2..n) {
                    val a = layout.key(raw[to - 2])
                    val b = layout.key(raw[to - 1])
                    if (a < 0 || b < 0 || b - a !in layout.neighbours) break
                    if (b - a != previous) turns++
                    previous = b - a
                    if (to - from >= 3) offer(from, to, WALK_START + log10((to - from).toDouble()) + turns * WALK_TURN)
                }
            }
        }

        private fun dates() {
            for (from in 0 until n) for (format in DATES) {
                if (from + format.length > n) continue
                val part = HashMap<Char, Int>()
                val fits = format.indices.all { i ->
                    val char = raw[from + i]
                    if (format[i] == '.') char < 0x7f && char.toChar() in "./-_ "
                    else (char in '0'.code..'9'.code).also { part[format[i]] = (part[format[i]] ?: 0) * 10 + char - '0'.code }
                }
                if (!fits || part['D'].let { it != null && it !in 1..31 } || part['M'].let { it != null && it !in 1..12 }) continue
                val years = part['Y']?.let {
                    when {
                        "YYYY" in format -> if (it in 1900..year + 20) abs(year - it) else null
                        else -> min(abs(year - 1900 - it), abs(year - 2000 - it))
                    } ?: continue
                }
                var cost = 0.0
                if (years != null) cost += log10(max(years, 20).toDouble())
                if ('D' in format) cost += log10(366.0)
                if ('.' in format) cost += LOG_4
                offer(from, from + format.length, cost)
            }
        }

        /** A part that repeats what stands before it: aaaa, abcabc, anna1990anna */
        private fun copies() {
            for (from in 1 until n) for (offset in 1..from) {
                var to = from
                var sameCase = true
                while (to < n && text[to] == text[to - offset]) {
                    if (raw[to] != raw[to - offset]) sameCase = false
                    to++
                    val length = to - from
                    val case = if (sameCase) 0.0 else LOG_2
                    if (length % offset == 0) offer(from, to, LOG_2 + log10(length / offset.toDouble()) + case)
                    else if (length >= 3) offer(from, to, LOG_4 + log10(from.toDouble()) + case)
                }
            }
        }
    }

    companion object {
        /** File names for the constructor; the order does not matter. */
        val LISTS = listOf("passwords.txt", "en.txt", "ru.txt", "hy.txt", "names.txt")

        // Longer passwords are judged by their beginning, which bounds the time.
        private const val MAX_LENGTH = 128
        private const val MAX_WORD = 40
        private const val LOG_2 = 0.301
        private const val LOG_4 = 0.602
        private const val JOIN = 0.3
        private const val KNOWN = 0.5
        private const val TRANSLITERATED = 0.3
        private const val LEET_WORD = 0.3
        private const val WRONG_LAYOUT = 0.5
        private const val ANY_WORD = 5.5
        private const val WORD_LIKE = 1.4
        private const val MAX_UNLISTED = 16
        private const val CLASS_CHANGE = 0.48
        private const val CASE_CHANGE = 0.3
        private const val SAME_SYMBOL = 0.3
        private const val WALK_START = 1.0
        private const val WALK_TURN = 0.5

        private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
        private val DATES = listOf(
            "YYYY", "DDMM", "MMDD", "DDMMYY", "MMDDYY", "YYMMDD", "DDMMYYYY", "MMDDYYYY", "YYYYMMDD",
            "DD.MM", "DD.MM.YY", "DD.MM.YYYY", "MM.DD.YYYY", "YYYY.MM.DD", "D.M.YYYY", "D.MM.YYYY", "DD.M.YYYY",
        )
        // Two readings, because 1 stands for i and for l.
        private val LEET = listOf("@a4a3e1i!i0o\$s5s7t+t8b6g9g(c2z", "@a4a3e1l!l0o\$s5s7t+t8b6b9q(c2z").map { pairs ->
            pairs.chunked(2).associate { it[0].code to it[1].code }
        }
        private val EN = Layout(
            "`1234567890-= " + " qwertyuiop[]\\" + " asdfghjkl;'  " + " zxcvbnm,./   ",
            "~!@#$%^&*()_+ " + " QWERTYUIOP{}|" + " ASDFGHJKL:\"  " + " ZXCVBNM<>?   ",
        )
        private val RU = Layout(
            "ё1234567890-= " + " йцукенгшщзхъ\\" + " фывапролджэ  " + " ячсмитьбю.   ",
            "Ё!\"№;%:?*()_+ " + " ЙЦУКЕНГШЩЗХЪ/" + " ФЫВАПРОЛДЖЭ  " + " ЯЧСМИТЬБЮ,   ",
        )
        // xkeyboard-config am(phonetic-alt); the letter rows equal Android's Armenian keyboard.
        private val HY = Layout(
            "՝էթփձջւևրչճ-ժ " + " քոեռտըւիօպխծշ" + " ասդֆգհյկլ;՛  " + " զղցվբնմ,․/   ",
            "՜ԷԹՓՁՋՒ ՐՉՃ—Ժ " + " ՔՈԵՌՏԸՒԻՕՊԽԾՇ" + " ԱՍԴՖԳՀՅԿԼ։\"  " + " ԶՂՑՎԲՆՄ«»՞   ",
        )
        // The top row of Android's Armenian keyboard (AOSP LatinIME).
        private val HY_PHONE = Layout(" էթփձջրչճժծ".padEnd(56), " ԷԹՓՁՋՐՉՃԺԾ".padEnd(56))
        private val KEYPAD = Layout("123 456 789  0", "", setOf(1, -1, 4, -4, 3, -3, 5, -5))
        private val WALKS = listOf(EN, RU, HY, HY_PHONE, KEYPAD)
        private val WRONG_LAYOUTS = listOf(EN to RU, RU to EN, EN to HY, HY to EN)

        private const val RU_FROM = "абвгдежзийклмнопрстуфхцчшщъыьэюя"
        private val RU_TO = "a b v g d e zh z i y k l m n o p r s t u f h ts ch sh sch  y  e yu ya".split(" ")
        private const val HY_FROM = "աբգդեզէըթժիլխծկհձղճմյնշոչպջռսվտրցւփքօֆև"
        private val HY_TO =
            "a b g d e z e y t zh i l kh ts k h dz gh ch m y n sh o ch p j r s v t r c v p q o f ev".split(" ")
        private val LATIN = (RU_FROM.toList() zip RU_TO).toMap() + (HY_FROM.toList() zip HY_TO)

        private fun transliterate(word: String): IntArray = buildString {
            for (char in word.replace("ու", "u")) append(LATIN[fold(char.code).toChar()] ?: char)
        }.map { it.code }.toIntArray()

        private fun fold(char: Int) = Character.toLowerCase(char).let { if (it == 'ё'.code) 'е'.code else it }

        /** The first [MAX_LENGTH] code points, with letters and their accents joined. */
        private fun codePoints(text: CharSequence): IntArray {
            val start = text.subSequence(0, min(text.length, MAX_LENGTH * 2))
            val joined = if (start.any { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }) {
                Normalizer.normalize(start, Normalizer.Form.NFC)
            } else {
                start
            }
            val points = IntArray(min(joined.length, MAX_LENGTH))
            var count = 0
            var at = 0
            while (at < joined.length && count < points.size) {
                points[count] = Character.codePointAt(joined, at)
                at += Character.charCount(points[count++])
            }
            return points.copyOf(count).also { points.fill(0) }
        }

        private fun logChoose(n: Int, k: Int): Double =
            (1..min(k, n - k)).sumOf { log10((n + 1.0 - it) / it) }
    }

    /** What a leftover character costs: fewer choices than its script has, never more. */
    private enum class Kind(val cost: Double, val symbol: Boolean = false) {
        DIGIT(1.0), LATIN(1.415), LATIN_UPPER(1.415), CYRILLIC(1.505), CYRILLIC_UPPER(1.505),
        ARMENIAN(1.58), ARMENIAN_UPPER(1.58), SPACE(0.3, true), COMMON_SYMBOL(1.0, true), SYMBOL(1.505, true),
        OTHER_LETTER(1.3), PICTURE(2.0), MODIFIER(0.3);

        companion object {
            fun of(char: Int): Kind = when (char) {
                in '0'.code..'9'.code -> DIGIT
                in 'a'.code..'z'.code -> LATIN
                in 'A'.code..'Z'.code -> LATIN_UPPER
                in 0x430..0x45f -> CYRILLIC
                in 0x400..0x42f -> CYRILLIC_UPPER
                in 0x561..0x587 -> ARMENIAN
                in 0x531..0x556 -> ARMENIAN_UPPER
                ' '.code -> SPACE
                in 0x21..0x7e -> if (char.toChar() in "!.@-_*#$?+,") COMMON_SYMBOL else SYMBOL
                // skin tones, joiners and presentation forms belong to the emoji before them
                0x200d, in 0xfe00..0xfe0f, in 0x1f3fb..0x1f3ff -> MODIFIER
                in 0x1f1e6..0x1f1ff -> OTHER_LETTER
                else -> when {
                    Character.getType(char) == Character.NON_SPACING_MARK.toInt() -> MODIFIER
                    Character.isLetterOrDigit(char) -> OTHER_LETTER
                    else -> PICTURE
                }
            }
        }
    }

    /** Keys in four rows of 14; the rows are shifted so that a key touches two keys above it. */
    private class Layout(
        private val plain: String,
        private val shift: String,
        val neighbours: Set<Int> = setOf(1, -1, -14, -13, 14, 13),
    ) {
        fun key(char: Int): Int =
            if (char > 0xffff || char == ' '.code) -1
            else plain.indexOf(char.toChar()).let { if (it >= 0) it else shift.indexOf(char.toChar()) }

        fun shifted(char: Int) = char <= 0xffff && char != ' '.code && char.toChar() in shift && char.toChar() !in plain

        /** The character the same key gives in [other], in lower case; 0 when there is none. */
        fun typedAs(char: Int, other: Layout): Int =
            key(char).let { if (it < 0 || other.plain[it] == ' ') 0 else fold(other.plain[it].code) }
    }

    /**
     * Word to cost. Keeps 64-bit hashes instead of the words: small, fast to load, and parts of the
     * password are looked up without making strings of them.
     */
    private class WordTable(private val bits: Int) {
        private val keys = LongArray(1 shl bits)
        private val costs = FloatArray(1 shl bits)

        fun put(word: IntArray, cost: Double) {
            val hash = word.fold(0L, ::next)
            val at = slot(hash)
            if (keys[at] == 0L || cost < costs[at]) costs[at] = cost.toFloat()
            keys[at] = hash
        }

        operator fun get(hash: Long): Double =
            slot(hash).let { if (keys[it] == 0L) Double.MAX_VALUE else costs[it].toDouble() }

        private fun slot(hash: Long): Int {
            var at = (hash * -0x61c8864680b583ebL ushr (64 - bits)).toInt()
            while (keys[at] != 0L && keys[at] != hash) at = (at + 1) and (keys.size - 1)
            return at
        }

        companion object {
            fun next(hash: Long, char: Int): Long = (hash + char) * -0x4b47d0c5a1a6e30bL
        }
    }

    /**
     * How likely a letter is after the two before it, learned from the word lists. Makes an
     * unlisted name or word form cheaper than random letters of the same length.
     */
    private class LetterModel {
        private val triples = ShortArray(SIZE * SIZE * SIZE)
        private val pairs = IntArray(SIZE * SIZE)

        fun learn(word: IntArray) {
            for (at in word.indices) {
                val pair = context(word, at, 0)
                val triple = pair * SIZE + index(word[at])
                if (triples[triple] < Short.MAX_VALUE) {
                    triples[triple]++
                    pairs[pair]++
                }
            }
        }

        /** null for characters the lists do not teach. */
        fun cost(text: IntArray, at: Int, from: Int): Double? {
            val index = index(text[at])
            if (index == OTHER) return null
            val pair = context(text, at, from)
            return -log10((triples[pair * SIZE + index] + SMOOTHING / SIZE) / (pairs[pair] + SMOOTHING))
        }

        private fun context(text: IntArray, at: Int, from: Int): Int =
            (if (at < from + 2) OTHER else index(text[at - 2])) * SIZE + if (at == from) OTHER else index(text[at - 1])

        private fun index(char: Int): Int = when (char) {
            in 'a'.code..'z'.code -> char - 'a'.code
            in 0x430..0x44f -> char - 0x430 + 26
            in 0x561..0x587 -> char - 0x561 + 58
            else -> OTHER
        }

        private companion object {
            const val OTHER = 97
            const val SIZE = 98
            const val SMOOTHING = 30.0
        }
    }
}

/** How long the guesses take, as a number and as the unit a user is shown. */
class CrackTime(val seconds: Double) {
    enum class Unit(val seconds: Double) {
        SECONDS(1.0), MINUTES(60.0), HOURS(3600.0), DAYS(86400.0), MONTHS(2629746.0), YEARS(31556952.0),
        CENTURIES(3155695200.0),
    }

    val unit: Unit = Unit.entries.last { it == Unit.SECONDS || seconds >= it.seconds }

    /** At least 1, except below one second; infinite for absurdly long times. */
    val amount: Double = seconds / unit.seconds

    companion object {
        /**
         * One RTX 4090 with hashcat 7.0.0 at m=64 MiB, t=3, p=1: 1703 guesses per second (hashcat's
         * release notes). Our p=4 fills the same memory the same number of times.
         */
        const val GPU_SECONDS_PER_GUESS = 1 / 1703.0

        fun of(guessesLog10: Double, secondsPerGuess: Double) = CrackTime(10.0.pow(guessesLog10) * secondsPerGuess)
    }
}
