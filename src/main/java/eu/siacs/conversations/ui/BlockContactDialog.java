package eu.siacs.conversations.ui;

import android.view.View;
import android.widget.Toast;
import androidx.annotation.StringRes;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import eu.siacs.conversations.R;
import eu.siacs.conversations.databinding.DialogBlockContactBinding;
import eu.siacs.conversations.entities.Blockable;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.RawBlockable;
import eu.siacs.conversations.ui.util.JidDialog;
import eu.siacs.conversations.xmpp.manager.BlockingManager;

public final class BlockContactDialog {

    public static void show(final XmppActivity xmppActivity, final Blockable blockable) {
        show(xmppActivity, blockable, null);
    }

    public static void show(
            final XmppActivity xmppActivity, final Blockable blockable, final String serverMsgId) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(xmppActivity);
        final boolean isBlocked = blockable.isBlocked();
        final var shownAddress = blockable.getBlockedAddress();
        builder.setNegativeButton(R.string.cancel, null);
        DialogBlockContactBinding binding =
                DataBindingUtil.inflate(
                        xmppActivity.getLayoutInflater(),
                        R.layout.dialog_block_contact,
                        null,
                        false);
        final boolean reporting =
                blockable
                        .getAccount()
                        .getXmppConnection()
                        .getManager(BlockingManager.class)
                        .hasSpamReporting();
        if (reporting && !isBlocked) {
            binding.reportSpam.setVisibility(View.VISIBLE);
            if (serverMsgId != null) {
                binding.reportSpam.setChecked(true);
                binding.reportSpam.setEnabled(false);
            } else {
                binding.reportSpam.setEnabled(true);
            }
        } else {
            binding.reportSpam.setVisibility(View.GONE);
        }
        builder.setView(binding.getRoot());

        final var account = blockable.getAccount();
        final var manager = account.getXmppConnection().getManager(BlockingManager.class);

        final String value;
        @StringRes int res;
        if (blockable.getAddress().isFullJid()) {
            builder.setTitle(
                    isBlocked
                            ? R.string.action_unblock_participant
                            : R.string.action_block_participant);
            value = blockable.getAddress().toString();
            // Tatrak: texts that say what blocking does (below too)
            res =
                    isBlocked
                            ? R.string.tatrak_unblock_participant_explained
                            : R.string.tatrak_block_participant_explained;
        } else if (blockable.getAddress().getLocal() == null
                || manager.isBlocked(blockable.getAddress().getDomain())) {
            builder.setTitle(
                    isBlocked ? R.string.action_unblock_domain : R.string.action_block_domain);
            value = blockable.getAddress().getDomain().toString();
            res =
                    isBlocked
                            ? R.string.tatrak_unblock_domain_explained
                            : R.string.tatrak_block_domain_explained;
        } else {
            if (isBlocked) {
                builder.setTitle(R.string.action_unblock_contact);
            } else if (serverMsgId != null) {
                builder.setTitle(R.string.report_spam_and_block);
            } else {
                final int resBlockAction =
                        blockable instanceof Conversation
                                        && ((Conversation) blockable).isWithStranger()
                                ? R.string.block_stranger
                                : R.string.action_block_contact;
                builder.setTitle(resBlockAction);
            }
            value = blockable.getAddress().asBareJid().toString();
            res =
                    isBlocked
                            ? R.string.tatrak_unblock_contact_explained
                            : R.string.tatrak_block_contact_explained;
        }
        binding.text.setText(JidDialog.style(xmppActivity, res, value));
        builder.setPositiveButton(
                isBlocked ? R.string.unblock : R.string.block,
                (dialog, which) -> {
                    // Tatrak: another device can block or unblock the whole domain meanwhile
                    if (!shownAddress.equals(blockable.getBlockedAddress())) {
                        Toast.makeText(
                                        xmppActivity,
                                        R.string.tatrak_blocklist_changed,
                                        Toast.LENGTH_LONG)
                                .show();
                        return;
                    }
                    if (isBlocked) {
                        xmppActivity.xmppConnectionService.sendUnblockRequest(
                                new RawBlockable(account, shownAddress));
                    } else {
                        boolean toastShown = false;
                        if (xmppActivity.xmppConnectionService.sendBlockRequest(
                                blockable, binding.reportSpam.isChecked(), serverMsgId)) {
                            Toast.makeText(
                                            xmppActivity,
                                            R.string.corresponding_chats_closed,
                                            Toast.LENGTH_SHORT)
                                    .show();
                            toastShown = true;
                        }
                        if (xmppActivity instanceof ContactDetailsActivity) {
                            if (!toastShown) {
                                Toast.makeText(
                                                xmppActivity,
                                                R.string.contact_blocked_past_tense,
                                                Toast.LENGTH_SHORT)
                                        .show();
                            }
                            xmppActivity.finish();
                        }
                    }
                });
        builder.create().show();
    }
}
