// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.content.Context;

import androidx.annotation.NonNull;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Encrypted, non-backup storage for the proxy snapshot and credentials. */
public final class ProxyStore {
    private static final String KEY_ALIAS = "nreader.proxy.v1";
    private static final byte[] HEADER = { 'N', 'R', 'P', 1 };
    private static final int IV_LENGTH = 12;
    private static final int MAX_FILE_BYTES = 32 * 1024;
    private static final Object LOCK = new Object();
    private final File file;
    private final KeyProvider keys;

    public ProxyStore(@NonNull Context context) {
        File directory = context.getNoBackupFilesDir();
        if (!directory.exists() && !directory.mkdirs()) throw new IllegalStateException("Unable to create proxy storage");
        file = new File(directory, "proxy.v1");
        keys = ProxyStore::androidKey;
    }

    @NonNull
    public ProxyConfiguration load() throws IOException {
        synchronized (LOCK) {
            recoverLegacyBackup();
            if (!file.exists()) return ProxyConfiguration.followSystem(0L);
            try (FileInputStream input = new FileInputStream(file); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[1024];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (bytes.size() + read > MAX_FILE_BYTES) throw new IOException("Proxy settings are too large");
                    bytes.write(buffer, 0, read);
                }
                byte[] payload = bytes.toByteArray();
                if (payload.length < HEADER.length + IV_LENGTH + 16) throw new IOException("Invalid proxy settings");
                for (int i = 0; i < HEADER.length; i++) if (payload[i] != HEADER[i]) throw new IOException("Unsupported proxy settings");
                byte[] iv = java.util.Arrays.copyOfRange(payload, HEADER.length, HEADER.length + IV_LENGTH);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, keys.get(), new GCMParameterSpec(128, iv));
                cipher.updateAAD(HEADER);
                byte[] plain = cipher.doFinal(payload, HEADER.length + IV_LENGTH, payload.length - HEADER.length - IV_LENGTH);
                JSONObject root = new JSONObject(new String(plain, StandardCharsets.UTF_8));
                ProxyConfiguration.Mode mode = ProxyConfiguration.Mode.valueOf(root.getString("mode"));
                return ProxyConfiguration.fromStored(mode,
                    root.has("host") ? root.getString("host") : null,
                    root.optInt("port", 0),
                    root.has("username") ? root.getString("username") : null,
                    root.has("password") ? root.getString("password") : null,
                    root.optLong("version", 0L));
            } catch (GeneralSecurityException | org.json.JSONException | IllegalArgumentException exception) {
                throw new IOException("Unable to read proxy settings", exception);
            }
        }
    }

    public void save(@NonNull ProxyConfiguration configuration) throws IOException {
        synchronized (LOCK) {
            try {
                JSONObject root = new JSONObject();
                root.put("mode", configuration.mode.name());
                root.put("version", configuration.version);
                if (configuration.host != null) root.put("host", configuration.host);
                if (configuration.mode == ProxyConfiguration.Mode.HTTP) {
                    root.put("port", configuration.port);
                    if (configuration.username() != null) root.put("username", configuration.username());
                    if (configuration.password() != null) root.put("password", configuration.password());
                }
                byte[] plain = root.toString().getBytes(StandardCharsets.UTF_8);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, keys.get());
                byte[] iv = cipher.getIV();
                cipher.updateAAD(HEADER);
                byte[] encrypted = cipher.doFinal(plain);
                recoverLegacyBackup();
                File pending = new File(file.getPath() + ".new");
                try {
                    try (FileOutputStream output = new FileOutputStream(pending)) {
                        output.write(HEADER);
                        output.write(iv);
                        output.write(encrypted);
                        output.getFD().sync();
                    }
                    Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(pending.toPath());
                }
            } catch (GeneralSecurityException | org.json.JSONException exception) {
                throw new IOException("Unable to save proxy settings", exception);
            }
        }
    }

    private void recoverLegacyBackup() throws IOException {
        File backup = new File(file.getPath() + ".bak");
        if (backup.exists()) {
            Files.move(backup.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private interface KeyProvider {
        SecretKey get() throws GeneralSecurityException, IOException;
    }

    private static SecretKey androidKey() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key key = store.getKey(KEY_ALIAS, null);
        if (key instanceof SecretKey) return (SecretKey) key;
        if (key != null || store.containsAlias(KEY_ALIAS)) throw new GeneralSecurityException("Invalid proxy key");
        KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        generator.init(new android.security.keystore.KeyGenParameterSpec.Builder(KEY_ALIAS,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT | android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return generator.generateKey();
    }
}
