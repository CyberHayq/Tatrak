package am.cyberhayq.chat.ui.profile

import android.app.Activity
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.cache.CacheBuilder
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors.directExecutor
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xml.Namespace
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import eu.siacs.conversations.xmpp.manager.EntityTimeManager
import eu.siacs.conversations.xmpp.manager.PepManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.NodeConfiguration
import im.conversations.android.xmpp.model.data.Data
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.pubsub.Publish
import im.conversations.android.xmpp.model.pubsub.PublishOptions
import im.conversations.android.xmpp.model.stanza.Iq
import im.conversations.android.xmpp.model.vcard4.VCard4
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

object ProfileTimeZone {
    private val contactProfiles = CacheBuilder.newBuilder().maximumSize(128)
        .expireAfterWrite(Duration.ofMinutes(15))
        .build<Pair<String, Jid>, ListenableFuture<ZoneId?>>()

    private data class Profile(val id: String, val card: VCard4)

    // Distinguish a missing profile from a malformed response before allowing an edit.
    private fun fetch(connection: XmppConnection, address: Jid): ListenableFuture<Profile?> {
        val iq = Iq(Iq.Type.GET).apply { to = address }
        iq.addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).apply {
            setNode(VCard4.NODE)
            setMaxItems(1)
        }
        val profile = Futures.transform(connection.sendIqPacket(iq), { response ->
            val items = checkNotNull(response?.getOnlyExtension(PubSub::class.java)?.items)
            check(items.node == VCard4.NODE)
            val entries = items.items
            if (entries.isEmpty()) null else entries.single().let { item ->
                val id = checkNotNull(item.id?.takeIf(String::isNotEmpty))
                val card = checkNotNull(item.getExtension(VCard4::class.java))
                Profile(id, card)
            }
        }, directExecutor())
        return Futures.catching(profile, IqErrorException::class.java, { error ->
            if (error.errorCondition is Condition.ItemNotFound) null else throw error
        }, directExecutor())
    }

    @JvmStatic
    fun contactTime(service: XmppConnectionService?, conversation: Conversation): ZonedDateTime? {
        if (service == null) return null
        val account = conversation.account
        val connection = account.xmppConnection ?: return null
        val contact = conversation.contact
        val settings = AppSettings(service)
        if (!settings.isEntityTime) return null
        if (!settings.isUseTor && !account.isOnion && account.isOnlineAndConnected &&
            !contact.isBlocked && contact.showInContactList() &&
            contact.getOption(Contact.Options.FROM) && contact.getOption(Contact.Options.TO)
        ) {
            val profile = fetchContactZone(service, account, connection, conversation.address)
            if (!profile.isDone) return null
            val zone = runCatching { Futures.getDone(profile) }.getOrNull()
            if (zone != null) return ZonedDateTime.now(zone)
        }
        val deviceTime = connection.getManager(EntityTimeManager::class.java).getZonedDateTime(conversation.address)
        return if (deviceTime.isDone) runCatching { Futures.getDone(deviceTime) }.getOrNull() else null
    }

    private fun fetchContactZone(
        service: XmppConnectionService,
        account: Account,
        connection: XmppConnection,
        address: Jid,
    ): ListenableFuture<ZoneId?> {
        val bare = address.asBareJid()
        return contactProfiles.get(account.uuid to bare) {
            Futures.transform(fetch(connection, bare), { it?.card?.timeZone() }, directExecutor()).also { future ->
                future.addListener(service::updateConversationUi, ContextCompat.getMainExecutor(service))
            }
        }
    }

    private fun access(connection: XmppConnection): ListenableFuture<String> {
        val configuration = connection.getManager(PepManager::class.java).getNodeConfiguration(VCard4.NODE)
        val read = Futures.transform(configuration, { data ->
            checkNotNull(data?.getValue(NodeConfiguration.ACCESS_MODEL)?.takeIf(String::isNotBlank))
        }, directExecutor())
        return Futures.catching(read, IqErrorException::class.java, { error ->
            if (error.errorCondition is Condition.ItemNotFound) "presence" else throw error
        }, directExecutor())
    }

    private fun publish(
        connection: XmppConnection,
        address: Jid,
        access: String,
        zone: ZoneId?,
    ): ListenableFuture<Unit> = Futures.transformAsync(fetch(connection, address), { profile ->
        if (profile == null && zone == null) return@transformAsync Futures.immediateFuture(Unit)
        val card = profile?.card ?: VCard4().apply {
            // A new vCard needs an FN. Its account address is already visible to its readers.
            addChild("fn", VCard4.NAMESPACE).addChild("text", VCard4.NAMESPACE).setContent(address.toString())
        }
        val updated = card.withTimeZone(zone)
        if (updated.children.isEmpty()) {
            val retract = connection.getManager(PepManager::class.java).retract(checkNotNull(profile).id, VCard4.NODE)
            return@transformAsync Futures.transform(retract, { Unit }, directExecutor())
        }
        val iq = Iq(Iq.Type.SET).apply { to = address }
        val pubSub = iq.addExtension(PubSub())
        val item = pubSub.addExtension(Publish()).apply { setNode(VCard4.NODE) }.addExtension(PubSub.Item())
        item.setId(profile?.id ?: "current")
        item.addExtension(updated)
        // Keep publish options as preconditions without retrying through node reconfiguration.
        val options = mapOf("pubsub#persist_items" to true, NodeConfiguration.ACCESS_MODEL to access)
        pubSub.addExtension(PublishOptions()).addExtension(Data.of(options, Namespace.PUB_SUB_PUBLISH_OPTIONS))
        Futures.transform(connection.sendIqPacket(iq), { Unit }, directExecutor())
    }, directExecutor())

    @JvmStatic
    fun edit(activity: Activity, account: Account) {
        val connection = account.xmppConnection ?: return
        val address = account.jid.asBareJid()
        val activityExecutor = ContextCompat.getMainExecutor(activity)
        val loading = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.tatrak_profile_time_zone)
            .setMessage(R.string.tatrak_profile_loading)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        val profile = fetch(connection, address)
        val configuration = access(connection)
        Futures.whenAllComplete(profile, configuration).run({
            if (!loading.isShowing || activity.isFinishing || activity.isDestroyed) return@run
            loading.dismiss()
            val current = runCatching { Futures.getDone(profile)?.card }
            val visibility = runCatching { Futures.getDone(configuration) }
            if (current.isFailure || visibility.isFailure) {
                Toast.makeText(activity, R.string.tatrak_profile_time_zone_load_failed, Toast.LENGTH_LONG).show()
                return@run
            }
            val access = visibility.getOrThrow()
            val currentCard = current.getOrNull()
            val zoneIds = ZoneId.getAvailableZoneIds()
            val zones = zoneIds.sorted().associateBy { zone ->
                "${zone.substringAfterLast('/').replace('_', ' ')} · $zone"
            }
            val input = AutoCompleteTextView(activity).apply {
                setSingleLine()
                setThreshold(1)
                setHint(R.string.tatrak_profile_time_zone_search)
                setAdapter(ArrayAdapter(activity, android.R.layout.simple_dropdown_item_1line, zones.keys.toList()))
                setText(currentCard?.timeZone()?.id.orEmpty(), false)
            }
            val dialog = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.tatrak_profile_time_zone)
                .setMessage(when (access) {
                    "open" -> R.string.tatrak_profile_time_zone_public
                    "presence" -> R.string.tatrak_profile_time_zone_contacts
                    else -> R.string.tatrak_profile_time_zone_restricted
                })
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.tatrak_profile_time_zone_publish, null)
                .apply {
                    if (currentCard?.hasChild("tz", VCard4.NAMESPACE) == true) {
                        setNeutralButton(R.string.tatrak_profile_time_zone_remove, null)
                    }
                }
                .show()

            fun save(zone: ZoneId?) {
                for (button in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) {
                    dialog.getButton(button)?.isEnabled = false
                }
                val publication = publish(connection, address, access, zone)
                publication.addListener({
                    if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@addListener
                    dialog.dismiss()
                    val message = if (runCatching { Futures.getDone(publication) }.isSuccess) {
                        R.string.tatrak_profile_time_zone_saved
                    } else {
                        R.string.tatrak_profile_time_zone_save_failed
                    }
                    Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
                }, activityExecutor)
            }

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text.toString().trim()
                val zone = (zones[value] ?: value).takeIf(zoneIds::contains)?.let(ZoneId::of)
                if (zone == null) input.error = activity.getString(R.string.tatrak_profile_time_zone_invalid)
                else save(zone)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { save(null) }
        }, activityExecutor)
    }
}
