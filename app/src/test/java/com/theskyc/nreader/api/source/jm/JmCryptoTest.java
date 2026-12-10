// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmCryptoTest {
    @Test
    public void decodesEncryptedJsonUsingTheCapturedTimestamp() throws Exception {
        long timestamp = 1_800_000_000L;
        String expected = "{\"code\":200,\"data\":\"payload\"}";
        String encrypted = encrypt(expected, JmCrypto.token(timestamp, false));

        JSONObject decoded = JmCrypto.decryptObject(encrypted, timestamp);

        assertEquals(200, decoded.getInt("code"));
        assertEquals("payload", decoded.getString("data"));
        assertNotEquals(JmCrypto.token(timestamp, false), JmCrypto.token(timestamp, true));
    }

    @Test
    public void rejectsInvalidBase64CiphertextAndNonObjectJson() throws Exception {
        assertThrows(JmProtocolException.class, () -> JmCrypto.decryptObject("not base64", 1L));
        assertThrows(JmProtocolException.class, () -> JmCrypto.decryptObject("AQ==", 1L));
        assertThrows(JmProtocolException.class, () -> JmCrypto.decryptObject(encrypt("[]", JmCrypto.token(1L, false)), 1L));
    }

    private static String encrypt(String value, String token) throws Exception {
        byte[] key = token.getBytes(StandardCharsets.US_ASCII);
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
        return Base64.getEncoder().encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }
}
