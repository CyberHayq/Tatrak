package eu.siacs.conversations.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;
import eu.siacs.conversations.R;
import eu.siacs.conversations.entities.MTMDecision;
import eu.siacs.conversations.ui.MemorizingActivity;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowDialog;

/** Tatrak: "Always" is offered only for a certificate that can be remembered. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class CertificateQuestionTest {

    private final Application context = ApplicationProvider.getApplicationContext();

    @Test
    public void anExpiredCertificateIsAcceptedOnlyOnce() throws Exception {
        assertQuestion(-20, -10, false);
    }

    @Test
    public void aCertificateThatIsNotValidYetIsAcceptedOnlyOnce() throws Exception {
        assertQuestion(10, 20, false);
    }

    @Test
    public void aValidCertificateCanBeRemembered() throws Exception {
        assertQuestion(-10, 10, true);
    }

    private void assertQuestion(final int fromDay, final int toDay, final boolean always)
            throws Exception {
        final X509Certificate[] chain = {certificate(fromDay, toDay)};
        final var manager = new MemorizingTrustManager(context, null);
        final var asking =
                new Thread(
                        () -> {
                            try {
                                manager.interactCert(chain, "RSA", new CertificateException("no"));
                            } catch (final CertificateException e) {
                                // the question is cancelled below
                            }
                        });
        asking.start();
        Intent question = null;
        for (int i = 0; question == null && i < 200; i++) {
            Thread.sleep(25);
            shadowOf(Looper.getMainLooper()).idle();
            question = shadowOf(context).getNextStartedActivity();
        }
        assertNotNull("no question", question);
        try (final var screen =
                Robolectric.buildActivity(MemorizingActivity.class, question).setup()) {
            shadowOf(Looper.getMainLooper()).idle();
            final var dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            final String text =
                    ((TextView) dialog.findViewById(android.R.id.message)).getText().toString();
            assertEquals(
                    "always",
                    always ? View.VISIBLE : View.GONE,
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).getVisibility());
            assertEquals(
                    "once",
                    View.VISIBLE,
                    dialog.getButton(DialogInterface.BUTTON_NEUTRAL).getVisibility());
            assertEquals(
                    "explained",
                    !always,
                    text.contains(context.getString(R.string.tatrak_cert_not_remembered)));
        } finally {
            MemorizingTrustManager.interactResult(
                    question.getIntExtra(MemorizingTrustManager.DECISION_INTENT_ID, 0),
                    MTMDecision.DECISION_ABORT);
            asking.join(5000);
        }
    }

    private static X509Certificate certificate(final int fromDay, final int toDay)
            throws Exception {
        final KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        final KeyPair keys = generator.generateKeyPair();
        final var name = new X500Name("CN=example.org");
        final long now = System.currentTimeMillis();
        return new JcaX509CertificateConverter()
                .getCertificate(
                        new JcaX509v3CertificateBuilder(
                                        name,
                                        BigInteger.ONE,
                                        new Date(now + TimeUnit.DAYS.toMillis(fromDay)),
                                        new Date(now + TimeUnit.DAYS.toMillis(toDay)),
                                        name,
                                        keys.getPublic())
                                .build(
                                        new JcaContentSignerBuilder("SHA256withRSA")
                                                .build(keys.getPrivate())));
    }
}
