package com.theskyc.nreader.components.views;

import android.app.Application;
import android.content.res.Configuration;
import android.graphics.RectF;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.appcompat.widget.PopupMenu;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.IndeterminateDrawable;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.views.GalleryDetailHeadingTest.Host;
import com.theskyc.nreader.components.views.GalleryReadingActions.Action;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "en-rUS-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GalleryReadingActionsTest {
    @Test public void shrinksLabelBeforeMovingRestartToMenu() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Fixture fixture = new Fixture(controller.get(), Locale.ENGLISH, 1f, Configuration.UI_MODE_NIGHT_NO);
            String label = fixture.context.getString(R.string.gallery_continue_page, 400);
            String compact = fixture.context.getString(R.string.continue_reading);
            String restart = fixture.context.getString(R.string.gallery_read_from_start);
            AtomicInteger reads = new AtomicInteger();
            List<Action> selected = new ArrayList<>();
            fixture.row.bind(label, compact, reads::incrementAndGet, false,
                Collections.singletonList(Action.START_FROM_BEGINNING), selected::add);

            fixture.layout(560);
            assertEquals(label, fixture.primary.getText().toString());
            assertEquals(restart, fixture.secondary.getText().toString());
            assertEquals(0, fixture.primary.getLayout().getEllipsisCount(0));
            assertEquals(0, fixture.secondary.getLayout().getEllipsisCount(0));
            int height = fixture.row.getHeight();

            int directMinimum = labelWidth(fixture.primary, compact) + fixture.secondary.getWidth()
                + fixture.row.findViewById(R.id.gallery_read_divider).getWidth();
            int headerPadding = fixture.content.getWidth() - fixture.row.getWidth();
            fixture.layout(headerPadding + directMinimum + 1);
            assertEquals(compact, fixture.primary.getText().toString());
            assertEquals(label, fixture.primary.createAccessibilityNodeInfo().getContentDescription());
            assertEquals(restart, fixture.secondary.getText().toString());
            assertEquals(height, fixture.row.getHeight());
            assertTrue(fixture.primary.performClick());
            assertTrue(fixture.secondary.performClick());
            assertEquals(1, reads.get());
            assertEquals(Collections.singletonList(Action.START_FROM_BEGINNING), selected);

            fixture.layout(headerPadding + directMinimum - 1);
            assertNotNull(fixture.secondary.getIcon());
            assertEquals(label, fixture.primary.getText().toString());
            assertEquals(48, fixture.secondary.getWidth());
            assertEquals(height, fixture.row.getHeight());
            fixture.layout(560);
            assertEquals(restart, fixture.secondary.getText().toString());
            assertNull(fixture.secondary.getIcon());
            assertNull(fixture.secondary.getContentDescription());
        }
    }

    @Test public void actionsKeepStatisticsInPlaceInLargeTextAndRtl() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Fixture fixture = new Fixture(controller.get(), new Locale("ar", "SA"), 2f,
                Configuration.UI_MODE_NIGHT_YES);
            fixture.content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            List<Action> selected = new ArrayList<>();
            Runnable read = () -> {};
            fixture.row.bind(fixture.context.getText(R.string.gallery_loading_details), null, null, true,
                Collections.emptyList(), selected::add);
            fixture.layout(320);
            int height = fixture.row.getHeight();
            int rowTop = fixture.row.getTop();
            int statsTop = fixture.statistics.getTop();
            assertTrue(height >= 48);
            assertFalse(fixture.primary.isEnabled());
            assertTrue(fixture.primary.getIcon() instanceof IndeterminateDrawable);

            String label = fixture.context.getString(R.string.gallery_continue_page, 4);
            String compact = fixture.context.getString(R.string.continue_reading);
            fixture.row.bind(label, compact, read, false,
                List.of(Action.RETRY_REFRESH, Action.START_FROM_BEGINNING), selected::add);
            fixture.layout(320);
            assertTrue(fixture.primary.isEnabled());
            assertEquals(fixture.row.getWidth(), fixture.primary.getRight());
            assertEquals(0, fixture.secondary.getLeft());
            assertEquals(fixture.context.getText(R.string.gallery_more_reading_actions),
                fixture.secondary.getContentDescription());
            assertEquals(0f, fixture.primary.getShapeAppearanceModel().getTopLeftCornerSize()
                .getCornerSize(new RectF(0, 0, fixture.primary.getWidth(), height)), 0f);
            assertTrue(fixture.secondary.performClick());
            PopupMenu popup = ReflectionHelpers.getField(fixture.row, "menu");
            MenuBuilder menu = (MenuBuilder) popup.getMenu();
            assertEquals(fixture.context.getText(R.string.gallery_retry_refresh), menu.getItem(0).getTitle());
            assertEquals(fixture.context.getText(R.string.gallery_read_from_start), menu.getItem(1).getTitle());
            assertTrue(menu.performItemAction(menu.getItem(0), 0));
            assertEquals(Collections.singletonList(Action.RETRY_REFRESH), selected);
            fixture.assertPosition(height, rowTop, statsTop);

            fixture.row.bind(label, compact, read, true, Collections.singletonList(Action.START_FROM_BEGINNING),
                selected::add);
            fixture.layout(320);
            assertTrue(fixture.primary.isEnabled());
            assertTrue(fixture.primary.getIcon() instanceof IndeterminateDrawable);
            fixture.assertPosition(height, rowTop, statsTop);

            CharSequence retry = fixture.context.getText(R.string.retry);
            fixture.row.bind(retry, null, read, false, Collections.emptyList(), selected::add);
            fixture.layout(320);
            assertEquals(View.GONE, fixture.secondary.getVisibility());
            fixture.assertPosition(height, rowTop, statsTop);
            fixture.row.bind(retry, null, read, false, Collections.singletonList(Action.OPEN_LOCAL_COPY), selected::add);
            fixture.layout(320);
            assertEquals(View.VISIBLE, fixture.secondary.getVisibility());
            fixture.assertPosition(height, rowTop, statsTop);
        }
    }

    private static int labelWidth(MaterialButton button, String text) {
        return (int) Math.ceil(Layout.getDesiredWidth(text, button.getPaint()))
            + button.getPaddingStart() + button.getPaddingEnd();
    }

    private static final class Fixture {
        final ContextThemeWrapper context;
        final LinearLayout content;
        final View statistics;
        final GalleryReadingActions row;
        final MaterialButton primary;
        final MaterialButton secondary;

        Fixture(Host host, Locale locale, float fontScale, int nightMode) {
            Configuration config = new Configuration(host.getResources().getConfiguration());
            config.setLocale(locale);
            config.fontScale = fontScale;
            config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | nightMode;
            context = new ContextThemeWrapper(host, R.style.AppTheme_Material3);
            context.applyOverrideConfiguration(config);
            LayoutInflater inflater = LayoutInflater.from(host).cloneInContext(context);
            content = new LinearLayout(context);
            content.setOrientation(LinearLayout.VERTICAL);
            View header = inflater.inflate(R.layout.gallery_detail_header, content, false);
            content.addView(header);
            statistics = inflater.inflate(R.layout.info_layout, content, false);
            content.addView(statistics);
            row = header.findViewById(R.id.gallery_reading_actions);
            primary = row.findViewById(R.id.gallery_read);
            secondary = row.findViewById(R.id.gallery_read_secondary);
            host.setContentView(content);
        }

        void layout(int width) {
            content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            content.layout(0, 0, width, content.getMeasuredHeight());
        }

        void assertPosition(int height, int rowTop, int statsTop) {
            assertEquals(height, row.getHeight());
            assertEquals(rowTop, row.getTop());
            assertEquals(statsTop, statistics.getTop());
        }
    }
}
