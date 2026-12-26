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
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w320dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CommentLayoutTest {
    @Test
    public void headerAndBodyAlignInBothLayoutDirections() {
        GalleryActivity activity = Robolectric.buildActivity(GalleryActivity.class).get();
        Configuration configuration = new Configuration(activity.getResources().getConfiguration());
        configuration.fontScale = 1.5f;
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        metrics.scaledDensity = metrics.density * configuration.fontScale;
        activity.getResources().updateConfiguration(configuration, metrics);
        String longName = "A long username that needs more space than one line can provide";
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            View row = LayoutInflater.from(activity).inflate(R.layout.comment_layout, null, false);
            row.setLayoutDirection(direction);
            View metadata = row.findViewById(R.id.comment_metadata);
            TextView header = row.findViewById(R.id.comment_header);
            TextView date = row.findViewById(R.id.comment_date);
            TextView body = row.findViewById(R.id.body);
            View actions = row.findViewById(R.id.comment_actions);
            View avatar = row.findViewById(R.id.propic);
            View metadataRow = (View) date.getParent();
            body.setText("A long comment that should remain readable and not overlap its actions.");
            int width = Math.round(320 * metrics.density);
            date.setText("12/26/26");
            for (String name : new String[]{"A", longName, "Reader"}) {
                header.setText(name);
                row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                row.layout(0, 0, width, row.getMeasuredHeight());
                assertTrue(header.getWidth() > 0 && date.getWidth() > 0 && body.getWidth() > 0);
                assertTrue(direction == View.LAYOUT_DIRECTION_LTR
                    ? metadata.getRight() == actions.getLeft() : metadata.getLeft() == actions.getRight());
                assertEquals(direction == View.LAYOUT_DIRECTION_LTR ? metadataRow.getWidth() : 0,
                    direction == View.LAYOUT_DIRECTION_LTR ? date.getRight() : date.getLeft());
                int avatarCenter = avatar.getTop() + avatar.getHeight() / 2;
                int metadataCenter = metadata.getTop() + metadata.getHeight() / 2;
                assertEquals("Avatar and metadata centers", metadataCenter, avatarCenter, 1);
                if (name.equals(longName)) {
                    assertTrue(date.getTop() >= header.getBottom());
                } else {
                    assertEquals(1, header.getLineCount());
                    assertEquals(header.getTop() + header.getBaseline(), date.getTop() + date.getBaseline());
                    assertTrue(direction == View.LAYOUT_DIRECTION_LTR
                        ? header.getRight() < date.getLeft() : header.getLeft() > date.getRight());
                }
                assertTrue(body.getTop() >= Math.max(avatar.getBottom(), metadata.getBottom()));
                assertEquals(row.getWidth() - row.getPaddingRight(), body.getRight());
                assertEquals(row.getPaddingLeft(), body.getLeft());
                assertTrue(body.getBottom() <= row.getBottom());
            }
        }
    }
}
