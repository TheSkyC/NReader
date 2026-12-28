package com.theskyc.nreader.components.reader;

import android.app.Instrumentation;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.text.Layout;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class ReaderBoundaryLayoutDeviceTest {
    @Test
    public void bothPresentationsFitLargeRtlTextAndAdaptToReaderBackground() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context target = instrumentation.getTargetContext();
        Configuration config = new Configuration(target.getResources().getConfiguration());
        config.setLocale(Locale.forLanguageTag("ar-SA"));
        config.fontScale = 2f;
        Context themed = new ContextThemeWrapper(target.createConfigurationContext(config), R.style.AppTheme_Material3);
        float density = themed.getResources().getDisplayMetrics().density;

        instrumentation.runOnMainSync(() -> {
            for (int layoutId : new int[]{R.layout.reader_boundary, R.layout.reader_boundary_page}) {
                ReaderBoundaryView boundary = (ReaderBoundaryView) LayoutInflater.from(themed).inflate(layoutId, null);
                boundary.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                boundary.bind(ReaderBoundary.END, Color.WHITE, () -> {});
                boundary.measure(View.MeasureSpec.makeMeasureSpec(Math.round(200 * density), View.MeasureSpec.EXACTLY),
                    layoutId == R.layout.reader_boundary_page
                        ? View.MeasureSpec.makeMeasureSpec(Math.round(320 * density), View.MeasureSpec.EXACTLY)
                        : View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                boundary.layout(0, 0, boundary.getMeasuredWidth(), boundary.getMeasuredHeight());

                TextView label = boundary.findViewById(R.id.reader_boundary_label);
                Layout textLayout = label.getLayout();
                int lastLine = textLayout.getLineCount() - 1;
                assertEquals(label.getText().length(), textLayout.getLineEnd(lastLine));
                assertEquals(0, textLayout.getEllipsisCount(lastLine));
                assertTrue(label.getHeight() >= textLayout.getHeight() + label.getTotalPaddingTop()
                    + label.getTotalPaddingBottom());
                assertEquals(label.getText(), boundary.getContentDescription());

                for (int background : new int[]{Color.WHITE, Color.GRAY, Color.BLACK}) {
                    boundary.applyReaderBackground(background);
                    assertTrue(ColorUtils.calculateContrast(label.getCurrentTextColor(), background) >= 4.5);
                }
            }
        });
    }
}
