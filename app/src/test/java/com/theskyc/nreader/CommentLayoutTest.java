package com.theskyc.nreader;

import android.app.Application;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w320dp-h640dp")
public class CommentLayoutTest {
    @Test
    public void headerAndBodyAlignInBothLayoutDirections() {
        GalleryActivity activity = Robolectric.buildActivity(GalleryActivity.class).get();
        Configuration configuration = new Configuration(activity.getResources().getConfiguration());
        configuration.fontScale = 1.5f;
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        metrics.scaledDensity = metrics.density * configuration.fontScale;
        activity.getResources().updateConfiguration(configuration, metrics);
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            for (String name : new String[]{"A", "A very long username that wraps across several lines"}) {
                View row = LayoutInflater.from(activity).inflate(R.layout.comment_layout, null, false);
                row.setLayoutDirection(direction);
                TextView header = row.findViewById(R.id.comment_header);
                TextView body = row.findViewById(R.id.body);
                View actions = row.findViewById(R.id.comment_actions);
                View avatar = row.findViewById(R.id.propic);
                header.setText(name + "  November 25, 2026");
                body.setText("A long comment that should remain readable and not overlap its actions.");
                int width = Math.round(320 * activity.getResources().getDisplayMetrics().density);
                row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                row.layout(0, 0, width, row.getMeasuredHeight());
                assertTrue(header.getWidth() > 0 && body.getWidth() > 0);
                assertTrue(direction == View.LAYOUT_DIRECTION_LTR
                    ? header.getRight() <= actions.getLeft() : header.getLeft() >= actions.getRight());
                int avatarCenter = avatar.getTop() + avatar.getHeight() / 2;
                int headerCenter = header.getTop() + header.getHeight() / 2;
                assertEquals("Avatar and header centers", headerCenter, avatarCenter, 1);
                if (name.equals("A")) {
                    assertEquals(1, header.getLineCount());
                    int textCenter = header.getTop() + header.getTotalPaddingTop()
                        + header.getLayout().getHeight() / 2;
                    assertEquals("Avatar and text centers", textCenter, avatarCenter, 1);
                }
                assertTrue(body.getTop() >= Math.max(avatar.getBottom(), header.getBottom()));
                assertEquals(row.getWidth() - row.getPaddingRight(), body.getRight());
                assertEquals(row.getPaddingLeft(), body.getLeft());
                assertTrue(body.getBottom() <= row.getBottom());
            }
        }
    }
}
