package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.components.activities.AccountReauthCoordinator;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.Proxy;
import java.net.UnknownHostException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

@RunWith(AndroidJUnit4.class)
public class AccountRecoveryUiDeviceTest {
    @Test public void verificationSurvivesRotationAndCancellationAllowsRetry() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        new DatabaseHelper(context).getWritableDatabase();
        Global.initFromShared(context);
        AccountRuntime.initialize(context);
        await(instrumentation, () -> AccountRuntime.repository() != null && AccountRuntime.repository().isOpen());
        AccountRepository repository = AccountRuntime.repository();
        String accountId = "recovery-ui-fixture";
        long expiry = System.currentTimeMillis() + 600000;
        assertTrue(repository.putAndSelect(new AccountVault.Account(accountId, AccountVault.Type.PASSWORD,
            "Recovery fixture", "fixture-password", null, "fixture-access", "fixture-refresh",
            expiry, expiry, true, 7), repository.identityGeneration()));

        OkHttpClient previous = Global.client;
        CountDownLatch release = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().proxy(Proxy.NO_PROXY).dns(host -> {
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            throw new UnknownHostException("Offline account recovery fixture");
        }).addInterceptor(chain -> new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(200).message("Fixture").body(ResponseBody.create("{\"num_pages\":0,\"result\":[]}", null)).build()).build();
        Field firstTime = field(MainActivity.class, "firstTime");
        boolean previousFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        MainActivity activity = null;
        try {
            activity = (MainActivity) instrumentation.startActivitySync(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            MainActivity currentActivity = activity;
            View notice = activity.findViewById(R.id.account_notice_slot);
            await(instrumentation, () -> AccountReauthCoordinator.isRunning(accountId));
            Object initialAttempt = prepareOfflineWidget(instrumentation);
            instrumentation.runOnMainSync(() -> {
                assertFalse(AccountReauthCoordinator.isVerificationShowing());
                if (!AccountReauthCoordinator.showEntry(accountId)) assertEquals(View.GONE, notice.getVisibility());
            });
            await(instrumentation, () -> notice.getVisibility() == View.VISIBLE);
            instrumentation.runOnMainSync(() -> click(notice, R.string.account_verify_title));
            await(instrumentation, AccountReauthCoordinator::isVerificationShowing);

            int orientation = activity.getResources().getConfiguration().orientation;
            int rotated = orientation == Configuration.ORIENTATION_PORTRAIT
                ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
            instrumentation.runOnMainSync(() -> currentActivity.setRequestedOrientation(rotated));
            await(instrumentation, () -> currentActivity.getResources().getConfiguration().orientation != orientation);
            assertTrue(AccountReauthCoordinator.isVerificationShowing());
            assertEquals(initialAttempt, field(AccountReauthCoordinator.class, "active").get(null));

            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(instrumentation, () -> !AccountReauthCoordinator.isRunning(accountId)
                && notice.getVisibility() == View.VISIBLE);
            instrumentation.runOnMainSync(() -> click(notice, R.string.accounts_reauthenticate));
            await(instrumentation, () -> AccountReauthCoordinator.isRunning(accountId));
            Object retry = prepareOfflineWidget(instrumentation);
            assertNotSame(initialAttempt, retry);
            await(instrumentation, AccountReauthCoordinator::isVerificationShowing);

            Field committing = field(retry.getClass(), "committing");
            long authAttempt = field(retry.getClass(), "authAttempt").getLong(retry);
            Method finish = AccountReauthCoordinator.class.getDeclaredMethod("finishSuccess",
                retry.getClass(), long.class, WeakReference.class);
            finish.setAccessible(true);
            Object host = field(AccountReauthCoordinator.class, "host").get(null);
            committing.setBoolean(retry, true);
            // Inject a verified session from an offline fixture at the production commit boundary.
            assertEquals(accountId, AuthSessionStore.completeAccountRecovery(
                AuthSessionStore.tokenCookies("restored-access", "restored-refresh"), authAttempt,
                repository.identityGeneration(), "Recovery fixture", "Recovery fixture", null,
                "fixture-password", 7, accountId, generation ->
                    currentActivity.runOnUiThread(() -> invoke(finish, retry, generation, host))));
            View content = activity.findViewById(android.R.id.content);
            await(instrumentation, () -> countVisibleText(content, context.getText(R.string.account_auto_signed_in)) == 1
                && !AccountReauthCoordinator.isVerificationShowing() && notice.getVisibility() == View.GONE);
            await(instrumentation, () -> countVisibleText(content, context.getText(R.string.account_auto_signed_in)) == 0);
            assertEquals(accountId, AuthSessionStore.identity(context));
        } finally {
            instrumentation.runOnMainSync(AccountReauthCoordinator::cancelForManualSignIn);
            release.countDown();
            if (activity != null) instrumentation.runOnMainSync(activity::finish);
            firstTime.setBoolean(null, previousFirstTime);
            Global.client = previous;
            repository.remove(accountId);
        }
    }

    private static Object prepareOfflineWidget(Instrumentation instrumentation) throws Exception {
        Field active = field(AccountReauthCoordinator.class, "active");
        Method prepare = AccountReauthCoordinator.class.getDeclaredMethod("ensureVerification");
        prepare.setAccessible(true);
        AtomicReference<Object> fixture = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try {
                Object attempt = active.get(null);
                assertNotNull(attempt);
                field(attempt.getClass(), "siteKey").set(attempt, "offline-fixture");
                fixture.set(attempt);
                invoke(prepare);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
        return fixture.get();
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void invoke(Method method, Object... args) {
        try {
            method.invoke(null, args);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static void click(View notice, int label) {
        View button = findButton(notice, notice.getResources().getText(label));
        assertNotNull(button);
        assertTrue(button.performClick());
    }

    private static View findButton(View view, CharSequence label) {
        if (view instanceof Button && label.equals(((Button) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int child = 0; child < group.getChildCount(); child++) {
                View button = findButton(group.getChildAt(child), label);
                if (button != null) return button;
            }
        }
        return null;
    }

    private static int countVisibleText(View view, CharSequence label) {
        if (!view.isShown()) return 0;
        if (view instanceof TextView && label.equals(((TextView) view).getText())) return 1;
        if (!(view instanceof ViewGroup)) return 0;
        ViewGroup group = (ViewGroup) view;
        int count = 0;
        for (int child = 0; child < group.getChildCount(); child++) count += countVisibleText(group.getChildAt(child), label);
        return count;
    }

    private static void await(Instrumentation instrumentation, BooleanSupplier condition) {
        AtomicBoolean met = new AtomicBoolean();
        long deadline = SystemClock.elapsedRealtime() + 8000;
        do {
            instrumentation.runOnMainSync(() -> met.set(condition.getAsBoolean()));
            if (met.get()) return;
            SystemClock.sleep(40);
        } while (SystemClock.elapsedRealtime() < deadline);
        assertTrue("Account recovery UI did not reach the expected state", met.get());
    }
}
