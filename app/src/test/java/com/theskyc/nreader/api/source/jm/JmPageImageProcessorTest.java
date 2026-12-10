// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.CancellationSignal;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import com.theskyc.nreader.api.source.PageReference;
import okhttp3.HttpUrl;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmPageImageProcessorTest {
    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void reconstructsScrambledStaticImageAndPublishesDisplayablePng() throws Exception {
        Path source = temporaryFolder.newFile("source.png").toPath();
        Path destination = temporaryFolder.getRoot().toPath().resolve("output.png");
        Bitmap bitmap = Bitmap.createBitmap(8, 11, Bitmap.Config.ARGB_8888);
        try (OutputStream output = Files.newOutputStream(source)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            bitmap.recycle();
        }
        JmChapterAccessPlan plan = plan(268850, 1);
        PageReference page = plan.manifest().pages().pages().get(0);

        JmPageImageProcessor.process(source, destination, plan, page, 50L * 1024 * 1024,
            new CancellationSignal());

        Bitmap restored = BitmapFactory.decodeFile(destination.toString());
        assertTrue(restored != null);
        assertEquals(8, restored.getWidth());
        assertEquals(11, restored.getHeight());
        assertTrue(Files.size(destination) > 0);
        restored.recycle();
    }

    @Test
    public void rejectsInvalidImageAndLeavesDestinationAbsent() throws Exception {
        Path source = temporaryFolder.newFile("invalid.bin").toPath();
        Files.write(source, new byte[] {1, 2, 3, 4});
        Path destination = temporaryFolder.getRoot().toPath().resolve("output.png");
        JmChapterAccessPlan plan = plan(268850, 1);
        PageReference page = plan.manifest().pages().pages().get(0);

        assertThrows(IOException.class,
            () -> JmPageImageProcessor.process(source, destination, plan, page, 50L * 1024 * 1024,
                new CancellationSignal()));
        assertTrue(Files.notExists(destination));
    }

    @Test
    public void refusesToReplaceAnExistingVerifiedPage() throws Exception {
        Path source = temporaryFolder.newFile("source.png").toPath();
        Path destination = temporaryFolder.newFile("existing.png").toPath();
        byte[] existing = new byte[] {9, 8, 7};
        Files.write(source, new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10, 0});
        Files.write(destination, existing);
        JmChapterAccessPlan plan = plan(1, 2);
        PageReference page = plan.manifest().pages().pages().get(0);

        assertThrows(IOException.class, () -> JmPageImageProcessor.process(source, destination, plan, page,
            50L * 1024 * 1024, new CancellationSignal()));
        assertArrayEquals(existing, Files.readAllBytes(destination));
    }

    private static JmChapterAccessPlan plan(int photoId, int scrambleId) {
        String html = "<script>let result = {\"images\":[\"page.png\"]};"
            + "const config = {\"imghost\":\"https://images.example\",\"jmid\":\"" + photoId + "\",\"cache\":\"\"};"
            + "var aid = 200; let scramble_id = " + scrambleId + "; const speed = '0';</script>";
        return JmChapterTemplateParser.parse(html, "200", Integer.toString(photoId),
            HttpUrl.get("https://images.example/"));
    }
}
