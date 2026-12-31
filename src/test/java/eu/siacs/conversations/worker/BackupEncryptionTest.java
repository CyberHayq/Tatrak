package eu.siacs.conversations.worker;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import com.google.common.io.CountingOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Random;
import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.CipherSpi;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/**
 * Tatrak: the default AES-GCM cipher here behaves as Conscrypt's on a phone, which returns nothing
 * before doFinal (OpenSSLAeadCipher); Conscrypt itself does not load in these tests.
 */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class BackupEncryptionTest {

    private static final byte[] KEY = bytes(32, 1);
    private static final byte[] IV = bytes(12, 2);

    @Before
    public void setUp() {
        Security.insertProviderAt(new PhoneProvider(), 1);
    }

    @After
    public void tearDown() {
        Security.removeProvider(PhoneProvider.NAME);
    }

    private static byte[] bytes(final int length, final int seed) {
        final byte[] bytes = new byte[length];
        new Random(seed).nextBytes(bytes);
        return bytes;
    }

    @Test
    public void aLargeBackupReachesTheFileWhileItIsWritten() throws Exception {
        final var file = new CountingOutputStream(OutputStream.nullOutputStream());
        final byte[] chunk = bytes(64 * 1024, 3);
        final int chunks = 256; // 16 MB
        try (final var encrypted = ExportBackupWorker.encrypting(file, KEY, IV)) {
            for (int i = 0; i < chunks; i++) encrypted.write(chunk);
            final long held = (long) chunks * chunk.length - file.getCount();
            assertTrue("kept in memory: " + held + " bytes", held <= chunk.length);
        }
    }

    @Test
    public void theFormatIsAesGcmWithA128BitTag() throws Exception {
        final byte[] plain = bytes(300_001, 4);
        final var file = new ByteArrayOutputStream();
        try (final var encrypted = ExportBackupWorker.encrypting(file, KEY, IV)) {
            encrypted.write(plain, 0, 100_000);
            encrypted.write(plain[100_000]);
            encrypted.write(plain, 100_001, 200_000);
        }
        final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding", "SunJCE");
        cipher.init(
                Cipher.ENCRYPT_MODE,
                new SecretKeySpec(KEY, "AES"),
                new GCMParameterSpec(128, IV));
        assertArrayEquals(cipher.doFinal(plain), file.toByteArray());
    }

    public static final class PhoneProvider extends Provider {
        static final String NAME = "BufferingGcm";

        public PhoneProvider() {
            super(NAME, 1.0, "");
            put("Cipher.AES/GCM/NoPadding", BufferingGcm.class.getName());
        }
    }

    public static final class BufferingGcm extends CipherSpi {
        private final ByteArrayOutputStream held = new ByteArrayOutputStream();
        private Cipher cipher;

        @Override
        protected void engineInit(
                final int mode,
                final Key key,
                final AlgorithmParameterSpec spec,
                final SecureRandom random)
                throws InvalidKeyException, InvalidAlgorithmParameterException {
            try {
                cipher = Cipher.getInstance("AES/GCM/NoPadding", "SunJCE");
            } catch (final GeneralSecurityException e) {
                throw new IllegalStateException(e);
            }
            final var iv = ((IvParameterSpec) spec).getIV();
            cipher.init(mode, key, new GCMParameterSpec(128, iv));
        }

        @Override
        protected byte[] engineUpdate(final byte[] in, final int offset, final int length) {
            held.write(in, offset, length);
            return new byte[0];
        }

        @Override
        protected int engineUpdate(
                final byte[] in, final int offset, final int length, final byte[] out, final int o) {
            held.write(in, offset, length);
            return 0;
        }

        @Override
        protected byte[] engineDoFinal(final byte[] in, final int offset, final int length)
                throws IllegalBlockSizeException, BadPaddingException {
            if (in != null) held.write(in, offset, length);
            return cipher.doFinal(held.toByteArray());
        }

        @Override
        protected int engineDoFinal(
                final byte[] in, final int offset, final int length, final byte[] out, final int o)
                throws IllegalBlockSizeException, BadPaddingException {
            final byte[] result = engineDoFinal(in, offset, length);
            System.arraycopy(result, 0, out, o, result.length);
            return result.length;
        }

        @Override
        protected int engineGetOutputSize(final int length) {
            return held.size() + length + 16;
        }

        @Override protected int engineGetBlockSize() { return 16; }
        @Override protected byte[] engineGetIV() { return cipher.getIV(); }
        @Override protected AlgorithmParameters engineGetParameters() { return null; }
        @Override protected void engineSetMode(final String mode) {}
        @Override protected void engineSetPadding(final String padding) {}

        @Override
        protected void engineInit(final int mode, final Key key, final SecureRandom random) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void engineInit(
                final int mode,
                final Key key,
                final AlgorithmParameters parameters,
                final SecureRandom random) {
            throw new UnsupportedOperationException();
        }
    }
}
