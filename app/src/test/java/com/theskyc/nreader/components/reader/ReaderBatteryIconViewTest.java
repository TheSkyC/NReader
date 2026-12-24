package com.theskyc.nreader.components.reader;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 32, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReaderBatteryIconViewTest {
    private static final int ICON_SIZE = 160;
    private static final int CENTER_Y = 80;

    @Test
    public void fillFollowsIndividualPercentagePointsAndIncludesBothEndpoints() {
        ReaderBatteryIconView icon = new ReaderBatteryIconView(RuntimeEnvironment.getApplication());

        Bitmap empty = render(icon, 0, false);
        assertEquals(Color.WHITE, empty.getPixel(5, CENTER_Y));
        assertEquals(Color.TRANSPARENT, empty.getPixel(20, CENTER_Y));

        Bitmap thirtySeven = render(icon, 37, false);
        assertEquals(Color.WHITE, thirtySeven.getPixel(56, CENTER_Y));
        assertEquals(Color.TRANSPARENT, thirtySeven.getPixel(57, CENTER_Y));

        Bitmap thirtyEight = render(icon, 38, false);
        assertEquals(Color.WHITE, thirtyEight.getPixel(57, CENTER_Y));
        assertEquals(Color.TRANSPARENT, thirtyEight.getPixel(58, CENTER_Y));

        Bitmap full = render(icon, 100, false);
        assertEquals(Color.WHITE, full.getPixel(119, CENTER_Y));
        assertEquals(Color.TRANSPARENT, full.getPixel(120, CENTER_Y));
    }

    @Test
    public void chargingBoltRemainsVisibleAlongsideTheCurrentFill() {
        ReaderBatteryIconView icon = new ReaderBatteryIconView(RuntimeEnvironment.getApplication());

        Bitmap halfCharging = render(icon, 50, true);
        assertEquals(Color.WHITE, halfCharging.getPixel(25, CENTER_Y));
        assertEquals(Color.WHITE, halfCharging.getPixel(72, CENTER_Y));
        assertEquals(Color.TRANSPARENT, halfCharging.getPixel(117, CENTER_Y));

        Bitmap fullCharging = render(icon, 100, true);
        assertEquals(Color.WHITE, fullCharging.getPixel(117, CENTER_Y));
        assertEquals(Color.BLACK, fullCharging.getPixel(93, 60));

        Bitmap full = render(icon, 100, false);
        assertEquals(Color.WHITE, full.getPixel(93, 60));
    }

    private static Bitmap render(ReaderBatteryIconView icon, int percent, boolean charging) {
        icon.layout(0, 0, ICON_SIZE, ICON_SIZE);
        icon.setBatteryValue(percent, charging);
        Bitmap bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
        icon.draw(new Canvas(bitmap));
        return bitmap;
    }
}
