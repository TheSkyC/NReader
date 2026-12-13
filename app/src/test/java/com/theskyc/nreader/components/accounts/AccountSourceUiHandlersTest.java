package com.theskyc.nreader.components.accounts;

import android.app.Application;
import android.content.Intent;

import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.ApiKeyActivity;
import com.theskyc.nreader.JmAccountLoginActivity;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.jm.JmAccountSession;
import com.theskyc.nreader.settings.AccountVault;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AccountSourceUiHandlersTest {
    @Test
    public void exposesSourceSpecificAddMethods() {
        AccountSourceUiHandler nhentai = AccountSourceUiHandlers.find(SourceId.NHENTAI);
        AccountSourceUiHandler jmcomic = AccountSourceUiHandlers.find(SourceId.JMCOMIC);
        Application application = RuntimeEnvironment.getApplication();

        assertNotNull(nhentai);
        assertNotNull(jmcomic);
        assertEquals(2, nhentai.addMethods(application).size());
        assertEquals(AccountLoginActivity.class.getName(),
            nhentai.addMethods(application).get(0).intent.getComponent().getClassName());
        assertEquals(ApiKeyActivity.class.getName(),
            nhentai.addMethods(application).get(1).intent.getComponent().getClassName());
        assertEquals(1, jmcomic.addMethods(application).size());
        assertEquals(JmAccountLoginActivity.class.getName(),
            jmcomic.addMethods(application).get(0).intent.getComponent().getClassName());
    }

    @Test
    public void delegatesSignInStateAndReauthenticationBySource() {
        AccountSourceUiHandler nhentai = AccountSourceUiHandlers.find(SourceId.NHENTAI);
        AccountSourceUiHandler jmcomic = AccountSourceUiHandlers.find(SourceId.JMCOMIC);
        Application application = RuntimeEnvironment.getApplication();
        AccountVault.Account nhentaiAccount = new AccountVault.Account(SourceId.NHENTAI, "nh",
            AccountVault.Type.PASSWORD, "user", "password", null, "access", "refresh", 0, 1000,
            false, 1, null, null);
        AccountVault.Account jmcomicAccount = new AccountVault.Account(SourceId.JMCOMIC, "jm",
            AccountVault.Type.PASSWORD, "user", "password", null, null, null, 0, 0,
            false, 1, null, null);

        assertFalse(nhentai.needsSignIn(nhentaiAccount, 500));
        assertTrue(nhentai.needsSignIn(nhentaiAccount, 1000));
        assertTrue(jmcomic.needsSignIn(jmcomicAccount, 500));
        assertEquals(AccountLoginActivity.class.getName(), nhentai
            .reauthenticationIntent(application, nhentaiAccount).getComponent().getClassName());
        assertEquals(JmAccountLoginActivity.class.getName(), jmcomic
            .reauthenticationIntent(application, jmcomicAccount).getComponent().getClassName());
    }

    @Test
    public void jmSignInStateValidatesStoredSessionAndAccountIdentity() {
        AccountSourceUiHandler jmcomic = AccountSourceUiHandlers.find(SourceId.JMCOMIC);
        long expiry = System.currentTimeMillis() + 60_000;
        String validSession = "{\"origin\":\"https://www.cdnhjk.net/\",\"userId\":42,"
            + "\"username\":\"reader\",\"cookies\":[{\"name\":\"AVS\","
            + "\"value\":\"opaque-session\",\"expiresAt\":" + expiry
            + ",\"path\":\"/\",\"hostOnly\":false,\"secure\":true,\"httpOnly\":true}]}";

        AccountVault.Account valid = new AccountVault.Account(SourceId.JMCOMIC, "jmcomic:42",
            AccountVault.Type.PASSWORD, "reader", null, null, validSession, null,
            Long.MAX_VALUE, Long.MAX_VALUE, false, 42, "reader", null);
        AccountVault.Account malformed = new AccountVault.Account(SourceId.JMCOMIC, "jmcomic:42",
            AccountVault.Type.PASSWORD, "reader", null, null, "invalid-session", null,
            Long.MAX_VALUE, Long.MAX_VALUE, false, 42, "reader", null);
        AccountVault.Account mismatched = new AccountVault.Account(SourceId.JMCOMIC, "jmcomic:7",
            AccountVault.Type.PASSWORD, "reader", null, null, validSession, null,
            Long.MAX_VALUE, Long.MAX_VALUE, false, 7, "reader", null);

        assertFalse(jmcomic.needsSignIn(valid, System.currentTimeMillis()));
        assertTrue(jmcomic.needsSignIn(malformed, System.currentTimeMillis()));
        assertTrue(jmcomic.needsSignIn(mismatched, System.currentTimeMillis()));
    }

    @Test
    public void apiKeyReauthenticationRemainsNHSpecific() {
        AccountSourceUiHandler nhentai = AccountSourceUiHandlers.find(SourceId.NHENTAI);
        Application application = RuntimeEnvironment.getApplication();
        AccountVault.Account apiKeyAccount = new AccountVault.Account(SourceId.NHENTAI, "nh-key",
            AccountVault.Type.API_KEY, "user", null, "api-key", null, null, 0, 0,
            false, 1, null, null);

        Intent intent = nhentai.reauthenticationIntent(application, apiKeyAccount);
        assertEquals(ApiKeyActivity.class.getName(), intent.getComponent().getClassName());
        assertNull(AccountSourceUiHandlers.find(SourceId.of("unsupported")));
    }
}
