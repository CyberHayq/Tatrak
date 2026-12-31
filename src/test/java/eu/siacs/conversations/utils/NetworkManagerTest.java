package eu.siacs.conversations.utils;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.provider.Settings;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowNetwork;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.shadows.ShadowNetworkInfo;

/** Tatrak: an always-on VPN stays the active network when the phone has no connection. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class NetworkManagerTest {

    private final Application context = ApplicationProvider.getApplicationContext();
    private final ConnectivityManager connectivity =
            context.getSystemService(ConnectivityManager.class);

    @Before
    public void setUp() {
        shadowOf(connectivity).clearAllNetworks();
    }

    /** Robolectric's active network is the one whose id is the type of the active NetworkInfo. */
    private void network(
            final int type, final int transport, final boolean internet, final boolean active) {
        final var network = ShadowNetwork.newInstance(type);
        final var info =
                ShadowNetworkInfo.newInstance(
                        NetworkInfo.DetailedState.CONNECTED,
                        type,
                        0,
                        true,
                        NetworkInfo.State.CONNECTED);
        final var capabilities = ShadowNetworkCapabilities.newInstance();
        shadowOf(capabilities).addTransportType(transport);
        if (internet) {
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        }
        shadowOf(connectivity).addNetwork(network, info);
        shadowOf(connectivity).setNetworkCapabilities(network, capabilities);
        if (active) shadowOf(connectivity).setActiveNetworkInfo(info);
    }

    private void vpn() {
        network(ConnectivityManager.TYPE_VPN, NetworkCapabilities.TRANSPORT_VPN, true, true);
    }

    private void wifi(final boolean internet, final boolean active) {
        network(
                ConnectivityManager.TYPE_WIFI, NetworkCapabilities.TRANSPORT_WIFI, internet, active);
    }

    private NetworkManager.Hint hint() {
        return new NetworkManager(context).getHint();
    }

    @Test
    public void aVpnWithNoNetworkUnderItIsNoInternet() {
        vpn();
        assertEquals(NetworkManager.Hint.NO_INTERNET, hint());
    }

    @Test
    public void aVpnOverANetworkWithoutInternetIsNoInternet() {
        vpn();
        wifi(false, false);
        assertEquals(NetworkManager.Hint.NO_INTERNET, hint());
    }

    @Test
    public void aVpnOverWifiIsActive() {
        vpn();
        wifi(true, false);
        assertEquals(NetworkManager.Hint.ACTIVE, hint());
    }

    @Test
    public void aVpnInAirplaneModeIsAirplaneMode() {
        Settings.Global.putInt(
                context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 1);
        vpn();
        assertEquals(NetworkManager.Hint.AIRPLANE_MODE, hint());
    }

    @Test
    public void aVpnOverWifiInAirplaneModeIsActive() {
        Settings.Global.putInt(
                context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 1);
        vpn();
        wifi(true, false);
        assertEquals(NetworkManager.Hint.ACTIVE, hint());
    }

    @Test
    public void wifiWithoutAVpnIsActive() {
        wifi(true, true);
        assertEquals(NetworkManager.Hint.ACTIVE, hint());
    }
}
