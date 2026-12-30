package am.cyberhayq.chat.lock

import android.content.Context
import android.util.Log
import am.cyberhayq.chat.storage.Durable
import eu.siacs.conversations.Config
import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.json.JSONObject

/** NOT_SAVED: the attempt could not be counted, so nothing was compared. */
internal enum class Attempt { RIGHT, WRONG, PAUSED, NOT_SAVED }

/**
 * The PIN, its counters and pauses, in one file outside the Android backup: the SHA-256 of the rest in hex, a line
 * break, JSON. One instance per process owns the file. An attempt takes up to a second and most calls may write to
 * the disk: use them off the main thread, except [kind] and the four below it.
 */
internal class LockFile(folder: File, private val elapsed: () -> Long, private val bootCount: () -> Int?) {
    private val file = File(folder, "tatrak-app-lock")

    /** Exists while "no recovery" is chosen; it decides only when [file] is damaged. */
    private val marker = File(folder, "tatrak-app-lock-no-recovery")

    /** Null: no PIN. Newer than the file after a [keep] that was not saved; the next write stores it. */
    @Volatile private var data: Data? = read()

    /** Pauses whose start is known to be of this process, for a phone that does not tell its boot count. */
    private val startedHere = HashSet<Which>()

    init {
        // a kill between the two writes left them apart
        data?.takeIf { it.kind != DAMAGED }?.let {
            try { if (it.recovery == NONE) addMarker() else removeMarker() } catch (e: Exception) { Log.w(Config.LOGTAG, "lock marker not corrected", e) }
        }
    }

    /** Null without a PIN, "damaged" when there is a file that cannot be used. */
    val kind: String? get() = data?.kind

    /** These four only look at what was read already, so the main thread may ask. */
    val autoLockSeconds: Int get() = data?.autoLockSeconds ?: 60
    val pickerReturn: String get() = data?.pickerReturn ?: "minute"
    val showText: Boolean get() = data?.showText ?: false

    /** "off", "on", or "question": the phone's fingerprints have changed and the user has not answered yet. */
    val fingerprint: String get() = data?.fingerprint ?: "off"
    /** Whether the PIN keypad shows its digits in a random order. */
    val shuffleDigits: Boolean get() = data?.shuffleDigits == true

    /** [pinPauseMs] at a glance for the first frame: writes nothing, so a pause of an earlier boot may show wrong. */
    val pinPauseShownMs: Long
        get() {
            val pin = data?.pin ?: return 0
            val whole = pin.pauseSeconds * 1000L
            return if (whole == 0L) 0 else (whole - (elapsed() - pin.pauseStartMs)).coerceIn(0, whole)
        }

    /** Whether the password of an account may open the lock. */
    val passwordAllowed: Boolean
        @Synchronized get() = data?.let { if (it.kind == DAMAGED) !exists(marker) else it.recovery == ACCOUNT } ?: false

    /** What is left of the pause, 0 for none. */
    val pinPauseMs: Long @Synchronized get() = pauseLeft(Which.PIN)
    val passwordPauseMs: Long @Synchronized get() = pauseLeft(Which.PASSWORD)

    /** Stores a new code and clears the counters; the other settings stay. False: it does not fit [kind] or was not saved. */
    @Synchronized fun setCode(kind: String, code: String): Boolean {
        if (!fits(kind, code)) return false
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val next = (data ?: Data()).copy(
            kind = kind, salt = salt, memoryKb = MEMORY_KB, passes = PASSES, lanes = LANES, pin = Counter(), password = Counter(),
        )
        return change(next.copy(hash = next.hashOf(code)))
    }

    /** Turns the lock off. False: the file is still there and the lock stays. */
    @Synchronized fun remove(): Boolean {
        try {
            Files.deleteIfExists(file.toPath())
        } catch (e: Exception) {
            Log.w(Config.LOGTAG, "app lock not removed", e)
            return false
        }
        data = null
        startedHere.clear()
        try {
            Durable.syncDirectory(checkNotNull(file.parentFile))
            removeMarker()
        } catch (e: Exception) { // after a crash the lock may be back: closed, not open
            Log.w(Config.LOGTAG, "app lock removal not synced", e)
        }
        return true
    }

    /** "account" or "none"; false: not saved. */
    @Synchronized fun setRecovery(recovery: String): Boolean {
        require(recovery in RECOVERIES)
        return change((data ?: return false).copy(recovery = recovery))
    }

    /** False: not saved. "on" is not in force then, the other two are until the process ends. */
    @Synchronized fun setFingerprint(state: String): Boolean {
        val next = (data?.takeIf { it.kind != DAMAGED } ?: return false).copy(fingerprint = state)
        if (change(next)) return true
        if (state != "on") data = next
        return false
    }

    /** Only for a PIN. False: not saved, and the old value holds. */
    @Synchronized fun setShuffleDigits(on: Boolean): Boolean =
        change((data?.takeIf { it.kind == "digits4" || it.kind == "digits6" } ?: return false).copy(shuffleDigits = on))

    /** After an unlock by fingerprint. */
    @Synchronized fun clearCounters() {
        val now = data ?: return
        val next = now.copy(pin = Counter(), password = Counter())
        if (next != now) keep(next)
    }

    /** True also when only the last sync failed: the file has the change, so the old code no longer opens. */
    private fun change(next: Data) = save(next) || data === next

    @Synchronized fun tryCode(code: String): Attempt {
        val now = data
        if (now == null || now.kind == DAMAGED) return Attempt.WRONG
        return attempt(Which.PIN) { MessageDigest.isEqual(now.hash, now.hashOf(code)) }
    }

    /** [matches] compares the typed password with those of the accounts. */
    @Synchronized fun tryPassword(matches: () -> Boolean): Attempt =
        if (passwordAllowed) attempt(Which.PASSWORD, matches) else Attempt.WRONG

    private fun attempt(which: Which, matches: () -> Boolean): Attempt {
        if (pauseLeft(which) > 0) return Attempt.PAUSED
        val before = data ?: return Attempt.WRONG
        // Counted before the comparison, so killing the app gains no free try. A kill is not a mistake, though:
        // it must not bring the action closer.
        val tries = before[which].tries + 1
        val pause = before.pauseAfter(tries)
        val counted = if (pause == 0) Counter(tries, before[which].mistakes) else before[which].copy(tries = tries).startingNow(pause)
        if (!save(before.with(which, counted))) return Attempt.NOT_SAVED
        startedHere += which
        if (matches()) {
            keep(before.copy(pin = Counter(), password = Counter())) // or the next typo could bring the action
            return Attempt.RIGHT
        }
        val wrong = before.with(which, counted.copy(mistakes = counted.mistakes + 1))
        val reached = which == Which.PIN && wrong.action != NONE && wrong.pin.mistakes >= wrong.actionAt
        keep(if (reached) wrong.copy(pending = wrong.action) else wrong)
        return Attempt.WRONG
    }

    private fun pauseLeft(which: Which): Long {
        val now = data ?: return 0
        var counter = now[which]
        if (counter.pauseSeconds == 0) return 0
        // elapsedRealtime starts again with the phone, so a pause of an earlier boot is counted from its beginning
        val sameBoot = which in startedHere || counter.bootCount != UNKNOWN_BOOT && counter.bootCount == boot()
        if (!sameBoot || counter.pauseStartMs > elapsed()) {
            counter = counter.startingNow(counter.pauseSeconds)
            keep(now.with(which, counter))
            startedHere += which
        }
        val left = counter.pauseSeconds * 1000L - (elapsed() - counter.pauseStartMs)
        if (left > 0) return left
        keep(now.with(which, Counter(counter.tries, counter.mistakes))) // seen to end: it does not return in the next process
        return 0
    }

    private fun Counter.startingNow(seconds: Int) = copy(pauseSeconds = seconds, pauseStartMs = elapsed(), bootCount = boot())

    private fun boot() = bootCount() ?: UNKNOWN_BOOT

    /** For what holds in this process even when it cannot be saved. */
    private fun keep(next: Data) { if (!save(next)) data = next }

    /** False when it failed. The new content may be in place even then: if the file holds it, it counts. */
    private fun save(next: Data): Boolean {
        val bytes = next.toBytes()
        try {
            if (next.kind != DAMAGED && next.recovery == NONE) addMarker() // before the file, removed after it
            Durable.durableWrite(file, bytes)
        } catch (e: Exception) { // IOException, and ErrnoException of the system calls
            Log.w(Config.LOGTAG, "app lock not saved", e)
            val inPlace = try { Files.readAllBytes(file.toPath()).contentEquals(bytes) } catch (_: Exception) { false }
            if (inPlace) data = next
            return false
        }
        data = next
        if (next.kind != DAMAGED && next.recovery == ACCOUNT) {
            try { removeMarker() } catch (e: Exception) { Log.w(Config.LOGTAG, "lock marker not removed", e) } // the next process does it
        }
        return true
    }

    private fun addMarker() { if (!exists(marker)) Durable.durableWrite(marker, ByteArray(0)) }

    private fun removeMarker() { if (Files.deleteIfExists(marker.toPath())) Durable.syncDirectory(checkNotNull(marker.parentFile)) }

    private fun read(): Data? = try {
        parse(Files.readAllBytes(file.toPath()))
    } catch (_: NoSuchFileException) {
        null
    } catch (e: Exception) { // every other error: there is a lock and it cannot be read
        Log.w(Config.LOGTAG, "app lock file is damaged: ${e.javaClass.simpleName}")
        Data(kind = DAMAGED)
    }

    private enum class Which { PIN, PASSWORD }

    /** [tries] sets the pauses, [mistakes] the action. */
    private data class Counter(
        val tries: Int = 0, val mistakes: Int = 0, val pauseSeconds: Int = 0, val pauseStartMs: Long = 0, val bootCount: Int = UNKNOWN_BOOT,
    )

    private data class Data(
        val kind: String = DAMAGED, val salt: ByteArray = ByteArray(0), val hash: ByteArray = ByteArray(0),
        val memoryKb: Int = MEMORY_KB, val passes: Int = PASSES, val lanes: Int = LANES,
        val recovery: String = ACCOUNT, val autoLockSeconds: Int = 60, val pickerReturn: String = "minute", val showText: Boolean = false,
        val shuffleDigits: Boolean = false,
        val fingerprint: String = "off", val pausesFrom: Int = 5, val longestPauseSeconds: Int = 3600,
        val action: String = NONE, val actionAt: Int = 10, val countPasswords: Boolean = false,
        val pin: Counter = Counter(), val password: Counter = Counter(), val pending: String = NONE,
    ) {
        operator fun get(which: Which) = if (which == Which.PIN) pin else password

        fun with(which: Which, counter: Counter) = if (which == Which.PIN) copy(pin = counter) else copy(password = counter)

        /** Seconds to wait after this many tries. */
        fun pauseAfter(tries: Int) =
            if (pausesFrom == 0 || tries < pausesFrom) 0 else minOf(PAUSES[minOf(tries - pausesFrom, PAUSES.lastIndex)], longestPauseSeconds)

        fun hashOf(code: String): ByteArray {
            val argon2 = Argon2BytesGenerator()
            argon2.init(
                Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withIterations(passes).withMemoryAsKB(memoryKb).withParallelism(lanes).withSalt(salt).build(),
            )
            return ByteArray(HASH_BYTES).also { argon2.generateBytes(code.toCharArray(), it) }
        }

        fun toBytes(): ByteArray {
            val json = JSONObject().put("version", VERSION).put("kind", kind)
            if (kind != DAMAGED) json.put("salt", Base64.getEncoder().encodeToString(salt)).put("hash", Base64.getEncoder().encodeToString(hash))
            json.put("memoryKb", memoryKb).put("passes", passes).put("lanes", lanes)
                .put("recovery", recovery).put("autoLockSeconds", autoLockSeconds).put("pickerReturn", pickerReturn).put("showText", showText).put("shuffleDigits", shuffleDigits)
                .put("fingerprint", fingerprint).put("pausesFrom", pausesFrom).put("longestPauseSeconds", longestPauseSeconds)
                .put("action", action).put("actionAt", actionAt).put("countPasswords", countPasswords)
                .put("pin", pin.toJson()).put("password", password.toJson()).put("pending", pending)
            val body = json.toString(2).toByteArray()
            return (sha256(body) + "\n").toByteArray() + body
        }

        private fun Counter.toJson() = JSONObject().put("tries", tries).put("mistakes", mistakes)
            .put("pauseSeconds", pauseSeconds).put("pauseStartMs", pauseStartMs).put("bootCount", bootCount)
    }

    companion object {
        fun fits(kind: String, code: String) = when (kind) {
            "digits4" -> code.length == 4 && code.all { it in '0'..'9' }
            "digits6" -> code.length == 6 && code.all { it in '0'..'9' }
            "own" -> code.codePointCount(0, code.length) >= 6 && code.codePoints().allMatch(Character::isLetterOrDigit)
            else -> false
        }

        private const val VERSION = 1
        const val DAMAGED = "damaged"
        private const val ACCOUNT = "account"
        private const val NONE = "none"
        private const val UNKNOWN_BOOT = 0
        private const val SALT_BYTES = 16
        private const val HASH_BYTES = 32
        private val PAUSES = intArrayOf(30, 60, 300, 900, 3600)
        private val RECOVERIES = setOf(ACCOUNT, NONE)
        private val ACTIONS = setOf(NONE, "logout", "erase", "delete")

        // shortcut: the lighter of the plan's two costs, until the heavier (65536, 3, 4) is measured under a second on
        // a slow phone. The cost is stored with each hash, so a change keeps old PINs.
        private const val MEMORY_KB = 19456
        private const val PASSES = 2
        private const val LANES = 1

        /** Never the shared preferences: Android's backup takes all of them. */
        fun folder(context: Context): File = context.noBackupFilesDir

        /** Anything but a clear "no such file" counts as there. */
        private fun exists(file: File) = try {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
            true
        } catch (_: NoSuchFileException) {
            false
        } catch (_: Exception) {
            true
        }

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** Throws on anything the format does not allow. */
        private fun parse(bytes: ByteArray): Data {
            val line = bytes.indexOf('\n'.code.toByte())
            require(line >= 0)
            val body = bytes.copyOfRange(line + 1, bytes.size)
            require(sha256(body) == String(bytes, 0, line, Charsets.US_ASCII))
            val json = JSONObject(String(body, Charsets.UTF_8))
            json.int("version", VERSION..VERSION)
            val kind = json.oneOf("kind", setOf("digits4", "digits6", "own", DAMAGED))
            return Data(
                kind = kind,
                salt = if (kind == DAMAGED) ByteArray(0) else json.bytes("salt", SALT_BYTES),
                hash = if (kind == DAMAGED) ByteArray(0) else json.bytes("hash", HASH_BYTES),
                memoryKb = json.int("memoryKb", 19456..65536), passes = json.int("passes", 1..10), lanes = json.int("lanes", 1..4),
                recovery = json.oneOf("recovery", RECOVERIES),
                autoLockSeconds = json.oneOf("autoLockSeconds", setOf(0, 60, 300, 3600)),
                pickerReturn = json.oneOf("pickerReturn", setOf("minute", "always", "never")),
                showText = json.get("showText") as Boolean,
                shuffleDigits = json.has("shuffleDigits") && json.get("shuffleDigits") as Boolean, // newer than the first lock files
                fingerprint = json.oneOf("fingerprint", setOf("off", "on", "question")),
                pausesFrom = json.oneOf("pausesFrom", setOf(0, 3, 5, 10)),
                longestPauseSeconds = json.oneOf("longestPauseSeconds", setOf(60, 900, 3600)),
                action = json.oneOf("action", ACTIONS), actionAt = json.oneOf("actionAt", setOf(10, 15, 20)),
                countPasswords = json.get("countPasswords") as Boolean,
                pin = counter(json.getJSONObject("pin")), password = counter(json.getJSONObject("password")),
                pending = json.oneOf("pending", ACTIONS),
            )
        }

        private fun counter(json: JSONObject) = Counter(
            tries = json.int("tries"), mistakes = json.int("mistakes"), pauseSeconds = json.int("pauseSeconds"),
            pauseStartMs = json.get("pauseStartMs").let { it as? Long ?: (it as Int).toLong() }.also { require(it >= 0) },
            bootCount = json.int("bootCount"),
        )

        private fun JSONObject.int(name: String, allowed: IntRange = 0..Int.MAX_VALUE) = (get(name) as Int).also { require(it in allowed) }

        private inline fun <reified T> JSONObject.oneOf(name: String, allowed: Set<T>) = (get(name) as T).also { require(it in allowed) }

        private fun JSONObject.bytes(name: String, size: Int): ByteArray =
            Base64.getDecoder().decode(get(name) as String).also { require(it.size == size) }
    }
}
