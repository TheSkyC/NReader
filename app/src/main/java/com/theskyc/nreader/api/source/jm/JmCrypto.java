// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;

import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/** JM public API token and response decoding primitives. */
final class JmCrypto {
    private static final String DATA_SECRET = "185Hcomic3PAPP7R";
    private static final String TEMPLATE_SECRET = "18comicAPPContent";
    private static final int BLOCK_SIZE = 16;

    private JmCrypto() { }

    @NonNull
    static String token(long timestampSeconds, boolean template) {
        String secret = template ? TEMPLATE_SECRET : DATA_SECRET;
        return md5Hex((Long.toString(timestampSeconds) + secret).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @NonNull
    static JSONObject decryptObject(@NonNull String encoded, long timestampSeconds) {
        if (encoded.isEmpty() || encoded.length() > 4_000_000 || (encoded.length() & 3) != 0
            || !encoded.matches("[A-Za-z0-9+/]*={0,2}")) throw malformed();
        final byte[] ciphertext;
        try {
            ciphertext = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException ignored) {
            throw malformed();
        }
        if (ciphertext.length == 0 || ciphertext.length % BLOCK_SIZE != 0) throw malformed();
        byte[] key = token(timestampSeconds, false).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"));
            byte[] plaintext = cipher.doFinal(ciphertext);
            String json = decodeUtf8(stripPadding(plaintext));
            org.json.JSONTokener parser = new org.json.JSONTokener(json);
            Object value = parser.nextValue();
            if (!(value instanceof JSONObject) || parser.nextClean() != '\0') throw malformed();
            return (JSONObject) value;
        } catch (JmProtocolException error) {
            throw error;
        } catch (Exception ignored) {
            throw malformed();
        }
    }

    private static byte[] stripPadding(byte[] plaintext) {
        if (plaintext.length == 0) throw malformed();
        int padding = plaintext[plaintext.length - 1] & 0xff;
        if (padding < 1 || padding > BLOCK_SIZE || padding > plaintext.length) throw malformed();
        for (int index = plaintext.length - padding; index < plaintext.length; index++) {
            if ((plaintext[index] & 0xff) != padding) throw malformed();
        }
        return java.util.Arrays.copyOf(plaintext, plaintext.length - padding);
    }

    private static String decodeUtf8(byte[] bytes) throws CharacterCodingException {
        return java.nio.charset.StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static String md5Hex(byte[] input) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(input);
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) result.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("MD5 is unavailable", error);
        }
    }

    private static JmProtocolException malformed() {
        return new JmProtocolException("JM response could not be decoded");
    }
}
