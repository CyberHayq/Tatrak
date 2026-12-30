package eu.siacs.conversations.utils;

import android.content.Context;
import am.cyberhayq.chat.ui.onboarding.OnboardingTour;
import am.cyberhayq.chat.ui.setup.SetupMode;
import android.content.Intent;
import android.util.Log;
import com.google.common.collect.Iterables;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.Conversations;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.persistance.DatabaseBackend;
import eu.siacs.conversations.ui.ConversationsActivity;
import eu.siacs.conversations.ui.EditAccountActivity;
import eu.siacs.conversations.ui.MagicCreateActivity;
import eu.siacs.conversations.ui.ManageAccountActivity;
import eu.siacs.conversations.ui.OnboardingActivity;
import eu.siacs.conversations.ui.PickServerActivity;
import eu.siacs.conversations.ui.SetupModeActivity;
import eu.siacs.conversations.ui.WelcomeActivity;
import eu.siacs.conversations.xmpp.Jid;
import java.util.Collection;

public class SignupUtils {

    public static boolean isSupportTokenRegistry() {
        return true;
    }

    public static Intent getTokenRegistrationIntent(
            final Context context, Jid jid, String preAuth) {
        final Intent intent = new Intent(context, MagicCreateActivity.class);
        if (jid.isDomainJid()) {
            intent.putExtra(MagicCreateActivity.EXTRA_DOMAIN, jid.getDomain().toString());
        } else {
            intent.putExtra(MagicCreateActivity.EXTRA_DOMAIN, jid.getDomain().toString());
            intent.putExtra(MagicCreateActivity.EXTRA_USERNAME, jid.getLocal());
        }
        intent.putExtra(MagicCreateActivity.EXTRA_PRE_AUTH, preAuth);
        return intent;
    }

    public static Intent getSignUpIntent(final Context context) {
        return getSignUpIntent(context, false);
    }

    public static Intent getSignUpIntent(final Context context, final boolean toServerChooser) {
        if (!SetupMode.isChosen(context)) {
            // Tatrak: a fresh install picks the easy or advanced security defaults first
            return getRedirectionIntent(context);
        }
        final Intent intent;
        // Tatrak: the server picker offers the built-in server; without one, open the welcome screen
        if (toServerChooser && Config.MAGIC_CREATE_DOMAIN != null) {
            intent = new Intent(context, PickServerActivity.class);
        } else {
            intent = new Intent(context, WelcomeActivity.class);
        }
        return intent;
    }

    public static Intent getRedirectionIntent(final Context context) {
        return getRedirectionIntent(
                context, getSetupState(Conversations.getInstance(context).getAccounts()));
    }

    // Tatrak: split from the method above so that a test can pass the state
    static Intent getRedirectionIntent(final Context context, final SetupState state) {
        Log.d(Config.LOGTAG, "setup state: " + state);
        final Intent intent;
        if (state instanceof Done) {
            // Tatrak: existing users see the pages of the tour that are new to them once after the update
            final var unseen = OnboardingTour.unseen(context);
            intent =
                    unseen == null
                            ? new Intent(context, ConversationsActivity.class)
                            : OnboardingActivity.intent(context, unseen);
        } else if (state instanceof Pending pending) {
            final var account = pending.account();
            intent = new Intent(context, EditAccountActivity.class);
            intent.putExtra("jid", account.jid().asBareJid().toString());
            if (!account.isOptionSet(Account.OPTION_MAGIC_CREATE)) {
                intent.putExtra(
                        EditAccountActivity.EXTRA_FORCE_REGISTER,
                        account.isOptionSet(Account.OPTION_REGISTER));
            }
        } else if (state instanceof None) {
            if (!OnboardingTour.isSeen(context)) {
                // Tatrak: a fresh install starts with the tour
                intent = OnboardingActivity.intent(context, OnboardingTour.NEW);
            } else if (!SetupMode.isChosen(context)) {
                // Tatrak: a fresh install first picks the easy or advanced security defaults
                intent = new Intent(context, SetupModeActivity.class);
            } else if (Config.X509_VERIFICATION) {
                intent = new Intent(context, ManageAccountActivity.class);
            } else {
                // Tatrak: welcome screen even without a built-in server (login, certificate, backup)
                intent = new Intent(context, WelcomeActivity.class);
            }
        } else {
            throw new AssertionError("Invalid setup state");
        }
        intent.putExtra("init", true);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        return intent;
    }

    private static SetupState getSetupState(
            final Collection<DatabaseBackend.AccountWithOptions> accounts) {
        if (accounts.isEmpty()) {
            return new None();
        }
        final var pending =
                Iterables.all(accounts, a -> !a.isOptionSet(Account.OPTION_LOGGED_IN_SUCCESSFULLY));
        if (pending) {
            return new Pending(Iterables.getFirst(accounts, null));
        }
        return new Done();
    }

    public sealed interface SetupState permits None, Pending, Done {}

    public record None() implements SetupState {}

    public record Pending(DatabaseBackend.AccountWithOptions account) implements SetupState {}

    public record Done() implements SetupState {}
}
