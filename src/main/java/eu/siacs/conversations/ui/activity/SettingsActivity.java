package eu.siacs.conversations.ui.activity;

import am.cyberhayq.chat.ui.chat.SwipeBackLayout;
import am.cyberhayq.chat.ui.settings.SettingsContentKt;
import am.cyberhayq.chat.ui.settings.SettingsSearchKt;
import am.cyberhayq.chat.ui.settings.ThemeFade;
import android.app.Notification;
import android.os.Bundle;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.google.common.collect.ImmutableSet;
import eu.siacs.conversations.R;
import eu.siacs.conversations.databinding.ActivitySettingsBinding;
import eu.siacs.conversations.ui.Activities;
import eu.siacs.conversations.ui.XmppActivity;
import eu.siacs.conversations.ui.fragment.settings.NotificationsSettingsFragment;
import eu.siacs.conversations.ui.fragment.settings.SettingsHomeFragment;
import eu.siacs.conversations.ui.fragment.settings.XmppPreferenceFragment;
import eu.siacs.conversations.ui.interfaces.OnBackendConnected;
import java.util.Collections;

public class SettingsActivity extends XmppActivity {

    /** Tatrak: the settings page to open first, by its row's title ({@link SettingsHomeFragment#page}); never stored. */
    public static final String EXTRA_PAGE = "tatrak_settings_page";

    @Override
    protected void refreshUiReal() {}

    // Tatrak: the EXTRA_PAGE page, placed once the service is bound (its preferences call it on a change)
    private Fragment startPage;

    @Override
    protected void onBackendConnected() {
        final var fragmentManager = getSupportFragmentManager();
        if (startPage != null && !fragmentManager.isStateSaved()) {
            fragmentManager.beginTransaction().replace(R.id.fragment_container, startPage).commit();
            startPage = null;
            return;
        }
        final var currentFragment = fragmentManager.findFragmentById(R.id.fragment_container);
        if (currentFragment instanceof XmppPreferenceFragment xmppPreferenceFragment) {
            xmppPreferenceFragment.onBackendConnected();
        } else if (currentFragment instanceof OnBackendConnected fragment) {
            fragment.onBackendConnected();
        }
    }

    // Tatrak: the old theme fades into the new one
    @Override
    public void recreate() {
        ThemeFade.keep(this);
        super.recreate();
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Tatrak: a swipe back closes the first page with the whole window; deeper pages have their own
        final var swipeBack = new SwipeBackLayout(this, false);
        swipeBack.setBackground(SettingsContentKt.windowBackground(this));
        final ActivitySettingsBinding binding =
                DataBindingUtil.inflate(getLayoutInflater(), R.layout.activity_settings, swipeBack, true);
        setContentView(swipeBack);
        ThemeFade.show(this);
        setSupportActionBar(binding.materialToolbar);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());

        final var intent = getIntent();
        final var categories = intent == null ? Collections.emptySet() : intent.getCategories();
        final Fragment preferenceFragment;
        final Fragment page;
        if (ImmutableSet.of(Notification.INTENT_CATEGORY_NOTIFICATION_PREFERENCES)
                .equals(categories)) {
            preferenceFragment = new NotificationsSettingsFragment();
            page = null;
        } else {
            // Tatrak: a row of the chat list's Settings page opens its page as the first one; an unknown value opens home
            preferenceFragment = null;
            page = intent == null ? null : SettingsHomeFragment.page(intent.getIntExtra(EXTRA_PAGE, 0), intent.getStringExtra(SettingsSearchKt.SettingsSearchTarget));
        }

        final var fragmentManager = getSupportFragmentManager();
        final var currentFragment = fragmentManager.findFragmentById(R.id.fragment_container);
        if (currentFragment == null && page != null) {
            startPage = page;
        } else if (currentFragment == null) {
            fragmentManager
                    .beginTransaction()
                    .replace(
                            R.id.fragment_container,
                            preferenceFragment == null
                                    ? new SettingsHomeFragment()
                                    : preferenceFragment)
                    .commit();
        }
        binding.materialToolbar.setNavigationOnClickListener(
                view -> {
                    // Tatrak: as the system's back, which closes an open settings search first
                    if (getOnBackPressedDispatcher().hasEnabledCallbacks()) {
                        getOnBackPressedDispatcher().onBackPressed();
                    } else if (fragmentManager.getBackStackEntryCount() == 0) {
                        finish();
                    } else {
                        fragmentManager.popBackStack();
                    }
                });
    }
}
