// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.app.Application;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckedTextView;

import androidx.appcompat.widget.AppCompatEditText;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w320dp-h640dp")
public class CommentComposerLayoutTest {
    @Test
    public void galleryComposerCentersSingleLineAndExpandsForMultipleLines() {
        CommentActivity activity = Robolectric.buildActivity(CommentActivity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        float density = activity.getResources().getDisplayMetrics().density;
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            View root = LayoutInflater.from(activity).inflate(R.layout.app_bar_gallery, null, false);
            root.setLayoutDirection(direction);
            View card = root.findViewById(R.id.comment_input_card);
            AppCompatEditText input = root.findViewById(R.id.comment_input);
            MaterialButton send = root.findViewById(R.id.comment_send);
            View account = root.findViewById(R.id.comment_identity);
            View field = (View) input.getParent();
            int width = Math.round(296 * density);
            input.setText("A comment");
            card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            card.layout(0, 0, width, card.getMeasuredHeight());
            int textTop = input.getBaseline() - input.getLayout().getLineBaseline(0);
            int textBottom = input.getHeight() - textTop - input.getLayout().getHeight();
            assertTrue(Math.abs(textTop - textBottom) <= 1);
            int singleLineHeight = card.getHeight();
            input.setText("First line\nSecond line\nThird line");
            card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            card.layout(0, 0, width, card.getMeasuredHeight());
            assertTrue(card.getHeight() > singleLineHeight);
            assertTrue(input.getLayout().getLineCount() == 3);
            assertTrue(input.getHeight() >= input.getLayout().getHeight()
                + input.getCompoundPaddingTop() + input.getCompoundPaddingBottom());
            assertTrue(account.getWidth() >= Math.round(48 * density));
            assertTrue(account.getHeight() >= Math.round(48 * density));
            assertTrue(direction == View.LAYOUT_DIRECTION_LTR
                ? account.getRight() <= field.getLeft() && field.getRight() <= send.getLeft()
                : send.getRight() <= field.getLeft() && field.getRight() <= account.getLeft());
            assertTrue(send.getBottom() <= ((View) send.getParent()).getHeight());
        }
    }

    @Test
    public void accountChevronOverlapsTheLowerTrailingEdgeWithoutTakingEditorWidth() {
        CommentActivity activity = Robolectric.buildActivity(CommentActivity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        float density = activity.getResources().getDisplayMetrics().density;
        int widthSpec = View.MeasureSpec.makeMeasureSpec(Math.round(296 * density), View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            View root = LayoutInflater.from(activity).inflate(R.layout.app_bar_gallery, null, false);
            root.setLayoutDirection(direction);
            View card = root.findViewById(R.id.comment_input_card);
            View account = root.findViewById(R.id.comment_identity);
            View avatar = account.findViewById(R.id.comment_account_avatar);
            View chevron = account.findViewById(R.id.comment_account_chevron);
            View input = root.findViewById(R.id.comment_input);
            card.measure(widthSpec, heightSpec);
            card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
            assertEquals(Math.round(48 * density), account.getWidth());
            assertTrue(chevron.getTop() < avatar.getBottom() && chevron.getBottom() > avatar.getBottom());
            assertTrue(direction == View.LAYOUT_DIRECTION_LTR
                ? chevron.getLeft() < avatar.getRight() && chevron.getRight() > avatar.getRight()
                : chevron.getRight() > avatar.getLeft() && chevron.getLeft() < avatar.getLeft());

            int inputWidth = input.getWidth();
            int avatarLeft = avatar.getLeft();
            chevron.setVisibility(View.GONE);
            card.measure(widthSpec, heightSpec);
            card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
            assertEquals(inputWidth, input.getWidth());
            assertEquals(avatarLeft, avatar.getLeft());
        }
    }

    @Test
    public void accountPickerCentersTheNameAndChoiceIndicatorAlongsideTheAvatar() {
        CommentActivity activity = Robolectric.buildActivity(CommentActivity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        float density = activity.getResources().getDisplayMetrics().density;
        int widthSpec = View.MeasureSpec.makeMeasureSpec(Math.round(272 * density), View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        View row = LayoutInflater.from(activity).inflate(R.layout.item_comment_account, null, false);
        View avatar = row.findViewById(R.id.comment_account_avatar);
        CheckedTextView label = row.findViewById(R.id.comment_account_label);
        label.setChecked(true);
        for (String name : new String[]{"Reader", "A saved account whose long name can wrap in the picker"}) {
            label.setText(name);
            row.measure(widthSpec, heightSpec);
            row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
            assertEquals(Gravity.CENTER_VERTICAL, label.getGravity() & Gravity.VERTICAL_GRAVITY_MASK);
            int avatarCenter = avatar.getTop() + avatar.getHeight() / 2;
            int labelCenter = label.getTop() + label.getHeight() / 2;
            int textCenter = label.getTop() + label.getTotalPaddingTop() + label.getLayout().getHeight() / 2;
            assertEquals("Avatar and choice indicator centers", avatarCenter, labelCenter, 1);
            assertEquals("Avatar and account name centers", avatarCenter, textCenter, 1);
        }
    }

    @Test
    public void standaloneComposerKeepsInputAndSendActionUsableAtLargeTextSizes() {
        CommentActivity activity = Robolectric.buildActivity(CommentActivity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        Configuration configuration = new Configuration(activity.getResources().getConfiguration());
        configuration.fontScale = 1.5f;
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        metrics.scaledDensity = metrics.density * configuration.fontScale;
        activity.getResources().updateConfiguration(configuration, metrics);

        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            View root = LayoutInflater.from(activity).inflate(R.layout.activity_comment, null, false);
            root.setLayoutDirection(direction);
            TextInputLayout input = root.findViewById(R.id.comment_input);
            input.setHelperText(activity.getString(R.string.comment_feature_unavailable));
            MaterialButton send = root.findViewById(R.id.sendButton);
            for (int[] size : new int[][]{{320, 640}, {640, 320}}) {
                int width = Math.round(size[0] * metrics.density);
                int height = Math.round(size[1] * metrics.density);
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, width, height);
                assertNotNull(send.getIcon());
                assertTrue(send.getWidth() >= Math.round(48 * metrics.density));
                assertTrue(send.getHeight() >= Math.round(48 * metrics.density));
                assertTrue(input.getWidth() > send.getWidth());
                assertTrue(direction == View.LAYOUT_DIRECTION_LTR
                    ? input.getRight() <= send.getLeft() : input.getLeft() >= send.getRight());
                assertTrue(send.getBottom() <= ((View) send.getParent()).getHeight());
            }
        }
    }
}
