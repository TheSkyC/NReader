package com.theskyc.nreader;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.tabs.TabLayout;
import com.theskyc.nreader.adapters.CommentAdapter;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.network.NetworkUtil;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class CommentUiDeviceTest {
    private static final String FIXTURE_ACCOUNT = "comment-ui-fixture-account";
    private static final String SECOND_ACCOUNT = "comment-ui-second-fixture-account";

    @Test public void commentActionsRefreshPagingAndAccountSwitchingWorkTogether() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        new DatabaseHelper(context).getWritableDatabase();
        Global.initFromShared(context);
        AccountRuntime.initialize(context);
        await(instrumentation, () -> AccountRuntime.repository() != null && AccountRuntime.repository().isOpen());
        AccountRepository repository = AccountRuntime.repository();
        SharedPreferences identities = context.getSharedPreferences("CommentIdentity", Context.MODE_PRIVATE);
        String previousAccount = identities.getString("account", null);
        boolean hadDefaultChecked = identities.contains("default_checked");
        boolean previousDefaultChecked = identities.getBoolean("default_checked", false);
        long expiry = System.currentTimeMillis() + 600000;
        assertTrue(repository.putAccount(new AccountVault.Account(FIXTURE_ACCOUNT, AccountVault.Type.PASSWORD,
            "Reader", null, null, "fixture-access", "fixture-refresh", expiry, expiry, false, 7),
            repository.identityGeneration(), false));
        assertTrue(repository.putAccount(new AccountVault.Account(SECOND_ACCOUNT, AccountVault.Type.PASSWORD,
            "Other reader", null, null, "fixture-access", "fixture-refresh", expiry, expiry, false, 8),
            repository.identityGeneration(), false));
        identities.edit().putString("account", FIXTURE_ACCOUNT).apply();
        String firstPage = page(1, 14, false);
        String refreshedPage = page(1, 14, true);
        String secondPage = page(15, 20, false);
        AtomicInteger firstRequests = new AtomicInteger();
        AtomicInteger secondRequests = new AtomicInteger();
        OkHttpClient previousClient = Global.client;
        NetworkUtil.ConnectionType previousNetwork = NetworkUtil.getType();
        NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            int code = 404;
            String response = "{}";
            if (chain.request().url().encodedPath().endsWith("/comments")) {
                if ("1".equals(chain.request().url().queryParameter("page"))) {
                    code = 200;
                    response = firstRequests.incrementAndGet() == 1 ? firstPage : refreshedPage;
                } else if (secondRequests.incrementAndGet() > 1) {
                    code = 200;
                    response = secondPage;
                } else code = 503;
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("Comment UI fixture").body(ResponseBody.create(response, null)).build();
        }).build();
        Gallery gallery = new Gallery(context, "{\"id\":987654320,\"num_pages\":1,"
            + "\"title\":{\"pretty\":\"Comment layout fixture\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryActivity activity = (GalleryActivity) instrumentation.startActivitySync(
            new Intent(context, GalleryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(context.getPackageName() + ".GALLERY", gallery));
        try {
            RecyclerView list = activity.findViewById(R.id.comments_list);
            SwipeRefreshLayout refresher = activity.findViewById(R.id.comments_refresher);
            LinearLayoutManager layout = (LinearLayoutManager) list.getLayoutManager();
            instrumentation.runOnMainSync(() ->
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(2).select());
            await(instrumentation, () -> layout.findViewByPosition(0) != null && layout.findViewByPosition(1) != null);
            instrumentation.runOnMainSync(() -> {
                View first = layout.findViewByPosition(0);
                assertTrue(first.findViewById(R.id.propic).getClipToOutline());
                assertTrue(first.findViewById(R.id.comment_actions).getWidth() >=
                    Math.round(48 * context.getResources().getDisplayMetrics().density));
                TextView header = first.findViewById(R.id.comment_header);
                assertTrue(header.getText().toString().contains(context.getText(R.string.comment_author_self)));
                TextView date = first.findViewById(R.id.comment_date);
                assertTrue(date.length() > 0);
                assertEquals(header.getTop() + header.getBaseline(), date.getTop() + date.getBaseline());
                assertEquals(0, date.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                    ? date.getLeft() : ((View) date.getParent()).getWidth() - date.getRight());
                View longNameRow = layout.findViewByPosition(1);
                View longName = longNameRow.findViewById(R.id.comment_header);
                View stackedDate = longNameRow.findViewById(R.id.comment_date);
                assertTrue(stackedDate.getTop() >= longName.getBottom());
                first.findViewById(R.id.comment_actions).performClick();
            });
            awaitCommentActions(instrumentation, context);
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                EditText input = activity.findViewById(R.id.comment_input);
                assertEquals(View.VISIBLE, input.getVisibility());
                input.setText("short");
                activity.findViewById(R.id.comment_send).performClick();
                assertTrue(containsText(activity.findViewById(android.R.id.content),
                    context.getText(R.string.comment_length_error)));
                input.setText("");
                FeedbackCenter.cancel(activity, "comment-composer");
                layout.scrollToPositionWithOffset(4, -12);
            });
            await(instrumentation, () -> layout.findFirstVisibleItemPosition() == 4
                && layout.findViewByPosition(4).findViewById(R.id.comment_expand).getVisibility() == View.VISIBLE);
            instrumentation.runOnMainSync(() -> {
                layout.findViewByPosition(4).findViewById(R.id.comment_expand).performClick();
                activity.refreshComments();
            });
            await(instrumentation, () -> firstRequests.get() == 2 && !refresher.isRefreshing()
                && layout.findFirstVisibleItemPosition() == 5
                && ((CommentAdapter) list.getAdapter()).commentIdAt(5) == 5
                && ((CommentAdapter) list.getAdapter()).getExpandedComments().contains(5)
                && layout.getDecoratedTop(layout.findViewByPosition(5)) == list.getPaddingTop() - 12);
            if ("true".equals(InstrumentationRegistry.getArguments().getString("captureCommentUi"))) {
                SystemClock.sleep(350);
                Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
                assertNotNull(screenshot);
                try (FileOutputStream output = new FileOutputStream(new File(context.getCacheDir(), "comment-ui.png"))) {
                    assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output));
                } finally {
                    screenshot.recycle();
                }
            }
            instrumentation.runOnMainSync(() -> list.scrollToPosition(15));
            await(instrumentation, () -> list.findViewById(R.id.comments_more) != null);
            instrumentation.runOnMainSync(() -> list.findViewById(R.id.comments_more).performClick());
            await(instrumentation, () -> {
                TextView footer = list.findViewById(R.id.comments_more);
                return footer != null && context.getText(R.string.retry).equals(footer.getText());
            });
            instrumentation.runOnMainSync(() -> {
                assertEquals(16, list.getAdapter().getItemCount());
                list.findViewById(R.id.comments_more).performClick();
            });
            await(instrumentation, () -> list.getAdapter().getItemCount() == 21);
            assertEquals(2, secondRequests.get());
            checkAccountSwitching(instrumentation, activity, layout);
        } finally {
            instrumentation.runOnMainSync(activity::finish);
            instrumentation.waitForIdleSync();
            Global.client = previousClient;
            NetworkUtil.setType(previousNetwork);
            repository.remove(FIXTURE_ACCOUNT);
            repository.remove(SECOND_ACCOUNT);
            SharedPreferences.Editor restore = identities.edit().putString("account", previousAccount);
            if (hadDefaultChecked) restore.putBoolean("default_checked", previousDefaultChecked);
            else restore.remove("default_checked");
            restore.apply();
        }
    }

    private static void checkAccountSwitching(Instrumentation instrumentation, GalleryActivity activity,
                                               LinearLayoutManager layout) {
        EditText input = activity.findViewById(R.id.comment_input);
        View identity = activity.findViewById(R.id.comment_identity);
        String ownBadge = activity.getString(R.string.comment_author_self);
        instrumentation.runOnMainSync(() -> {
            layout.scrollToPositionWithOffset(0, 0);
            input.setText("Draft belonging to Reader");
            assertFalse(keyboardVisible(input));
            identity.performClick();
        });
        clickAccount(instrumentation, "Other reader");
        await(instrumentation, () -> input.hasWindowFocus() && input.getText().length() == 0
            && layout.findViewByPosition(0) != null
            && !((TextView) layout.findViewByPosition(0).findViewById(R.id.comment_header))
                .getText().toString().contains(ownBadge));
        instrumentation.runOnMainSync(() -> {
            assertFalse(keyboardVisible(input));
            input.setText("Draft belonging to Other reader");
            input.requestFocus();
            ViewCompat.getWindowInsetsController(input).show(WindowInsetsCompat.Type.ime());
        });
        await(instrumentation, () -> keyboardVisible(input));
        instrumentation.runOnMainSync(identity::performClick);
        clickAccount(instrumentation, "Reader");
        await(instrumentation, () -> "Draft belonging to Reader".contentEquals(input.getText())
            && input.hasFocus() && keyboardVisible(input) && layout.findViewByPosition(0) != null
            && ((TextView) layout.findViewByPosition(0).findViewById(R.id.comment_header))
                .getText().toString().contains(ownBadge));
        instrumentation.runOnMainSync(() ->
            ViewCompat.getWindowInsetsController(input).hide(WindowInsetsCompat.Type.ime()));
    }

    private static boolean keyboardVisible(View view) {
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
        return insets != null && insets.isVisible(WindowInsetsCompat.Type.ime());
    }

    private static void clickAccount(Instrumentation instrumentation, String name) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        do {
            AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                for (AccessibilityNodeInfo label : root.findAccessibilityNodeInfosByText(name)) {
                    if (!name.contentEquals(label.getText())) continue;
                    AccessibilityNodeInfo choice = label.isClickable() ? label : label.getParent();
                    if (choice != null && choice.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
                }
            }
            SystemClock.sleep(30);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Comment account should be selectable: " + name);
    }

    private static boolean containsText(View view, CharSequence text) {
        if (view instanceof TextView && android.text.TextUtils.equals(((TextView) view).getText(), text)) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                if (containsText(group.getChildAt(index), text)) return true;
            }
        }
        return false;
    }

    private static void awaitCommentActions(Instrumentation instrumentation, Context context) {
        String copy = context.getString(R.string.context_copy_comment);
        String delete = context.getString(R.string.context_delete_comment);
        long deadline = SystemClock.uptimeMillis() + 5000;
        do {
            AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
            if (root != null && !root.findAccessibilityNodeInfosByText(copy).isEmpty()
                && !root.findAccessibilityNodeInfosByText(delete).isEmpty()) return;
            SystemClock.sleep(30);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Comment menu should offer copy and deletion for the selected author");
    }

    private static String page(int first, int last, boolean newFirst) throws Exception {
        JSONArray comments = new JSONArray();
        if (newFirst) comments.put(comment(21));
        for (int id = first; id <= last; id++) comments.put(comment(id));
        return new JSONObject().put("num_pages", 2).put("result", comments).toString();
    }

    private static JSONObject comment(int id) throws Exception {
        String username = id == 2
            ? "A long account name that takes more room than one row can provide"
            : "Reader";
        return new JSONObject().put("id", id).put("post_date", 1700000000)
            .put("body", id == 5 ? "A longer comment to test expansion.\n".repeat(12) : "Comment " + id)
            .put("poster", new JSONObject().put("id", id == 2 ? 8 : 7).put("username", username));
    }

    private static void await(Instrumentation instrumentation, BooleanSupplier condition) {
        long deadline = SystemClock.uptimeMillis() + 8000;
        AtomicBoolean ready = new AtomicBoolean();
        do {
            instrumentation.runOnMainSync(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) return;
            SystemClock.sleep(30);
        } while (SystemClock.uptimeMillis() < deadline);
        assertTrue("Expected comment view state", ready.get());
    }
}
