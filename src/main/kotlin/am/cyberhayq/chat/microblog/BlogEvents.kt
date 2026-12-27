package am.cyberhayq.chat.microblog

import android.util.Log
import eu.siacs.conversations.Config
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.xmpp.Jid

/** Where `PubSubManager` hands microblog events to the service's [BlogFeedCache], which registers itself on creation. */
object BlogEvents {
    @Volatile internal var cache: BlogFeedCache? = null

    /** An items, purge or delete event for the microblog node from a bare JID (null: the account's own): a signal to reread, never content. */
    @JvmStatic
    fun event(account: Account, publisher: Jid?, kind: String) {
        if (!Blogs.enabled) return
        Log.d(Config.LOGTAG, "${account.jid.asBareJid()}: microblog $kind event from $publisher")
        cache?.event(account, publisher ?: return, kind)
    }
}
