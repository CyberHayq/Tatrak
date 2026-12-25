package am.cyberhayq.chat.scheduled

import am.cyberhayq.chat.storage.media.supportDatabase
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import java.util.concurrent.Semaphore
import eu.siacs.conversations.Conversations
import eu.siacs.conversations.crypto.axolotl.AxolotlService
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.services.UnifiedPushBroker
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase

@Suppress("UNCHECKED_CAST")
fun done(): ListenableFuture<Void> = Futures.immediateVoidFuture() as ListenableFuture<Void>

class TestApp : Conversations() {
    override fun onCreate() = Unit
}

/** The unstarted connections need no SQLCipher-backed key store. */
@Implements(value = AxolotlService::class, isInAndroidSdk = false)
class NoAxolotlStore {
    @Implementation fun __constructor__(account: Account, service: XmppConnectionService) = Unit
}

@Implements(value = UnifiedPushBroker::class, isInAndroidSdk = false)
class NoPushRenewal {
    @Implementation fun __constructor__(service: XmppConnectionService) = Unit
}

/** `DatabaseBackend` opens SQLCipher, which does not run on the JVM: route its SQL to platform SQLite. */
@Implements(value = SQLiteOpenHelper::class, isInAndroidSdk = false)
class OpenPlatformDatabase {
    @Implementation fun getReadableDatabase(): EncryptedDatabase = Shadow.newInstanceOf(EncryptedDatabase::class.java)
    @Implementation fun getWritableDatabase(): EncryptedDatabase = getReadableDatabase()
}

@Implements(value = EncryptedDatabase::class, isInAndroidSdk = false)
class PlatformDatabase {
    @Implementation fun execSQL(sql: String) = sqlite.execSQL(sql)
    @Implementation fun execSQL(sql: String, args: Array<Any>) = sqlite.execSQL(sql, args)
    @Implementation fun delete(table: String, where: String, args: Array<String>) = sqlite.delete(table, where, args)
    @Implementation fun rawQuery(sql: String, args: Array<String>) = sqlite.rawQuery(sql, args)
    @Implementation fun beginTransaction() = sqlite.beginTransaction()
    @Implementation fun setTransactionSuccessful() = sqlite.setTransactionSuccessful()
    @Implementation fun endTransaction() {
        beforeEnd?.invoke()
        sqlite.endTransaction()
    }
    @Implementation fun query(table: String, columns: Array<String>?, where: String, args: Array<String>,
        group: String?, having: String?, order: String, limit: String) =
        sqlite.query(table, columns, where, args, group, having, order, limit)

    companion object {
        lateinit var sqlite: SQLiteDatabase
        /** Runs before each transaction ends. */
        var beforeEnd: (() -> Unit)? = null
    }
}

class TestAccount(jid: String) : Account(Jid.of(jid), "fixture") {
    var online = true
    var axolotl: AxolotlService? = null
    override fun isOnlineAndConnected() = online
    override fun getAxolotlService(): AxolotlService = axolotl ?: super.getAxolotlService()
}

class TestChat(account: Account, jid: Jid, mode: Int, var encryption: Int) :
    Conversation(jid.toString(), account, jid, mode) {
    var joined = true
    var participant = true
    private val muc by lazy {
        object : MucOptions(this) {
            override fun online() = joined
            override fun participating() = participant
        }
    }

    override fun getNextEncryption() = encryption
    override fun getMucOptions(): MucOptions = muc
}

/** A service whose send path writes the message row (or not) instead of sending it. */
class TestService(context: Context, val sqlite: SQLiteDatabase) : XmppConnectionService() {
    val account = TestAccount("alice@example.com")
    val chats = ArrayList<Conversation>()
    val sent = ArrayList<Message>()
    var insertFails = false
    /** When set, the hand over waits for the test to complete this future. */
    var hold: SettableFuture<Void>? = null
    val handOvers = Semaphore(0)

    init {
        attachBaseContext(context)
        account.xmppConnection = XmppConnection(account, this)
        PlatformDatabase.sqlite = sqlite
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS messages (uuid TEXT PRIMARY KEY)")
        databaseBackend = DatabaseBackend.isolated(context, "unused", ByteArray(0))
    }

    override fun getAccounts(): List<Account> = listOf(account)
    override fun getConversations(): List<Conversation> = chats

    override fun encryptIfNeededAndSend(message: Message): ListenableFuture<Void> {
        synchronized(sent) { sent += message }
        if (!insertFails) sqlite.execSQL("INSERT INTO messages (uuid) VALUES (?)", arrayOf(message.uuid))
        handOvers.release()
        return hold ?: done()
    }

    fun chat(jid: String, mode: Int = Conversation.MODE_SINGLE, encryption: Int = Message.ENCRYPTION_NONE) =
        TestChat(account, Jid.of(jid), mode, encryption).also { chats += it }

    fun dispatcher(executor: com.google.common.util.concurrent.ListeningExecutorService = MoreExecutors.newDirectExecutorService()) =
        ScheduledDispatcher(this, ScheduledStore { supportDatabase(sqlite) }, executor)
}
