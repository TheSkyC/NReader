package com.theskyc.nreader.api.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class WorkDetailPreviewPageTest {
    @Test
    public void requiresOneBasedOrdinalAndHttpsImage() {
        assertThrows(IllegalArgumentException.class,
            () -> new WorkDetailPreviewPage(0, Uri.parse("https://images.example/1.jpg")));
        assertThrows(IllegalArgumentException.class,
            () -> new WorkDetailPreviewPage(1, Uri.parse("http://images.example/1.jpg")));
        WorkDetailPreviewPage page = new WorkDetailPreviewPage(1,
            Uri.parse("https://images.example/1.jpg"));
        assertEquals(1L, page.ordinal());
    }
}
