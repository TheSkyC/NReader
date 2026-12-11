package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import com.theskyc.nreader.api.source.SourceId;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class AccountVaultTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private File path;
    private SecretKey key;
    private AccountVault vault;

    @Before public void setup() throws Exception {
        path = new File(folder.getRoot(), "vault");
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        key = generator.generateKey();
        vault = new AccountVault(path, () -> key);
    }

    private AccountVault.Account passwordAccount(String id, String password) {
        return new AccountVault.Account(id, AccountVault.Type.PASSWORD, "test-user", password, null,
            "test-access-token", "test-refresh-token", 100, 200, false, 123);
    }

    @Test public void encryptedRecordsRoundTripWithOptionalPasswordAndActiveAccount() throws Exception {
        AccountVault.Account first = passwordAccount("first", "test-secret-password");
        AccountVault.Account second = new AccountVault.Account("second", AccountVault.Type.API_KEY,
            "key-user", null, "test-secret-api-key", null, null, 0, 0, false, 456);
        vault.update(current -> new AccountVault.State(Arrays.asList(first, second), "second"));
        String bytes = new String(Files.readAllBytes(path.toPath()), StandardCharsets.ISO_8859_1);
        assertFalse(bytes.contains("test-secret-password"));
        assertFalse(bytes.contains("test-secret-api-key"));
        assertFalse(bytes.contains("test-refresh-token"));
        AccountVault.State restored = new AccountVault(path, () -> key).load();
        assertEquals(2, restored.accounts.size());
        assertEquals("test-secret-password", restored.accounts.get(0).password);
        assertEquals("test-secret-api-key", restored.activeAccount().apiKey);
        assertEquals(456, restored.activeAccount().userId);
        vault.update(current -> new AccountVault.State(Collections.singletonList(passwordAccount("first", null)), "first"));
        assertNull(vault.load().activeAccount().password);
    }

    @Test public void randomNonceAndAuthenticatedCiphertextRejectTamperingWithoutDeletingFile() throws Exception {
        AccountVault.State state = new AccountVault.State(Collections.singletonList(passwordAccount("first", null)), "first");
        vault.update(current -> state);
        byte[] first = Files.readAllBytes(path.toPath());
        vault.update(current -> state);
        byte[] second = Files.readAllBytes(path.toPath());
        assertFalse(Arrays.equals(first, second));
        second[second.length - 1] ^= 1;
        Files.write(path.toPath(), second);
        try {
            vault.load();
            fail("Modified ciphertext must be rejected");
        } catch (IOException expected) {
            assertTrue(Arrays.equals(second, Files.readAllBytes(path.toPath())));
        }
    }

    @Test public void unavailableKeyFailsWithoutOverwritingExistingVault() throws Exception {
        vault.update(current -> new AccountVault.State(Collections.singletonList(passwordAccount("first", null)), "first"));
        byte[] original = Files.readAllBytes(path.toPath());
        AccountVault broken = new AccountVault(path, () -> { throw new IOException("Key unavailable"); });
        try {
            broken.update(current -> new AccountVault.State(Collections.emptyList(), null));
            fail("An unreadable vault must not be replaced");
        } catch (IOException expected) {
            assertTrue(Arrays.equals(original, Files.readAllBytes(path.toPath())));
        }
    }

    @Test public void concurrentUpdatesDoNotLoseAccounts() throws Exception {
        int count = 12;
        CountDownLatch start = new CountDownLatch(1);
        Thread[] threads = new Thread[count];
        AtomicReference<Throwable> error = new AtomicReference<>();
        for (int i = 0; i < count; i++) {
            String id = "account-" + i;
            threads[i] = new Thread(() -> {
                try {
                    start.await();
                    vault.update(current -> {
                        ArrayList<AccountVault.Account> accounts = new ArrayList<>(current.accounts);
                        accounts.add(passwordAccount(id, null));
                        return new AccountVault.State(accounts, current.activeId);
                    });
                } catch (Throwable failure) {
                    error.compareAndSet(null, failure);
                }
            });
            threads[i].start();
        }
        start.countDown();
        for (Thread thread : threads) thread.join(TimeUnit.SECONDS.toMillis(10));
        for (Thread thread : threads) assertFalse(thread.isAlive());
        assertNull(error.get());
        assertEquals(count, vault.load().accounts.size());
    }

    @Test public void invalidActiveAndDuplicateIdsAreRejected() {
        AccountVault.Account account = passwordAccount("first", null);
        try {
            new AccountVault.State(Collections.singletonList(account), "missing");
            fail("Unknown active account must be rejected");
        } catch (IllegalArgumentException expected) { }
        try {
            new AccountVault.State(Arrays.asList(account, account), "first");
            fail("Duplicate account IDs must be rejected");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void sourceScopedAccountsAndActiveSelectionsRoundTrip() throws Exception {
        AccountVault.Account nhentai = passwordAccount("nh-account", null);
        AccountVault.Account jmcomic = new AccountVault.Account(SourceId.JMCOMIC, "jm-account",
            AccountVault.Type.PASSWORD, "jm-user", "jm-password", null, null, null,
            0, 0, false, 0, null, null);
        java.util.Map<SourceId, String> activeIds = new java.util.LinkedHashMap<>();
        activeIds.put(SourceId.NHENTAI, nhentai.id);
        activeIds.put(SourceId.JMCOMIC, jmcomic.id);
        vault.update(current -> AccountVault.State.withActiveAccounts(Arrays.asList(nhentai, jmcomic), activeIds));

        AccountVault.State restored = new AccountVault(path, () -> key).load();
        assertEquals(nhentai.id, restored.activeAccount(SourceId.NHENTAI).id);
        assertEquals(jmcomic.id, restored.activeAccount(SourceId.JMCOMIC).id);
        assertEquals(SourceId.JMCOMIC, restored.accounts.get(1).sourceId);
        assertNull(restored.activeAccount(SourceId.of("unknown")));
    }

    @Test public void futureSourceAccountsAndActiveSelectionsRoundTrip() throws Exception {
        SourceId futureSource = SourceId.of("future-source");
        AccountVault.Account account = new AccountVault.Account(futureSource, "future-account",
            AccountVault.Type.PASSWORD, "future-user", "future-password", null, null, null,
            0, 0, false, 0, null, null);
        vault.update(current -> AccountVault.State.withActiveAccounts(
            Collections.singletonList(account), Collections.singletonMap(futureSource, account.id)));

        AccountVault.State restored = new AccountVault(path, () -> key).load();

        assertEquals(futureSource, restored.accounts.get(0).sourceId);
        assertEquals(account.id, restored.activeAccount(futureSource).id);
    }
}
