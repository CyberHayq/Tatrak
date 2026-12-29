package am.cyberhayq.chat.lock

import am.cyberhayq.chat.storage.Durable
import am.cyberhayq.chat.storage.JvmDurable
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.concurrent.thread
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The lock's file, its two counters, the pauses and the "no recovery" marker. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class LockFileTest {
    @get:Rule val temporary = TemporaryFolder()
    private val durable = JvmDurable.install()
    private val folder by lazy { temporary.newFolder("no_backup") }
    private val file get() = File(folder, "tatrak-app-lock")
    private val marker get() = File(folder, "tatrak-app-lock-no-recovery")

    private var now = 5_000_000L
    private var boot: Int? = 7
    private fun process() = PlannedLockFile(folder, { now }, { boot })

    @Before fun plannedFirst() { process() } // so that no test passes before the class exists

    @After fun restore() = JvmDurable.uninstall()

    // --- the file

    @Test fun readsTheExampleOfThePlan() {
        write(example())
        assertEquals("digits6", process().kind)
        assertEquals("RIGHT", process().tryCode(CODE))
    }

    @Test fun readsEveryAllowedValue() {
        val allowed = mapOf(
            "kind" to listOf("digits4", "digits6", "own"), "recovery" to listOf("account", "none"),
            "autoLockSeconds" to listOf(0, 60, 300, 3600), "pickerReturn" to listOf("minute", "always", "never"),
            "showText" to listOf(true, false), "fingerprint" to listOf("off", "on", "question"),
            "pausesFrom" to listOf(0, 3, 5, 10), "longestPauseSeconds" to listOf(60, 900, 3600),
            "action" to listOf("none", "logout", "erase", "delete"), "pending" to listOf("none", "logout", "erase", "delete"),
            "actionAt" to listOf(10, 15, 20), "countPasswords" to listOf(true, false),
            "memoryKb" to listOf(19456, 65536), "passes" to listOf(1, 10), "lanes" to listOf(1, 4),
        )
        for ((field, values) in allowed) for (value in values) {
            write(example().put(field, value))
            assertEquals("$field = $value", if (field == "kind") value else "digits6", process().kind)
        }
    }

    @Test fun aMissingFieldIsDamage() {
        for (field in example().keys().asSequence().toList()) {
            write(example().apply { remove(field) })
            assertEquals("without $field", "damaged", process().kind)
        }
        for (counter in listOf("pin", "password")) for (field in counters().keys().asSequence().toList()) {
            write(example().apply { getJSONObject(counter).remove(field) })
            assertEquals("without $counter.$field", "damaged", process().kind)
        }
    }

    @Test fun aWrongValueIsDamage() {
        val wrong = mapOf(
            "version" to listOf(0, 2, "x"), "kind" to listOf("digits5", "", 6), "salt" to listOf("", "!", base64(ByteArray(15))),
            "hash" to listOf("", "!", base64(ByteArray(31))), "memoryKb" to listOf(19455, 65537, "x"),
            "passes" to listOf(0, 11), "lanes" to listOf(0, 5), "recovery" to listOf("", "email"),
            "autoLockSeconds" to listOf(-1, 59, "x"), "pickerReturn" to listOf("", "ask"), "showText" to listOf("x", 1),
            "fingerprint" to listOf("", "yes"), "pausesFrom" to listOf(-1, 4), "longestPauseSeconds" to listOf(0, 61),
            "action" to listOf("", "format"), "actionAt" to listOf(0, 11), "countPasswords" to listOf("x", 0),
            "pending" to listOf("", "format"), "pin" to listOf(0, "x"), "password" to listOf(0, "x"),
        )
        assertEquals("every field", example().keys().asSequence().toSet(), wrong.keys)
        for ((field, values) in wrong) for (value in values) {
            write(example().put(field, value))
            assertEquals("$field = $value", "damaged", process().kind)
        }
        for (counter in listOf("pin", "password")) for (field in counters().keys()) for (value in listOf(-1, "x")) {
            write(example().apply { getJSONObject(counter).put(field, value) })
            assertEquals("$counter.$field = $value", "damaged", process().kind)
        }
        for (value in listOf(-0.5, 0.5, 1e30)) {
            write(example().apply { getJSONObject("pin").put("pauseStartMs", value) })
            assertEquals("pin.pauseStartMs = $value", "damaged", process().kind)
        }
    }

    @Test fun aWrongChecksumOrBrokenTextIsDamage() {
        write(example())
        val good = file.readText()
        for (bad in listOf("", "\n", good.substringAfter('\n'), good.dropLast(1), good.replace("digits6", "digits4"), "$good ")) {
            file.writeText(bad)
            assertEquals(bad.take(80), "damaged", process().kind)
        }
        file.writeText(good)
        assertEquals("digits6", process().kind)
    }

    @Test fun onlyAMissingFileMeansNoPin() {
        assertNull(process().kind)
        file.mkdir()
        assertEquals("a file that exists and cannot be read", "damaged", process().kind)
    }

    @Test fun aFolderThatCannotBeOpenedIsDamageAndDoesNotAllowThePassword() {
        assumeFalse("root reads everything", System.getProperty("user.name") == "root")
        assertTrue(folder.setExecutable(false, false))
        try {
            val lock = process()
            assertEquals("damaged", lock.kind)
            assertFalse(lock.passwordAllowed)
        } finally {
            folder.setExecutable(true, false)
        }
    }

    @Test fun aHashWithAnotherAllowedCostStillOpens() {
        write(example(memoryKb = 20480, passes = 1, lanes = 2))
        assertEquals("WRONG", process().tryCode("271829"))
        assertEquals("RIGHT", process().tryCode(CODE))
    }

    @Test fun theFileIsOutsideTheAndroidBackup() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        assertEquals(context.noBackupFilesDir, PlannedLockFile.folder(context))
        for (rules in listOf("data_extraction_rules", "backup_content")) {
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/$rules.xml"))
            val included = document.getElementsByTagName("include")
            assertTrue(rules, included.length > 0)
            for (i in 0 until included.length) {
                assertEquals(rules, "sharedpref", included.item(i).attributes.getNamedItem("domain").nodeValue)
            }
        }
    }

    // --- the code

    @Test fun storesAndComparesTheThreeKindsOfCode() {
        for ((kind, code, other) in listOf(
            Triple("digits4", "2718", "2719"), Triple("digits6", "271828", "271829"),
            Triple("own", "Tatrak7", "tatrak7"), Triple("own", "գաղտնի", "գաղտնիք"),
            Triple("own", "abcde\uD801\uDC00", "abcde\uD801\uDC01"), // a letter that takes two chars
        )) {
            assertTrue(code, process().setCode(kind, code))
            assertEquals(kind, process().kind)
            assertEquals(code, "WRONG", process().tryCode(other))
            assertEquals(code, "RIGHT", process().tryCode(code))
            // decoded apart from the rest: their random text may contain any four digits
            val stored = saved()
            val random = listOf("salt", "hash").map { String(Base64.getDecoder().decode(stored.remove(it) as String), Charsets.ISO_8859_1) }
            for (text in random + stored.toString()) assertFalse("the code itself is not stored", code in text)
        }
    }

    @Test fun refusesACodeThatDoesNotFitItsKind() {
        for ((kind, code) in listOf(
            "digits4" to "271", "digits4" to "27182", "digits4" to "27a8", "digits6" to "2718", "digits6" to "27182x",
            "own" to "abc12", "own" to "", "own" to "abc 12", "own" to "abc-12",
            "own" to "abcd\uD801\uDC00", // six chars, five letters
        )) assertFalse("$kind: '$code'", process().setCode(kind, code))
        assertNull("nothing is stored", process().kind)
        assertTrue(process().setCode("own", "abc123"))
    }

    @Test fun aNewCodeGetsItsOwnSaltAndKeepsTheOtherSettings() {
        write(example(pin = counters(tries = 3, mistakes = 2)).put("autoLockSeconds", 300).put("action", "erase"))
        val before = saved()
        assertTrue(process().setCode("digits6", CODE))
        val after = saved()
        assertNotEquals(before.getString("salt"), after.getString("salt"))
        assertNotEquals(before.getString("hash"), after.getString("hash"))
        assertEquals(300, after.getInt("autoLockSeconds"))
        assertEquals("erase", after.getString("action"))
        assertCounters(tries = 0, mistakes = 0)
    }

    // --- the two counters

    @Test fun aWrongCodeRaisesBothCountersAndTheRightOneClearsAll() {
        write(example(password = counters(tries = 4, mistakes = 4)))
        val lock = process()
        assertEquals("WRONG", lock.tryCode("271829"))
        assertCounters(tries = 1, mistakes = 1)
        assertCounters(tries = 4, mistakes = 4, of = "password")
        assertEquals("RIGHT", lock.tryCode(CODE))
        assertCounters(tries = 0, mistakes = 0)
        assertCounters(tries = 0, mistakes = 0, of = "password")
    }

    @Test fun aProcessKilledBeforeTheComparisonRaisesOnlyTheTries() {
        write(example())
        process().killedAfterTheFirstWrite { tryCode(CODE) }
        assertCounters(tries = 1, mistakes = 0)
        process().killedAfterTheFirstWrite {
            tryPassword { assertCounters(tries = 1, mistakes = 0, of = "password"); true } // on the disk before the comparison
        }
        assertCounters(tries = 1, mistakes = 0, of = "password")
    }

    @Test fun onlyTheTenthMistakeStoresTheAction() {
        write(example(pin = counters(tries = 9, mistakes = 9)).put("action", "erase"))
        process().killedAfterTheFirstWrite { tryCode("271829") }
        assertCounters(tries = 10, mistakes = 9)
        assertEquals("a killed attempt is not a mistake", "none", saved().getString("pending"))
        now += HOUR
        val writes = recordWrites { assertEquals("WRONG", process().tryCode("271829")) }
        val reached = writes.first { it.getJSONObject("pin").getInt("mistakes") == 10 }
        assertEquals("in the same write as the mistake", "erase", reached.getString("pending"))
        assertEquals("erase", saved().getString("pending"))
    }

    @Test fun theActionFollowsTheMistakesNotTheTries() {
        write(example(pin = counters(tries = 12, mistakes = 8)).put("action", "erase"))
        assertEquals("WRONG", process().tryCode("271829"))
        assertCounters(tries = 13, mistakes = 9)
        assertEquals("none", saved().getString("pending"))
    }

    @Test fun withoutAnActionTheTenthMistakeStoresNone() {
        write(example(pin = counters(tries = 9, mistakes = 9)))
        assertEquals("WRONG", process().tryCode("271829"))
        assertCounters(tries = 10, mistakes = 10)
        assertEquals("none", saved().getString("pending"))
    }

    @Test fun aWriteThatFailsBeforeTheRenameComparesNothing() {
        write(example())
        val lock = process()
        durable.stopBefore = "rename"
        assertEquals("NOT_SAVED", lock.tryCode(CODE))
        var asked = false
        assertEquals("NOT_SAVED", lock.tryPassword { asked = true; true })
        assertFalse("the password is not looked at", asked)
        assertCounters(tries = 0, mistakes = 0)
        durable.stopBefore = null
        assertEquals("RIGHT", lock.tryCode(CODE))
    }

    @Test fun aWriteThatFailsAfterTheRenameCountsWhatTheFileHolds() {
        write(example())
        val lock = process()
        durable.stopBefore = "fsync"
        assertEquals("NOT_SAVED", lock.tryCode(CODE))
        assertCounters(tries = 1, mistakes = 0)
        durable.stopBefore = null
        assertEquals("WRONG", lock.tryCode("271829"))
        assertCounters(tries = 2, mistakes = 1)
    }

    @Test fun theRightCodeClearsTheMistakesEvenWhenThatIsNotSaved() {
        write(example(pin = counters(tries = 9, mistakes = 9)).put("action", "erase"))
        val lock = process()
        afterEachWrite({ durable.stopBefore = "rename" }) { assertEquals("RIGHT", lock.tryCode(CODE)) }
        assertCounters(tries = 10, mistakes = 9)
        assertEquals("no pause after the right code", 0L, lock.pinPauseMs)
        assertEquals("NOT_SAVED", lock.tryCode("271829"))
        durable.stopBefore = null
        assertEquals("WRONG", lock.tryCode("271829"))
        assertCounters(tries = 1, mistakes = 1)
        assertEquals("one typo erases nothing", "none", saved().getString("pending"))
    }

    @Test fun aMistakeCountsEvenWhenOnlyItsOwnWriteFails() {
        write(example(pin = counters(tries = 8, mistakes = 8)).put("action", "erase").put("pausesFrom", 0))
        val lock = process()
        afterEachWrite({ durable.stopBefore = "rename" }) { assertEquals("WRONG", lock.tryCode("271829")) }
        assertCounters(tries = 9, mistakes = 8)
        durable.stopBefore = null
        assertEquals("WRONG", lock.tryCode("271829"))
        assertCounters(tries = 10, mistakes = 10)
        assertEquals("erase", saved().getString("pending"))
    }

    @Test fun aChangeThatIsInPlaceIsReportedAsDone() {
        write(example().put("recovery", "none"))
        val lock = process()
        durable.stopBefore = "rename ${file.name}"
        assertFalse("not in place", lock.setCode("digits4", "2718"))
        assertFalse("not in place", lock.setRecovery("account"))
        assertEquals("digits6", lock.kind)
        durable.stopBefore = "fsync"
        assertTrue("the new code", lock.setCode("digits4", "2718"))
        assertTrue("the recovery", lock.setRecovery("account"))
        durable.stopBefore = null
        assertTrue(process().passwordAllowed)
        assertEquals("RIGHT", process().tryCode("2718"))
    }

    @Test fun attemptsAtTheSameMomentAreAllCounted() {
        write(example().put("pausesFrom", 0))
        val lock = process()
        val go = CountDownLatch(1)
        val threads = List(8) { thread { go.await(); lock.tryPassword { false } } }
        go.countDown()
        threads.forEach { it.join(20_000) }
        assertCounters(tries = 8, mistakes = 8, of = "password")
    }

    // --- pauses

    @Test fun pausesFollowEverySetting() {
        for (from in listOf(3, 5, 10)) for (longest in listOf(60, 900, 3600)) {
            write(example().put("pausesFrom", from).put("longestPauseSeconds", longest))
            val lock = process()
            for (mistake in 1..from + 6) {
                assertEquals("WRONG", lock.tryPassword { false })
                val seconds = if (mistake < from) 0 else minOf(listOf(30, 60, 300, 900, 3600).getOrElse(mistake - from) { 3600 }, longest)
                assertEquals("from $from, longest $longest, mistake $mistake", seconds * 1000L, lock.passwordPauseMs)
                now += seconds * 1000L
            }
        }
    }

    @Test fun pausesTurnedOffNeverStart() {
        write(example().put("pausesFrom", 0))
        val lock = process()
        repeat(25) {
            assertEquals("WRONG", lock.tryPassword { false })
            assertEquals(0L, lock.passwordPauseMs)
        }
    }

    @Test fun nothingIsComparedOrCountedDuringAPause() {
        write(example(pin = counters(tries = 4, mistakes = 4)))
        val lock = process()
        assertEquals("WRONG", lock.tryCode("271829"))
        assertEquals(30_000L, lock.pinPauseMs)
        assertEquals("the password has its own pause", 0L, lock.passwordPauseMs)
        now += 29_999
        assertEquals("PAUSED", lock.tryCode(CODE))
        assertCounters(tries = 5, mistakes = 5)
        now += 1
        assertEquals("RIGHT", lock.tryCode(CODE))
    }

    @Test fun aKilledAttemptHasItsPauseToo() {
        write(example(pin = counters(tries = 4, mistakes = 4)))
        process().killedAfterTheFirstWrite { tryCode(CODE) }
        assertEquals(30_000L, process().pinPauseMs)
    }

    @Test fun aPauseGoesOnInANewProcess() {
        paused()
        now += 10_000
        assertEquals(20_000L, process().passwordPauseMs)
        now += 20_000
        assertEquals(0L, process().passwordPauseMs)
    }

    @Test fun aPauseStartsOverOnceAfterTheRestartOfThePhone() {
        paused()
        now = 3_000; boot = 8
        assertEquals(30_000L, process().passwordPauseMs)
        now += 20_000
        assertEquals("only once", 10_000L, process().passwordPauseMs)
    }

    @Test fun aRestartedPhoneThatRunsLongerThanBeforeDoesNotEndAPause() {
        paused()
        now += HOUR; boot = 8
        assertEquals(30_000L, process().passwordPauseMs)
    }

    @Test fun withoutABootCountAPauseEndsInItsProcessAndStartsOverInTheNext() {
        boot = null
        val first = paused()
        now += 20_000
        assertEquals(10_000L, first.passwordPauseMs)
        val second = process()
        assertEquals(30_000L, second.passwordPauseMs)
        now += 30_000
        assertEquals(0L, second.passwordPauseMs)
        assertEquals("a pause that was seen to end does not return", 0L, process().passwordPauseMs)
    }

    @Test fun aPauseThatCannotBeSavedStillRunsOutAndIsNotShorter() {
        for (count in listOf(null, 8)) {
            now = 5_000_000; boot = 7
            paused()
            now += HOUR; boot = count
            val lock = process()
            durable.stopBefore = "rename"
            assertEquals("boot count $count", 30_000L, lock.passwordPauseMs)
            now += 20_000
            assertEquals("NOT_SAVED", lock.tryCode(CODE))
            assertEquals("boot count $count", 10_000L, lock.passwordPauseMs)
            now += 10_000
            assertEquals("boot count $count", 0L, lock.passwordPauseMs)
            assertEquals("NOT_SAVED", lock.tryPassword { true })
            assertEquals("boot count $count", 0L, lock.passwordPauseMs)
            durable.stopBefore = null
            assertEquals("RIGHT", lock.tryPassword { true })
        }
    }

    // --- the marker of "no recovery"

    @Test fun theMarkerIsWrittenBeforeTheFileAndRemovedAfterIt() {
        write(example())
        assertTrue(process().passwordAllowed)
        val markerThere = ArrayList<Boolean>()
        afterEachWrite({ markerThere += marker.exists() }) { assertTrue(process().setRecovery("none")) }
        assertEquals("chosen", listOf(true), markerThere)
        assertTrue(marker.exists())
        assertFalse(process().passwordAllowed)
        markerThere.clear()
        afterEachWrite({ markerThere += marker.exists() }) { assertTrue(process().setRecovery("account")) }
        assertEquals("undone", listOf(true), markerThere)
        assertFalse(marker.exists())
        assertTrue(process().passwordAllowed)
    }

    @Test fun aReadableFileDecidesAndCorrectsTheMarker() {
        write(example())
        durable.stopBefore = "rename ${file.name}"
        assertFalse("killed between the two writes", process().setRecovery("none"))
        durable.stopBefore = null
        assertTrue(marker.exists())
        assertTrue(process().passwordAllowed)
        assertFalse(marker.exists())
        write(example().put("recovery", "none"))
        assertFalse(process().passwordAllowed)
        assertTrue(marker.exists())
    }

    @Test fun withADamagedFileTheMarkerDecides() {
        file.writeText("broken")
        assertTrue(process().passwordAllowed)
        marker.createNewFile()
        assertFalse(process().passwordAllowed)
        assertTrue("a damaged file does not remove it", marker.exists())
    }

    @Test fun theFirstPasswordOnADamagedFileStartsCounting() {
        file.writeText("broken")
        durable.stopBefore = "rename"
        var asked = false
        assertEquals("NOT_SAVED", process().tryPassword { asked = true; true })
        assertFalse(asked)
        durable.stopBefore = null
        repeat(5) { assertEquals("WRONG", process().tryPassword { false }) }
        assertEquals("damaged", process().kind)
        assertEquals("damaged", saved().getString("kind"))
        assertCounters(tries = 5, mistakes = 5, of = "password")
        assertEquals("the default pauses", 30_000L, process().passwordPauseMs)
    }

    // --- helpers

    /** Four wrong passwords and the fifth, which starts a pause of 30 seconds. */
    private fun paused(): PlannedLockFile {
        write(example(password = counters(tries = 4, mistakes = 4)))
        val lock = process()
        assertEquals("WRONG", lock.tryPassword { false })
        assertEquals(30_000L, lock.passwordPauseMs)
        return lock
    }

    private fun example(memoryKb: Int = 19456, passes: Int = 2, lanes: Int = 1, pin: JSONObject = counters(), password: JSONObject = counters()) =
        JSONObject().put("version", 1).put("kind", "digits6")
            .put("salt", base64(SALT)).put("hash", base64(hash(memoryKb, passes, lanes)))
            .put("memoryKb", memoryKb).put("passes", passes).put("lanes", lanes)
            .put("recovery", "account").put("autoLockSeconds", 60).put("pickerReturn", "minute").put("showText", false)
            .put("fingerprint", "off").put("pausesFrom", 5).put("longestPauseSeconds", 3600)
            .put("action", "none").put("actionAt", 10).put("countPasswords", false)
            .put("pin", pin).put("password", password).put("pending", "none")

    private fun counters(tries: Int = 0, mistakes: Int = 0) = JSONObject().put("tries", tries).put("mistakes", mistakes)
        .put("pauseSeconds", 0).put("pauseStartMs", 0).put("bootCount", 0)

    private fun write(json: JSONObject) {
        val text = json.toString(2)
        file.writeText(sha256(text) + "\n" + text)
    }

    /** What the file holds, its checksum checked. */
    private fun saved(): JSONObject {
        val text = file.readText()
        assertEquals("checksum", sha256(text.substringAfter('\n')), text.substringBefore('\n'))
        return JSONObject(text.substringAfter('\n'))
    }

    private fun assertCounters(tries: Int, mistakes: Int, of: String = "pin") {
        val counter = saved().getJSONObject(of)
        assertEquals("$of: tries, mistakes", tries to mistakes, counter.getInt("tries") to counter.getInt("mistakes"))
    }

    private fun afterEachWrite(look: () -> Unit, run: () -> Unit) {
        Durable.platform = object : Durable.Platform {
            override fun sync(stream: FileOutputStream) = durable.sync(stream)
            override fun rename(from: String, to: String) { durable.rename(from, to); if (to == file.path) look() }
            override fun fsync(path: String) = durable.fsync(path)
        }
        try { run() } finally { Durable.platform = durable }
    }

    private fun recordWrites(run: () -> Unit) = ArrayList<JSONObject>().also { writes -> afterEachWrite({ writes += saved() }, run) }

    /** Runs an attempt and puts back the file as its first write left it: what a kill right after that write leaves. */
    private fun PlannedLockFile.killedAfterTheFirstWrite(attempt: PlannedLockFile.() -> Unit) {
        val writes = ArrayList<ByteArray>()
        afterEachWrite({ writes += file.readBytes() }) { attempt() }
        file.writeBytes(writes.first())
    }

    private companion object {
        const val CODE = "271828"
        const val HOUR = 3_600_000L
        val SALT = ByteArray(16) { it.toByte() }
        val hashes = HashMap<Triple<Int, Int, Int>, ByteArray>()

        fun hash(memoryKb: Int, passes: Int, lanes: Int) = hashes.getOrPut(Triple(memoryKb, passes, lanes)) {
            val argon2 = Argon2BytesGenerator()
            argon2.init(
                Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withIterations(passes).withMemoryAsKB(memoryKb).withParallelism(lanes).withSalt(SALT).build(),
            )
            ByteArray(32).also { argon2.generateBytes(CODE.toCharArray(), it) }
        }

        fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
