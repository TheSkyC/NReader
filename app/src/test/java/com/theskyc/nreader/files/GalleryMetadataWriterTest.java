package com.theskyc.nreader.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryMetadataWriterTest {
    @Test public void failedSerializationPreservesExistingMetadataAndCleansTemporaryFile() throws Exception {
        File directory = Files.createTempDirectory("gallery-metadata").toFile();
        try {
            File destination = new File(directory, ".nomedia");
            Files.write(destination.toPath(), "old metadata".getBytes(StandardCharsets.UTF_8));

            assertThrows(IOException.class, () -> GalleryMetadataWriter.writeAtomically(destination, writer -> {
                writer.write("partial new metadata");
                throw new IOException("injected serialization failure");
            }));

            assertEquals("old metadata", new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
            assertEquals(Arrays.asList(".nomedia"), Arrays.asList(directory.list()));
        } finally {
            Files.deleteIfExists(new File(directory, ".nomedia").toPath());
            Files.deleteIfExists(directory.toPath());
        }
    }

    @Test public void successfulSerializationReplacesMetadataAndLeavesNoTemporaryFile() throws Exception {
        File directory = Files.createTempDirectory("gallery-metadata").toFile();
        try {
            File destination = new File(directory, ".nomedia");
            Files.write(destination.toPath(), "old metadata".getBytes(StandardCharsets.UTF_8));

            GalleryMetadataWriter.writeAtomically(destination, writer -> writer.write("new metadata"));

            assertEquals("new metadata", new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
            assertEquals(Arrays.asList(".nomedia"), Arrays.asList(directory.list()));
        } finally {
            Files.deleteIfExists(new File(directory, ".nomedia").toPath());
            Files.deleteIfExists(directory.toPath());
        }
    }
}
