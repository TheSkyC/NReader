package com.theskyc.nreader.components.widgets;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.content.res.Configuration;
import android.view.View;
import com.theskyc.nreader.TagFilterActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagDatabaseFixture;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagV2;
import com.theskyc.nreader.settings.AccountRuntimeTestScope;
import androidx.recyclerview.widget.RecyclerView;
import org.junit.Rule;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class TagTypePageTest {
    @Rule public final AccountRuntimeTestScope accountRuntimeScope = new AccountRuntimeTestScope();
    public static class ControlledPage extends TagTypePage {
        final java.util.List<com.theskyc.nreader.loginapi.LoadTags.Completion> completions = new java.util.ArrayList<>();
        @Override void startOnlineTagsLoad(com.theskyc.nreader.loginapi.LoadTags.Completion completion) {
            completions.add(completion);
        }
    }


    @Test public void oldRefreshCannotOverwriteNewIdentityStatus() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        Login.initLogin(app);
        AuthStore.saveApiKey(app, "first-fixture", true);
        Login.updateUser(null);
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            Queries.setDb(db);
            TagDatabaseFixture.createTables(db);
            try (org.robolectric.android.controller.ActivityController<TagFilterActivity> controller =
                     Robolectric.buildActivity(TagFilterActivity.class).setup()) {
                ControlledPage page = new ControlledPage();
                android.os.Bundle args = new android.os.Bundle();
                args.putInt("TAGTYPE", com.theskyc.nreader.api.enums.TagType.CATEGORY.getId());
                page.setArguments(args);
                controller.get().getSupportFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
                assertTrue(page.completions.size() == 1);
                AuthStore.saveApiKey(app, "second-fixture", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 2);
                String identity = AuthStore.activeIdentity(app);
                assertTrue(Login.replaceOnlineTags(app, identity, Login.beginOnlineTagsLoad(app, identity),
                    java.util.Collections.emptyList()));
                page.completions.get(1).onComplete(true, null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                android.widget.TextView status = page.requireView().findViewById(R.id.online_tag_status);
                assertTrue(status.getText().equals(app.getString(R.string.online_blacklist_loaded)));
                page.completions.get(0).onComplete(false, null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(status.getText().equals(app.getString(R.string.online_blacklist_loaded)));
            }
        } finally {
            Queries.setDb(null);
            AuthStore.clear(app);
            Login.updateUser(null);
        }
    }
    @Test public void restoreReloadsOnceAfterPendingMutationFinishes() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        Login.initLogin(app);
        AuthStore.saveApiKey(app, "restore-fixture", true);
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            Queries.setDb(db);
            TagDatabaseFixture.createTables(db);
            String identity = AuthStore.activeIdentity(app);
            assertTrue(Login.replaceOnlineTags(app, identity, Login.beginOnlineTagsLoad(app, identity), java.util.Collections.emptyList()));
            try (org.robolectric.android.controller.ActivityController<TagFilterActivity> controller =
                     Robolectric.buildActivity(TagFilterActivity.class).setup()) {
                ControlledPage page = new ControlledPage();
                android.os.Bundle args = new android.os.Bundle();
                args.putInt("TAGTYPE", com.theskyc.nreader.api.enums.TagType.CATEGORY.getId());
                page.setArguments(args);
                controller.get().getSupportFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
                long operation = Login.beginOnlineTagMutation(app, identity);
                assertTrue(operation > 0);
                Login.beginOnlineTagsRestore();
                Login.beginOnlineTagsRestore();
                Login.endOnlineTagsRestore();
                Login.endOnlineTagsRestore();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 1);
                com.theskyc.nreader.api.components.Tag tag = new com.theskyc.nreader.api.components.Tag(
                    "fixture", 1, 4251, com.theskyc.nreader.api.enums.TagType.TAG, com.theskyc.nreader.api.enums.TagStatus.DEFAULT);
                Login.finishOnlineTagMutation(app, identity, operation, tag, true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 2);
                page.completions.get(1).onComplete(false, null);
                page.completions.get(0).onComplete(false, null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 2);
            }
        } finally {
            Queries.setDb(null);
            AuthStore.clear(app);
            Login.updateUser(null);
        }
    }

    @Test public void pageOpenedDuringRestoreLoadsAfterRestoreFinishes() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        Login.initLogin(app);
        AuthStore.saveApiKey(app, "restore-open-fixture", true);
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            Queries.setDb(db);
            TagDatabaseFixture.createTables(db);
            try (org.robolectric.android.controller.ActivityController<TagFilterActivity> controller =
                     Robolectric.buildActivity(TagFilterActivity.class).setup()) {
                Login.beginOnlineTagsRestore();
                try {
                    ControlledPage page = new ControlledPage();
                    android.os.Bundle args = new android.os.Bundle();
                    args.putInt("TAGTYPE", com.theskyc.nreader.api.enums.TagType.CATEGORY.getId());
                    page.setArguments(args);
                    controller.get().getSupportFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
                    assertTrue(page.completions.isEmpty());
                    Login.endOnlineTagsRestore();
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    assertTrue(page.completions.size() == 1);
                    page.completions.get(0).onComplete(false, null);
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    assertTrue(page.completions.size() == 1);
                } finally {
                    if (Login.isOnlineTagMutationPending()) Login.endOnlineTagsRestore();
                }
            }
        } finally {
            Queries.setDb(null);
            AuthStore.clear(app);
            Login.updateUser(null);
        }
    }

    @Test public void pageOpenedDuringMutationUsesCompletedData() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        Login.initLogin(app);
        AuthStore.saveApiKey(app, "mutation-open-fixture", true);
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            Queries.setDb(db);
            TagDatabaseFixture.createTables(db);
            String identity = AuthStore.activeIdentity(app);
            assertTrue(Login.replaceOnlineTags(app, identity, Login.beginOnlineTagsLoad(app, identity), java.util.Collections.emptyList()));
            long operation = Login.beginOnlineTagMutation(app, identity);
            assertTrue(operation > 0);
            try (org.robolectric.android.controller.ActivityController<TagFilterActivity> controller =
                     Robolectric.buildActivity(TagFilterActivity.class).setup()) {
                ControlledPage page = new ControlledPage();
                android.os.Bundle args = new android.os.Bundle();
                args.putInt("TAGTYPE", com.theskyc.nreader.api.enums.TagType.CATEGORY.getId());
                page.setArguments(args);
                controller.get().getSupportFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
                assertTrue(page.completions.isEmpty());
                com.theskyc.nreader.api.components.Tag tag = new com.theskyc.nreader.api.components.Tag(
                    "fixture", 1, 4251, com.theskyc.nreader.api.enums.TagType.TAG, com.theskyc.nreader.api.enums.TagStatus.DEFAULT);
                assertTrue(Login.finishOnlineTagMutation(app, identity, operation, tag, true));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.isEmpty());
                assertTrue(page.requireView().findViewById(R.id.online_tag_refresh).isEnabled());
                assertTrue(page.requireView().findViewById(R.id.online_tag_progress).getVisibility() == android.view.View.GONE);
                android.widget.TextView status = page.requireView().findViewById(R.id.online_tag_status);
                assertTrue(status.getText().equals(app.getString(R.string.online_blacklist_loaded)));
            }
        } finally {
            Queries.setDb(null);
            AuthStore.clear(app);
            Login.updateUser(null);
        }
    }

    @Test public void interruptedLoadRetriesWhenMutationInvalidatesData() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        Login.initLogin(app);
        AuthStore.saveApiKey(app, "interrupted-load-fixture", true);
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            Queries.setDb(db);
            TagDatabaseFixture.createTables(db);
            String identity = AuthStore.activeIdentity(app);
            assertTrue(Login.replaceOnlineTags(app, identity, Login.beginOnlineTagsLoad(app, identity), java.util.Collections.emptyList()));
            try (org.robolectric.android.controller.ActivityController<TagFilterActivity> controller =
                     Robolectric.buildActivity(TagFilterActivity.class).setup()) {
                ControlledPage page = new ControlledPage();
                android.os.Bundle args = new android.os.Bundle();
                args.putInt("TAGTYPE", com.theskyc.nreader.api.enums.TagType.CATEGORY.getId());
                page.setArguments(args);
                controller.get().getSupportFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
                long operation = Login.beginOnlineTagMutation(app, identity);
                assertTrue(operation > 0);
                page.completions.get(0).onComplete(false, null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 1);
                assertTrue(Login.invalidateOnlineTags(identity, operation));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 2);
                page.completions.get(1).onComplete(false, null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 2);
            }
        } finally {
            Queries.setDb(null);
            AuthStore.clear(app);
            Login.updateUser(null);
        }
    }

    @Test public void invalidationBeforeLoadCallbackStillRetries() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        Login.initLogin(app);
        AuthStore.saveApiKey(app, "late-callback-fixture", true);
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            Queries.setDb(db);
            TagDatabaseFixture.createTables(db);
            String identity = AuthStore.activeIdentity(app);
            assertTrue(Login.replaceOnlineTags(app, identity, Login.beginOnlineTagsLoad(app, identity), java.util.Collections.emptyList()));
            try (org.robolectric.android.controller.ActivityController<TagFilterActivity> controller =
                     Robolectric.buildActivity(TagFilterActivity.class).setup()) {
                ControlledPage page = new ControlledPage();
                android.os.Bundle args = new android.os.Bundle();
                args.putInt("TAGTYPE", com.theskyc.nreader.api.enums.TagType.CATEGORY.getId());
                page.setArguments(args);
                controller.get().getSupportFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
                long operation = Login.beginOnlineTagMutation(app, identity);
                assertTrue(Login.invalidateOnlineTags(identity, operation));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 1);
                page.completions.get(0).onComplete(false, null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 2);
                page.completions.get(1).onComplete(false, null);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(page.completions.size() == 2);
            }
        } finally {
            Queries.setDb(null);
            AuthStore.clear(app);
            Login.updateUser(null);
        }
    }

    @Test public void authChangeRecreatesAdapterAndDestroyedViewIgnoresChanges() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        Login.initLogin(app);
        okhttp3.OkHttpClient previous = Global.client;
        Global.client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain ->
            new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("fixture").body(okhttp3.ResponseBody.create("{\"count\":0,\"tags\":[]}", null)).build()).build();
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            Queries.setDb(db);
            TagDatabaseFixture.createTables(db);
            try (org.robolectric.android.controller.ActivityController<TagFilterActivity> controller =
                     Robolectric.buildActivity(TagFilterActivity.class).setup()) {
                TagFilterActivity activity = controller.get();
                TagTypePage page = TagTypePage.newInstance(6);
                activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
                RecyclerView recycler = page.getRecyclerView();
                RecyclerView.Adapter<?> first = recycler.getAdapter();
                AuthStore.saveApiKey(app, "fixture-key", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                RecyclerView.Adapter<?> second = recycler.getAdapter();
                assertNotSame(first, second);
                AuthStore.saveApiKey(app, "fixture-key", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertSame(second, recycler.getAdapter());
                activity.getSupportFragmentManager().beginTransaction().remove(page).commitNow();
                AuthStore.clear(app);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
            }
        } finally {
            Global.client = previous;
            Queries.setDb(null);
            AuthStore.clear(app);
            Login.updateUser(null);
        }
    }

    @Test public void refreshStatusReflectsNewerAvailableData() {
        assertFalse(TagTypePage.refreshHasCurrentData(false, -1, -1));
        assertFalse(TagTypePage.refreshHasCurrentData(false, 4, 4));
        assertTrue(TagTypePage.refreshHasCurrentData(false, 4, 5));
        assertTrue(TagTypePage.refreshHasCurrentData(true, 4, 5));
        assertFalse(TagTypePage.refreshHasCurrentData(true, 4, -1));
    }

    @Test
    @Config(sdk = 28, application = Application.class, qualifiers = "w800dp-h400dp-land")
    public void compactLandscapeUsesSingleColumnAndRestoresTheGridWhenHeightReturns() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        Login.initLogin(app);
        TagV2.resetFilterPreferences(app);
        try (SQLiteDatabase db = SQLiteDatabase.create(null);
             org.robolectric.android.controller.ActivityController<TagFilterActivity> controller =
                 Robolectric.buildActivity(TagFilterActivity.class).setup()) {
            Queries.setDb(db);
            TagDatabaseFixture.createTables(db);
            TagTypePage page = TagTypePage.newInstance(1);
            controller.get().getSupportFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
            View root = page.requireView();
            Configuration configuration = new Configuration(root.getResources().getConfiguration());
            configuration.orientation = Configuration.ORIENTATION_LANDSCAPE;
            page.onConfigurationChanged(configuration);
            int width = Math.round(800 * root.getResources().getDisplayMetrics().density);
            int compactHeight = Math.round(80 * root.getResources().getDisplayMetrics().density);
            int normalHeight = Math.round(180 * root.getResources().getDisplayMetrics().density);

            layout(root, width, compactHeight);
            page.updateResponsiveGrid(root);
            int compactColumns = ((androidx.recyclerview.widget.GridLayoutManager) page.getRecyclerView().getLayoutManager())
                .getSpanCount();
            assertTrue("height=" + root.getHeight() + ", threshold="
                + root.getResources().getDimensionPixelSize(R.dimen.tag_search_compact_height)
                + ", columns=" + compactColumns, compactColumns == 1);
            assertTrue(((com.theskyc.nreader.adapters.TagsAdapter) page.getRecyclerView().getAdapter())
                .getItemViewType(0) == 1);

            layout(root, width, normalHeight);
            page.updateResponsiveGrid(root);
            assertTrue(((androidx.recyclerview.widget.GridLayoutManager) page.getRecyclerView().getLayoutManager())
                .getSpanCount() == 4);
            assertTrue(((com.theskyc.nreader.adapters.TagsAdapter) page.getRecyclerView().getAdapter())
                .getItemViewType(0) == 0);
        } finally {
            Queries.setDb(null);
        }
    }

    private static void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }
}
