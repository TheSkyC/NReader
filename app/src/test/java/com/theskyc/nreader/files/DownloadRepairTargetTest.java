package com.theskyc.nreader.files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class DownloadRepairTargetTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void normalWritesPreserveIdentityButSamePathReplacementDoesNot() throws Exception {
        File folder = temporary.newFolder("gallery");
        Files.write(new File(folder, ".42").toPath(), new byte[0]);
        DownloadRepairTarget target = new DownloadRepairTarget(folder, 42);
        assertTrue(target.isCurrent());
        Files.write(new File(folder, ".nomedia").toPath(), new byte[]{1});
        Files.write(new File(folder, "1.png.part").toPath(), new byte[]{2});
        assertTrue(target.isCurrent());
        Files.move(folder.toPath(), new File(temporary.getRoot(), "previous").toPath());
        assertTrue(folder.mkdir());
        Files.write(new File(folder, ".42").toPath(), new byte[0]);
        assertFalse(target.isCurrent());
    }
}
