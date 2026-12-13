package eu.siacs.conversations.ui

import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.xmpp.manager.PresenceManager

/** The "Add back" / "Allow" snackbar actions, shared by the classic fragment and the new chat UI. */
object SubscriptionRequests {
    @JvmStatic
    fun isActive(contact: Contact?): Boolean {
        val account = contact?.account ?: return false
        return account.isOnlineAndConnected && !contact.isBlocked &&
            account.xmppConnection?.getManager(PresenceManager::class.java)?.hasActiveSubscriptionRequest(contact) == true
    }

    /** ConversationFragment.mAddBackClickListener. */
    @JvmStatic
    fun addBack(activity: XmppActivity, contact: Contact) {
        if (!isActive(contact)) return
        activity.xmppConnectionService.createContact(contact)
        activity.switchToContactDetails(contact)
    }

    /** ConversationFragment.mAllowPresenceSubscription (the caller hides its banner). */
    @JvmStatic
    fun allow(contact: Contact) {
        if (!isActive(contact)) return
        val connection = contact.account.xmppConnection ?: return
        connection.getManager(PresenceManager::class.java).subscribed(contact.address.asBareJid())
    }
}
