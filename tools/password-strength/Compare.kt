package am.cyberhayq.chat.password

import com.nulabinc.zxcvbn.Zxcvbn
import com.nulabinc.zxcvbn.ZxcvbnBuilder
import com.nulabinc.zxcvbn.io.Resource
import com.nulabinc.zxcvbn.matchers.DictionaryLoader
import com.nulabinc.zxcvbn.matchers.SlantedKeyboardLoader
import com.nulabinc.zxcvbn.StandardDictionaries
import com.nulabinc.zxcvbn.StandardKeyboards
import java.io.File
import java.util.Locale
import kotlin.math.log10
import kotlin.random.Random
import kotlin.system.measureNanoTime
import me.gosimple.nbvcxz.Nbvcxz

private const val RU_KEYBOARD = """ёЁ 1! 2" 3№ 4; 5% 6: 7? 8* 9( 0) -_ =+
    йЙ цЦ уУ кК еЕ нН гГ шШ щЩ зЗ хХ ъЪ
     фФ ыЫ вВ аА пП рР оО лЛ дД жЖ эЭ
      яЯ чЧ сС мМ иИ тТ ьЬ бБ юЮ .,
"""

private val SAMPLES = listOf(
    "123456", "Password1!", "P@ssw0rd2024", "anna199000", "Anna1990!", "aaaaaaaaaaaa", "qwertyuiop12", "k7#mQz2x",
    "xK9#vTq2Lm", "пароль123", "йцукен12345", "привет2024", "Наталья1990", "gfhjkm123", "река фонарь билет сосна",
    "correct horse battery staple",
)

private class Row(val set: String, val truth: Double, val password: String)

/** Arguments: the lists directory, then a test set file, or none for the sample list and timings only. */
fun main(args: Array<String>) {
    Locale.setDefault(Locale.ROOT)
    val lists = args[0]
    lateinit var ours: PasswordStrength
    lateinit var zxcvbn: Zxcvbn
    lateinit var zxcvbnOurLists: Zxcvbn
    lateinit var nbvcxz: Nbvcxz
    println("## Load: first time and median of 5 more, ms; heap kept, MB")
    load("zxcvbn4j 1.8.2") { zxcvbn = Zxcvbn(); zxcvbn.measure("a") }
    load("zxcvbn4j + our lists") { zxcvbnOurLists = withOurLists(lists); zxcvbnOurLists.measure("a") }
    load("nbvcxz 1.5.1") { nbvcxz = Nbvcxz(); nbvcxz.estimate("a") }
    load("ours") { ours = PasswordStrength { File(lists, it).inputStream() }; ours.guessesLog10("a") }

    val estimators: List<Pair<String, (String) -> Double>> = listOf(
        "zxcvbn4j" to { zxcvbn.measure(it).guessesLog10 },
        "zxcvbn4j+lists" to { zxcvbnOurLists.measure(it).guessesLog10 },
        "nbvcxz" to { log10(nbvcxz.estimate(it).guesses.toDouble()) },
        "ours" to { ours.guessesLog10(it) },
    )

    println("\n## Samples, log10 of guesses\n")
    println("| Password | " + estimators.joinToString(" | ") { it.first } + " |\n|---|" + "---:|".repeat(4))
    for (sample in SAMPLES) println("| `$sample` | " + estimators.joinToString(" | ") { "%.1f".format(it.second(sample)) } + " |")
    val long = List(128) { Random(it).nextInt(33, 127).toChar() }.joinToString("")
    println("\nOurs, longest input (128 characters), ms: %.1f".format(List(20) { measureNanoTime { ours.guessesLog10(long) } }.min() / 1e6))
    if (args.size < 2) return

    val rows = File(args[1]).readLines().map { it.split("\t", limit = 3).let { (set, truth, word) -> Row(set, truth.toDouble(), word) } }
    val sets = rows.groupBy { it.set }
    val banned = File(lists, "passwords.txt").readLines().toHashSet()
    println("\n## Time per estimate over ${rows.size} passwords, ms: mean, median, 99th percentile, maximum")
    val estimates = estimators.map { (name, estimate) ->
        val times = DoubleArray(rows.size)
        val values = rows.mapIndexed { i, row ->
            val start = System.nanoTime()
            estimate(row.password).also { times[i] = (System.nanoTime() - start) / 1e6 }
        }
        val mean = times.average()
        times.sort()
        println("%-15s %7.2f %7.2f %7.2f %7.2f".format(name, mean, times[times.size / 2], times[times.size * 99 / 100], times.last()))
        rows.zip(values).toMap()
    }

    fun table(title: String, cell: (List<Row>, Map<Row, Double>) -> String) {
        println("\n## $title\n\n| Set | truth | " + estimators.joinToString(" | ") { it.first } + " |\n|---|---:|" + "---:|".repeat(4))
        for ((set, members) in sets) {
            val truth = members.map { it.truth }.sorted()
            println("| $set | %.1f | ".format(truth[truth.size / 2]) + estimates.joinToString(" | ") { cell(members, it) } + " |")
        }
    }
    table("Median error, log10(estimate) - log10(truth), with the 10th and 90th percentile") { members, values ->
        val errors = members.map { values.getValue(it) - it.truth }.sorted()
        "%+.1f (%+.1f..%+.1f)".format(errors[errors.size / 2], errors[errors.size / 10], errors[errors.size * 9 / 10])
    }
    for ((name, limit) in listOf("10^12" to 12.0, "10^10" to 10.0, "10^8" to 8.0, "35 bits (Molly)" to log10(2.0) * 35)) {
        fun wrong(members: List<Row>, values: Map<Row, Double>): String {
            val (weak, strong) = members.partition { it.truth < limit - 1e-9 }
            val accepted = weak.count { values.getValue(it) >= limit }
            val refused = strong.count { values.getValue(it) < limit }
            return listOfNotNull(
                if (weak.isEmpty()) null else "accepted %.1f%%".format(100.0 * accepted / weak.size),
                if (strong.isEmpty()) null else "refused %.1f%%".format(100.0 * refused / strong.size),
            ).joinToString(", ")
        }
        table("Threshold $name: weak wrongly accepted, strong wrongly refused", ::wrong)
        println("| **All sets** | | " + estimates.joinToString(" | ") { "**${wrong(rows, it)}**" } + " |")
        val baseline = rows.associateWith { if (it.password.length >= 15 && it.password.lowercase() !in banned) limit else 0.0 }
        println("\nAll sets, at least 15 characters and not in passwords.txt: ${wrong(rows, baseline)}")
    }
}

private fun withOurLists(lists: String): Zxcvbn = ZxcvbnBuilder()
    .dictionaries(StandardDictionaries.loadAllDictionaries() + PasswordStrength.LISTS.map { name ->
        DictionaryLoader("our-$name", Resource { File(lists, name).inputStream() }).load()
    })
    .keyboards(StandardKeyboards.loadAllKeyboards() +
        SlantedKeyboardLoader("ru", Resource { RU_KEYBOARD.byteInputStream() }).load())
    .build()

private fun load(name: String, create: () -> Unit) {
    fun used(): Long {
        repeat(3) { System.gc() }
        return Runtime.getRuntime().run { totalMemory() - freeMemory() }
    }
    fun time(): Double = System.nanoTime().let { create(); (System.nanoTime() - it) / 1e6 }
    val before = used()
    val first = time()
    val kept = used() - before
    val later = List(5) { time() }.sorted()[2]
    println("%-22s %7.0f %7.0f %7.1f".format(name, first, later, kept / 1e6))
}
