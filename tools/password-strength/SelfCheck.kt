package am.cyberhayq.chat.password

import java.io.File
import kotlin.random.Random
import kotlin.system.exitProcess

/** Checks every pattern, the edge cases and the time calculation. Argument: the lists directory. */
fun main(args: Array<String>) {
    val strength = PasswordStrength { File(args[0], it).inputStream() }
    fun log(password: String, vararg context: String) = strength.guessesLog10(password, context.toList(), 2026)
    var failed = 0
    fun check(name: String, value: Double, range: ClosedFloatingPointRange<Double>) {
        if (value !in range) {
            failed++
            println("FAILED $name: $value is not in $range")
        }
    }
    fun check(name: String, ok: Boolean) = check(name, if (ok) 1.0 else 0.0, 1.0..1.0)

    // every pattern is weak, and the same length without the pattern is not
    check("top password", log("123456"), 0.0..0.5)
    check("dictionary, Russian", log("солнце"), 0.5..4.0)
    check("dictionary, Armenian", log("ընտանիք"), 0.5..4.0)
    check("name", log("Наталья"), 0.5..4.0)
    check("case adds little", log("Password") - log("password"), 0.1..1.0)
    check("l33t", log("P@ssw0rd"), 0.3..3.0)
    check("reversed", log("drowssap"), 0.3..3.0)
    check("wrong layout, Russian word", log("gfhjkm"), 0.3..4.0)
    check("wrong layout, Russian word 2", log("ghbdtn"), 0.3..4.0)
    check("wrong layout, English word", log("зфыыцщкв"), 0.3..4.0)
    check("wrong layout, Armenian word", log("yntaniq") - log("ընտանիք"), 0.0..2.0)
    check("transliterated", log("solnyshko"), 0.5..5.0)
    check("repeated character", log("aaaaaaaaaaaa"), 0.5..4.0)
    check("repeated word", log("солнцесолнце") - log("солнце"), 0.1..1.5)
    check("repeated later", log("k7#mQz2x-k7#mQz2x") - log("k7#mQz2x"), 0.1..3.5)
    check("sequence", log("abcdefghijkl"), 0.5..4.0)
    check("sequence down, Russian", log("млкйизж"), 0.5..4.5)
    check("walk", log("zxcvfdsa"), 0.5..5.0)
    check("walk, Russian", log("фывапролд"), 0.5..4.0)
    check("walk, Armenian", log("ասդֆգհյկլ"), 0.5..4.0)
    check("keypad", log("147896321"), 0.5..5.0)
    check("year", log("солнце1987") - log("солнце"), 1.0..2.2)
    check("date", log("17.05.1987"), 3.0..5.5)
    check("date, digits only", log("17051987"), 3.0..5.0)
    check("phone number", log("+79165830472"), 5.0..10.0)
    check("context", log("vardges") - log("vardges", "vardges.xyz@example.org"), 0.5..9.0)
    check("context, whole address", log("vardges.xyz@example.org", "vardges.xyz@example.org"), 0.0..1.0)
    check("context, app name", log("tatrak2026"), 0.5..3.0)

    check("random", log("k7#mQz2x"), 11.0..15.8)
    check("random, longer", log("xK9#vTq2Lm"), 14.0..19.8)
    check("four random words", log("correct horse battery staple"), 10.0..20.0)
    check("a longer password is not weaker", log("k7#mQz2xw") >= log("k7#mQz2x"))

    check("empty", log(""), 0.0..0.0)
    for (one in listOf("a", "Я", "ա", " ", "€", "\uD83D\uDE00", "\uD83D", "\u0301", "\u0000")) check("one character", log(one), 0.0..2.5)
    check("spaces only", log("            "), 0.0..4.0)
    check("one emoji of many code points", log("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"), 0.0..8.0)
    check("combining accent", log("и\u0306од") == log("йод"))
    check("ё is е", log("ёлка") == log("елка"))
    check("mixed scripts", log("солнцеsunարև"), 3.0..12.0)
    val start = System.nanoTime()
    val long = log("k7#mQz2xВр".repeat(20_000).reversed())
    check("very long input is finite", long.isFinite() && long > 0)
    check("very long input, seconds", (System.nanoTime() - start) / 1e9, 0.0..2.0)
    check("very long random input", log(List(5000) { Char(Random.nextInt(33, 127)) }.joinToString("")).isFinite())

    fun time(log: Double, perGuess: Double, unit: CrackTime.Unit, amount: Double) {
        val time = CrackTime.of(log, perGuess)
        check("$log at $perGuess: ${time.unit}", time.unit == unit)
        check("$log at $perGuess: amount", time.amount, amount * 0.99..amount * 1.01)
    }
    time(0.0, 0.5, CrackTime.Unit.SECONDS, 0.5)
    time(3.0, 0.1, CrackTime.Unit.MINUTES, 100 / 60.0)
    time(4.0, 1.0, CrackTime.Unit.HOURS, 1e4 / 3600)
    time(5.0, 1.0, CrackTime.Unit.DAYS, 1e5 / 86400)
    time(7.0, 1.0, CrackTime.Unit.MONTHS, 1e7 / 2629746)
    time(8.0, 1.0, CrackTime.Unit.YEARS, 1e8 / 31556952)
    time(10.0, 1.0, CrackTime.Unit.CENTURIES, 1e10 / 3155695200)
    check("absurd time", CrackTime.of(400.0, 1.0).let { it.unit == CrackTime.Unit.CENTURIES && it.seconds.isInfinite() })

    println(if (failed == 0) "self-check passed" else "$failed checks failed")
    if (failed > 0) exitProcess(1)
}
