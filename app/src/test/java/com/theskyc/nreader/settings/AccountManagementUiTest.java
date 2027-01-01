package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.tabs.TabLayout;
import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.AccountsActivity;
import com.theskyc.nreader.ApiKeyActivity;
import com.theskyc.nreader.FeedbackTestSupport;
import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.AccountSearchTags;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.components.activities.AccountReauthCoordinator;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.File;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AccountManagementUiTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private Application application;
    private AccountRepository repository;
    private Field runtimeRepository;

    @Before public void setUp() throws Exception {
        application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey key = generator.generateKey();
        repository = new AccountRepository(new AccountVault(new File(folder.getRoot(), "vault"), () -> key));
        repository.open();
        runtimeRepository = AccountRuntime.class.getDeclaredField("repository");
        runtimeRepository.setAccessible(true);
        runtimeRepository.set(null, repository);
    }

    @After public void tearDown() throws Exception {
        application.getSharedPreferences("Settings", 0).edit()
            .remove(application.getString(R.string.preference_key_auto_reauthenticate)).commit();
        runtimeRepository.set(null, null);
    }

    private AccountVault.Account passwordAccount(String id, boolean rejected) {
        long expiry = System.currentTimeMillis() + 600000;
        return new AccountVault.Account(id, AccountVault.Type.PASSWORD, "Display name", "fixture-password", null,
            "access", "refresh", expiry, expiry, rejected, 7, "login-name", null);
    }

    @Test public void emptyApiKeyShowsFieldErrorUntilEdited() {
        Intent intent = new Intent(application, ApiKeyActivity.class)
            .putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
        try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
            ApiKeyActivity activity = controller.get();
            EditText input = activity.findViewById(R.id.api_key_input);
            TextInputLayout field = activity.findViewById(R.id.api_key_input_layout);
            input.setText("   ");
            activity.findViewById(R.id.validate_api_key).performClick();
            assertEquals(activity.getString(R.string.login_api_key_empty), field.getError().toString());
            assertTrue(input.hasFocus());
            input.setText("fixture");
            assertNull(field.getError());
            assertFalse(field.isErrorEnabled());
            assertNull(repository.snapshot().activeId);
        }
    }

    @Test public void apiKeyValidationFailureStaysInFormAndClearsOnEdit() throws Exception {
        Intent intent = new Intent(application, ApiKeyActivity.class)
            .putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
        try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
            ApiKeyActivity activity = controller.get();
            EditText input = activity.findViewById(R.id.api_key_input);
            TextView error = activity.findViewById(R.id.api_key_validation_error);
            View button = activity.findViewById(R.id.validate_api_key);
            input.setText("fixture");
            java.lang.reflect.Method showError = ApiKeyActivity.class.getDeclaredMethod("showValidationError", int.class);
            showError.setAccessible(true);
            showError.invoke(activity, R.string.unable_to_connect_to_the_site);
            assertEquals(View.VISIBLE, error.getVisibility());
            assertEquals(activity.getString(R.string.unable_to_connect_to_the_site), error.getText().toString());
            assertNull(((TextInputLayout) activity.findViewById(R.id.api_key_input_layout)).getError());
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, error.getAccessibilityLiveRegion());
            View root = activity.findViewById(android.R.id.content);
            float density = activity.getResources().getDisplayMetrics().density;
            root.measure(View.MeasureSpec.makeMeasureSpec(Math.round(300 * density), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.round(220 * density), View.MeasureSpec.EXACTLY));
            root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
            assertTrue(error.getTop() >= ((View) input.getParent().getParent()).getBottom());
            assertTrue(button.getTop() >= error.getBottom());
            assertTrue(button.isEnabled());
            input.setText("edited fixture");
            assertEquals(View.GONE, error.getVisibility());
        }
    }

    @Test public void automaticRecoveryDefaultsOnAndRespectsOptOutAndStaleAccount() throws Exception {
        repository.putAndSelect(passwordAccount("first", true), repository.identityGeneration());
        String recoveryKey = application.getString(R.string.preference_key_auto_reauthenticate);
        application.getSharedPreferences("Settings", 0).edit().putBoolean(recoveryKey, false).commit();
        okhttp3.OkHttpClient previous = Global.client;
        CountDownLatch preparing = new CountDownLatch(1);
        Global.client = recoveryFixture(preparing).build();
        try (ActivityController<AccountsActivity> controller = Robolectric.buildActivity(AccountsActivity.class).setup()) {
            AccountsActivity activity = controller.get();
            assertFalse(AccountReauthCoordinator.isRunning("first"));
            application.getSharedPreferences("Settings", 0).edit().remove(recoveryKey).commit();
            assertTrue(AccountReauthCoordinator.isRunning("first"));
            assertTrue(preparing.await(5, TimeUnit.SECONDS));
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            repository.select(null);
            assertFalse(AccountReauthCoordinator.isRunning("first"));
            assertFalse(AccountReauthCoordinator.open(activity));
            assertNull(repository.snapshot().activeId);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        } finally {
            Global.client = previous;
        }
    }

    @Test public void selectedExpiredAccountShowsBothCurrentAndRecoveryStates() throws Exception {
        repository.putAndSelect(passwordAccount("first", true), repository.identityGeneration());
        application.getSharedPreferences("Settings", 0).edit()
            .putBoolean(application.getString(R.string.preference_key_auto_reauthenticate), false).commit();
        try (ActivityController<AccountsActivity> controller = Robolectric.buildActivity(AccountsActivity.class).setup()) {
            AccountsActivity activity = controller.get();
            LinearLayout list = activity.findViewById(R.id.accounts_list);
            assertEquals(1, list.getChildCount());
            View row = list.getChildAt(0);
            assertEquals("Display name", ((TextView) row.findViewById(R.id.account_name)).getText().toString());
            String detail = ((TextView) row.findViewById(R.id.account_detail)).getText().toString();
            assertEquals(activity.getString(R.string.accounts_password_method), detail);
            assertEquals(View.VISIBLE, row.findViewById(R.id.account_state).getVisibility());
            assertEquals(activity.getString(R.string.accounts_needs_sign_in),
                ((TextView) row.findViewById(R.id.account_state)).getText().toString());
            assertEquals(View.VISIBLE, row.findViewById(R.id.account_current).getVisibility());
            assertTrue(row.findViewById(R.id.account_select).getContentDescription().toString()
                .contains(activity.getString(R.string.accounts_current)));
        }
    }

    @Test
    @Config(sdk = {28, 33}, application = Application.class)
    public void homeResumesWithAnExpiredAccountWithoutAnIdentityChange() throws Exception {
        repository.putAndSelect(passwordAccount("home-recovery", true), repository.identityGeneration());
        String recoveryKey = application.getString(R.string.preference_key_auto_reauthenticate);
        application.getSharedPreferences("Settings", 0).edit().putBoolean(recoveryKey, false).commit();
        okhttp3.OkHttpClient previous = Global.client;
        CountDownLatch preparing = new CountDownLatch(1);
        Global.client = recoveryFixture(preparing).addInterceptor(chain ->
            new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(503).message("fixture").body(okhttp3.ResponseBody.create("{}", null)).build()).build();
        Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean originalFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        okhttp3.OkHttpClient fixture = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                View indicator = activity.findViewById(R.id.account_recovery_indicator);
                assertEquals(View.VISIBLE, indicator.getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.account_notice_slot).getVisibility());
                assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
                controller.pause();
                application.getSharedPreferences("Settings", 0).edit().remove(recoveryKey).commit();
                assertFalse(AccountReauthCoordinator.isRunning("home-recovery"));
                controller.resume();
                assertTrue(AccountReauthCoordinator.isRunning("home-recovery"));
                assertTrue(preparing.await(5, TimeUnit.SECONDS));
                assertEquals(View.GONE, indicator.getVisibility());
                assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
                application.getSharedPreferences("Settings", 0).edit().putBoolean(recoveryKey, false).commit();
                assertFalse(AccountReauthCoordinator.isRunning("home-recovery"));
                assertEquals(View.VISIBLE, indicator.getVisibility());
            }
        } finally {
            firstTime.setBoolean(null, originalFirstTime);
            fixture.dispatcher().cancelAll();
            Global.client = previous;
            Login.updateUser(null);
        }
    }

    private okhttp3.OkHttpClient.Builder recoveryFixture(CountDownLatch preparing) {
        return new okhttp3.OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).dns(host -> {
            preparing.countDown();
            throw new java.net.UnknownHostException("Offline recovery fixture");
        });
    }

    @Test public void favoritesReloadTheSameQueryAndPageOnceAfterRecovery() throws Exception {
        assertPageReloadsAfterRecovery(false);
    }

    @Test public void scopedSearchReloadsTheSameQueryAndPageOnceAfterRecovery() throws Exception {
        assertPageReloadsAfterRecovery(true);
    }

    private void assertPageReloadsAfterRecovery(boolean scopedSearch) throws Exception {
        String accountId = "page-recovery";
        assertTrue(repository.putAndSelect(passwordAccount(accountId, false), repository.identityGeneration()));
        android.content.SharedPreferences prefs = application.getSharedPreferences("Settings", 0);
        String tagKey = application.getString(R.string.preference_key_use_account_tag);
        prefs.edit().putBoolean(application.getString(R.string.preference_key_auto_reauthenticate), false)
            .putBoolean(tagKey, scopedSearch).commit();
        Login.initLogin(application);
        okhttp3.OkHttpClient previous = Global.client;
        java.util.List<String> pageRequests = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicInteger blacklistRequests = new java.util.concurrent.atomic.AtomicInteger();
        CountDownLatch resumedRequest = new CountDownLatch(1);
        Global.client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            okhttp3.HttpUrl url = chain.request().url();
            boolean blacklist = url.encodedPath().endsWith("/blacklist");
            if (blacklist) blacklistRequests.incrementAndGet();
            if (url.encodedPath().endsWith(scopedSearch ? "/search" : "/favorites")) {
                pageRequests.add(url.queryParameter("page") + ":" + url.queryParameter(scopedSearch ? "query" : "q"));
                if (pageRequests.size() == 2) resumedRequest.countDown();
            }
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("fixture").body(okhttp3.ResponseBody.create(
                    blacklist ? "{\"count\":1,\"tags\":[{\"id\":7,\"count\":1,\"name\":\"recovery tag\",\"type\":\"tag\"}]}"
                        : "{\"num_pages\":3,\"result\":[]}", null)).build();
        }).build();
        Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean originalFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        Field currentInspector = MainActivity.class.getDeclaredField("inspector");
        currentInspector.setAccessible(true);
        String packageName = application.getPackageName();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            InspectorV3.DefaultInspectorResponse response = new InspectorV3.DefaultInspectorResponse() {};
            InspectorV3 page;
            if (scopedSearch) {
                long load = Login.beginOnlineTagsLoad(application, accountId);
                assertTrue(Login.replaceOnlineTags(application, accountId, load, java.util.Collections.emptyList()));
                Login.finishOnlineTagsLoad(load, true);
                Login.OnlineTagScope scope = Login.currentOnlineTagScope();
                assertNotNull(scope);
                page = InspectorV3.submittedSearchInspector(application, "fixture", null, SortType.RECENT_ALL_TIME,
                    null, response, true, new AccountSearchTags(scope, java.util.Collections.emptyList()));
                page.setPage(2);
            } else {
                page = InspectorV3.favoriteInspector(application, "fixture", 2, response);
            }
            Intent intent = new Intent(application, MainActivity.class)
                .putExtra(packageName + ".BYBOOKMARK", true).putExtra(packageName + ".INSPECTOR", page);
            try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                ((InspectorV3) currentInspector.get(activity)).join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(java.util.Collections.singletonList("2:fixture"), pageRequests);

                assertTrue(repository.reject(accountId, repository.identityGeneration()));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.account_recovery_indicator).getVisibility());
                assertEquals(2, ((InspectorV3) currentInspector.get(activity)).getPage());
                assertEquals(1, pageRequests.size());

                assertTrue(AuthSessionStore.completeAccountAttemptForRole(
                    AuthSessionStore.tokenCookies("new-access-fixture", "new-refresh-fixture"), AuthSessionStore.beginAttempt(),
                    repository.identityGeneration(), "login-name", "Display name", null, "fixture-password",
                    7, accountId, false) != null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!resumedRequest.await(20, TimeUnit.MILLISECONDS) && System.nanoTime() < deadline)
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                ((InspectorV3) currentInspector.get(activity)).join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                String resumedQuery = scopedSearch ? "2:fixture -tag:\"recovery tag\"" : "2:fixture";
                assertEquals(java.util.Arrays.asList("2:fixture", resumedQuery), pageRequests);
                if (scopedSearch) assertEquals(1, blacklistRequests.get());
                assertEquals(View.GONE, activity.findViewById(R.id.account_recovery_indicator).getVisibility());
            }
        } finally {
            firstTime.setBoolean(null, originalFirstTime);
            Global.client = previous;
            prefs.edit().remove(tagKey).commit();
            Login.updateUser(null);
        }
    }

    @Test public void commentDraftsFollowAccountAndRemovalDoesNotSelectAnotherAccount() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        repository.putAccount(passwordAccount("second", false), repository.identityGeneration(), false);
        application.getSharedPreferences("CommentIdentity", 0).edit().clear().apply();
        application.deleteDatabase("Entries.db");
        okhttp3.OkHttpClient previous = Global.client;
        Global.client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> new okhttp3.Response.Builder()
            .request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(404).message("Not found")
            .body(okhttp3.ResponseBody.create("{}", null)).build()).build();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            com.theskyc.nreader.api.components.Gallery gallery = new com.theskyc.nreader.api.components.Gallery(application,
                "{\"id\":117,\"num_pages\":1,\"title\":{\"pretty\":\"Test\"},"
                    + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                    + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            Intent intent = new Intent(application, com.theskyc.nreader.GalleryActivity.class)
                .putExtra(application.getPackageName() + ".GALLERY", gallery);
            try (ActivityController<com.theskyc.nreader.GalleryActivity> controller =
                     Robolectric.buildActivity(com.theskyc.nreader.GalleryActivity.class, intent).setup()) {
                com.theskyc.nreader.GalleryActivity activity = controller.get();
                EditText input = activity.findViewById(R.id.comment_input);
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(2).select();
                input.setText("First account draft");
                activity.findViewById(R.id.comment_identity).performClick();
                androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog)
                    org.robolectric.shadows.ShadowDialog.getLatestDialog();
                dialog.getListView().performItemClick(dialog.getListView().getChildAt(1), 1, 1);
                assertEquals("", input.getText().toString());
                input.setText("Second account draft");
                assertEquals("first", repository.snapshot().activeId);
                activity.findViewById(R.id.comment_identity).performClick();
                dialog = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                dialog.getListView().performItemClick(dialog.getListView().getChildAt(0), 0, 0);
                assertEquals("First account draft", input.getText().toString());
                activity.findViewById(R.id.comment_identity).performClick();
                dialog = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                dialog.getListView().performItemClick(dialog.getListView().getChildAt(1), 1, 1);
                assertEquals("Second account draft", input.getText().toString());
                Object composer = org.robolectric.util.ReflectionHelpers.getField(activity, "commentComposer");
                org.robolectric.util.ReflectionHelpers.setField(composer, "busy", true);
                org.robolectric.util.ReflectionHelpers.setField(composer, "dispatched", true);
                org.robolectric.util.ReflectionHelpers.setField(composer, "operationAccount", "second");
                controller.recreate();
                activity = controller.get();
                assertNotNull(FeedbackTestSupport.findText(activity.findViewById(android.R.id.content),
                    activity.getString(R.string.comment_unknown)));
                controller.recreate();
                activity = controller.get();
                input = activity.findViewById(R.id.comment_input);
                assertNotNull(FeedbackTestSupport.findText(activity.findViewById(android.R.id.content),
                    activity.getString(R.string.comment_unknown)));
                assertEquals("Second account draft", input.getText().toString());
                repository.remove("second");
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(View.GONE, input.getVisibility());
                assertNull(application.getSharedPreferences("CommentIdentity", 0).getString("account", null));
                assertEquals("first", repository.snapshot().activeId);
            }
        } finally {
            Global.client = previous;
            application.getSharedPreferences("CommentIdentity", 0).edit().clear().apply();
        }
    }

    @Test public void commentSignInExplainsRequirementAndOpensPasswordLogin() throws Exception {
        application.getSharedPreferences("CommentIdentity", 0).edit().clear().apply();
        application.deleteDatabase("Entries.db");
        okhttp3.OkHttpClient previous = Global.client;
        Global.client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> new okhttp3.Response.Builder()
            .request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(404).message("Not found")
            .body(okhttp3.ResponseBody.create("{}", null)).build()).build();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            com.theskyc.nreader.api.components.Gallery gallery = new com.theskyc.nreader.api.components.Gallery(application,
                "{\"id\":117,\"num_pages\":1,\"title\":{\"pretty\":\"Test\"},"
                    + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                    + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            Intent intent = new Intent(application, com.theskyc.nreader.GalleryActivity.class)
                .putExtra(application.getPackageName() + ".GALLERY", gallery);
            try (ActivityController<com.theskyc.nreader.GalleryActivity> controller =
                     Robolectric.buildActivity(com.theskyc.nreader.GalleryActivity.class, intent).setup()) {
                com.theskyc.nreader.GalleryActivity activity = controller.get();
                assertEquals(View.GONE, activity.findViewById(R.id.comment_input).getVisibility());
                View card = activity.findViewById(R.id.comment_input_card);
                TextView entry = activity.findViewById(R.id.comment_entry_action);
                assertEquals(activity.getString(R.string.comment_choose_account), entry.getText().toString());
                assertEquals(View.GONE, activity.findViewById(R.id.comment_account_chevron).getVisibility());
                assertTrue(card.performClick());
                Intent guestLogin = Shadows.shadowOf(activity).getNextStartedActivityForResult().intent;
                assertEquals(AccountLoginActivity.class.getName(), guestLogin.getComponent().getClassName());
                String key = "comment-api-fixture";
                repository.putAndSelect(new AccountVault.Account(ApiAuthInterceptor.fingerprint(key),
                    AccountVault.Type.API_KEY, "API account", null, key, null, null, 0, 0, false, 10),
                    repository.identityGeneration());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(card.performClick());
                Intent login = Shadows.shadowOf(activity).getNextStartedActivityForResult().intent;
                assertEquals(AccountLoginActivity.class.getName(), login.getComponent().getClassName());
                assertTrue(login.getBooleanExtra(AccountLoginActivity.EXTRA_COMMENT_ACCOUNT, false));
                try (ActivityController<AccountLoginActivity> loginController =
                         Robolectric.buildActivity(AccountLoginActivity.class, login).setup()) {
                    TextView hint = loginController.get().findViewById(R.id.comment_api_key_hint);
                    assertEquals(View.VISIBLE, hint.getVisibility());
                    assertEquals(activity.getString(R.string.comment_login_message), hint.getText().toString());
                }
                repository.putAccount(passwordAccount("expired-writer", false), repository.identityGeneration(), false);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(activity.getString(R.string.comment_select_title), entry.getText().toString());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.comment_account_chevron).getVisibility());
                assertTrue(entry.performClick());
                androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog)
                    org.robolectric.shadows.ShadowDialog.getLatestDialog();
                dialog.getListView().performItemClick(dialog.getListView().getChildAt(0), 0, 0);
                assertEquals(View.VISIBLE, activity.findViewById(R.id.comment_input).getVisibility());
                repository.reject("expired-writer", repository.identityGeneration());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(activity.getString(R.string.comment_sign_in_again), entry.getText().toString());
                assertTrue(entry.performClick());
                Intent renew = Shadows.shadowOf(activity).getNextStartedActivityForResult().intent;
                assertEquals("expired-writer", renew.getStringExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID));
            }
        } finally {
            Global.client = previous;
            application.getSharedPreferences("CommentIdentity", 0).edit().clear().apply();
        }
    }

    @Test public void reauthenticationPrefillsOnlyTheSelectedAccount() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        Intent intent = new Intent(application, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, "first");
        try (ActivityController<AccountLoginActivity> controller = Robolectric.buildActivity(AccountLoginActivity.class, intent).setup()) {
            AccountLoginActivity activity = controller.get();
            assertEquals("login-name", ((EditText) activity.findViewById(R.id.account_username)).getText().toString());
            assertEquals("fixture-password", ((EditText) activity.findViewById(R.id.account_password)).getText().toString());
            assertTrue(((CheckBox) activity.findViewById(R.id.account_remember_password)).isChecked());
            assertEquals(View.GONE, activity.findViewById(R.id.account_sign_out).getVisibility());
        }
    }

    @Test public void lateVaultLoadDoesNotOverwriteEditedCredentials() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        Field vaultField = AccountRepository.class.getDeclaredField("vault");
        vaultField.setAccessible(true);
        AccountRepository loading = new AccountRepository((AccountVault) vaultField.get(repository));
        runtimeRepository.set(null, loading);
        Intent intent = new Intent(application, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, "first");
        try (ActivityController<AccountLoginActivity> controller = Robolectric.buildActivity(AccountLoginActivity.class, intent).setup()) {
            AccountLoginActivity activity = controller.get();
            ((EditText) activity.findViewById(R.id.account_username)).setText("edited-login");
            ((EditText) activity.findViewById(R.id.account_password)).setText("edited-password");
            loading.open();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("edited-login", ((EditText) activity.findViewById(R.id.account_username)).getText().toString());
            assertEquals("edited-password", ((EditText) activity.findViewById(R.id.account_password)).getText().toString());
            assertFalse(((CheckBox) activity.findViewById(R.id.account_remember_password)).isChecked());
        }
    }

    @Test public void lateVaultLoadPrefillsUntouchedForm() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        Field vaultField = AccountRepository.class.getDeclaredField("vault");
        vaultField.setAccessible(true);
        AccountRepository loading = new AccountRepository((AccountVault) vaultField.get(repository));
        runtimeRepository.set(null, loading);
        Intent intent = new Intent(application, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, "first");
        try (ActivityController<AccountLoginActivity> controller = Robolectric.buildActivity(AccountLoginActivity.class, intent).setup()) {
            loading.open();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("login-name", ((EditText) controller.get().findViewById(R.id.account_username)).getText().toString());
            assertEquals("fixture-password", ((EditText) controller.get().findViewById(R.id.account_password)).getText().toString());
            assertTrue(((CheckBox) controller.get().findViewById(R.id.account_remember_password)).isChecked());
        }
    }

    @Test public void vaultLoadingAcrossRecreationStillPrefillsUntouchedForm() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        Field vaultField = AccountRepository.class.getDeclaredField("vault");
        vaultField.setAccessible(true);
        AccountRepository loading = new AccountRepository((AccountVault) vaultField.get(repository));
        runtimeRepository.set(null, loading);
        Intent intent = new Intent(application, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, "first");
        try (ActivityController<AccountLoginActivity> controller = Robolectric.buildActivity(AccountLoginActivity.class, intent).setup()) {
            controller.recreate();
            loading.open();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("login-name", ((EditText) controller.get().findViewById(R.id.account_username)).getText().toString());
            assertEquals("fixture-password", ((EditText) controller.get().findViewById(R.id.account_password)).getText().toString());
            assertTrue(((CheckBox) controller.get().findViewById(R.id.account_remember_password)).isChecked());
        }
    }

    @Test public void editedFormIsNotPrefilledAfterRecreationDuringVaultLoad() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        Field vaultField = AccountRepository.class.getDeclaredField("vault");
        vaultField.setAccessible(true);
        AccountRepository loading = new AccountRepository((AccountVault) vaultField.get(repository));
        runtimeRepository.set(null, loading);
        Intent intent = new Intent(application, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, "first");
        try (ActivityController<AccountLoginActivity> controller = Robolectric.buildActivity(AccountLoginActivity.class, intent).setup()) {
            ((EditText) controller.get().findViewById(R.id.account_username)).setText("edited-login");
            ((EditText) controller.get().findViewById(R.id.account_password)).setText("unsaved-password");
            controller.recreate();
            loading.open();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("edited-login", ((EditText) controller.get().findViewById(R.id.account_username)).getText().toString());
            assertEquals("", ((EditText) controller.get().findViewById(R.id.account_password)).getText().toString());
            assertFalse(((CheckBox) controller.get().findViewById(R.id.account_remember_password)).isChecked());
        }
    }

    @Test public void recreatedReauthenticationDoesNotReplaceEditedPasswordWithSavedPassword() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        Intent intent = new Intent(application, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, "first");
        try (ActivityController<AccountLoginActivity> controller = Robolectric.buildActivity(AccountLoginActivity.class, intent).setup()) {
            AccountLoginActivity activity = controller.get();
            ((EditText) activity.findViewById(R.id.account_username)).setText("different-login");
            ((EditText) activity.findViewById(R.id.account_password)).setText("unsaved-password");
            ((CheckBox) activity.findViewById(R.id.account_remember_password)).setChecked(false);
            controller.recreate();
            activity = controller.get();
            assertEquals("different-login", ((EditText) activity.findViewById(R.id.account_username)).getText().toString());
            assertEquals("", ((EditText) activity.findViewById(R.id.account_password)).getText().toString());
            assertFalse(((CheckBox) activity.findViewById(R.id.account_remember_password)).isChecked());
        }
    }

    @Test public void recreatedReauthenticationRetainsAnUnchangedRememberedPassword() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        Intent intent = new Intent(application, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, "first");
        try (ActivityController<AccountLoginActivity> controller = Robolectric.buildActivity(AccountLoginActivity.class, intent).setup()) {
            controller.recreate();
            assertEquals("fixture-password", ((EditText) controller.get().findViewById(R.id.account_password)).getText().toString());
        }
    }

    @Test public void recreatedReauthenticationDoesNotPairSavedPasswordWithEditedUsername() throws Exception {
        repository.putAndSelect(passwordAccount("first", false), repository.identityGeneration());
        Intent intent = new Intent(application, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, "first");
        try (ActivityController<AccountLoginActivity> controller = Robolectric.buildActivity(AccountLoginActivity.class, intent).setup()) {
            ((EditText) controller.get().findViewById(R.id.account_username)).setText("different-login");
            controller.recreate();
            assertEquals("different-login", ((EditText) controller.get().findViewById(R.id.account_username)).getText().toString());
            assertEquals("", ((EditText) controller.get().findViewById(R.id.account_password)).getText().toString());
        }
    }

    @Test public void selectingAccountsAndGuestUpdatesTheList() throws Exception {
        repository.putAndSelect(passwordAccount("first", true), repository.identityGeneration());
        repository.putAndSelect(passwordAccount("second", true), repository.identityGeneration());
        try (ActivityController<AccountsActivity> controller = Robolectric.buildActivity(AccountsActivity.class).setup()) {
            AccountsActivity activity = controller.get();
            LinearLayout list = activity.findViewById(R.id.accounts_list);
            list.getChildAt(0).findViewById(R.id.account_select).performClick();
            awaitAccountOperations();
            assertEquals("first", repository.snapshot().activeId);
            assertEquals(View.VISIBLE, list.getChildAt(0).findViewById(R.id.account_current).getVisibility());
            assertEquals(View.INVISIBLE, list.getChildAt(1).findViewById(R.id.account_current).getVisibility());

            activity.findViewById(R.id.accounts_guest).performClick();
            awaitAccountOperations();
            assertNull(repository.snapshot().activeId);
            assertEquals(2, list.getChildCount());
            assertFalse(activity.findViewById(R.id.accounts_guest).isEnabled());
            assertTrue(((TextView) activity.findViewById(R.id.accounts_guest)).getText().toString()
                .contains(activity.getString(R.string.accounts_current)));

            list.getChildAt(1).findViewById(R.id.account_select).performClick();
            awaitAccountOperations();
            assertEquals("second", repository.snapshot().activeId);
            assertEquals(View.INVISIBLE, list.getChildAt(0).findViewById(R.id.account_current).getVisibility());
            assertEquals(View.VISIBLE, list.getChildAt(1).findViewById(R.id.account_current).getVisibility());
        }
    }

    @Test public void accountOperationFailureIsInlineAndClearsOnRetry() throws Exception {
        try (ActivityController<AccountsActivity> controller = Robolectric.buildActivity(AccountsActivity.class).setup()) {
            AccountsActivity activity = controller.get();
            TextView error = activity.findViewById(R.id.accounts_operation_error);
            java.lang.reflect.Method run = AccountsActivity.class.getDeclaredMethod("run", AccountRuntime.Operation.class);
            run.setAccessible(true);
            run.invoke(activity, (AccountRuntime.Operation) store -> { throw new java.io.IOException("fixture"); });
            awaitAccountOperations();
            assertEquals(View.VISIBLE, error.getVisibility());
            assertEquals(activity.getString(R.string.account_storage_error), error.getText().toString());
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, error.getAccessibilityLiveRegion());
            assertTrue(activity.findViewById(R.id.accounts_add).isEnabled());
            controller.recreate();
            activity = controller.get();
            error = activity.findViewById(R.id.accounts_operation_error);
            assertEquals(View.VISIBLE, error.getVisibility());
            assertEquals(activity.getString(R.string.account_storage_error), error.getText().toString());
            CountDownLatch release = new CountDownLatch(1);
            try {
                run.invoke(activity, (AccountRuntime.Operation) store -> {
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("timeout");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new java.io.IOException(exception);
                    }
                });
                assertEquals(View.GONE, error.getVisibility());
                assertFalse(activity.findViewById(R.id.accounts_add).isEnabled());
            } finally {
                release.countDown();
                awaitAccountOperations();
            }
        }
    }

    @Test public void accountOperationFailureSurvivesRecreationWhileRunning() throws Exception {
        try (ActivityController<AccountsActivity> controller = Robolectric.buildActivity(AccountsActivity.class).setup()) {
            AccountsActivity activity = controller.get();
            java.lang.reflect.Method run = AccountsActivity.class.getDeclaredMethod("run", AccountRuntime.Operation.class);
            run.setAccessible(true);
            CountDownLatch started = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            try {
                run.invoke(activity, (AccountRuntime.Operation) store -> {
                    started.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("timeout");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new java.io.IOException(exception);
                    }
                    throw new java.io.IOException("fixture");
                });
                assertTrue(started.await(5, TimeUnit.SECONDS));
                controller.recreate();
                activity = controller.get();
                assertFalse(activity.findViewById(R.id.accounts_add).isEnabled());
                release.countDown();
                awaitAccountOperations();
                TextView error = activity.findViewById(R.id.accounts_operation_error);
                assertEquals(View.VISIBLE, error.getVisibility());
                assertEquals(activity.getString(R.string.account_storage_error), error.getText().toString());
                assertTrue(activity.findViewById(R.id.accounts_add).isEnabled());
            } finally {
                release.countDown();
            }
        }
    }

    @Test public void accountOperationSuccessSurvivesRecreationAndRejectsDuplicate() throws Exception {
        repository.putAndSelect(passwordAccount("first", true), repository.identityGeneration());
        repository.putAndSelect(passwordAccount("second", true), repository.identityGeneration());
        try (ActivityController<AccountsActivity> controller = Robolectric.buildActivity(AccountsActivity.class).setup()) {
            java.lang.reflect.Method run = AccountsActivity.class.getDeclaredMethod("run", AccountRuntime.Operation.class);
            run.setAccessible(true);
            CountDownLatch started = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicBoolean duplicateRan = new java.util.concurrent.atomic.AtomicBoolean();
            try {
                run.invoke(controller.get(), (AccountRuntime.Operation) store -> {
                    started.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("timeout");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new java.io.IOException(exception);
                    }
                    store.select("first");
                });
                assertTrue(started.await(5, TimeUnit.SECONDS));
                controller.recreate();
                AccountsActivity activity = controller.get();
                assertFalse(activity.findViewById(R.id.accounts_add).isEnabled());
                run.invoke(activity, (AccountRuntime.Operation) store -> duplicateRan.set(true));
                release.countDown();
                awaitAccountOperations();
                assertFalse(duplicateRan.get());
                assertEquals("first", repository.snapshot().activeId);
                assertTrue(activity.findViewById(R.id.accounts_add).isEnabled());
                assertEquals(View.GONE, activity.findViewById(R.id.accounts_operation_error).getVisibility());
                LinearLayout list = activity.findViewById(R.id.accounts_list);
                assertEquals(View.VISIBLE, list.getChildAt(0).findViewById(R.id.account_current).getVisibility());
            } finally {
                release.countDown();
            }
        }
    }

    private void awaitAccountOperations() throws InterruptedException {
        CountDownLatch completed = new CountDownLatch(1);
        AccountRuntime.execute(store -> completed.countDown(), error -> { });
        assertTrue(completed.await(5, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void profileLoadRetriesWhenReturningAfterFailure() throws Exception {
        String key = "profile-key-fixture";
        String id = ApiAuthInterceptor.fingerprint(key);
        repository.putAndSelect(new AccountVault.Account(id, AccountVault.Type.API_KEY, "", null, key,
            null, null, 0, 0, false, 0), repository.identityGeneration());
        Login.updateUser(null);
        okhttp3.OkHttpClient originalClient = Global.client;
        java.util.concurrent.atomic.AtomicInteger profileCalls = new java.util.concurrent.atomic.AtomicInteger();
        CountDownLatch failed = new CountDownLatch(1);
        CountDownLatch retried = new CountDownLatch(1);
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            boolean profile = chain.request().url().encodedPath().endsWith("/user");
            int call = profile ? profileCalls.incrementAndGet() : 0;
            if (call == 1) failed.countDown();
            if (call == 2) retried.countDown();
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(call == 1 ? 503 : 200).message("fixture")
                .body(okhttp3.ResponseBody.create(profile ? "{\"id\":42,\"username\":\"Profile\"}"
                    : "{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        Global.client = client;
        Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean originalFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
                assertTrue(failed.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (client.dispatcher().runningCallsCount() != 0 && System.nanoTime() < deadline) Thread.yield();
                controller.pause().stop().restart().start().resume().visible();
                assertTrue(retried.await(5, TimeUnit.SECONDS));
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!"Profile".equals(repository.snapshot().activeAccount().username) && System.nanoTime() < deadline)
                    Thread.yield();
                assertEquals("Profile", repository.snapshot().activeAccount().username);
                controller.pause().stop().restart().start().resume().visible();
                assertEquals(2, profileCalls.get());
            }
        } finally {
            firstTime.setBoolean(null, originalFirstTime);
            Global.client = originalClient;
            Login.updateUser(null);
        }
    }

    @Test public void drawerReflectsAccountSwitchAndGuestMode() throws Exception {
        application.getSharedPreferences("Settings", 0).edit()
            .putBoolean(application.getString(R.string.preference_key_auto_reauthenticate), false).commit();
        repository.putAndSelect(passwordAccount("first", true), repository.identityGeneration());
        long expiry = System.currentTimeMillis() + 600000;
        repository.putAndSelect(new AccountVault.Account("second", AccountVault.Type.PASSWORD, "Second user",
            null, null, "access-two", "refresh-two", expiry, expiry, true, 8), repository.identityGeneration());
        Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean originalFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        okhttp3.OkHttpClient originalClient = Global.client;
        Global.client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain ->
            new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(503).message("fixture").body(okhttp3.ResponseBody.create("{}", null)).build()).build();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                TextView name = activity.findViewById(R.id.nav_account_name);
                TextView action = activity.findViewById(R.id.nav_account_action);
                assertEquals("Second user", name.getText().toString());
                assertEquals(activity.getString(R.string.accounts_needs_sign_in), action.getText().toString());
                repository.select("first");
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals("Display name", name.getText().toString());
                repository.select(null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(activity.getString(R.string.accounts_guest), name.getText().toString());
                assertEquals(activity.getString(R.string.accounts_add), action.getText().toString());
                com.google.android.material.navigation.NavigationView navigation = activity.findViewById(R.id.nav_view);
                navigation.getHeaderView(0).performClick();
                assertEquals(AccountsActivity.class.getName(), Shadows.shadowOf(activity).getNextStartedActivity()
                    .getComponent().getClassName());
            }
        } finally {
            Global.client = originalClient;
            firstTime.setBoolean(null, originalFirstTime);
            Login.updateUser(null);
        }
    }

    @Test public void addingApiKeyDoesNotPrefillOrOfferToRemoveExistingKey() throws Exception {
        String key = "existing-key-fixture";
        repository.putAndSelect(new AccountVault.Account(ApiAuthInterceptor.fingerprint(key), AccountVault.Type.API_KEY,
            "Existing", null, key, null, null, 0, 0, false, 10), repository.identityGeneration());
        Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
        try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
            ApiKeyActivity activity = controller.get();
            assertEquals("", ((EditText) activity.findViewById(R.id.api_key_input)).getText().toString());
            assertEquals(View.GONE, activity.findViewById(R.id.clear_api_key).getVisibility());
        }
    }

    @Test public void unsavedApiKeyIsNotRestoredAfterRecreation() {
        Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
        try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
            ((EditText) controller.get().findViewById(R.id.api_key_input)).setText("unsaved-key-fixture");
            controller.recreate();
            assertEquals("", ((EditText) controller.get().findViewById(R.id.api_key_input)).getText().toString());
        }
    }

    @Test public void lateVaultLoadPrefillsUntouchedApiKeyForm() throws Exception {
        String key = "saved-key-fixture";
        String id = ApiAuthInterceptor.fingerprint(key);
        repository.putAndSelect(new AccountVault.Account(id, AccountVault.Type.API_KEY, "Existing",
            null, key, null, null, 0, 0, false, 10), repository.identityGeneration());
        Field vaultField = AccountRepository.class.getDeclaredField("vault");
        vaultField.setAccessible(true);
        AccountRepository loading = new AccountRepository((AccountVault) vaultField.get(repository));
        runtimeRepository.set(null, loading);
        Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ACCOUNT_ID, id);
        try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
            assertEquals(controller.get().getString(R.string.accounts_loading),
                ((TextView) controller.get().findViewById(R.id.api_key_status_text)).getText().toString());
            controller.recreate();
            loading.open();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(key, ((EditText) controller.get().findViewById(R.id.api_key_input)).getText().toString());
            assertEquals(controller.get().getString(R.string.login_status_api_key_saved),
                ((TextView) controller.get().findViewById(R.id.api_key_status_text)).getText().toString());
        }
    }

    @Test public void lateVaultLoadDoesNotOverwriteEditedApiKey() throws Exception {
        String key = "saved-key-fixture";
        String id = ApiAuthInterceptor.fingerprint(key);
        repository.putAndSelect(new AccountVault.Account(id, AccountVault.Type.API_KEY, "Existing",
            null, key, null, null, 0, 0, false, 10), repository.identityGeneration());
        Field vaultField = AccountRepository.class.getDeclaredField("vault");
        vaultField.setAccessible(true);
        AccountRepository loading = new AccountRepository((AccountVault) vaultField.get(repository));
        runtimeRepository.set(null, loading);
        Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ACCOUNT_ID, id);
        try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
            ((EditText) controller.get().findViewById(R.id.api_key_input)).setText("edited-key-fixture");
            loading.open();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("edited-key-fixture", ((EditText) controller.get().findViewById(R.id.api_key_input)).getText().toString());
        }
    }

    @Test public void returningToKeyRevalidationPreservesEditedKeyAndDoesNotRestoreItAfterRecreation() throws Exception {
        String savedKey = "saved-key-fixture";
        String id = ApiAuthInterceptor.fingerprint(savedKey);
        repository.putAndSelect(new AccountVault.Account(id, AccountVault.Type.API_KEY, "Existing",
            null, savedKey, null, null, 0, 0, false, 10), repository.identityGeneration());
        Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ACCOUNT_ID, id);
        try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
            EditText input = controller.get().findViewById(R.id.api_key_input);
            assertEquals(savedKey, input.getText().toString());
            input.setText("replacement-key-fixture");
            controller.pause().stop().restart().start().resume();
            assertEquals("replacement-key-fixture", input.getText().toString());
            controller.recreate();
            assertEquals("", ((EditText) controller.get().findViewById(R.id.api_key_input)).getText().toString());
        }
    }

    @Test public void validatedApiKeyIsAddedAndSelectedWithoutRemovingExistingAccount() throws Exception {
        repository.putAndSelect(passwordAccount("existing", true), repository.identityGeneration());
        String newKey = "validated-key-fixture";
        okhttp3.OkHttpClient originalClient = Global.client;
        CountDownLatch validated = new CountDownLatch(1);
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            boolean validation = chain.request().url().encodedPath().endsWith("/user");
            if (validation) {
                assertEquals("Key " + newKey, chain.request().header("Authorization"));
                validated.countDown();
            }
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(validation ? 200 : 503).message("fixture")
                .body(okhttp3.ResponseBody.create(validation ? "{\"id\":42,\"username\":\"Verified\"}" : "{}", null)).build();
        }).build();
        Global.client = client;
        try {
            Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
            try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
                ((EditText) controller.get().findViewById(R.id.api_key_input)).setText(newKey);
                controller.get().findViewById(R.id.validate_api_key).performClick();
                assertTrue(validated.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                String newId = ApiAuthInterceptor.fingerprint(newKey);
                while (!newId.equals(repository.snapshot().activeId) && System.nanoTime() < deadline) Thread.yield();
                assertEquals(newId, repository.snapshot().activeId);
                assertEquals(2, repository.snapshot().accounts.size());
                assertEquals(newKey, repository.snapshot().activeAccount().apiKey);
                assertEquals(42, repository.snapshot().activeAccount().userId);
                assertEquals("Verified", repository.snapshot().activeAccount().username);
                assertEquals("existing", repository.snapshot().accounts.get(0).id);
                while (client.dispatcher().runningCallsCount() != 0 && System.nanoTime() < deadline) Thread.yield();
                assertEquals(0, client.dispatcher().runningCallsCount());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(controller.get().isFinishing());
            }
        } finally {
            Global.client = originalClient;
            Login.updateUser(null);
        }
    }

    @Test public void apiKeyRevalidationWaitsForMatchingProfileBeforeEnablingAccount() throws Exception {
        String key = "rejected-key-fixture";
        String id = ApiAuthInterceptor.fingerprint(key);
        repository.putAndSelect(new AccountVault.Account(id, AccountVault.Type.API_KEY, "Original",
            null, key, null, null, 0, 0, true, 42), repository.identityGeneration());
        CountDownLatch requested = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        okhttp3.OkHttpClient originalClient = Global.client;
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            requested.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("Timed out");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException(exception);
            }
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("fixture")
                .body(okhttp3.ResponseBody.create("{\"id\":43,\"username\":\"Other\"}", null)).build();
        }).build();
        Global.client = client;
        try {
            Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ACCOUNT_ID, id);
            try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
                controller.get().findViewById(R.id.validate_api_key).performClick();
                assertTrue(requested.await(5, TimeUnit.SECONDS));
                assertTrue(repository.snapshot().activeAccount().rejected);
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (client.dispatcher().runningCallsCount() != 0 && System.nanoTime() < deadline) Thread.yield();
                assertEquals(0, client.dispatcher().runningCallsCount());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(repository.snapshot().activeAccount().rejected);
                assertEquals(42, repository.snapshot().activeAccount().userId);
                assertTrue(controller.get().findViewById(R.id.validate_api_key).isEnabled());
                assertFalse(controller.get().isFinishing());
            }
        } finally {
            release.countDown();
            Global.client = originalClient;
        }
    }

    @Test public void rejectedApiKeyDoesNotChangeExistingAccountAndCanBeRetried() throws Exception {
        repository.putAndSelect(passwordAccount("existing", true), repository.identityGeneration());
        okhttp3.OkHttpClient originalClient = Global.client;
        CountDownLatch validated = new CountDownLatch(1);
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            validated.countDown();
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(401).message("fixture").body(okhttp3.ResponseBody.create("{}", null)).build();
        }).build();
        Global.client = client;
        try {
            Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
            try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
                ApiKeyActivity activity = controller.get();
                ((EditText) activity.findViewById(R.id.api_key_input)).setText("invalid-key-fixture");
                activity.findViewById(R.id.validate_api_key).performClick();
                assertTrue(validated.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (client.dispatcher().runningCallsCount() != 0 && System.nanoTime() < deadline) Thread.yield();
                assertEquals(0, client.dispatcher().runningCallsCount());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals("existing", repository.snapshot().activeId);
                assertEquals(1, repository.snapshot().accounts.size());
                assertEquals("fixture-password", repository.snapshot().activeAccount().password);
                assertTrue(activity.findViewById(R.id.validate_api_key).isEnabled());
                assertFalse(activity.isFinishing());
            }
        } finally {
            Global.client = originalClient;
        }
    }

    @Test public void invalidSuccessfulApiResponseDoesNotAddAccount() throws Exception {
        repository.putAndSelect(passwordAccount("existing", true), repository.identityGeneration());
        okhttp3.OkHttpClient originalClient = Global.client;
        CountDownLatch received = new CountDownLatch(1);
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            received.countDown();
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("fixture").body(okhttp3.ResponseBody.create("<html>Login</html>", null)).build();
        }).build();
        Global.client = client;
        try {
            Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
            try (ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup()) {
                ((EditText) controller.get().findViewById(R.id.api_key_input)).setText("invalid-response-key");
                controller.get().findViewById(R.id.validate_api_key).performClick();
                assertTrue(received.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (client.dispatcher().runningCallsCount() != 0 && System.nanoTime() < deadline) Thread.yield();
                assertEquals(0, client.dispatcher().runningCallsCount());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals("existing", repository.snapshot().activeId);
                assertEquals(1, repository.snapshot().accounts.size());
                assertTrue(controller.get().findViewById(R.id.validate_api_key).isEnabled());
            }
        } finally {
            Global.client = originalClient;
        }
    }

    @Test public void leavingApiKeyPageCancelsPendingValidation() throws Exception {
        String originalKey = "original-key-fixture";
        String originalId = ApiAuthInterceptor.fingerprint(originalKey);
        repository.putAndSelect(new AccountVault.Account(originalId, AccountVault.Type.API_KEY, "Original",
            null, originalKey, null, null, 0, 0, false, 1), repository.identityGeneration());
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch returned = new CountDownLatch(1);
        okhttp3.OkHttpClient originalClient = Global.client;
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("Timed out");
                return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200).message("OK").body(okhttp3.ResponseBody.create("", null)).build();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException(exception);
            } finally {
                returned.countDown();
            }
        }).build();
        Global.client = client;
        try {
            Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
            ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup();
            ((EditText) controller.get().findViewById(R.id.api_key_input)).setText("new-key-fixture");
            controller.get().findViewById(R.id.validate_api_key).performClick();
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            controller.pause().stop().destroy();
            release.countDown();
            assertTrue(returned.await(5, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (client.dispatcher().runningCallsCount() != 0 && System.nanoTime() < deadline) Thread.yield();
            assertEquals(0, client.dispatcher().runningCallsCount());
            assertEquals(originalId, repository.snapshot().activeId);
            assertEquals(1, repository.snapshot().accounts.size());
        } finally {
            release.countDown();
            Global.client = originalClient;
        }
    }

    @Test public void leavingApiKeyPageCancelsValidationWhileReadingResponse() throws Exception {
        repository.putAndSelect(passwordAccount("existing", true), repository.identityGeneration());
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<okhttp3.Call> pending = new java.util.concurrent.atomic.AtomicReference<>();
        okhttp3.OkHttpClient originalClient = Global.client;
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            pending.set(chain.call());
            okio.BufferedSource source = okio.Okio.buffer(new okio.ForwardingSource(
                new okio.Buffer().writeUtf8("{\"id\":42,\"username\":\"Verified\"}")) {
                @Override public long read(okio.Buffer sink, long count) throws java.io.IOException {
                    reading.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("Timed out");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new java.io.IOException(exception);
                    }
                    return super.read(sink, count);
                }
            });
            okhttp3.ResponseBody body = new okhttp3.ResponseBody() {
                @Override public okhttp3.MediaType contentType() { return null; }
                @Override public long contentLength() { return -1; }
                @Override public okio.BufferedSource source() { return source; }
            };
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("fixture").body(body).build();
        }).build();
        Global.client = client;
        try {
            Intent intent = new Intent(application, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
            ActivityController<ApiKeyActivity> controller = Robolectric.buildActivity(ApiKeyActivity.class, intent).setup();
            ((EditText) controller.get().findViewById(R.id.api_key_input)).setText("new-key-fixture");
            controller.get().findViewById(R.id.validate_api_key).performClick();
            assertTrue(reading.await(5, TimeUnit.SECONDS));
            controller.pause().stop().destroy();
            assertTrue(pending.get().isCanceled());
            release.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (client.dispatcher().runningCallsCount() != 0 && System.nanoTime() < deadline) Thread.yield();
            assertEquals(0, client.dispatcher().runningCallsCount());
            assertEquals("existing", repository.snapshot().activeId);
            assertEquals(1, repository.snapshot().accounts.size());
        } finally {
            release.countDown();
            Global.client = originalClient;
        }
    }
}
