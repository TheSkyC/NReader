// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.files;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.components.Gallery;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public final class GalleryMetadataWriter {
    interface ContentWriter {
        void write(Writer writer) throws IOException;
    }

    private GalleryMetadataWriter() { }

    public static void write(@NonNull File directory, @NonNull Gallery gallery) throws IOException {
        writeAtomically(new File(directory, ".nomedia"), gallery::jsonWrite);
    }

    static void writeAtomically(@NonNull File destination, @NonNull ContentWriter content) throws IOException {
        File directory = destination.getAbsoluteFile().getParentFile();
        if (directory == null || !directory.isDirectory()) throw new IOException("Metadata directory is unavailable");
        File temporary = Files.createTempFile(directory.toPath(), ".nomedia-", ".tmp").toFile();
        boolean published = false;
        try {
            try (FileOutputStream output = new FileOutputStream(temporary);
                 Writer writer = new OutputStreamWriter(output, StandardCharsets.UTF_8)) {
                content.write(writer);
                writer.flush();
                output.getFD().sync();
            }
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
            published = true;
        } finally {
            if (!published) Files.deleteIfExists(temporary.toPath());
        }
    }
}
